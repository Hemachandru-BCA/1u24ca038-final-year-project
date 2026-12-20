# Android Implementation Reference & Milestones 2–5 Blueprint

This document provides a complete, file-by-file technical reference of the existing Milestone 1 Android codebase (`com.studycompanion.app`) plus concrete engineering blueprints for Milestones 2–5.

---

## 1. Gradle, SDK & Dependency Configuration

| Setting | Exact Value | File |
|---|---|---|
| **Package / Namespace** | `com.studycompanion.app` | [`app/build.gradle.kts`](../app/build.gradle.kts) |
| **Gradle Wrapper** | `9.9.3` | [`gradle/wrapper/gradle-wrapper.properties`](../gradle/wrapper/gradle-wrapper.properties) |
| **Android Gradle Plugin (AGP)** | `9.5.3` | [`gradle/libs.versions.toml`](../gradle/libs.versions.toml) |
| **Kotlin / Compose Compiler** | `2.5.0` (`org.jetbrains.kotlin.plugin.compose`) | [`gradle/libs.versions.toml`](../gradle/libs.versions.toml) |
| **Compile SDK** | `release(37) { minorApiLevel = 1 }` | [`app/build.gradle.kts`](../app/build.gradle.kts) |
| **Min / Target SDK** | `minSdk = 26`, `targetSdk = 35` | [`app/build.gradle.kts`](../app/build.gradle.kts) |
| **ABI Filter** | `arm64-v8a` ONLY (minimizes APK size & ensures 64-bit native memory space) | [`app/build.gradle.kts`](../app/build.gradle.kts) |
| **Java Compatibility** | `JavaVersion.VERSION_17` | [`app/build.gradle.kts`](../app/build.gradle.kts) |
| **Manifest Flags** | `android:largeHeap="true"`, `<queries>` for `android.intent.action.TTS_SERVICE` | [`app/src/main/AndroidManifest.xml`](../app/src/main/AndroidManifest.xml) |
| **JNI Packaging** | `jniLibs { useLegacyPackaging = false }` | [`app/build.gradle.kts`](../app/build.gradle.kts) |
| **Local LLM Engine AAR** | `io.github.ljcamargo:llamacpp-kotlin:0.4.0` (`org.nehuatl.llamacpp.LlamaAndroid`) | [`gradle/libs.versions.toml`](../gradle/libs.versions.toml) |
| **UI Stack** | Compose UI `1.13.0`, Material 3 `1.5.0`, Activity Compose `1.13.0`, Lifecycle `2.11.1`, Coroutines `1.11.0` | [`gradle/libs.versions.toml`](../gradle/libs.versions.toml) |
| **ProGuard Rule** | `-keep class org.nehuatl.llamacpp.** { *; }` | [`app/proguard-rules.pro`](../app/proguard-rules.pro) |

---

## 2. File-by-File Walkthrough of Implemented Milestone 1 Code

### 2.1 [`StudyCompanionApp.kt`](../app/src/main/java/com/studycompanion/app/StudyCompanionApp.kt) (38 lines)
- Lightweight `Application` subclass designed for `< 350 ms` cold start (~65 MB RAM).
- Exposes three `by lazy` app-wide singletons:
  - `memoryThermalMonitor: MemoryThermalMonitor`
  - `llmEngineManager: LlmEngineManager`
  - `speechOutputEngine: SpeechOutputEngine`
- Overrides `onTrimMemory(level: Int)`: when `level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN`, delegates to `llmEngineManager.onBackgroundTrimMemory(isTtsSpeaking = speechOutputEngine.state.value.isSpeaking)`.
- **Future M2 hook:** Must call `PDFBoxResourceLoader.init(applicationContext)` once inside `onCreate()` when `pdfbox-android:2.0.27.0` is added.

