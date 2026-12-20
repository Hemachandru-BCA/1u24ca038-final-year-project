# Project Handoff: Study Companion — Offline Edge-AI Bilingual Study Companion (Native Android / Kotlin)

## 1. Project Overview & Goal
Build **Study Companion**, a 100% offline Android AI study & accessibility companion designed to run completely in **Airplane Mode** on a standard **6GB RAM Android smartphone** (`arm64-v8a`).

Custom mobile LLM (already trained and quantized):
- **File:** `eduslm_qwen3_1.7b_v2_q4_k_m.gguf` (**1,056.1 MB**, `Q4_K_M` GGUF)
- **Base & Training:** LoRA fine-tuned from `unsloth/Qwen3-1.7B` (`enable_thinking=False`) on 2,432 distilled bilingual English (`EN_IN`) and Tamil-English (`TA_EN`) Samacheer Kalvi Class 9–12 textbook examples, including Indian classroom shortcuts, spoken zero-markdown answers, JSON quizzes, and diagram pointer tags (`<<POINT: FIG_ID>>`).
- **Package:** `com.studycompanion.app`

---

## 2. Sacred Performance Rule & Strict Constraints (6GB RAM Budget)
**Rule #0: The `1.05 GB` `.gguf` model + KV cache (~1.5 GB total) owns the phone. The entire rest of the app (UI + PDF rendering + SQLite + Audio) MUST stay under `<= 120 MB` RAM.**

### Hard "DO NOT" Rules
- **DO NOT** use WebViews or `PDF.js` (saves ~350 MB RAM). Use Android's native OS `PdfRenderer` + Jetpack Compose `Canvas`.
- **DO NOT** compile `llama.cpp` from source with NDK/CMake. Use prebuilt Maven Central `arm64-v8a` AARs.
- **DO NOT** bundle the `.gguf` inside APK assets, and **DO NOT** copy the 1GB `.gguf` into app internal storage. Load it directly via Android SAF (`ACTION_OPEN_DOCUMENT` with `arrayOf("*/*")`) + `takePersistableUriPermission` + File Descriptor URIs.
- **DO NOT** add vector databases or embedding models. Use native **Room SQLite FTS5 (BM25)** for `<5ms` zero-RAM-overhead On-Device RAG.
- **DO NOT** enable GPU offload (`n_gpu_layers = 0` always) or Flash Attention—CPU execution on big ARM cores is faster on prefill and avoids Adreno/Mali crashes and thermal spikes.

---

## 3. Verified Tech Stack & Gradle Setup
- `minSdk = 26`, `targetSdk = 35`, `ndk { abiFilters += listOf("arm64-v8a") }`
- `android:largeHeap="true"` in `AndroidManifest.xml`
- **Local LLM Engine:** `io.github.ljcamargo:llamacpp-kotlin:0.4.0` (`org.nehuatl.llamacpp.LlamaAndroid` / `LlamaHelper` — supports Android ContentResolver File Descriptors + safe multi-byte UTF-8 streaming for Tamil). *(Abstracted behind a clean `LlmBackend` interface; verified fallback AAR is `dev.ffmpegkit-maintained:llama-android:0.1.1` if needed).*
- **PDF Ingestion (One-time background extraction):** `com.tom-roush:pdfbox-android:2.0.27.0` *(CRITICAL: call `PDFBoxResourceLoader.init(applicationContext)` once in `Application.onCreate()`).*
- **PDF Viewing:** Native `android.graphics.pdf.PdfRenderer` recycling **1 single `Bitmap`** for the currently visible page only.
- **Database & RAG:** `androidx.room` (`2.7.0` + KSP) with `@Fts5`.
- **Background Jobs:** `androidx.work:work-runtime-ktx:2.10.0` (`WorkManager`).
- **UI & Concurrency:** Jetpack Compose + Material 3, Navigation Compose, Kotlinx Coroutines, Kotlinx Serialization JSON.
- **Voice:** Native Android `TextToSpeech` (`en-IN`, `ta-IN`) + offline `SpeechRecognizer`.

---

## 4. Exact Fine-Tuned Model Contract (DO NOT ALTER!)
The `.gguf` weights were trained on this exact prompt structure. **Keep `"EduVoice"` verbatim inside `SYSTEM_PROMPT`** (even though the user-facing app brand name is `Study Companion`) so the fine-tuned behavior triggers accurately.

