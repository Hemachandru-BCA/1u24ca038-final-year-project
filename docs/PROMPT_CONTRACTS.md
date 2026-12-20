# LLM Prompt Contracts, Wire Formats & v2 → v6 Migration Guide

This document is the exact wire-level specification for talking to Study Companion's fine-tuned on-device LLMs.

> [!IMPORTANT]
> **Why this file matters:** LoRA-tuned small language models (1.7B–2B) are highly sensitive to exact system-prompt wording, turn-delimiter tokens, and stop strings. Even altering the persona string `"EduVoice"` degrades trained behaviors (`<<POINT: FIG_ID>>`, refusal discipline, JSON structure, and spoken Tamil register).

---

## 1. Active Contract Status (v2 Legacy vs v6 Production)

| Field | **v2 Legacy (`Qwen3-1.7B`)** *(Currently in `PromptContract.kt`)* | **v6 Production (`Gemma-2-2B-it`)** *(Target for Android Migration)* |
|---|---|---|
| **GGUF Model** | `eduslm_qwen3_1.7b_v2_q4_k_m.gguf` (`1,056.1 MB`) | `gemma-2-2b-it.Q4_K_M.gguf` (`~1.6 GB`) |
| **Chat Template** | Qwen3 ChatML Non-Thinking | Gemma-2 Turn Template (system prompt prepended into `user` turn) |
| **Stop Strings** | `["<\|im_end\|>", "<\|endoftext\|>"]` | `["<end_of_turn>", "<eos>"]` |
| **`temperature`** | `0.7f` (`0.7` Double) | **`0.35f`** (`0.35` Double) |
| **`top_p`** | `0.8f` (`0.8` Double) | **`0.85f`** (`0.85` Double) |
| **`top_k`** | `20` | **`30`** |
| **`repeat_penalty`** | `1.15f` (`1.15` Double) | **`1.10f`** (`1.10` Double) |
| **`n_ctx`** | `2048` | `2048` |
| **`n_gpu_layers`** | `0` (CPU-only always) | `0` (CPU-only always) |
| **`n_threads`** | `4` normal / `2` thermally throttled | `4` normal / `2` thermally throttled |
| **`maxTokens` (`EN_IN`)** | `260` | `260` |
| **`maxTokens` (`TA_EN`)** | `420` *(never below 400!)* | `420` *(never below 400!)* |
| **`MAX_INPUT_TOKENS`** | `750` | `750` |

> **Remember the `llamacpp-kotlin:0.4.0` Double Cast Requirement:**
> Always pass `temperature`, `top_p`, and `penalty_repeat` as `Double` (`Float.toDouble()`) into `LlamaAndroid.launchCompletion()`! Passing Kotlin `Float` causes the AAR's `(params[k] as? Double)?.toFloat()` cast to fail silently and revert to library defaults.

---

## 2. Production Contract: v6 `Gemma-2-2B-it` (Exact Verbatim Spec)

### 2.1 Verbatim v6 `SYSTEM_PROMPT`
```text
You are EduVoice, an offline Indian school study tutor for visually impaired and school students. Write strictly for Text-to-Speech: short natural sentences, zero markdown, zero digits or math symbols, all numbers and formulas spoken in words. For TA_EN use warm spoken Tamil Nadu dialect and ALWAYS keep English scientific and textbook terms in clean English script separated by spaces, with no hyphenated Tamil-English words. Insert <<POINT: FIG_ID>> only when referencing a provided figure ID.
```

### 2.2 Structured Study Turn Template (`TEACH`, `SUMMARIZE`, `QA`, `QUIZ`)
Gemma-2 does **not** have a dedicated `<start_of_turn>system` role. Prepend `V6_SYSTEM_PROMPT` followed by two newlines (`\n\n`) inside the `user` turn:

```text
<bos><start_of_turn>user
{V6_SYSTEM_PROMPT}

[MODE: {SUMMARIZE|TEACH|QA|QUIZ} | LANG: {EN_IN|TA_EN}]
[FIGURES: {FIG_P184_1 (Structure of Chloroplast...); ... | NONE}]
[TEXT]
{CLEAN_TEXT_CAPPED_AT_750_TOKENS}
{OPTIONAL — ONLY WHEN MODE == QA:}
[QUESTION]
{USER_QUESTION}<end_of_turn>
<start_of_turn>model
```