### 2.2 [`core/MemoryThermalMonitor.kt`](../app/src/main/java/com/studycompanion/app/core/MemoryThermalMonitor.kt) (135 lines)
- Polls device health every `2,000 ms` on `Dispatchers.IO` (`startMonitoring()` / `stopMonitoring()` hooked to `MainActivity.onStart()` / `onStop()`).
- Emits `StateFlow<SystemHealthSnapshot>` containing:
  - `freeRamMb` / `totalRamMb` (`ActivityManager.MemoryInfo`)
  - `appJavaHeapMb` (`Runtime`) and `appNativeHeapMb` (`Debug.getNativeHeapAllocatedSize()`)
  - `isLowMemory`
  - `thermalStatusCode` / `thermalStatusLabel` (`PowerManager.currentThermalStatus` on API 29+, `"N/A"` on API 26–28)
  - `isThermallyThrottled`: `true` when `status >= PowerManager.THERMAL_STATUS_MODERATE`
  - `recommendedThreads`: **`2`** when thermally throttled, **`4`** otherwise (`PromptContract.DEFAULT_THREADS` / `THROTTLED_THREADS`)
  - `isAirplaneModeOn` (`Settings.Global.AIRPLANE_MODE_ON`)

### 2.3 [`core/PromptContract.kt`](../app/src/main/java/com/studycompanion/app/core/PromptContract.kt) (220 lines)
- **CURRENTLY WIRED FOR LEGACY v2 `Qwen3-1.7B` ChatML!** See [`PROMPT_CONTRACTS.md`](PROMPT_CONTRACTS.md) for the exact migration spec to v6 `Gemma-2-2B-it`.
- Key implemented utilities (reusable across both v2 and v6):
  - `StudyMode`: `SUMMARIZE`, `TEACH`, `QA`, `QUIZ`
  - `StudyLanguage`: `EN_IN` (`en-IN`, `maxTokens = 260`), `TA_EN` (`ta-IN`, `maxTokens = 420`)
  - `capTextToTokenBudget(text, maxTokens = 750)`: Conservative script-aware token estimator (`1.25` tok/char for Tamil Unicode `0x0B80..0x0BFF`, `0.15` for whitespace, `0.28` for Latin/ASCII) guaranteeing prompt + output fit inside `CONTEXT_LENGTH = 2048`.
  - `POINTER_REGEX`: `Regex("""<<POINT:\s*(FIG_[A-Za-z0-9_]+)\s*>>""")`
  - `PARTIAL_TRAILING_POINTER_REGEX`: `Regex("""<<(?:P(?:O(?:I(?:N(?:T(?::[^>]*)?)?)?)?)?)?$""")` — hides incomplete trailing `<<POINT...` fragments while tokens stream.
  - `extractFigureIds(text)`, `stripPointerTags(text)`, `stripStreamingPointerTags(text)`.
  - `BenchPresets`: Built-in authentic Samacheer Kalvi test passages (`enInGeography` with `FIG_P12_1`, `taEnPhotosynthesis` with `FIG_P184_1`).

### 2.4 [`engine/LlmBackend.kt`](../app/src/main/java/com/studycompanion/app/engine/LlmBackend.kt) (207 lines)
- Defines backend-agnostic `interface LlmBackend` + `sealed class LlmBackendEvent` (`Loaded`, `Started`, `Token`, `Completed`, `Error`).
- `LlamaCppKotlinBackend(contentResolver)` wraps `org.nehuatl.llamacpp.LlamaAndroid`:
  - Verifies `.gguf` magic header via `llama.isGGUF(modelUri)` before touching native memory.
  - Opens read-only `ParcelFileDescriptor` and detaches it (`pfd.detachFd()`) for zero-copy SAF loading.
  - Native engine config: `"model_fd" to modelFd`, `"use_mmap" to false`, `"use_mlock" to false`, `"n_ctx" to contextLength`, `"embedding" to false`, `"n_batch" to 512`, `"n_threads" to threads`, `"n_gpu_layers" to 0`, `"vocab_only" to false`.
  - **CRITICAL AAR QUIRK:** Inside `generate()`, passes `temperature`, `top_p`, and `penalty_repeat` via `.toDouble()` because `LlamaContext.completion` casts via `(params[k] as? Double)?.toFloat()`. Passing `Float` silently drops sampling parameters!
  - Uses `MutableSharedFlow<LlmBackendEvent>(replay = 0, extraBufferCapacity = 2048)` so rapid token emissions never stall the JNI callback thread.

