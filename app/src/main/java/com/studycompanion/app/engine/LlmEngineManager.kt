package com.studycompanion.app.engine

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.provider.OpenableColumns
import android.util.Log
import com.studycompanion.app.core.MemoryThermalMonitor
import com.studycompanion.app.core.PromptContract
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/**
 * Singleton LLM engine manager running all native llama.cpp work on a dedicated
 * single-thread LlmDispatcher (Concurrency Lane 3) with ONE persistent event collector.
 */
class LlmEngineManager(
    context: Context,
    private val monitor: MemoryThermalMonitor,
    private val backend: LlmBackend = LlamaCppKotlinBackend(context.applicationContext.contentResolver)
) {

    enum class ModelStatus {
        UNLOADED,
        LOADING,
        READY,
        GENERATING,
        ERROR
    }

    data class EngineState(
        val status: ModelStatus = ModelStatus.UNLOADED,
        val savedModelUri: String? = null,
        val savedModelName: String? = null,
        val savedModelSizeMb: Long? = null,
        val activeTestLabel: String = "",
        val activeLanguage: PromptContract.StudyLanguage = PromptContract.StudyLanguage.EN_IN,
        val lastPrompt: String = "",
        val rawOutput: String = "",
        val spokenOutput: String = "",
        val triggeredFigures: List<String> = emptyList(),
        val latestFigureId: String? = null,
        val tokenCount: Int = 0,
        val prefillMs: Long = 0L,
        val tokensPerSecond: Float = 0f,
        val totalDurationMs: Long = 0L,
        val activeThreads: Int = PromptContract.DEFAULT_THREADS,
        val statusMessage: String = "Select your .gguf model via SAF to begin.",
        val errorMessage: String? = null
    )

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // Concurrency Lane 3: dedicated single-thread dispatcher for serialized native inference.
    private val llmExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "StudyCompanion-LLM").apply {
            priority = Thread.NORM_PRIORITY
        }
    }
    private val llmDispatcher = llmExecutor.asCoroutineDispatcher()
    private val engineScope = CoroutineScope(SupervisorJob() + llmDispatcher)
    private val collectorScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(EngineState())
    val state: StateFlow<EngineState> = _state.asStateFlow()

    @Volatile
    private var generationStartElapsedMs: Long = 0L

    @Volatile
    private var firstTokenElapsedMs: Long = 0L

    @Volatile
    private var lastActivityElapsedMs: Long = SystemClock.elapsedRealtime()

    private var activeTaskJob: Job? = null
    private val tokenAccumulator = StringBuilder(2048)

    init {
        restorePersistedModelSelection()
        // Single persistent collector on backend.events (never duplicated per generation)
        collectorScope.launch {
            backend.events.collect { event ->
                handleBackendEvent(event)
            }
        }
    }

    fun registerPickedModel(uri: Uri) {
        val uriStr = uri.toString()
        val (name, sizeMb) = resolveFileMeta(uri)
        prefs.edit()
            .putString(KEY_MODEL_URI, uriStr)
            .putString(KEY_MODEL_NAME, name)
            .putLong(KEY_MODEL_SIZE_MB, sizeMb ?: -1L)
            .apply()

        _state.update {
            it.copy(
                savedModelUri = uriStr,
                savedModelName = name,
                savedModelSizeMb = sizeMb,
                errorMessage = null,
                statusMessage = "Model selected: $name (${sizeMb ?: "?"} MB). Tap Load Model or run a test."
            )
        }
    }

    fun loadSavedModel() {
        val uriStr = _state.value.savedModelUri
        if (uriStr.isNullOrBlank()) {
            _state.update {
                it.copy(
                    status = ModelStatus.ERROR,
                    errorMessage = "No .gguf model selected yet. Pick one using SAF first."
                )
            }
            return
        }

        if (_state.value.status == ModelStatus.LOADING || _state.value.status == ModelStatus.GENERATING) {
            return
        }

        activeTaskJob = engineScope.launch {
            loadModelInternal(uriStr)
        }
    }

    fun runBenchCase(benchCase: PromptContract.BenchPresets.BenchCase) {
        val prompt = benchCase.buildPrompt()
        generate(
            prompt = prompt,
            language = benchCase.language,
            label = benchCase.label
        )
    }

    fun generate(
        prompt: String,
        language: PromptContract.StudyLanguage,
        label: String = "${language.wireName} Generation"
    ) {
        val uriStr = _state.value.savedModelUri
        if (uriStr.isNullOrBlank() && !backend.isLoaded) {
            _state.update {
                it.copy(
                    status = ModelStatus.ERROR,
                    errorMessage = "Pick your .gguf model via SAF before running inference."
                )
            }
            return
        }

        if (_state.value.status == ModelStatus.GENERATING || _state.value.status == ModelStatus.LOADING) {
            return
        }

        activeTaskJob = engineScope.launch {
            if (!backend.isLoaded && !uriStr.isNullOrBlank()) {
                val loaded = loadModelInternal(uriStr)
                if (!loaded) return@launch
            }

            val threads = monitor.recommendedThreadCount()
            val params = PromptContract.defaultParamsFor(language = language, threads = threads)

            synchronized(tokenAccumulator) {
                tokenAccumulator.setLength(0)
            }
            generationStartElapsedMs = SystemClock.elapsedRealtime()
            firstTokenElapsedMs = 0L
            lastActivityElapsedMs = generationStartElapsedMs

            _state.update {
                it.copy(
                    status = ModelStatus.GENERATING,
                    activeTestLabel = label,
                    activeLanguage = language,
                    lastPrompt = prompt,
                    rawOutput = "",
                    spokenOutput = "",
                    triggeredFigures = emptyList(),
                    latestFigureId = null,
                    tokenCount = 0,
                    prefillMs = 0L,
                    tokensPerSecond = 0f,
                    totalDurationMs = 0L,
                    activeThreads = threads,
                    errorMessage = null,
                    statusMessage = "Prefilling prompt ($threads threads, max ${params.maxTokens} tokens)..."
                )
            }

            val result = backend.generate(prompt = prompt, params = params)
            lastActivityElapsedMs = SystemClock.elapsedRealtime()
            monitor.refreshNow()

            if (result.isFailure) {
                val err = result.exceptionOrNull()?.message ?: "Generation failed"
                _state.update {
                    it.copy(
                        status = if (backend.isLoaded) ModelStatus.READY else ModelStatus.ERROR,
                        errorMessage = err,
                        statusMessage = "Error: $err"
                    )
                }
            }
        }
    }

    fun stopGeneration() {
        if (_state.value.status != ModelStatus.GENERATING) return
        collectorScope.launch {
            backend.stopGeneration()
        }
    }

    fun unloadModel() {
        collectorScope.launch {
            if (_state.value.status == ModelStatus.GENERATING) {
                backend.stopGeneration()
            }
        }
        engineScope.launch {
            backend.release()
            monitor.refreshNow()
            _state.update {
                it.copy(
                    status = ModelStatus.UNLOADED,
                    statusMessage = "Model unloaded to free RAM.",
                    errorMessage = null
                )
            }
        }
    }

    /**
     * Hooked from Application.onTrimMemory(): evicts the 1GB model if backgrounded
     * idle for > 2 minutes and not actively generating or speaking.
     */
    fun onBackgroundTrimMemory(isTtsSpeaking: Boolean) {
        if (!backend.isLoaded) return
        if (_state.value.status == ModelStatus.GENERATING || isTtsSpeaking) return
        val idleMs = SystemClock.elapsedRealtime() - lastActivityElapsedMs
        if (idleMs >= IDLE_EVICT_MS) {
            Log.i(TAG, "Background idle (${idleMs}ms) + trimMemory: unloading GGUF to protect RAM.")
            unloadModel()
        }
    }

    private suspend fun loadModelInternal(uriStr: String): Boolean {
        val threads = monitor.recommendedThreadCount()
        _state.update {
            it.copy(
                status = ModelStatus.LOADING,
                activeThreads = threads,
                errorMessage = null,
                statusMessage = "Loading GGUF via SAF File Descriptor ($threads threads, CPU-only)..."
            )
        }

        val loadStart = SystemClock.elapsedRealtime()
        val result = backend.loadModel(
            uriString = uriStr,
            contextLength = PromptContract.CONTEXT_LENGTH,
            threads = threads
        )
        val elapsed = SystemClock.elapsedRealtime() - loadStart
        lastActivityElapsedMs = SystemClock.elapsedRealtime()
        monitor.refreshNow()

        return if (result.isSuccess) {
            _state.update {
                it.copy(
                    status = ModelStatus.READY,
                    statusMessage = "Model ready (${elapsed} ms load, ctx=${PromptContract.CONTEXT_LENGTH}, gpu=0)",
                    errorMessage = null
                )
            }
            true
        } else {
            val err = result.exceptionOrNull()?.message ?: "Failed to load model"
            _state.update {
                it.copy(
                    status = ModelStatus.ERROR,
                    errorMessage = err,
                    statusMessage = "Load failed: $err"
                )
            }
            false
        }
    }

    private fun handleBackendEvent(event: LlmBackendEvent) {
        when (event) {
            is LlmBackendEvent.Loaded -> {
                // State updated cleanly upon loadModelInternal completion
            }

            is LlmBackendEvent.Started -> {
                // Reset already applied before generate()
            }

            is LlmBackendEvent.Token -> {
                val now = SystemClock.elapsedRealtime()
                val prefillMs = if (firstTokenElapsedMs == 0L) {
                    firstTokenElapsedMs = now
                    (now - generationStartElapsedMs).coerceAtLeast(1L)
                } else {
                    (firstTokenElapsedMs - generationStartElapsedMs).coerceAtLeast(1L)
                }

                val fullRaw: String
                synchronized(tokenAccumulator) {
                    tokenAccumulator.append(event.text)
                    fullRaw = tokenAccumulator.toString()
                }

                val figures = PromptContract.extractFigureIds(fullRaw)
                val cleanText = PromptContract.stripStreamingPointerTags(fullRaw)

                _state.update { prev ->
                    val newTokenCount = prev.tokenCount + 1
                    val decodeElapsedMs = (now - firstTokenElapsedMs).coerceAtLeast(1L)
                    val tokPerSec = if (newTokenCount > 1) {
                        ((newTokenCount - 1) * 1000f) / decodeElapsedMs.toFloat()
                    } else {
                        1000f / prefillMs.toFloat()
                    }

                    prev.copy(
                        rawOutput = fullRaw,
                        spokenOutput = cleanText,
                        triggeredFigures = figures,
                        latestFigureId = figures.lastOrNull(),
                        tokenCount = newTokenCount,
                        prefillMs = prefillMs,
                        tokensPerSecond = tokPerSec,
                        totalDurationMs = now - generationStartElapsedMs,
                        statusMessage = "Streaming... $newTokenCount tokens (%.1f tok/s)".format(tokPerSec)
                    )
                }
            }

            is LlmBackendEvent.Completed -> {
                val now = SystemClock.elapsedRealtime()
                val totalMs = (now - generationStartElapsedMs).coerceAtLeast(1L)
                val finalRaw = synchronized(tokenAccumulator) { tokenAccumulator.toString() }
                val finalSpoken = PromptContract.stripPointerTags(finalRaw)
                val figures = PromptContract.extractFigureIds(finalRaw)

                _state.update { prev ->
                    val decodeElapsedMs = if (firstTokenElapsedMs > 0L) {
                        (now - firstTokenElapsedMs).coerceAtLeast(1L)
                    } else {
                        totalMs
                    }
                    val finalTps = if (prev.tokenCount > 1) {
                        ((prev.tokenCount - 1) * 1000f) / decodeElapsedMs.toFloat()
                    } else if (prev.tokenCount == 1) {
                        1000f / totalMs.toFloat()
                    } else {
                        0f
                    }

                    prev.copy(
                        status = if (backend.isLoaded) ModelStatus.READY else ModelStatus.UNLOADED,
                        rawOutput = finalRaw,
                        spokenOutput = finalSpoken,
                        triggeredFigures = figures,
                        latestFigureId = figures.lastOrNull(),
                        tokensPerSecond = finalTps,
                        totalDurationMs = totalMs,
                        statusMessage = "Done: ${prev.tokenCount} tokens | prefill ${prev.prefillMs} ms | %.1f tok/s".format(
                            finalTps
                        )
                    )
                }
            }

            is LlmBackendEvent.Error -> {
                _state.update { prev ->
                    prev.copy(
                        status = if (backend.isLoaded) ModelStatus.READY else ModelStatus.ERROR,
                        errorMessage = event.message,
                        statusMessage = "Error: ${event.message}"
                    )
                }
            }
        }
    }

    private fun restorePersistedModelSelection() {
        val savedUriStr = prefs.getString(KEY_MODEL_URI, null) ?: return
        val savedUri = Uri.parse(savedUriStr)
        val hasPersistedGrant = appContext.contentResolver.persistedUriPermissions.any {
            it.uri == savedUri && it.isReadPermission
        }
        if (!hasPersistedGrant) {
            Log.w(TAG, "Saved model URI no longer has persisted read permission.")
            return
        }

        val savedName = prefs.getString(KEY_MODEL_NAME, null)
        val savedSize = prefs.getLong(KEY_MODEL_SIZE_MB, -1L).takeIf { it >= 0L }
        val (resolvedName, resolvedSize) = if (savedName != null && savedSize != null) {
            savedName to savedSize
        } else {
            resolveFileMeta(savedUri)
        }

        _state.update {
            it.copy(
                savedModelUri = savedUriStr,
                savedModelName = resolvedName,
                savedModelSizeMb = resolvedSize,
                statusMessage = "Saved model ready to lazy-load: $resolvedName (${resolvedSize ?: "?"} MB)"
            )
        }
    }

    private fun resolveFileMeta(uri: Uri): Pair<String, Long?> {
        var displayName = uri.lastPathSegment ?: "model.gguf"
        var sizeBytes: Long? = null
        try {
            appContext.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Unable to query metadata for $uri: ${e.message}")
        }
        val sizeMb = sizeBytes?.let { it / (1024L * 1024L) }
        return displayName to sizeMb
    }

    companion object {
        private const val TAG = "LlmEngineManager"
        private const val PREFS_NAME = "study_companion_engine_prefs"
        private const val KEY_MODEL_URI = "gguf_saf_uri"
        private const val KEY_MODEL_NAME = "gguf_name"
        private const val KEY_MODEL_SIZE_MB = "gguf_size_mb"
        private const val IDLE_EVICT_MS = 2 * 60 * 1000L
    }
}