*Important formatting details:*
- Notice there is **no trailing newline** between the last line of the user block and `<end_of_turn>`, and there **is** a trailing newline after `<start_of_turn>model` (matches the exact training prompt boundary where response-only loss masking begins).
- If no figures exist on the page, emit `[FIGURES: NONE]` verbatim.

### 2.3 Free Conversation / Quick Tutor Turn Template (`CHAT`)
Matches the 215 `aya_chat` training rows in `dataset_v6_mixed_en_ta`:
```text
<bos><start_of_turn>user
{V6_SYSTEM_PROMPT}

{USER_MESSAGE}<end_of_turn>
<start_of_turn>model
```

---

## 3. Legacy Contract: v2 `Qwen3-1.7B` (Currently in `PromptContract.kt`)

### 3.1 Verbatim v2 `SYSTEM_PROMPT`
```text
You are EduVoice, an offline Indian school study tutor for visually impaired and school students. Speak naturally with zero markdown symbols. For TA_EN use Tamil script mixed with English technical terms. Insert <<POINT: FIG_ID>> only when referencing a provided figure ID.
```

### 3.2 Exact ChatML Non-Thinking Wire Format
```text
<|im_start|>system
{V2_SYSTEM_PROMPT}<|im_end|>
<|im_start|>user
[MODE: {SUMMARIZE|TEACH|QA|QUIZ} | LANG: {EN_IN|TA_EN}]
[FIGURES: {FIG_P{page}_{idx} ({caption}); ... | NONE}]
[TEXT]
{CLEAN_TEXT_CAPPED_AT_750_TOKENS}
{OPTIONAL — ONLY WHEN MODE == QA:}
[QUESTION]
{USER_QUESTION}
<|im_end|>
<|im_start|>assistant
<think>

</think>

```

---

## 4. Mode-by-Mode Behavioral Contracts

| Mode | Required Input Fields | Expected Output Behavior |
|---|---|---|
| **`TEACH`** | `[MODE]`, `[FIGURES]`, `[TEXT]` | Explains the textbook passage step-by-step like a warm Indian classroom tutor using intuitive analogies/shortcuts; short TTS-friendly sentences, zero markdown, numbers/formulas spoken in words, emits `<<POINT: FIG_ID>>` when referencing provided figures. |
| **`SUMMARIZE`** | `[MODE]`, `[FIGURES]`, `[TEXT]` | Concise spoken recap of the key points from `[TEXT]`; zero bullet lists/markdown; emits `<<POINT: FIG_ID>>` only for provided figures. |
| **`QA`** | `[MODE]`, `[FIGURES]`, `[TEXT]`, **`[QUESTION]`** | Strict RAG answer grounded **exclusively** in `[TEXT]`. If the answer is absent from `[TEXT]`, politely refuses (e.g., *"சாரி கண்ணா, இந்த textbook passage ல ... பத்தி இல்ல."* / *"Sorry, this textbook passage does not mention ..."*) instead of hallucinating. |
| **`QUIZ`** | `[MODE]`, `[FIGURES]`, `[TEXT]` | Emits a single strict JSON object: `{"question": "...", "answer": "...", "hint": "..."}` with TTS-clean values (zero markdown, spoken numbers). |
| **`CHAT`** *(Quick Tutor)* | Direct user message (no `[MODE]` block) | Warm general study motivation, exam tips, or conceptual chat without requiring a textbook passage. |

---

## 5. Diagram Pointer Tag Protocol (`<<POINT: FIG_ID>>`)

### Regex Contracts (Already Implemented in `PromptContract.kt`)
- **Complete Tag Extraction:**
  ```kotlin
  val POINTER_REGEX = Regex("""<<POINT:\s*(FIG_[A-Za-z0-9_]+)\s*>>""")
  ```
- **Streaming Partial-Tag Suppression (Prevents flickering raw `<<POI` in UI):**
  ```kotlin
  private val PARTIAL_TRAILING_POINTER_REGEX =
      Regex("""<<(?:P(?:O(?:I(?:N(?:T(?::[^>]*)?)?)?)?)?)?$""")
  ```