### 2.5 [`engine/LlmEngineManager.kt`](../app/src/main/java/com/studycompanion/app/engine/LlmEngineManager.kt) (470 lines)
- Implements **Concurrency Lane 3**: a single-thread `Executors.newSingleThreadExecutor` named `"StudyCompanion-LLM"` wrapped via `asCoroutineDispatcher()`.
- Attaches **ONE persistent collector** on `backend.events` inside `init {}` on `collectorScope` (`Dispatchers.Default`), preventing duplicate-token bugs across generations.
- Persists SAF model URI + display name + size in `SharedPreferences("study_companion_engine_prefs")`, verifying `contentResolver.persistedUriPermissions` on app restart before restoring selection.
- Exposes `StateFlow<EngineState>` with live telemetry: `status` (`UNLOADED`, `LOADING`, `READY`, `GENERATING`, `ERROR`), `rawOutput`, `spokenOutput` (stripped via `stripStreamingPointerTags`), `triggeredFigures`, `latestFigureId`, `tokenCount`, `prefillMs` (time to first token), `tokensPerSecond` (decode tok/s), `totalDurationMs`, `activeThreads`.
- Auto-evicts the loaded `.gguf` via `onBackgroundTrimMemory(isTtsSpeaking)` when backgrounded idle for `>= 120,000 ms` (`IDLE_EVICT_MS = 2 * 60 * 1000L`) and neither generating nor speaking.

### 2.6 [`engine/SpeechOutputEngine.kt`](../app/src/main/java/com/studycompanion/app/engine/SpeechOutputEngine.kt) (430 lines)
- Current Milestone 1 offline Android `TextToSpeech` controller supporting `en-IN` and `ta-IN`.
- Filters `engine.voices` to offline-installed voices (`!v.isNetworkConnectionRequired && !features.contains(KEY_FEATURE_NOT_INSTALLED)`) sorted by descending `quality`.
- Supports 3 `BilingualBlendMode`s (`SINGLE_TA`, `MICRO_PAUSE_TA`, `DUAL_VOICE_TA_EN`) driven by `splitTamilAndEnglishRuns(sentence)` (which also splits legacy hyphenated hybrids on `'-'`).
- Chains `SpeechSegment` items deterministically via `UtteranceProgressListener.onDone()` protected by `queueLock` and a unique per-playback `sessionId`.
- **Sacred invariant:** Calls `PromptContract.stripPointerTags(rawOrCleanText)` at the top of `speak()`.
- **Pending upgrade:** Add a `TtsBackend` abstraction to plug in the custom **Stage 1b Piper VITS ONNX** voice + Kotlin port of `TamilCliticNormalizer` (see [`TTS_ARCHITECTURE.md`](TTS_ARCHITECTURE.md)), plus sentence-buffered streaming TTS for Milestone 3.

