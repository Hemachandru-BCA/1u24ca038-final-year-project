# AGENTS.md — AI Coding Agent Operating Manual

This document is the authoritative context reference for AI coding agents working on **Study Companion** (`com.studycompanion.app`). Read this file completely before modifying code, prompt contracts, Gradle builds, or training scripts.

---

## 1. Project Identity & Mission

- **App Name:** Study Companion (`com.studycompanion.app`) — *Note: keep `"EduVoice"` verbatim inside the LLM `SYSTEM_PROMPT` because fine-tuned weights were trained on that persona string.*
- **Target Device:** Standard **6 GB RAM `arm64-v8a` Android smartphone** running **100% offline in Airplane Mode** (`minSdk = 26`, `targetSdk = 35`).
- **Domain:** Offline bilingual Indian school study & accessibility tutor built around Tamil Nadu **Samacheer Kalvi** textbooks (Classes 9–12), serving visually impaired and school students in:
  - **`EN_IN`** — Natural spoken Indian English (`en-IN`).
  - **`TA_EN`** — Natural spoken Tamil Nadu dialect (*Pechu Tamil*) + clean space-separated English scientific/textbook terms.
- **Current Repo Phase:**
  - **Android App:** **Milestone 1 (Engine Bench)** implemented (`MainActivity`, `LlmEngineManager`, `LlamaCppKotlinBackend`, `MemoryThermalMonitor`, `SpeechOutputEngine`, `PromptContract`, WCAG AAA `Theme`). **Milestones 2–5 are NOT YET implemented.**
  - **ML / LLM:** **v6 `Gemma-2-2B-it` (`Q4_K_M` GGUF, ~1.6 GB)** trained & evaluated (`eval_loss = 0.9809`, `7/8` scorecard, `0/8` foreign-script leaks).
  - **TTS:** **Stage 1b Bilingual Tamil + English Piper VITS (`model.onnx`, 63.5 MB)** trained via ChatterboxTTS single-speaker voice cloning (`Epoch 19 val_mos = 3.4942`, `Epoch 34 val_mel = 0.4194`) + **Tamil-English Morphological Clitic-Attachment Normalizer** (`training/tamil_clitic_tts_normalizer.py`).

---

## 2. Sacred Non-Negotiable Constraints (Hard "DO NOT" Rules)

Every future edit MUST respect these hard constraints from [`ARCHITECTURE.md`](ARCHITECTURE.md):

1. **6 GB RAM Budget (`<= 120 MB` non-LLM RAM):** The quantized `.gguf` + KV cache owns ~1.5–2.0 GB RAM. Everything else (Compose UI, PDF rendering, SQLite, audio) MUST stay under `120 MB` RAM.
2. **NO WebViews or `PDF.js`:** Use Android's native `android.graphics.pdf.PdfRenderer` recycling **1 single `Bitmap`** for the visible page + Jetpack Compose `Canvas` overlays.
3. **NO compiling `llama.cpp` from source with NDK/CMake:** Always use prebuilt Maven Central `arm64-v8a` AARs (default: `io.github.ljcamargo:llamacpp-kotlin:0.4.0`; verified fallback: `dev.ffmpegkit-maintained:llama-android:0.1.1`) abstracted behind [`LlmBackend`](app/src/main/java/com/studycompanion/app/engine/LlmBackend.kt).
4. **NO bundling `.gguf` in APK assets or copying to app internal storage:** Always load `.gguf` directly via Android SAF (`ActivityResultContracts.OpenDocument` with `arrayOf("*/*")`) + `takePersistableUriPermission` + `contentResolver.openFileDescriptor(uri, "r")!!.detachFd()` with `"use_mmap" to false`.
5. **NO vector databases or embedding models:** On-device RAG MUST use native **Room SQLite FTS5 (BM25)** (`< 5 ms`, zero RAM overhead).
6. **CPU-only inference (`n_gpu_layers = 0` ALWAYS):** Never enable GPU offload or Flash Attention on mobile. Run 4 CPU threads normally and throttle to **2 threads** when `PowerManager.currentThermalStatus >= THERMAL_STATUS_MODERATE` (handled by [`MemoryThermalMonitor`](app/src/main/java/com/studycompanion/app/core/MemoryThermalMonitor.kt)).
7. **3 Strict Concurrency Lanes:**
   - Lane 1 (`Dispatchers.Main`): Compose UI & 60 FPS animations ONLY.
   - Lane 2 (`Dispatchers.IO`): Room FTS5, `WorkManager` PDF ingest, file I/O.
   - Lane 3 (Dedicated single-thread `LlmDispatcher`): ALL native `llama.cpp` calls serialized, with **ONE** persistent collector on `backend.events` inside `LlmEngineManager.init {}` (never attach a new collector per generation).