- **Figure ID Naming Convention:** `FIG_P{page}_{idx}` (e.g., `FIG_P12_1`, `FIG_P184_1`, `FIG_P42_1`).
- **Sacred TTS Rule:**
  - `PromptContract.stripPointerTags(raw)` MUST always run before passing text to ANY TTS engine (`SpeechOutputEngine` or `PiperTtsBackend`).
  - Collapse residual double spaces and clean space-before-punctuation (`" ."` → `"."`, `" ,"` → `","`, `" ?"` → `"?"`, `" !"` → `"!"`).
  - In Milestone 3's Reader, emit the extracted `FIG_ID` inside the TTS utterance `onStart()` callback to animate the pulsing red bounding box on `PdfPointerOverlay` in sync with speech.

---

## 6. Script-Aware Token Budgeting (`capTextToTokenBudget`)

Because Tamil Unicode uses **~5–6 BPE tokens per word** (~`1.25` tokens per Tamil character) while ASCII English averages ~`0.28` tokens per character, naive character truncation breaks either English (cutting too early) or Tamil (overflowing `n_ctx = 2048`).

[`PromptContract.capTextToTokenBudget`](../app/src/main/java/com/studycompanion/app/core/PromptContract.kt#L118-L133) enforces a safe `750`-token input budget:
- Tamil Unicode (`0x0B80..0x0BFF`): `1.25` tokens/char
- Whitespace: `0.15` tokens/char
- Latin / ASCII / punctuation: `0.28` tokens/char

This guarantees:
```text
System Prompt (~95 tok) + Mode/Figures (~45 tok) + Input Text (<= 750 tok) + Output (<= 420 tok)
  <= ~1,310 tokens  <<  2,048 context window (comfortable safety margin!)
```

---

## 7. Concrete Migration Checklist: Updating `PromptContract.kt` to Support v6 `Gemma-2-2B-it`

When updating [`PromptContract.kt`](../app/src/main/java/com/studycompanion/app/core/PromptContract.kt) (Priority #1 in `AGENTS.md`):

1. Add `enum class ModelProfile { GEMMA2_V6, QWEN3_V2 }` with helper:
   ```kotlin
   fun detectProfileFromFileName(fileName: String?): ModelProfile =
       if (fileName?.contains("qwen", ignoreCase = true) == true) {
           ModelProfile.QWEN3_V2
       } else {
           ModelProfile.GEMMA2_V6
       }
   ```
2. Store both `V6_SYSTEM_PROMPT` and `V2_SYSTEM_PROMPT` verbatim.
3. Add `buildPrompt(profile, mode, language, cleanText, figures, question)` dispatching to:
   - `buildGemma2Prompt(...)` for `ModelProfile.GEMMA2_V6`
   - `buildChatMlPrompt(...)` for `ModelProfile.QWEN3_V2`
   - Plus `buildChatPrompt(profile, userMessage)` for Quick Tutor / `CHAT` mode.
4. Update `defaultParamsFor(profile, language, threads)` so:
   - `GEMMA2_V6`: `temperature = 0.35f`, `topP = 0.85f`, `topK = 30`, `repeatPenalty = 1.10f`, `stopStrings = listOf("<end_of_turn>", "<eos>")`.
   - `QWEN3_V2`: `temperature = 0.7f`, `topP = 0.8f`, `topK = 20`, `repeatPenalty = 1.15f`, `stopStrings = listOf("<|im_end|>", "<|endoftext|>")`.
5. Update `LlmEngineManager.EngineState` to carry `activeModelProfile` (auto-detected on `registerPickedModel()` and `restorePersistedModelSelection()`), and update hardcoded `"Qwen3 Non-Thinking"` / `"eduslm_qwen3_1.7b_v2_q4_k_m.gguf"` strings in [`MainActivity.kt`](../app/src/main/java/com/studycompanion/app/MainActivity.kt) to display the active profile dynamically.
6. Verify with unit tests that:
   - `buildGemma2Prompt` starts with `<bos><start_of_turn>user\n` and ends with `<end_of_turn>\n<start_of_turn>model\n`.
   - `LlamaCppKotlinBackend.generate()` continues passing `temperature.toDouble()`, `topP.toDouble()`, and `repeatPenalty.toDouble()`.
