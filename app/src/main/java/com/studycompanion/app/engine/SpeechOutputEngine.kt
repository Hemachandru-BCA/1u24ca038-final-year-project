package com.studycompanion.app.engine

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.util.Log
import com.studycompanion.app.core.PromptContract
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale
import java.util.UUID

/**
 * Offline Android TextToSpeech controller supporting `en-IN` and `ta-IN`
 * with configurable Tamil↔English code-switching blending modes.
 *
 * ALWAYS strips <<POINT: FIG_ID>> tags before speaking so pointer tags are never spoken aloud.
 */
class SpeechOutputEngine(context: Context) {

    enum class BilingualBlendMode(val label: String) {
        SINGLE_TA("Standard ta-IN"),
        MICRO_PAUSE_TA("Pause-Split ta-IN"),
        DUAL_VOICE_TA_EN("Dual-Voice ta-IN + en-IN")
    }

    private data class SpeechSegment(
        val text: String,
        val isEnglish: Boolean,
        val pauseBeforeMs: Long = 0L
    )

    data class TtsState(
        val isInitialized: Boolean = false,
        val isSpeaking: Boolean = false,
        val activeLocaleTag: String = PromptContract.StudyLanguage.TA_EN.localeTag,
        val speechRate: Float = 1.0f,
        val speechPitch: Float = 0.96f,
        val blendMode: BilingualBlendMode = BilingualBlendMode.DUAL_VOICE_TA_EN,
        val tamilOfflineReady: Boolean = false,
        val englishOfflineReady: Boolean = false,
        val tamilVoiceNames: List<String> = emptyList(),
        val selectedTamilVoice: String? = null,
        val statusNote: String = "Initializing offline TTS..."
    )

    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(TtsState())
    val state: StateFlow<TtsState> = _state.asStateFlow()

    private var tts: TextToSpeech? = null
    private var cachedTamilVoices: List<Voice> = emptyList()
    private var cachedEnglishVoices: List<Voice> = emptyList()

    // Segment queue for deterministic voice switching in onDone()
    private val queueLock = Any()
    private var activeQueue: List<SpeechSegment> = emptyList()
    private var activeQueueIndex: Int = 0
    private var activeSessionId: String = ""
    private var activeLanguage: PromptContract.StudyLanguage = PromptContract.StudyLanguage.TA_EN