8. **NEVER speak `<<POINT: FIG_ID>>` tags aloud:** Always strip `<<POINT:\s*(FIG_[A-Za-z0-9_]+)\s*>>` before passing text to any TTS engine.
9. **NEVER commit large binaries or secrets to Git:** `.gitignore` blocks `*.gguf`, `*.onnx`, `*.ckpt`, `*.safetensors`, `*.bin`, `*.pt`, `*.pth`, `*.tar.bz2`, `*.zip`, `*.wav`, `*.mp3`, and `training/audition_clips/`. Large weights belong in Google Drive / Hugging Face Hub (`TheMasterJackElr/study-companion-tamil-bilingual-models`).

---

## 3. CRITICAL ACTIVE DRIFT: `PromptContract.kt` vs v6 Production LLM

> [!CAUTION]
> **THIS IS THE #1 MOST IMPORTANT TECHNICAL DETAIL IN THE REPOSITORY.**
> [`PromptContract.kt`](app/src/main/java/com/studycompanion/app/core/PromptContract.kt) and [`MainActivity.kt`](app/src/main/java/com/studycompanion/app/MainActivity.kt) are STILL wired for the older **v2 `eduslm_qwen3_1.7b_v2_q4_k_m.gguf`** ChatML non-thinking contract, whereas the latest trained production model is **v6 `gemma-2-2b-it.Q4_K_M.gguf`**.

### Side-by-Side Contract Comparison

| Parameter | Currently in `PromptContract.kt` (v2 Legacy — `Qwen3-1.7B`) | Latest Trained Production Model (v6 — `Gemma-2-2B-it`) |
|---|---|---|
| **Model File** | `eduslm_qwen3_1.7b_v2_q4_k_m.gguf` (1,056 MB) | `gemma-2-2b-it.Q4_K_M.gguf` (~1,600 MB) |
| **Turn Template** | ChatML non-thinking (`<\|im_start\|>system\n...<\|im_start\|>assistant\n<think>\n\n</think>\n\n`) | Gemma turn template (`<bos><start_of_turn>user\n{SYSTEM_PROMPT}\n\n{USER_BLOCK}<end_of_turn>\n<start_of_turn>model\n`) — *Gemma-2 has NO separate system role!* |
| **Stop Strings** | `["<\|im_end\|>", "<\|endoftext\|>"]` | `["<end_of_turn>", "<eos>"]` |
| **Sampling Defaults** | `temperature = 0.7f`, `topP = 0.8f`, `topK = 20`, `repeatPenalty = 1.15f` | `temperature = 0.35f`, `topP = 0.85f`, `topK = 30`, `repeatPenalty = 1.10f` |
| **Context / Max Tokens** | `n_ctx = 2048`, `EN_IN = 260`, `TA_EN = 420` | `n_ctx = 2048`, `EN_IN = 260`, `TA_EN = 420` (keep `>= 400` for Tamil!) |

### Exact Verbatim v6 `SYSTEM_PROMPT` (Gemma-2-2B-it)
```text
You are EduVoice, an offline Indian school study tutor for visually impaired and school students. Write strictly for Text-to-Speech: short natural sentences, zero markdown, zero digits or math symbols, all numbers and formulas spoken in words. For TA_EN use warm spoken Tamil Nadu dialect and ALWAYS keep English scientific and textbook terms in clean English script separated by spaces, with no hyphenated Tamil-English words. Insert <<POINT: FIG_ID>> only when referencing a provided figure ID.
```