- **System Prompt (Verbatim):**
  `You are EduVoice, an offline Indian school study tutor for visually impaired and school students. Speak naturally with zero markdown symbols. For TA_EN use Tamil script mixed with English technical terms. Insert <<POINT: FIG_ID>> only when referencing a provided figure ID.`

- **Exact ChatML Format (Non-Thinking Mode):**
  ```text
  <|im_start|>system
  {SYSTEM_PROMPT}<|im_end|>
  <|im_start|>user
  [MODE: {SUMMARIZE|TEACH|QA|QUIZ} | LANG: {EN_IN|TA_EN}]
  [FIGURES: {FIG_P{page}_{idx} ({caption}); ... or NONE}]
  [TEXT]
  {CLEAN_TEXT_CAPPED_AT_750_TOKENS}
  {IF QA MODE: \n[QUESTION]\n{USER_QUESTION}}
  <|im_end|>
  <|im_start|>assistant
  <think>

  </think>

  ```

- **Inference Defaults:**
  - `contextLength = 2048`, `threads = 4`, `n_gpu_layers = 0`
  - `temperature = 0.7f`, `topP = 0.8f`, `topK = 20`, `repeatPenalty = 1.15f`
  - `maxTokens`: **`260`** for `EN_IN`, **`420`** for `TA_EN` *(Tamil has ~5–6 BPE tokens per word and truncates below 400!)*
  - Stop strings: `["<|im_end|>", "<|endoftext|>"]`
  - Diagram pointer regex: `<<POINT:\s*(FIG_[A-Za-z0-9_]+)\s*>>` — **ALWAYS strip before TTS** so tags are never spoken aloud, and emit the extracted `FIG_ID` to the Reader's Compose `Canvas` overlay.
  - Quiz JSON output schema: `{"question": "...", "answer": "...", "hint": "..."}`.

---

## 5. Product Scope (5 Pillars Sharing One Singleton Engine & DB)
1. **Smart Offline Library & Global Search (`ui/library/`):**
   - Pick `.gguf` via SAF (persisted URI across restarts).
   - Import any PDF → background `WorkManager` (`PdfIngestWorker`) extracts cleaned text + normalized `[0f..1f]` figure bounding boxes (`FIG_P{page}_{idx}`) ONCE into Room SQLite FTS5.
   - Instant cross-book BM25 search (`<5ms`).
2. **Interactive AI Reader (`ui/reader/`):**
   - Native `SinglePagePdfRenderer` (1 recycled `Bitmap`) + Jetpack Compose `Canvas` overlay rendering:
     - Active text highlight during direct reading.
     - Pulsing red bounding box + pointer badge whenever `<<POINT: FIG_ID>>` fires.
   - Swipe-up **AI Companion Drawer**: 1-tap actions (`Summarize`, `Teach / Shortcut`, `Ask Page`, `Quiz Me`, `EN_IN / TA_EN` toggle).
3. **Offline Study Chat (`ui/chat/`):**
   - ChatGPT-style offline chat persisted in Room with two modes:
     - **Grounded RAG Mode:** Searches 1 book or all books via FTS5, displays clickable `[Book, Page X]` citation chips that jump directly to that page in Reader.
     - **Quick Tutor Mode:** Free offline Q&A without a PDF open.
4. **Active Recall Studio (`ui/quiz/`):**
   - Generates flashcards from any page/chapter via `[MODE: QUIZ]`.
   - Built-in **SM-2 Spaced Repetition** (`Again / Good / Easy`) in Room DB.
   - Supports tap-to-flip visual study + **Hands-Free Audio Quiz Mode**.
5. **Voice, Accessibility & Diagnostics Layer (`engine/` + `ui/theme/` + `ui/diagnostics/`):**
   - Floating Voice Pill + optional **WCAG AAA High-Contrast Mode** (`#000000` bg, `#FFD600` primary, `56dp+` touch targets, haptics).
   - **Two-Tier Voice Router (`VoiceCommandRouter`):** Deterministic `<1ms` regex handles UI controls (`pause|stop`, `resume|continue`, `slower|faster`, `repeat`, `next page|previous page`, `bookmark`) WITHOUT calling the LLM. Study intents route to the LLM.
   - **Sentence-Buffered Streaming TTS (`SpeechOutputEngine`):** Buffers streamed tokens until `.`, `?`, `!`, or `।`, strips `<<POINT>>` tags, queues sentences immediately to Android `TextToSpeech` (`en-IN` / `ta-IN`), and fires the `FIG_ID` pointer event inside `UtteranceProgressListener.onStart()` so visual pointers sync tightly with speech. Pause implemented as `tts.stop()` + saved `currentSentenceIndex`, resuming from that index.
   - **Diagnostics HUD:** Live `tok/s`, prefill ms, Device Free RAM MB, Thermal status (`PowerManager.currentThermalStatus`), Model status, Offline Airplane Mode badge.