    init {
        tts = TextToSpeech(appContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                setupListener()
                refreshTamilVoices()
            } else {
                _state.update {
                    it.copy(
                        isInitialized = false,
                        statusNote = "TTS init failed (code=$status)"
                    )
                }
            }
        }
    }

    fun refreshTamilVoices() {
        val engine = tts ?: return
        val tamilLocale = Locale.forLanguageTag("ta-IN")
        val englishLocale = Locale.forLanguageTag("en-IN")
        val taCheck = engine.isLanguageAvailable(tamilLocale)
        val enCheck = engine.isLanguageAvailable(englishLocale)

        val allVoices = runCatching { engine.voices.orEmpty() }.getOrDefault(emptyList())

        val offlineTamil = allVoices
            .filter { v ->
                v.locale.language.equals("ta", ignoreCase = true) &&
                    !v.isNetworkConnectionRequired &&
                    !v.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
            }
            .sortedByDescending { it.quality }

        val offlineEnglishIn = allVoices
            .filter { v ->
                v.locale.language.equals("en", ignoreCase = true) &&
                    v.locale.country.equals("IN", ignoreCase = true) &&
                    !v.isNetworkConnectionRequired &&
                    !v.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)
            }
            .sortedByDescending { it.quality }

        cachedTamilVoices = offlineTamil
        cachedEnglishVoices = offlineEnglishIn

        val taReady = offlineTamil.isNotEmpty() || taCheck >= TextToSpeech.LANG_AVAILABLE
        val enReady = offlineEnglishIn.isNotEmpty() || enCheck >= TextToSpeech.LANG_AVAILABLE

        val note = when {
            offlineTamil.isNotEmpty() ->
                "Ready • ${offlineTamil.size} ta-IN + ${offlineEnglishIn.size} en-IN offline voice(s)"
            taCheck >= TextToSpeech.LANG_AVAILABLE ->
                "TTS ready (en-IN / ta-IN)"
            taCheck == TextToSpeech.LANG_MISSING_DATA ->
                "ta-IN offline voice data missing — tap 'Install ta-IN'"
            else ->
                "ta-IN not installed on default TTS engine — tap 'TTS Settings'"
        }

        _state.update { current ->
            val keepSelected = current.selectedTamilVoice?.takeIf { sel ->
                offlineTamil.any { it.name == sel }
            } ?: offlineTamil.firstOrNull()?.name
            current.copy(
                isInitialized = true,
                tamilOfflineReady = taReady,
                englishOfflineReady = enReady,
                tamilVoiceNames = offlineTamil.map { it.name },
                selectedTamilVoice = keepSelected,
                statusNote = note
            )
        }
        Log.d(TAG, "refreshTamilVoices: taCheck=$taCheck taOffline=${offlineTamil.size} enInOffline=${offlineEnglishIn.size}")
    }

    fun selectTamilVoice(voiceName: String) {
        _state.update {
            it.copy(
                selectedTamilVoice = voiceName,
                statusNote = "Selected ta-IN voice: ${shortVoiceLabel(voiceName)}"
            )
        }
    }

    fun setSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(0.6f, 1.5f)
        tts?.setSpeechRate(clamped)
        _state.update {
            it.copy(
                speechRate = clamped,
                statusNote = "Speed: ${"%.2fx".format(clamped)} | Pitch: ${"%.2f".format(it.speechPitch)}"
            )
        }
    }

    fun setSpeechPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.75f, 1.25f)
        tts?.setPitch(clamped)
        _state.update {
            it.copy(
                speechPitch = clamped,
                statusNote = "Speed: ${"%.2fx".format(it.speechRate)} | Pitch: ${"%.2f".format(clamped)}"
            )
        }
    }

    fun setBlendMode(mode: BilingualBlendMode) {
        _state.update {
            it.copy(
                blendMode = mode,
                statusNote = "Blend mode: ${mode.label}"
            )
        }
    }

    private fun setupListener() {
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                _state.update { it.copy(isSpeaking = true) }
            }

            override fun onDone(utteranceId: String?) {
                if (utteranceId == null) return
                val nextSeg: SpeechSegment?
                val sessionId: String
                synchronized(queueLock) {
                    if (activeSessionId.isEmpty() || !utteranceId.startsWith("${activeSessionId}utt_")) return
                    activeQueueIndex++
                    if (activeQueueIndex < activeQueue.size) {
                        nextSeg = activeQueue[activeQueueIndex]
                        sessionId = activeSessionId
                    } else {
                        nextSeg = null
                        sessionId = ""
                    }
                }
                if (nextSeg != null) {
                    speakSingleSegment(nextSeg, sessionId, activeQueueIndex)
                } else {
                    _state.update { it.copy(isSpeaking = false, statusNote = "TTS finished.") }
                }
            }

            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) {
                _state.update { it.copy(isSpeaking = false, statusNote = "TTS playback error.") }
            }

            override fun onError(utteranceId: String?, errorCode: Int) {
                _state.update {
                    it.copy(isSpeaking = false, statusNote = "TTS playback error (code=$errorCode).")
                }
            }
        })
    }

    fun speak(rawOrCleanText: String, language: PromptContract.StudyLanguage) {
        val engine = tts
        if (engine == null || !_state.value.isInitialized) {
            _state.update { it.copy(statusNote = "TTS engine is still initializing.") }
            return
        }

        // Sacred rule: ALWAYS strip <<POINT: FIG_ID>> tags before TTS!
        val cleanText = PromptContract.stripPointerTags(rawOrCleanText)
        if (cleanText.isBlank()) {
            _state.update { it.copy(statusNote = "Nothing to speak yet.") }
            return
        }

        engine.stop()

        val mode = _state.value.blendMode
        val segments = buildSegments(cleanText, language, mode)
        if (segments.isEmpty()) return

        val sessionId = "ses_${UUID.randomUUID().toString().take(8)}_"
        synchronized(queueLock) {
            activeSessionId = sessionId
            activeLanguage = language
            activeQueue = segments
            activeQueueIndex = 0
        }

        val modeDesc = if (language == PromptContract.StudyLanguage.TA_EN) mode.label else "en-IN"
        _state.update {
            it.copy(
                isSpeaking = true,
                activeLocaleTag = language.localeTag,
                statusNote = "Speaking [$modeDesc] (${segments.size} segment(s))..."
            )
        }

        speakSingleSegment(segments[0], sessionId, 0)
    }

    private fun speakSingleSegment(segment: SpeechSegment, sessionId: String, index: Int) {
        val engine = tts ?: return
        val useEnglishVoice = segment.isEnglish

        val locale = if (useEnglishVoice) {
            Locale.forLanguageTag("en-IN")
        } else {
            Locale.forLanguageTag("ta-IN")
        }
        engine.setLanguage(locale)

        if (useEnglishVoice) {
            cachedEnglishVoices.firstOrNull()?.let { engine.voice = it }
        } else {
            val chosenName = _state.value.selectedTamilVoice
            val chosenVoice = cachedTamilVoices.firstOrNull { it.name == chosenName }
                ?: cachedTamilVoices.firstOrNull()
            if (chosenVoice != null) {
                engine.voice = chosenVoice
            }
        }

        // Slightly gentler rate on English terms inside Dual-Voice mode so they sound crisp
        val baseRate = _state.value.speechRate
        engine.setSpeechRate(if (useEnglishVoice && activeLanguage == PromptContract.StudyLanguage.TA_EN) {
            (baseRate * 0.96f).coerceIn(0.6f, 1.5f)
        } else {
            baseRate
        })
        engine.setPitch(_state.value.speechPitch)

        if (segment.pauseBeforeMs > 0L) {
            engine.playSilentUtterance(segment.pauseBeforeMs, TextToSpeech.QUEUE_FLUSH, "${sessionId}sil_$index")
            engine.speak(segment.text, TextToSpeech.QUEUE_ADD, null, "${sessionId}utt_$index")
        } else {
            engine.speak(segment.text, TextToSpeech.QUEUE_FLUSH, null, "${sessionId}utt_$index")
        }
    }

    private fun buildSegments(
        cleanText: String,
        language: PromptContract.StudyLanguage,
        mode: BilingualBlendMode
    ): List<SpeechSegment> {
        val sentences = splitIntoSentences(cleanText)
        if (language == PromptContract.StudyLanguage.EN_IN) {
            return sentences.map { SpeechSegment(text = it, isEnglish = true) }
        }

        return when (mode) {
            BilingualBlendMode.SINGLE_TA -> {
                sentences.map { SpeechSegment(text = it, isEnglish = false) }
            }

            BilingualBlendMode.MICRO_PAUSE_TA -> {
                // Keep single ta-IN voice, but split Tamil and English runs with a crisp 45ms silence
                // so Tamil never slurs into English words.
                val out = mutableListOf<SpeechSegment>()
                sentences.forEachIndexed { sIdx, sentence ->
                    val runs = splitTamilAndEnglishRuns(sentence)
                    runs.forEachIndexed { rIdx, (runText, isEng) ->
                        val pause = if (rIdx > 0 && isEng) 45L else if (sIdx > 0 && rIdx == 0) 90L else 0L
                        out.add(SpeechSegment(text = runText, isEnglish = false, pauseBeforeMs = pause))
                    }
                }
                out
            }

            BilingualBlendMode.DUAL_VOICE_TA_EN -> {
                // Switch seamlessly: ta-IN speaks Tamil runs, en-IN speaks English technical phrases!
                val out = mutableListOf<SpeechSegment>()
                sentences.forEachIndexed { sIdx, sentence ->
                    val runs = splitTamilAndEnglishRuns(sentence)
                    runs.forEachIndexed { rIdx, (runText, isEng) ->
                        val pause = if (sIdx > 0 && rIdx == 0) 80L else 0L
                        out.add(SpeechSegment(text = runText, isEnglish = isEng, pauseBeforeMs = pause))
                    }
                }
                out
            }
        }
    }

    /**
     * Splits a mixed Tamil+English sentence into contiguous Tamil runs and English phrase runs.
     * Example: "Photosynthesis அப்படிங்கிறது carbon dioxide மூணையும் வச்சு"
     *   -> [("Photosynthesis", true), ("அப்படிங்கிறது", false), ("carbon dioxide", true), ("மூணையும் வச்சு", false)]
     */
    private fun splitTamilAndEnglishRuns(sentence: String): List<Pair<String, Boolean>> {
        val tokens = sentence.split(WHITESPACE_REGEX).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()

        val runs = mutableListOf<Pair<String, Boolean>>()
        val currentWords = mutableListOf<String>()
        var currentIsEng: Boolean? = null

        for (rawToken in tokens) {
            val hasTamil = rawToken.any { it.code in 0x0B80..0x0BFF }
            val hasLatin = rawToken.any { it in 'A'..'Z' || it in 'a'..'z' }

            // Handle hyphenated hybrids like "Photosynthesis-ங்கிறது" cleanly by splitting on '-'
            if (hasTamil && hasLatin && rawToken.contains('-')) {
                val parts = rawToken.split('-').filter { it.isNotBlank() }
                for (part in parts) {
                    val partIsEng = part.any { it in 'A'..'Z' || it in 'a'..'z' } &&
                        !part.any { it.code in 0x0B80..0x0BFF }
                    if (currentIsEng != null && currentIsEng != partIsEng && currentWords.isNotEmpty()) {
                        runs.add(currentWords.joinToString(" ") to currentIsEng)
                        currentWords.clear()
                    }
                    currentIsEng = partIsEng
                    currentWords.add(part)
                }
                continue
            }

            val tokenIsEng = when {
                hasLatin && !hasTamil -> true
                hasTamil -> false
                else -> currentIsEng ?: false // punctuation/numbers stay with current run
            }

            if (currentIsEng != null && currentIsEng != tokenIsEng && currentWords.isNotEmpty()) {
                runs.add(currentWords.joinToString(" ") to currentIsEng)
                currentWords.clear()
            }
            currentIsEng = tokenIsEng
            currentWords.add(rawToken)
        }

        if (currentWords.isNotEmpty() && currentIsEng != null) {
            runs.add(currentWords.joinToString(" ") to currentIsEng)
        }
        return runs
    }

    fun stop() {
        synchronized(queueLock) {
            activeSessionId = ""
            activeQueue = emptyList()
            activeQueueIndex = 0
        }
        tts?.stop()
        _state.update {
            it.copy(isSpeaking = false, statusNote = "TTS stopped.")
        }
    }

    fun shutdown() {
        stop()
        tts?.shutdown()
        tts = null
    }

    private fun splitIntoSentences(text: String): List<String> {
        val rawParts = text.split(SENTENCE_BOUNDARY_REGEX)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        return if (rawParts.isEmpty()) listOf(text) else rawParts
    }

    companion object {
        private const val TAG = "SpeechOutputEngine"
        private val SENTENCE_BOUNDARY_REGEX = Regex("""(?<=[.?!।])\s+|\n+""")
        private val WHITESPACE_REGEX = Regex("""\s+""")

        fun shortVoiceLabel(voiceName: String): String =
            voiceName.removePrefix("ta-in-x-").removeSuffix("-local")
    }
}