### 2.7 [`ui/theme/Theme.kt`](../app/src/main/java/com/studycompanion/app/ui/theme/Theme.kt) (88 lines) & [`MainActivity.kt`](../app/src/main/java/com/studycompanion/app/MainActivity.kt) (1,010 lines)
- `Theme.kt` defines `DarkColorScheme`, `LightColorScheme`, and **WCAG AAA `HighContrastColorScheme`** (`background = #000000`, `surface = #000000`, `primary = #FFD600`, `secondary = #00E5FF`, `onBackground = #FFFFFF`).
- `MainActivity.kt` hosts `EngineBenchScreen` with:
  1. Top bar with WCAG AAA `Switch`
  2. `DiagnosticsCard` (Airplane Mode pill, Model status, Free RAM, App Java+Native Heap, Thermal/Threads, tok/s, prefill ms, token count)
  3. `TamilTtsVoiceLabCard` (Blend Mode, Speed `0.92x/1.0x/1.08x`, Pitch `0.90/0.96/1.04`, up to 4 offline `ta-IN` voice buttons, 5 built-in Style A vs Old Tamilized comparison samples, editable text box)
  4. `ModelLoaderCard` (SAF `.gguf` picker, Load / Unload)
  5. 1-Tap Benchmark buttons (`EN_IN Geography`, `TA_EN Photosynthesis`, `Stop Generation`)
  6. Red `VisualPointerBanner` (`AnimatedVisibility` when `latestFigureId != null`)
  7. Streamed output viewer (`Clean Spoken` vs `Raw (+Tags)` toggle, `Inspect ChatML` toggle, Speak `en-IN` / `ta-IN` / Stop TTS buttons)

---

## 3. Concurrency & Memory Architecture Summary

```mermaid
flowchart LR
    L1["Lane 1: Dispatchers.Main<br/>Compose UI & 60 FPS Canvas"]
    L2["Lane 2: Dispatchers.IO<br/>MemoryThermalMonitor (2s)<br/>Planned: Room FTS5 & WorkManager PDF"]
    L3["Lane 3: StudyCompanion-LLM<br/>Single-Thread Executor<br/>Serialized llama.cpp Load/Generate/Release"]
    COL["collectorScope: Dispatchers.Default<br/>1 Persistent backend.events Collector"]

    L1 -->|"User Intent"| L3
    L2 -->|"recommendedThreads (4 or 2)"| L3
    L3 -->|"Tokens via SharedFlow(2048)"| COL
    COL -->|"StateFlow&lt;EngineState&gt;"| L1
```

---

## 4. Concrete Implementation Blueprint for Remaining Milestones (M2–M5)

### Milestone 1.5 — Production Model & Bilingual Voice Upgrade (Immediate Next)
- Update [`PromptContract.kt`](../app/src/main/java/com/studycompanion/app/core/PromptContract.kt) to support `ModelProfile.GEMMA2_V6` (default) and `ModelProfile.QWEN3_V2` (legacy).
- Port `training/tamil_clitic_tts_normalizer.py` → `core/TamilCliticNormalizer.kt`.
- Add `PiperTtsBackend` (63.5 MB Stage 1b ONNX + `espeak-ng-data`) alongside existing Android `TextToSpeech` fallback.

### Milestone 2 — Smart Offline Library, Room FTS5 RAG & PDF Ingestion
- **Gradle additions:** `androidx.room:room-runtime/ktx/compiler` (`2.7.0` + KSP), `com.tom-roush:pdfbox-android:2.0.27.0`, `androidx.work:work-runtime-ktx:2.10.0`, `androidx.navigation:navigation-compose`, `org.jetbrains.kotlinx:kotlinx-serialization-json`.
- **`data/db/` (`AppDatabase.kt`, `Entities.kt`, `Daos.kt`):**
  - `BookEntity(id, title, safUri, pageCount, indexedAt, languageHint)`
  - `ChunkEntity(id, bookId, pageNumber, chunkIndex, cleanText)` + `@Fts5` virtual table `ChunkFtsEntity` for `< 5 ms` BM25 search (`MATCH` + `bm25()`).
  - `FigureEntity(id, bookId, pageNumber, figId, caption, normLeft, normTop, normRight, normBottom)` (`[0f..1f]` normalized coordinates).
  - `FlashcardEntity(id, bookId, pageNumber, question, answer, hint, language, repetitions, intervalDays, easeFactor, nextReviewEpochMs)`.
  - `ChatMessageEntity(id, sessionId, role, rawText, citedBookId, citedPageNumber, timestampMs)`.