---

## 6. Systems-Level Optimization Architecture
- **3 Strict Concurrency Lanes:**
  1. `Dispatchers.Main` — Compose UI & 60 FPS pointer animations ONLY.
  2. `Dispatchers.IO` — Room FTS5, WorkManager PDF ingest, file I/O.
  3. Dedicated single-thread `LlmDispatcher` — serialized inference queue; single persistent `_llmFlow` collector in `LlmEngineManager` `init {}`.
- **Memory & Thermal Guard (`MemoryThermalMonitor`):**
  - Lazy-load the `.gguf` (fast `<350ms` cold start at ~65 MB RAM).
  - Hook `ComponentCallbacks2.onTrimMemory()` to unload the model cleanly if backgrounded idle (>2 min and TTS inactive).
  - Scale threads `4 -> 2` if `PowerManager.getCurrentThermalStatus() >= THERMAL_STATUS_MODERATE`.
- **Tamil/Samacheer PDF Cleaner (`PdfTextCleaner.kt`):**
  - Strip Adobe InDesign `.indd` footer slugs & timestamps.
  - Fix InDesign Tamil split-vowel duplication: `([\u0BCA\u0BCB\u0BCC])[\uFFFD\sI|l]*\1` → `$1`.
  - Collapse illegal duplicate Tamil combining marks/pulli: `([\u0BBE-\u0BCD\u0BD7])\1+` → `$1`.

---

## 7. Target Package Structure (`com.studycompanion.app`)
```text
core/           -> PromptContract.kt, MemoryThermalMonitor.kt
engine/         -> LlmBackend.kt, LlmEngineManager.kt, SpeechOutputEngine.kt, VoiceCommandRouter.kt
data/db/        -> AppDatabase.kt, Entities.kt, Daos.kt (Books, Chunks, ChunksFts5, Figures, Flashcards, ChatMessages)
data/pdf/       -> PdfTextCleaner.kt, PdfIngestWorker.kt, SinglePagePdfRenderer.kt
data/repo/      -> StudyRepository.kt
ui/theme/       -> Theme.kt (Default Dark/Light + High-Contrast Yellow/Black)
ui/library/     -> LibraryScreen.kt, LibraryViewModel.kt
ui/reader/      -> ReaderScreen.kt, PdfPointerOverlay.kt, ReaderViewModel.kt
ui/chat/        -> ChatScreen.kt, ChatViewModel.kt
ui/quiz/        -> QuizScreen.kt, QuizViewModel.kt
ui/diagnostics/ -> DiagnosticsScreen.kt
```

---

## 8. Milestone Execution Roadmap
- **Milestone 1 (Current):** Gradle + Compose scaffold (`minSdk=26`, `arm64-v8a`, `llamacpp-kotlin:0.4.0`, `largeHeap="true"`), `PromptContract`, `MemoryThermalMonitor`, `LlmBackend`, `LlmEngineManager`, Engine Bench UI (SAF `.gguf` picker, EN_IN Geography & TA_EN Photosynthesis tests, red `Visual Pointer Triggered` banner, streaming output + `en-IN` / `ta-IN` TTS).
- **Milestone 2:** Room DB + FTS5 + `PdfIngestWorker` (`PdfBox-Android` + `PdfTextCleaner` + figure bboxes) + `SinglePagePdfRenderer` + Library Screen.
- **Milestone 3:** Interactive AI Reader + Compose `Canvas` pulsing `<<POINT>>` overlay + AI Companion Drawer + `SpeechOutputEngine` (sentence-buffered streaming TTS).
- **Milestone 4:** Multi-Document RAG Study Chat (clickable `[Page X]` citations) + Active Recall Flashcard Studio (JSON `[MODE: QUIZ]` + SM-2 + Hands-Free Audio Quiz).
- **Milestone 5:** Offline `VoiceCommandRouter` (`SpeechRecognizer`) + WCAG AAA High-Contrast Mode + `onTrimMemory()` auto-evict + Diagnostics HUD.
