package com.studycompanion.app.engine

import android.content.ContentResolver
import android.net.Uri
import android.util.Log
import com.studycompanion.app.core.PromptContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import org.nehuatl.llamacpp.LlamaAndroid

/**
 * Backend-agnostic contract for local GGUF inference so the underlying AAR
 * (default: io.github.ljcamargo:llamacpp-kotlin:0.4.0) can be swapped cleanly if needed.
 */
interface LlmBackend {
    val events: SharedFlow<LlmBackendEvent>
    val isLoaded: Boolean

    suspend fun loadModel(
        uriString: String,
        contextLength: Int,
        threads: Int
    ): Result<Unit>

    suspend fun generate(
        prompt: String,
        params: PromptContract.InferenceParams
    ): Result<Unit>

    suspend fun stopGeneration()

    suspend fun release()
}

sealed class LlmBackendEvent {
    data class Loaded(val uriString: String) : LlmBackendEvent()
    data class Started(val prompt: String) : LlmBackendEvent()
    data class Token(val text: String) : LlmBackendEvent()
    data class Completed(val stopReason: String?) : LlmBackendEvent()
    data class Error(val message: String) : LlmBackendEvent()
}

/**
 * Implementation backed by `io.github.ljcamargo:llamacpp-kotlin:0.4.0` using
 * `LlamaAndroid` directly so we preserve SAF File Descriptor loading AND pass
 * exact sampling parameters (temperature, top_p, top_k, repeat_penalty, n_predict,
 * n_threads, n_gpu_layers=0, and stop strings) on every completion.
 */
class LlamaCppKotlinBackend(
    private val contentResolver: ContentResolver
) : LlmBackend {

    private val llama by lazy { LlamaAndroid(contentResolver) }

    @Volatile
    private var contextId: Int? = null

    private val _events = MutableSharedFlow<LlmBackendEvent>(
        replay = 0,
        extraBufferCapacity = 2048
    )
    override val events: SharedFlow<LlmBackendEvent> = _events.asSharedFlow()

    override val isLoaded: Boolean
        get() = contextId != null

    override suspend fun loadModel(
        uriString: String,
        contextLength: Int,
        threads: Int
    ): Result<Unit> {
        releaseInternal()

        return try {
            val modelUri = Uri.parse(uriString)
            if (!llama.isGGUF(modelUri)) {
                val msg = "Selected file is not a valid GGUF model (missing GGUF magic header)."
                _events.tryEmit(LlmBackendEvent.Error(msg))
                return Result.failure(IllegalArgumentException(msg))
            }

            val pfd = contentResolver.openFileDescriptor(modelUri, "r")
                ?: return Result.failure(
                    IllegalArgumentException("Cannot open file descriptor for model URI.")
                )
            val modelFd = pfd.detachFd()
            Log.i(TAG, "Loading GGUF via SAF FD=$modelFd, n_ctx=$contextLength, threads=$threads, gpu=0")

            val config = mapOf<String, Any>(
                "model" to uriString,
                "model_fd" to modelFd,
                "use_mmap" to false,
                "use_mlock" to false,
                "n_ctx" to contextLength,
                "embedding" to false,
                "n_batch" to 512,
                "n_threads" to threads,
                "n_gpu_layers" to PromptContract.N_GPU_LAYERS,
                "vocab_only" to false,
                "lora" to "",
                "lora_scaled" to 1.0,
                "rope_freq_base" to 0.0,
                "rope_freq_scale" to 0.0
            )

            val result = llama.startEngine(config) { token ->
                if (token.isNotEmpty()) {
                    _events.tryEmit(LlmBackendEvent.Token(token))
                }
            }

            if (result == null) {
                val msg = "Native llama.cpp failed to initialize model context. Verify arm64-v8a device & free RAM."
                _events.tryEmit(LlmBackendEvent.Error(msg))
                return Result.failure(IllegalStateException(msg))
            }

            val id = (result["contextId"] as? Number)?.toInt()
                ?: return Result.failure(IllegalStateException("Missing contextId in engine result."))

            contextId = id
            Log.i(TAG, "GGUF loaded cleanly. contextId=$id")
            _events.tryEmit(LlmBackendEvent.Loaded(uriString))
            Result.success(Unit)
        } catch (e: Exception) {
            val msg = e.message ?: "Unknown error loading GGUF model"
            Log.e(TAG, "loadModel failed: $msg", e)
            _events.tryEmit(LlmBackendEvent.Error(msg))
            Result.failure(e)
        }
    }

    override suspend fun generate(
        prompt: String,
        params: PromptContract.InferenceParams
    ): Result<Unit> {
        val id = contextId
            ?: return Result.failure(IllegalStateException("Model is not loaded."))

        return try {
            _events.tryEmit(LlmBackendEvent.Started(prompt))

            // IMPORTANT: LlamaContext.completion casts float sampling params via `(params[k] as? Double)?.toFloat()`,
            // so temperature, top_p, and penalty_repeat MUST be passed as Double.
            val completionParams = mapOf<String, Any>(
                "prompt" to prompt,
                "temperature" to params.temperature.toDouble(),
                "top_p" to params.topP.toDouble(),
                "top_k" to params.topK,
                "penalty_repeat" to params.repeatPenalty.toDouble(),
                "n_predict" to params.maxTokens,
                "n_threads" to params.threads,
                "stop" to params.stopStrings,
                "emit_partial_completion" to true
            )

            val completionResult = llama.launchCompletion(id = id, params = completionParams)
            if (completionResult == null) {
                val msg = "Completion terminated unexpectedly or returned null."
                _events.tryEmit(LlmBackendEvent.Error(msg))
                return Result.failure(IllegalStateException(msg))
            }

            val stopWord = completionResult["stopping_word"] as? String
            _events.tryEmit(LlmBackendEvent.Completed(stopWord))
            Result.success(Unit)
        } catch (e: Exception) {
            val msg = e.message ?: "Inference error"
            Log.e(TAG, "generate failed: $msg", e)
            _events.tryEmit(LlmBackendEvent.Error(msg))
            Result.failure(e)
        }
    }

    override suspend fun stopGeneration() {
        val id = contextId ?: return
        withContext(Dispatchers.IO) {
            try {
                llama.stopCompletion(id)
            } catch (e: Exception) {
                Log.w(TAG, "stopGeneration warning: ${e.message}")
            }
        }
    }

    override suspend fun release() {
        releaseInternal()
    }

    private fun releaseInternal() {
        val id = contextId ?: return
        contextId = null
        try {
            llama.releaseContext(id)
            Log.i(TAG, "Released llama contextId=$id")
        } catch (e: Exception) {
            Log.w(TAG, "Error releasing context $id: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "LlamaCppKotlinBackend"
    }
}
