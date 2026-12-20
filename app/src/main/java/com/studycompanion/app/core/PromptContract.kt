package com.studycompanion.app.core

/**
 * Exact fine-tuned model contract for eduslm_qwen3_1.7b_v2_q4_k_m.gguf.
 *
 * DO NOT alter SYSTEM_PROMPT or the ChatML non-thinking structure: the LoRA weights
 * were trained on this exact format (including the verbatim "EduVoice" persona name).
 */
object PromptContract {

    const val SYSTEM_PROMPT =
        "You are EduVoice, an offline Indian school study tutor for visually impaired and school students. " +
            "Speak naturally with zero markdown symbols. " +
            "For TA_EN use Tamil script mixed with English technical terms. " +
            "Insert <<POINT: FIG_ID>> only when referencing a provided figure ID."

    // Inference defaults
    const val CONTEXT_LENGTH = 2048
    const val DEFAULT_THREADS = 4
    const val THROTTLED_THREADS = 2
    const val N_GPU_LAYERS = 0
    const val TEMPERATURE = 0.7f
    const val TOP_P = 0.8f
    const val TOP_K = 20
    const val REPEAT_PENALTY = 1.15f
    const val MAX_INPUT_TOKENS = 750

    val STOP_STRINGS = listOf("<|im_end|>", "<|endoftext|>")

    val POINTER_REGEX = Regex("""<<POINT:\s*(FIG_[A-Za-z0-9_]+)\s*>>""")
    private val PARTIAL_TRAILING_POINTER_REGEX = Regex("""<<(?:P(?:O(?:I(?:N(?:T(?::[^>]*)?)?)?)?)?)?$""")
    private val MULTI_SPACE_REGEX = Regex("""[ \t]{2,}""")

    enum class StudyMode(val wireName: String) {
        SUMMARIZE("SUMMARIZE"),
        TEACH("TEACH"),
        QA("QA"),
        QUIZ("QUIZ")
    }

    enum class StudyLanguage(
        val wireName: String,
        val localeTag: String,
        val displayLabel: String,
        val maxTokens: Int
    ) {
        EN_IN("EN_IN", "en-IN", "English (EN_IN)", 260),
        TA_EN("TA_EN", "ta-IN", "Tamil-English (TA_EN)", 420)
    }

    data class FigureRef(
        val id: String,
        val caption: String
    ) {
        fun format(): String = "$id ($caption)"
    }

    data class InferenceParams(
        val maxTokens: Int,
        val threads: Int = DEFAULT_THREADS,
        val temperature: Float = TEMPERATURE,
        val topP: Float = TOP_P,
        val topK: Int = TOP_K,
        val repeatPenalty: Float = REPEAT_PENALTY,
        val stopStrings: List<String> = STOP_STRINGS
    )

    fun defaultParamsFor(language: StudyLanguage, threads: Int): InferenceParams =
        InferenceParams(
            maxTokens = language.maxTokens,
            threads = threads
        )

    /**
     * Builds the exact ChatML non-thinking prompt expected by Qwen3-1.7B EduSLM.
     */
    fun buildChatMlPrompt(
        mode: StudyMode,
        language: StudyLanguage,
        cleanText: String,
        figures: List<FigureRef> = emptyList(),
        question: String? = null
    ): String {
        val figuresBlock = if (figures.isEmpty()) {
            "NONE"
        } else {
            figures.joinToString("; ") { it.format() }
        }
        val cappedText = capTextToTokenBudget(cleanText.trim(), MAX_INPUT_TOKENS)

        val userBlock = buildString {
            append("[MODE: ").append(mode.wireName).append(" | LANG: ").append(language.wireName).append("]\n")
            append("[FIGURES: ").append(figuresBlock).append("]\n")
            append("[TEXT]\n")
            append(cappedText)
            if (mode == StudyMode.QA && !question.isNullOrBlank()) {
                append("\n[QUESTION]\n")
                append(question.trim())
            }
        }

        return buildString {
            append("<|im_start|>system\n")
            append(SYSTEM_PROMPT)
            append("<|im_end|>\n")
            append("<|im_start|>user\n")
            append(userBlock)
            append("\n<|im_end|>\n")
            append("<|im_start|>assistant\n")
            append("<think>\n\n</think>\n\n")
        }
    }