- **`data/pdf/PdfTextCleaner.kt`:**
  - Strip Adobe InDesign `.indd` footer slugs & timestamps.
  - Fix Tamil split-vowel duplication: `Regex("""([\u0BCA\u0BCB\u0BCC])[\uFFFD\sI|l]*\1""")` → `"$1"`.
  - Collapse illegal duplicate Tamil combining marks/pulli: `Regex("""([\u0BBE-\u0BCD\u0BD7])\1+""")` → `"$1"`.
  - Apply Unicode NFC normalization (`Normalizer.normalize(text, Normalizer.Form.NFC)`).
- **`data/pdf/PdfIngestWorker.kt`:** `CoroutineWorker` opening the PDF via SAF URI, extracting page text via `PDFTextStripper`, extracting embedded image/figure bounding boxes normalized to `[0f..1f]` as `FIG_P{page}_{idx}`, cleaning via `PdfTextCleaner`, and batch-inserting into Room + FTS5 ONCE per book.
- **`data/pdf/SinglePagePdfRenderer.kt`:** Wraps Android `android.graphics.pdf.PdfRenderer` and recycles **1 single `Bitmap`** for the currently visible page only (strictly enforcing the `<= 120 MB` non-LLM RAM ceiling).

### Milestone 3 — Interactive AI Reader & Synchronized Diagram Pointers
- **`ui/reader/ReaderScreen.kt` + `PdfPointerOverlay.kt`:** Displays `SinglePagePdfRenderer` bitmap beneath a Jetpack Compose `Canvas` overlay that draws a pulsing red bounding box + pointer badge at `(normLeft..normRight, normTop..normBottom)` whenever `<<POINT: FIG_ID>>` fires.
- **Sentence-Buffered Streaming TTS:** Buffer tokens in `LlmEngineManager` / `SpeechOutputEngine` until sentence boundaries (`.`, `?`, `!`, `।`), attach any `FIG_ID` referenced in that sentence to the utterance metadata, and emit the visual pointer highlight inside `UtteranceProgressListener.onStart()` so visual highlighting stays tightly synchronized with spoken audio. Implement Pause as `stop()` + saved `currentSentenceIndex`.
- **Swipe-Up AI Companion Drawer:** 1-tap `Summarize`, `Teach / Shortcut`, `Ask Page`, `Quiz Me`, and `EN_IN / TA_EN` toggle.

### Milestone 4 — Multi-Document Grounded RAG Study Chat & Active Recall Studio
- **`ui/chat/`:** Room-persisted offline chat with **Grounded RAG Mode** (FTS5 BM25 top-k chunk retrieval capped to `750` tokens + clickable `[Book, Page X]` citation chips jumping straight to `ReaderScreen`) and **Quick Tutor Mode** (direct v6 `CHAT` turn without passage wrapper).
- **`ui/quiz/`:** Generates flashcards via `[MODE: QUIZ]`, parses strict JSON `{"question", "answer", "hint"}` with fallback repair for minor trailing commas, schedules reviews using **SM-2 Spaced Repetition** (`Again / Good / Easy`), and supports **Hands-Free Audio Quiz Mode** (speaks question → pauses/listens → speaks hint/answer).

### Milestone 5 — Two-Tier Offline Voice Router & Complete Diagnostics
- **`engine/VoiceCommandRouter.kt`:**
  - **Tier 1 (`< 1 ms` deterministic regex, ZERO LLM call):** `pause|stop`, `resume|continue`, `slower|faster`, `repeat`, `next page|previous page`, `bookmark`, `high contrast`.
  - **Tier 2 (LLM study intent):** Everything else routes to `QA` / `TEACH` / `SUMMARIZE` / `QUIZ` based on active screen context.
- **Offline `SpeechRecognizer`:** Configured with `EXTRA_PREFER_OFFLINE = true`, floating accessible Voice Pill (`>= 56dp` touch target + haptic feedback).