### Exact Verbatim v6 Gemma-2 Wire Format
```text
<bos><start_of_turn>user
You are EduVoice, an offline Indian school study tutor for visually impaired and school students. Write strictly for Text-to-Speech: short natural sentences, zero markdown, zero digits or math symbols, all numbers and formulas spoken in words. For TA_EN use warm spoken Tamil Nadu dialect and ALWAYS keep English scientific and textbook terms in clean English script separated by spaces, with no hyphenated Tamil-English words. Insert <<POINT: FIG_ID>> only when referencing a provided figure ID.

[MODE: {SUMMARIZE|TEACH|QA|QUIZ} | LANG: {EN_IN|TA_EN}]
[FIGURES: {FIG_P{page}_{idx} ({caption}); ... | NONE}]
[TEXT]
{CLEAN_TEXT_CAPPED_AT_750_TOKENS}
{IF QA MODE: \n[QUESTION]\n{USER_QUESTION}}<end_of_turn>
<start_of_turn>model
```

> **Note for `CHAT` / Quick Tutor Mode:** For general friendly conversation without a passage, omit the `[MODE:...]` / `[TEXT]` wrapper and send `<bos><start_of_turn>user\n{SYSTEM_PROMPT}\n\n{USER_MESSAGE}<end_of_turn>\n<start_of_turn>model\n` (matches the 215 `aya_chat` rows in `dataset_v6_mixed_en_ta`).

Full details and a dual-profile migration blueprint (`ModelProfile.GEMMA2_V6` + `ModelProfile.QWEN3_V2`) live in [`docs/PROMPT_CONTRACTS.md`](docs/PROMPT_CONTRACTS.md).

---

## 4. Exact Codebase Inventory (What EXISTS vs What is TODO)

### Android App (`app/src/main/java/com/studycompanion/app/`)

#### Implemented (Milestone 1 — Engine Bench)
- [`StudyCompanionApp.kt`](app/src/main/java/com/studycompanion/app/StudyCompanionApp.kt): Lazy singletons for `MemoryThermalMonitor`, `LlmEngineManager`, `SpeechOutputEngine`; hooks `onTrimMemory(TRIM_MEMORY_UI_HIDDEN)` → `llmEngineManager.onBackgroundTrimMemory(isTtsSpeaking)`.
- [`MainActivity.kt`](app/src/main/java/com/studycompanion/app/MainActivity.kt): Single-screen Milestone 1 Engine Bench with WCAG AAA top-bar toggle, `DiagnosticsCard` (Airplane Mode pill, model status, RAM, heap, thermal/threads, tok/s, prefill ms, token count), `TamilTtsVoiceLabCard` (5 built-in comparison samples, blend mode/rate/pitch/voice pickers, custom text editor), `ModelLoaderCard` (SAF `.gguf` picker + Load/Unload), 1-Tap Benchmark buttons (`EN_IN Geography`, `TA_EN Photosynthesis`), red `VisualPointerBanner`, and streamed output viewer (`Raw (+Tags)` vs `Clean Spoken` + `Inspect ChatML`).
- [`core/PromptContract.kt`](app/src/main/java/com/studycompanion/app/core/PromptContract.kt): Currently implements **v2 Qwen3 ChatML** prompt builder, `capTextToTokenBudget()` (`1.25` tok/char Tamil, `0.28` Latin, `0.15` whitespace, `MAX_INPUT_TOKENS = 750`), `POINTER_REGEX`, `PARTIAL_TRAILING_POINTER_REGEX`, `extractFigureIds()`, `stripPointerTags()`, `stripStreamingPointerTags()`, and `BenchPresets`.
- [`core/MemoryThermalMonitor.kt`](app/src/main/java/com/studycompanion/app/core/MemoryThermalMonitor.kt): 2-second coroutine poller on `Dispatchers.IO` publishing `StateFlow<SystemHealthSnapshot>` (`freeRamMb`, `totalRamMb`, `appJavaHeapMb`, `appNativeHeapMb`, `isLowMemory`, `thermalStatusCode/Label`, `isThermallyThrottled`, `recommendedThreads` (`4` or `2`), `isAirplaneModeOn`).
- [`engine/LlmBackend.kt`](app/src/main/java/com/studycompanion/app/engine/LlmBackend.kt): `LlmBackend` interface + `LlamaCppKotlinBackend` wrapping `org.nehuatl.llamacpp.LlamaAndroid` (`io.github.ljcamargo:llamacpp-kotlin:0.4.0`). Validates GGUF magic header via `llama.isGGUF(uri)`, opens SAF FD via `detachFd()`, sets `use_mmap=false`, `n_gpu_layers=0`, `n_batch=512`.
- [`engine/LlmEngineManager.kt`](app/src/main/java/com/studycompanion/app/engine/LlmEngineManager.kt): Dedicated single-thread `StudyCompanion-LLM` executor (Lane 3), single persistent `backend.events` collector, SharedPreferences persistence of SAF URI (`study_companion_engine_prefs`), live tok/s & prefill telemetry, 2-minute idle eviction (`IDLE_EVICT_MS = 120_000L`).
- [`engine/SpeechOutputEngine.kt`](app/src/main/java/com/studycompanion/app/engine/SpeechOutputEngine.kt): Offline Android `TextToSpeech` controller with 3 `BilingualBlendMode`s (`SINGLE_TA`, `MICRO_PAUSE_TA`, `DUAL_VOICE_TA_EN`), `splitTamilAndEnglishRuns()`, utterance queue chained in `UtteranceProgressListener.onDone()`, always calls `PromptContract.stripPointerTags()`. **Note:** Does NOT yet integrate `Sherpa-ONNX` Piper VITS or the Tamil clitic normalizer.
- [`ui/theme/Theme.kt`](app/src/main/java/com/studycompanion/app/ui/theme/Theme.kt): `DarkColorScheme`, `LightColorScheme`, and `HighContrastColorScheme` (WCAG AAA: `#000000` bg, `#FFD600` primary, `#00E5FF` secondary).