    /**
     * Conservative script-aware token cap (~750 tokens max) so prompt + output
     * always fit safely inside the 2048 context window.
     */
    fun capTextToTokenBudget(text: String, maxTokens: Int = MAX_INPUT_TOKENS): String {
        if (text.isBlank()) return ""
        var estimatedTokens = 0.0
        val out = StringBuilder(text.length)
        for (ch in text) {
            val weight = when {
                ch.code in 0x0B80..0x0BFF -> 1.25 // Tamil Unicode block uses ~5-6 BPE tokens/word
                ch.isWhitespace() -> 0.15
                else -> 0.28 // Latin/ASCII ~3.5-4 chars per token
            }
            if (estimatedTokens + weight > maxTokens) break
            estimatedTokens += weight
            out.append(ch)
        }
        return out.toString().trimEnd()
    }

    /**
     * Extracts all diagram pointer figure IDs in order of appearance.
     */
    fun extractFigureIds(text: String): List<String> =
        POINTER_REGEX.findAll(text)
            .map { it.groupValues[1] }
            .distinct()
            .toList()

    /**
     * Strips all <<POINT: FIG_ID>> tags before passing text to Android TextToSpeech.
     */
    fun stripPointerTags(text: String): String =
        POINTER_REGEX.replace(text, " ")
            .replace(MULTI_SPACE_REGEX, " ")
            .replace(" .", ".")
            .replace(" ,", ",")
            .replace(" ?", "?")
            .replace(" !", "!")
            .trim()

    /**
     * Same as [stripPointerTags], also hiding an incomplete trailing "<<POINT..." token
     * while tokens are actively streaming.
     */
    fun stripStreamingPointerTags(text: String): String =
        stripPointerTags(PARTIAL_TRAILING_POINTER_REGEX.replace(text, ""))

    /**
     * Built-in Milestone 1 Engine Bench test cases using authentic Samacheer Kalvi content.
     */
    object BenchPresets {
        data class BenchCase(
            val label: String,
            val mode: StudyMode,
            val language: StudyLanguage,
            val figures: List<FigureRef>,
            val sourceText: String,
            val question: String? = null
        ) {
            fun buildPrompt(): String = buildChatMlPrompt(
                mode = mode,
                language = language,
                cleanText = sourceText,
                figures = figures,
                question = question
            )
        }

        val enInGeography = BenchCase(
            label = "EN_IN Geography (Rivers of India)",
            mode = StudyMode.TEACH,
            language = StudyLanguage.EN_IN,
            figures = listOf(
                FigureRef(
                    id = "FIG_P12_1",
                    caption = "Drainage Map of India showing Himalayan and Peninsular Rivers"
                )
            ),
            sourceText = """
                The drainage system of India is broadly divided into two major groups: the Himalayan rivers and the Peninsular rivers.
                Himalayan rivers such as the Indus, Ganga, and Brahmaputra originate from the snow-covered Himalayas and are perennial, meaning they carry water throughout the year from both melting snow and monsoon rainfall.
                Peninsular rivers such as the Godavari, Krishna, Kaveri, Mahanadi, Narmada, and Tapi are mostly seasonal and depend mainly on monsoon rain. Most east-flowing Peninsular rivers drain into the Bay of Bengal and form fertile deltas, whereas west-flowing rivers like Narmada and Tapi flow through rift valleys into the Arabian Sea and form estuaries.
                Refer to the drainage map to compare the northern perennial river basins with the southern seasonal river basins.
            """.trimIndent()
        )

        val taEnPhotosynthesis = BenchCase(
            label = "TA_EN Tamil Photosynthesis",
            mode = StudyMode.TEACH,
            language = StudyLanguage.TA_EN,
            figures = listOf(
                FigureRef(
                    id = "FIG_P184_1",
                    caption = "Structure of Chloroplast showing Grana (Light Reaction) and Stroma (Dark Reaction)"
                )
            ),
            sourceText = """
                Photosynthesis is the process by which autotrophic green plants prepare their own food using sunlight, chlorophyll, carbon dioxide, and water, releasing oxygen as a by-product.
                Equation: 6CO2 + 12H2O -> C6H12O6 + 6H2O + 6O2 in the presence of sunlight and chlorophyll.
                Photosynthesis takes place inside the chloroplast in two main stages. First, the Light-dependent reaction (Hill reaction) occurs in the thylakoid membranes of the grana, where solar energy splits water molecules (photolysis) to produce ATP, NADPH2, and oxygen. Second, the Light-independent reaction (Calvin cycle or Dark reaction) occurs in the stroma, where ATP and NADPH2 are used to reduce carbon dioxide into glucose.
                Refer to the chloroplast diagram to locate the stacked grana and surrounding stroma.
            """.trimIndent()
        )
    }
}