#### NOT YET Implemented (Milestones 2–5 per `ARCHITECTURE.md`)
- `engine/VoiceCommandRouter.kt` (two-tier `<1ms` regex UI control + LLM study routing)
- `engine/PiperTtsBackend.kt` + `core/TamilCliticNormalizer.kt` (Kotlin port of `training/tamil_clitic_tts_normalizer.py` + `Sherpa-ONNX` Piper VITS)
- `data/db/` (`AppDatabase.kt`, `Entities.kt`, `Daos.kt` — Room + FTS5 BM25)
- `data/pdf/` (`PdfTextCleaner.kt`, `PdfIngestWorker.kt` with `pdfbox-android:2.0.27.0`, `SinglePagePdfRenderer.kt`)
- `data/repo/StudyRepository.kt`
- `ui/library/`, `ui/reader/` (`ReaderScreen`, `PdfPointerOverlay`, `ReaderViewModel`), `ui/chat/`, `ui/quiz/` (SM-2 + hands-free audio quiz), `ui/diagnostics/`
- Gradle dependencies for Room (`2.7.0` + KSP), `pdfbox-android` (`2.0.27.0`), `work-runtime-ktx` (`2.10.0`), Navigation Compose, Kotlinx Serialization, and `sherpa-onnx` are NOT yet added to [`gradle/libs.versions.toml`](gradle/libs.versions.toml) or [`app/build.gradle.kts`](app/build.gradle.kts).

### Training & Tooling (`training/`)
- [`training/tamil_clitic_tts_normalizer.py`](training/tamil_clitic_tts_normalizer.py) — **Production Python reference implementation** of Tamil-English morphophonemic clitic attachment (`TAMIL_CLITICS`, `VOWEL_INIT_GLIDE_MAP`), *udampadumei* `ய்` glide insertion, eSpeak tag stripping, and single-word primary stress reduction (`strip_secondary_word_stress`).
- [`training/spoken_tamil_pipeline.py`](training/spoken_tamil_pipeline.py) — Tamil Unicode/InDesign cleaner (`clean_tamil_text`), `colloquial_tn_score`, and **legacy v1–v3** pure-Tamil-script phonetic "Engmil" linter (`lint_for_tamil_tts`). **Do NOT use `lint_for_tamil_tts` or `PHONETIC_ENGMIL_GLOSSARY` for v5/v6 models** — v5/v6 intentionally keep English science terms in Latin script!
- [`training/tn_dialect_recording_prompts.csv`](training/tn_dialect_recording_prompts.csv) & [`training/tn_voice_recorder.html`](training/tn_voice_recorder.html) — 100-prompt spoken TN Tamil + Samacheer recording pack & browser-only 22,050 Hz WAV recorder for optional Stage 2 voice personalization.
- Notebooks (chronological order of evolution):
  1. `training/gemma3_1b_spoken_tamil_colab.ipynb` — Early Stage 1 spoken Tamil CPT + Engmil SFT.
  2. `training/01_build_engmil_dataset_colab.ipynb` & `training/02_train_gemma3_sft_colab.ipynb` — v4 Piper-TTS spoken Tamil dataset builder & SFT trainer.
  3. `training/00_overnight_all_in_one_colab.ipynb` — Master overnight pipeline (Stage 1 TTS + Stage 2 v4 distillation + Stage 3 SFT + Dashboard).
  4. `training/03_train_tamil_piper_tts_colab.ipynb` — Standalone Piper VITS TTS trainer & Sherpa-ONNX exporter.
  5. `training/04_v5_mixed_en_ta_upgrade_colab.ipynb` — v5 selective mixed English+Tamil upgrade. *(Note: The v6 dataset distillation, Gemma-2-2B training, and Stage 1b ChatterboxTTS bilingual Piper VITS runs were executed directly in Google Colab Pro A100 sessions on top of these artifacts; all exact hyperparams, dataset counts, and evaluation results are recorded verbatim in [`docs/MODEL_TRAINING_HISTORY.md`](docs/MODEL_TRAINING_HISTORY.md) and [`docs/TTS_ARCHITECTURE.md`](docs/TTS_ARCHITECTURE.md).)*

---

## 5. External Artifact Map (Hugging Face & Google Drive)

### Hugging Face Hub
- **Repo:** `https://huggingface.co/TheMasterJackElr/study-companion-tamil-bilingual-models`
- **Current Visibility:** `private: True`
- **Currently Uploaded Files:** `.gitattributes`, `README.md` (Model Card), `tts/tamil_clitic_tts_normalizer.py`.
- **Target Large-Weight Paths (staged in Google Drive, uploaded via Colab Cell #0):**
  - `llm/gemma-2-2b-it.Q4_K_M.gguf` (~1.6 GB)
  - `tts/ta_IN-tn_tutor-bilingual/model.onnx` (63.5 MB, Epoch 19, `val_mos=3.4942`)
  - `tts/ta_IN-tn_tutor-bilingual/model_epoch34.onnx` (63.5 MB, Epoch 34, `val_mel=0.4194`)
  - `tts/ta_IN-tn_tutor-bilingual/config.json`, `tokens.txt`, `espeak-ng-data.tar.bz2`

### Google Drive Master Paths (`MyDrive/`)
- **LLM Root:** `MyDrive/StudyCompanion_Gemma3_Tamil/`
  - `dataset_v4_piper_tts/extracted_pdf_chunks.jsonl` — 68,726 cached Samacheer Kalvi PDF chunks (filtered to 20,032 clean English-medium STEM/Social chunks, 5,258 with figures).
  - `dataset_v6_mixed_en_ta/` — Clean 2,476-row balanced dataset (`2,353` train / `123` val, 0 foreign-char leaks).
  - `exports/gemma2_2b_mixed_v6_gguf/gemma-2-2b-it.Q4_K_M.gguf` — Production v6 mobile GGUF (~1.6 GB).
  - `exports/gemma2_2b_mixed_v6_best_lora/` — Best v6 bf16 LoRA adapter (`eval_loss = 0.9809`).
- **TTS Root:** `MyDrive/StudyCompanion_Tamil_TTS/`
  - Stage 1 checkpoint: `epoch=54-val_mel=0.4314.ckpt` (`val_mos = 2.9928`).
  - Stage 1b reference speaker clip: `ta_studio_00024.wav` (8.6s `IndicTTS_Tamil` male speaker).
  - Stage 1b Android export bundle: `android_export/ta_IN-tn_tutor-bilingual/` (`model.onnx`, `model_epoch34.onnx`, `config.json`, `tokens.txt`, `espeak-ng-data.tar.bz2`).

---

## 6. Exhaustive Known Pitfalls, Bugs & Verified Workarounds

**Do NOT waste time re-discovering these — every single one was verified in production runs:**

### Android / `llama.cpp` Pitfalls
1. **`llamacpp-kotlin:0.4.0` silently drops `Float` sampling parameters!**
   - Inside `org.nehuatl.llamacpp.LlamaContext.completion`, float parameters are cast via `(params[k] as? Double)?.toFloat()`.
   - **Rule:** In [`LlmBackend.kt`](app/src/main/java/com/studycompanion/app/engine/LlmBackend.kt), ALWAYS pass `temperature`, `top_p`, and `penalty_repeat` using `.toDouble()`.
2. **Gradle / Android SDK versions in this workspace:**
   - Uses bleeding-edge catalog versions: Gradle `9.9.3`, AGP `9.5.3`, Kotlin `2.5.0`, `compileSdk` `release(37) { minorApiLevel = 1 }`, Compose UI `1.13.0`, Material3 `1.5.0`. Verify compatibility when adding Room/KSP/WorkManager plugins.
3. **ProGuard rule required for release builds:**
   - Keep `-keep class org.nehuatl.llamacpp.** { *; }` in [`app/proguard-rules.pro`](app/proguard-rules.pro) (and add corresponding `-keep` rules for `com.k2fsa.sherpa.onnx.**` when adding Sherpa-ONNX).
4. **Tamil token expansion trap:**
   - Tamil Unicode consumes ~5–6 BPE tokens per word (~1.25 tokens/char). Never lower `StudyLanguage.TA_EN.maxTokens` below `400` (`420` is the verified floor) or Tamil answers will truncate mid-sentence.

### LLM Training & Distillation Pitfalls (Colab Pro)
5. **1B parameter capacity ceiling is PROVEN:**
   - Even on a 100%-clean, 0-foreign-char balanced dataset (`dataset_v6_mixed_en_ta`), `unsloth/gemma-3-1b-it` (16-bit bf16 LoRA, `r=32`) hit an `eval_loss` floor of `1.5223`, scored **3/8**, and spontaneously hallucinated Hebrew (`חשמ`) and Devanagari (`चुंबकीय`). **Do NOT regress back to 1B models** for multi-mode Tamil+English+RAG+JSON; keep `Gemma-2-2B-it` (`eval_loss = 0.9809`, `7/8`, `0/8` foreign leaks) as the minimum baseline.
6. **Unsloth `get_chat_template` + `protobuf==6.33.6` crash on Colab Python 3.13:**
   - Calling `get_chat_template(tokenizer, chat_template="gemma")` invokes `fix_sentencepiece_tokenizer` → `TypeError: Descriptors cannot be created directly`.
   - **Workaround:** Skip `get_chat_template` on `unsloth/gemma-2-2b-it` (its native tokenizer already carries `<bos>`, `<start_of_turn>`, `<end_of_turn>`, `<eos>`) and format `<start_of_turn>` strings directly.
7. **Distillation regex traps (already fixed in v6):**
   - Checking Tamil slang substring `"தல"` false-matches valid Tamil words (`முதல்ல`, `அதல`) → always use whole-word boundaries.
   - Filtering filenames by excluding `"-english-"` accidentally excludes ALL `-english-medium-` Samacheer STEM books → only exclude `-english-english-medium` and `tamil-medium`.
8. **IPython CUDA OOM tensor retention:**
   - After an OOM inside a Colab kernel, `sys.last_traceback` keeps CUDA tensor references alive even after `del model; torch.cuda.empty_cache()`. Set `sys.last_traceback = None` and clear storage or run sequential training jobs in fresh `subprocess.Popen` processes.
9. **`colab-mcp` execution constraints:**
   - `colab-mcp` enforces a ~3-minute per-cell timeout and times out on large base64 `display(IPAudio)` payloads. Launch long jobs (>2.5 min) via background `subprocess.Popen` writing logs to disk and monitor with short status cells; save audio clips to files instead of inline `display(IPAudio)`.

### Bilingual Piper VITS TTS & Sherpa-ONNX Pitfalls
10. **CLI `espeak-ng -v ta --ipa=2` language-switch tag leak (CRITICAL):**
    - Running CLI `espeak-ng -v ta --ipa=2` on mixed Tamil+English injects literal `(͡e͡n)` and `(͡t͡a)` tags around English words. Because `e`, `n`, `t`, `a` exist in Piper's `phoneme_id_map`, feeding unstripped IPA causes Piper to literally pronounce `"en..."` and `"...ta"` at every English boundary!
    - **Fix:** Either use `piper_tts.phonemize_espeak.EspeakPhonemizer('ta')` C-API directly (zero tags, zero missing phonemes) OR strip tags before mapping IDs: `re.sub(r"\([^)]*\)", "", ipa).replace("\u0361", "").replace("\u200d", "")` (already implemented in [`training/tamil_clitic_tts_normalizer.py`](training/tamil_clitic_tts_normalizer.py)).
11. **PyTorch 2.6+ / 2.14 `weights_only=True` breaks Piper Lightning checkpoints:**
    - Always export `TORCH_FORCE_NO_WEIGHTS_ONLY_LOAD=1` before running `piper_tts.train` or `piper_tts.train.export_onnx`.
12. **`piper1-gpl` missing `espeakbridge` extension:**
    - Running only `build_monotonic_align.sh` leaves `espeakbridge` unbuilt. Always run `python3 setup.py build_ext --inplace && pip install --no-deps --no-build-isolation -e /content/piper1-gpl`.
13. **NEVER use `SPRINGLab/IndicTTS-English` for single-speaker VITS:**
    - That 78 GB dataset has NO speaker ID column and mixes 26 speakers, destroying VITS speaker coherence. Use `ChatterboxTTS` voice cloning conditioned on a single `IndicTTS_Tamil` male reference clip (`ta_studio_00024.wav`) instead.
14. **OPEN BLOCKER — `sherpa-onnx` Python wheel ONNX frontend error:**
    - In Colab's Python `sherpa-onnx` wheel, loading `model.onnx` failed with `phoneme_codepoints is empty, no lexicon, and no frontend available` (returning 0 samples, `sr=0`), even after injecting `phoneme_type=espeak`, `add_blank=0`, `has_espeak=1`, `voice=ta` into ONNX metadata.
    - Direct `onnxruntime` + `EspeakPhonemizer` / `espeak-ng` works 100% cleanly with zero issues.
    - **Action needed during Android TTS integration:** Verify the Android `sherpa-onnx` AAR (`OfflineTtsVitsModelConfig`) requires: (a) `espeak-ng-data/` unpacked so `phontab`, `phonindex`, `phondata`, `intonations` sit directly at the root of `dataDir`, AND (b) exact Piper ONNX metadata fields (`model_type="vits"`, `comment="piper"`, `voice="ta"`, `has_espeak="1"`, `phoneme_type="espeak"`, `sample_rate="22050"`, `n_speakers="1"`, `add_blank="0"`). If `sherpa-onnx`'s built-in eSpeak frontend still rejects mixed Tamil+English clitic-stress stripping, run `onnxruntime-android` directly with our exact Kotlin `TamilCliticNormalizer` + `espeak-ng` JNI phonemizer.

---

## 7. Verification & Local Development Commands

```bash
# 1. Verify Tamil-English morphophonemic clitic normalizer & IPA output (requires espeak-ng)
python3 training/tamil_clitic_tts_normalizer.py

# 2. Verify legacy Tamil Unicode cleaner module loads cleanly
python3 training/spoken_tamil_pipeline.py

# 3. Build Android debug APK (requires JDK 17 + Android SDK matching compileSdk 37.1)
./gradlew assembleDebug

# 4. Git hygiene check before committing (must show ZERO .gguf/.onnx/.ckpt/.wav/.mp3 files)
git status --short
```

---

## 8. Prioritized Engineering Backlog (Next Tasks for Future Agents)

Execute in this order unless the user directs otherwise:

1. **Migrate [`PromptContract.kt`](app/src/main/java/com/studycompanion/app/core/PromptContract.kt) to v6 `Gemma-2-2B-it` (with optional dual-profile support for legacy v2 `Qwen3-1.7B`):**
   - Add `enum class ModelProfile { GEMMA2_V6, QWEN3_V2 }` (default `GEMMA2_V6`, auto-detectable from GGUF filename containing `"gemma"` vs `"qwen"`).
   - Wire exact v6 `SYSTEM_PROMPT`, `<bos><start_of_turn>user\n...<end_of_turn>\n<start_of_turn>model\n` turn format, stop strings `["<end_of_turn>", "<eos>"]`, and sampling defaults (`temp=0.35`, `topP=0.85`, `topK=30`, `repeatPenalty=1.10`).
   - Update UI labels in `MainActivity.kt` (currently hardcodes `"Qwen3 Non-Thinking"` and `"eduslm_qwen3_1.7b_v2_q4_k_m.gguf"`).
2. **Integrate Custom Bilingual Piper VITS TTS on Android:**
   - Port [`training/tamil_clitic_tts_normalizer.py`](training/tamil_clitic_tts_normalizer.py) 1:1 into `core/TamilCliticNormalizer.kt` with unit tests covering `section ல`, `chloroplast க்கும்`, `sunlight க்கும்`, `energy ஆல`, and `stripSecondaryWordStress`.
   - Resolve the `sherpa-onnx` metadata/dataDir check (Pitfall #14) or add a clean `TtsBackend` interface behind `SpeechOutputEngine` supporting both `PiperOnnxTtsBackend` (primary, `length_scale=1.18`, `noise_scale=0.667`, `noise_w=0.85`, 140ms comma / 300ms sentence pauses) and `AndroidSystemTtsBackend` (zero-download fallback).
3. **Optional LLM v7 Micro-Fix (for 8/8 Scorecard):**
   - Add ~80–120 targeted `TA_EN QUIZ` rows that explicitly include English scientific terms inside JSON `question`/`answer`/`hint` fields, plus ~50 basic science sanity-check rows (e.g., water boiling point `100°C`, freezing point `0°C`) to resolve the only 2 minor blemishes from v6 (`Test #5` and `Test #4`).
4. **Milestone 2 (Library, Room FTS5 RAG & PDF Ingestion):**
   - Add Room (`2.7.0` + KSP), `pdfbox-android` (`2.0.27.0` — remember `PDFBoxResourceLoader.init(applicationContext)` in `StudyCompanionApp.onCreate()`), and `work-runtime-ktx` (`2.10.0`).
   - Implement `data/db/`, `data/pdf/` (`PdfTextCleaner.kt` with exact InDesign Tamil regexes from `ARCHITECTURE.md`, `PdfIngestWorker.kt`, `SinglePagePdfRenderer.kt`), `data/repo/StudyRepository.kt`, and `ui/library/`.
5. **Milestones 3–5 (Interactive AI Reader, Grounded RAG Chat, SM-2 Quiz Studio, Voice Router):**
   - Implement `ui/reader/` with Compose `Canvas` pulsing `<<POINT: FIG_ID>>` overlay synced to sentence-buffered TTS `onStart()`.
   - Implement `ui/chat/` (FTS5 BM25 citations + Quick Tutor), `ui/quiz/` (SM-2 + hands-free audio quiz), and `engine/VoiceCommandRouter.kt` (`<1ms` regex UI commands + LLM study routing).

---

## 9. Deep-Dive Reference Docs

- [`ARCHITECTURE.md`](ARCHITECTURE.md) — Original 6 GB RAM systems budget, 5-pillar product spec, and target package tree.
- [`docs/PROMPT_CONTRACTS.md`](docs/PROMPT_CONTRACTS.md) — Complete wire formats, regexes, token budgeting, and v2 → v6 migration guide.
- [`docs/MODEL_TRAINING_HISTORY.md`](docs/MODEL_TRAINING_HISTORY.md) — Complete v2 → v6 LLM chronicle, dataset stats, 1B capacity wall proof, and 8-test scorecard.
- [`docs/TTS_ARCHITECTURE.md`](docs/TTS_ARCHITECTURE.md) — Complete Piper VITS Stage 1 → Stage 1b ChatterboxTTS voice cloning, clitic sandhi rules, and Android deployment spec.
- [`docs/ANDROID_IMPLEMENTATION.md`](docs/ANDROID_IMPLEMENTATION.md) — File-by-file Kotlin reference for Milestone 1 + concrete blueprints for Milestones 2–5.
