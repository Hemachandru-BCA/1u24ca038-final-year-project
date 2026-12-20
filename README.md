# Study Companion — 100% Offline Bilingual Edge-AI Study Tutor (Android / Kotlin)

**Study Companion** (`com.studycompanion.app`) is an offline-first Android study and accessibility companion built for **6 GB RAM `arm64-v8a` smartphones** operating completely in **Airplane Mode**. Designed around Tamil Nadu **Samacheer Kalvi** school textbooks (Classes 9–12) and visually impaired / accessibility-first learners, it pairs a fine-tuned on-device quantized LLM (`llama.cpp`) with a custom single-speaker bilingual **Tamil + English Piper VITS** neural Text-to-Speech voice.

> [!IMPORTANT]
> **For AI coding agents & new contributors:** Read [`AGENTS.md`](AGENTS.md) first. It contains the exact non-negotiable 6 GB RAM guardrails, active prompt-contract drift between the Milestone 1 Android code (`Qwen3-1.7B` v2) and the latest trained production model (`Gemma-2-2B-it` v6), external model locations, and all known engineering pitfalls.

---

## Table of Contents

1. [Core Capabilities & Design Constraints](#core-capabilities--design-constraints)
2. [System Architecture](#system-architecture)
3. [Pretrained Models & Artifact Hosting (Hugging Face + Google Drive)](#pretrained-models--artifact-hosting-hugging-face--google-drive)
4. [Implementation Status (Milestones 1–5)](#implementation-status-milestones-15)
5. [LLM Training Evolution & Evaluation Scorecard (v2 → v6)](#llm-training-evolution--evaluation-scorecard-v2--v6)
6. [Custom Bilingual Tamil + English TTS (Stage 1 → Stage 1b + Clitic Blending)](#custom-bilingual-tamil--english-tts-stage-1--stage-1b--clitic-blending)
7. [Quick Start](#quick-start)
8. [Repository Structure & Documentation Index](#repository-structure--documentation-index)

---

## Core Capabilities & Design Constraints

- **100% Offline / Airplane Mode:** Zero network calls required for LLM inference, PDF rendering, full-text search, or speech output.
- **Strict 6 GB RAM Budget:** The quantized `.gguf` LLM + KV cache owns ~1.5–2.0 GB RAM. The entire rest of the Android app (UI, PDF rendering, SQLite FTS5, audio) is architected to stay under **`<= 120 MB` RAM**.
- **Bilingual Indian Classroom Support:**
  - **`EN_IN`** — Clear, spoken Indian English (`en-IN`), zero markdown, numbers and formulas spoken in words.
  - **`TA_EN`** — Warm, colloquial spoken Tamil Nadu dialect (*Pechu Tamil*) seamlessly mixed with clean, space-separated English scientific/textbook terms (e.g., `Photosynthesis`, `chloroplast`, `Ohm's law`) rather than stiff *Senthamizh* or broken Tamilized phonetic spellings.
- **Visual Diagram Grounding (`<<POINT: FIG_ID>>`):** The LLM emits inline diagram pointer tags (`<<POINT: FIG_P184_1>>`) synchronized with the reader UI, while `PromptContract.stripPointerTags()` guarantees tags are **never** spoken aloud by TTS.
- **Accessibility-First:** Built-in **WCAG AAA High-Contrast Mode** (`#000000` background, `#FFD600` primary), `>= 48dp–56dp` touch targets, speech-first prose with zero markdown formatting, and planned hands-free voice controls & audio quizzes.
- **Zero-Copy SAF Model Loading:** `.gguf` weights are never bundled in the APK or copied to internal app storage; they are opened directly from user storage via Android Storage Access Framework (`ACTION_OPEN_DOCUMENT`) + detached File Descriptor (`detachFd()`).

---

## System Architecture

```mermaid
flowchart TB
    subgraph OfflinePhone["Android Smartphone (6 GB RAM, arm64-v8a, Airplane Mode)"]
        UI["Jetpack Compose UI + WCAG AAA Theme<br/>(Milestone 1: Engine Bench & TTS Voice Lab)<br/>(Milestones 2-5: Library, Reader, Chat, Quiz)"]
        MON["MemoryThermalMonitor<br/>2s Polling • RAM & Thermal Guard<br/>4T normal → 2T at MODERATE+"]
        CONTRACT["PromptContract<br/>Mode/Lang Formatting • 750-tok Cap<br/>&lt;&lt;POINT: FIG_ID&gt;&gt; Extract & Strip"]
        ENG["LlmEngineManager (Lane 3: Single-Thread)<br/>1 Persistent Event Collector • 2-min Idle Evict"]
        BACKEND["LlamaCppKotlinBackend<br/>llamacpp-kotlin:0.4.0 • SAF FD • CPU-Only (gpu=0)"]
        TTS["SpeechOutputEngine<br/>Current: Android Offline TTS (ta-IN / en-IN)<br/>Target: Sherpa-ONNX Piper VITS + Clitic Normalizer"]
        PDF_RAG["Planned M2-M4: PdfBox-Android + PdfTextCleaner<br/>Room SQLite FTS5 (BM25) • Native PdfRenderer"]

        UI --> CONTRACT
        UI --> ENG
        UI --> TTS
        MON --> ENG
        CONTRACT --> ENG
        ENG --> BACKEND
        ENG -->|"Triggered FIG_ID"| UI
        ENG -->|"Clean Spoken Output"| TTS
        PDF_RAG -.->|"Retrieved Chunks & BBoxes"| CONTRACT
    end

    subgraph CloudTraining["Google Colab Pro (A100-80GB) — Offline Training Pipeline"]
        PDFS["Samacheer Kalvi PDFs<br/>68,726 Chunks → 20,032 Clean STEM Chunks"]
        DISTILL["Teacher Distillation<br/>Gemma-3-12B-it (bf16)<br/>Script-Whitelist & Pointer Gate"]
        SFT["Student LoRA SFT (bf16, r=32)<br/>Gemma-2-2B-it → Q4_K_M GGUF (~1.6 GB)"]
        CLONE["ChatterboxTTS Voice Cloning<br/>1,200 IndicTTS Tamil + ~440 Cloned English"]
        VITS["Piper VITS Fine-Tune (Stage 1b)<br/>Single-Speaker Bilingual ONNX (63.5 MB)"]

        PDFS --> DISTILL --> SFT
        CLONE --> VITS
    end

    subgraph Hosting["Model Artifact Distribution (Excluded from Git)"]
        DRIVE["Google Drive (Master Artifacts)<br/>StudyCompanion_Gemma3_Tamil/<br/>StudyCompanion_Tamil_TTS/"]
        HF["Hugging Face Hub<br/>TheMasterJackElr/study-companion-tamil-bilingual-models"]
    end

    SFT --> DRIVE
    VITS --> DRIVE
    DRIVE -.->|"Colab Cell #0 Sync"| HF
    HF -.->|"User Downloads to Phone Storage (SAF)"| BACKEND
    HF -.->|"Planned Android TTS Asset"| TTS
```

---

## Pretrained Models & Artifact Hosting (Hugging Face + Google Drive)

Large binary weights (`*.gguf`, `*.onnx`, `*.ckpt`, `*.wav`, `*.mp3`, `*.tar.bz2`) are blocked by `.gitignore` and excluded from GitHub. They are managed across Google Drive (training master storage) and Hugging Face Hub:

- **Hugging Face Repository:** [`TheMasterJackElr/study-companion-tamil-bilingual-models`](https://huggingface.co/TheMasterJackElr/study-companion-tamil-bilingual-models) *(currently **private**; initialized with Model Card `README.md` and `tts/tamil_clitic_tts_normalizer.py` — large `.gguf` and `.onnx` weights live in Google Drive and sync to HF via Colab Cell #0).*

| Component | Artifact Path (Target HF / Current Drive) | Size | Key Metrics & Role |
|---|---|---|---|
| **Production Mobile LLM (v6)** | HF: `llm/gemma-2-2b-it.Q4_K_M.gguf`<br/>Drive: `MyDrive/StudyCompanion_Gemma3_Tamil/exports/gemma2_2b_mixed_v6_gguf/gemma-2-2b-it.Q4_K_M.gguf` | ~1.6 GB | **`Gemma-2-2B-it`** bf16 LoRA (`r=32`) trained on 2,476 distilled rows; **`eval_loss = 0.9809`**, **`7/8`** scorecard, **`0/8` foreign-script leaks** |
| **Legacy Mobile LLM (v2)** | `eduslm_qwen3_1.7b_v2_q4_k_m.gguf` | 1,056.1 MB | **`Qwen3-1.7B`** ChatML non-thinking LoRA; currently matched by Milestone 1 [`PromptContract.kt`](app/src/main/java/com/studycompanion/app/core/PromptContract.kt) |
| **Bilingual TTS — Naturalness Pick** | HF: `tts/ta_IN-tn_tutor-bilingual/model.onnx`<br/>Drive: `MyDrive/StudyCompanion_Tamil_TTS/android_export/ta_IN-tn_tutor-bilingual/model.onnx` | 63.5 MB | **Piper VITS Stage 1b Epoch 19** (`val_mos = 3.4942`, `val_mel = 0.4232`; +0.50 MOS over Stage 1) |
| **Bilingual TTS — Crispness Pick** | HF: `tts/ta_IN-tn_tutor-bilingual/model_epoch34.onnx`<br/>Drive: `.../android_export/ta_IN-tn_tutor-bilingual/model_epoch34.onnx` | 63.5 MB | **Piper VITS Stage 1b Epoch 34** (`val_mel = 0.4194` best mel loss, `val_mos = 3.2347`) |
| **TTS Runtime Assets** | `config.json`, `tokens.txt`, `espeak-ng-data.tar.bz2`, `tts/tamil_clitic_tts_normalizer.py` | ~15 MB | Phoneme ID map, eSpeak-NG Tamil/English lexicon data, and Tamil-English clitic normalizer |

---

## Implementation Status (Milestones 1–5)

| Milestone | Scope | Status | Actual Codebase State |
|---|---|---|---|
| **Milestone 1** | Engine Bench, SAF `.gguf` Loader, Thermal/RAM HUD, Offline TTS Voice Lab, WCAG AAA Theme | **Implemented** | `app/src/main/java/com/studycompanion/app/`: `StudyCompanionApp.kt`, `MainActivity.kt`, `PromptContract.kt`, `MemoryThermalMonitor.kt`, `LlmBackend.kt`, `LlmEngineManager.kt`, `SpeechOutputEngine.kt`, `ui/theme/Theme.kt` |
| **M1.5 (Next)** | Migrate `PromptContract.kt` to v6 `Gemma-2-2B-it` + Port Tamil Clitic Normalizer & Integrate Custom Piper VITS ONNX | **Pending (High Priority)** | Currently `PromptContract.kt` is still wired to v2 `Qwen3-1.7B` ChatML (`<\|im_start\|>` + `<think>`). See [`docs/PROMPT_CONTRACTS.md`](docs/PROMPT_CONTRACTS.md). |
| **Milestone 2** | Room DB + FTS5 BM25 RAG + `PdfIngestWorker` (`pdfbox-android` + `PdfTextCleaner`) + `SinglePagePdfRenderer` + Library Screen | **Not Started** | Designed in [`ARCHITECTURE.md`](ARCHITECTURE.md) & [`docs/ANDROID_IMPLEMENTATION.md`](docs/ANDROID_IMPLEMENTATION.md) |
| **Milestone 3** | Interactive AI Reader + Compose `Canvas` pulsing `<<POINT>>` bbox overlay + AI Companion Drawer + Sentence-Buffered Streaming TTS | **Not Started** | Pointer extraction & stripping already exist in `PromptContract.kt` and `LlmEngineManager.kt` |
| **Milestone 4** | Multi-Document Grounded RAG Study Chat (`[Page X]` chips) + Active Recall Flashcard Studio (`[MODE: QUIZ]` JSON + SM-2 + Audio Quiz) | **Not Started** | Quiz JSON format already trained into both v2 and v6 LLMs |
| **Milestone 5** | Offline `VoiceCommandRouter` (two-tier `<1ms` regex + LLM routing) + Full Diagnostics Screen | **Partial** | `MemoryThermalMonitor`, `onTrimMemory()` 2-min idle eviction, Diagnostics HUD card, and WCAG AAA toggle are already built in Milestone 1; `VoiceCommandRouter` is pending |

> [!WARNING]
> **Active Contract Drift (`PromptContract.kt` vs v6 `Gemma-2-2B-it`):**
> The Milestone 1 Android app currently emits **Qwen3 ChatML non-thinking prompts** (`<|im_start|>system...<|im_start|>assistant\n<think>\n\n</think>\n\n`). If you load the latest **`gemma-2-2b-it.Q4_K_M.gguf`** model into the app without updating `PromptContract.kt` to Gemma turn tags (`<bos><start_of_turn>user\n...<end_of_turn>\n<start_of_turn>model\n`) and stop strings (`<end_of_turn>`, `<eos>`), output quality and stopping will degrade. See [`AGENTS.md`](AGENTS.md#3-critical-active-drift-promptcontractkt-vs-v6-production-llm) and [`docs/PROMPT_CONTRACTS.md`](docs/PROMPT_CONTRACTS.md) for the exact drop-in spec.

---

## LLM Training Evolution & Evaluation Scorecard (v2 → v6)

Full details, dataset distributions, and per-test outputs are documented in [`docs/MODEL_TRAINING_HISTORY.md`](docs/MODEL_TRAINING_HISTORY.md).

| Generation | Base Model | Dataset & Distillation | Best Val Loss | 8-Test Mixed Scorecard | Foreign-Script Leaks | Notes |
|---|---|---|---|---|---|---|
| **v2 (Legacy Android)** | `unsloth/Qwen3-1.7B` | 2,432 distilled EN/TA rows (ChatML non-thinking) | — | — | — | 1,056 MB Q4_K_M; currently matched by M1 `PromptContract.kt` |
| **v4 (`00/01/02`)** | `unsloth/gemma-3-1b-it` | Piper-TTS spoken TN Tamil dataset (`dataset_v4_piper_tts`) | — | — | — | Established spoken-numbers & short-sentence TTS style |
| **v5 (`04_v5_*`)** | `unsloth/gemma-3-1b-it` | Starved mixed TA_EN (417 rows, 38 TA pointers, 522 `aya_chat` drowning modes) | — | **3 / 8** | **Yes** (39 dataset leaks → Cyrillic `електричество`) | Live audit exposed dataset starvation & foreign script contamination |
| **v6 (1B Proof)** | `unsloth/gemma-3-1b-it` (bf16 LoRA, r=32) | **`dataset_v6_mixed_en_ta`**: 2,476 balanced rows (`2,353` train / `123` val), **0 foreign chars** | `1.5223` | **3 / 8** | **Yes** (Hebrew `חשמ`, Devanagari `चुंबकीय` hallucinated) | **Proved 1B parameter capacity wall** for multi-mode Tamil+English+RAG+JSON |
| **v6 (Production)** | **`unsloth/gemma-2-2b-it`** (bf16 LoRA, r=32) | **`dataset_v6_mixed_en_ta`**: 2,476 balanced rows (`2,353` train / `123` val), **0 foreign chars** | **`0.9809`** | **`7 / 8`** | **`0 / 8`** | ~1.6 GB Q4_K_M; passes `TEACH`, `QA` RAG, strict refusals, `<<POINT>>`, `EN_IN QUIZ`, `CHAT`; only miss is `TA_EN QUIZ` lacking English terms |

---

## Custom Bilingual Tamil + English TTS (Stage 1 → Stage 1b + Clitic Blending)

Full acoustic engineering details are documented in [`docs/TTS_ARCHITECTURE.md`](docs/TTS_ARCHITECTURE.md).

1. **Stage 1 (`IndicTTS_Tamil` only, warm-started from `hi_IN-rohan`):** Reached `val_mel = 0.4314`, `val_mos = 2.9928` at Epoch 54 — smooth Tamil, but robotic/mushed English due to zero English audio AND a critical `espeak-ng -v ta --ipa=2` CLI bug that injected literal `(͡e͡n)` / `(͡t͡a)` tags into the Piper `phoneme_id_map`.
2. **Stage 1b (Unified Single-Speaker Bilingual Dataset via ChatterboxTTS Voice Cloning):**
   - Combined **1,200** studio Tamil male clips (`SPRINGLab/IndicTTS_Tamil`) + **~440** English Samacheer/science clips voice-cloned from the same speaker (`ta_studio_00024.wav`, 8.6s ref) using **`ChatterboxTTS`** (`exaggeration=0.30, cfg_weight=0.6`), all loudness-matched to `-20 dBFS` at 22,050 Hz mono PCM_16.
   - Fine-tuned `OHF-Voice/piper1-gpl` for 35 epochs (`BS=32`):
     - **Epoch 19 (`model.onnx`, 63.5 MB):** **`val_mos = 3.4942`** (**+0.50 MOS** jump), `val_mel = 0.4232`.
     - **Epoch 34 (`model_epoch34.onnx`, 63.5 MB):** **`val_mel = 0.4194`** (best spectral reconstruction), `val_mos = 3.2347`.
   - Tuned synthesis pacing: `length_scale = 1.18`, `noise_scale = 0.667`, `noise_w = 0.85`, `140 ms` comma pauses, `300 ms` sentence pauses.
3. **Tamil-English Morphological Clitic-Attachment & Stress-Reduction Normalizer ([`training/tamil_clitic_tts_normalizer.py`](training/tamil_clitic_tts_normalizer.py)):**
   - Applies authentic Tamil agglutinative suffix attachment and *udampadumei* (`ய்`) glide sandhi before `espeak-ng` phonemization, plus phonological-word primary stress collapse (`ˈ`):
     - `section ல` → `sectionல` (`sˈɛkʃənlˈʌ` → `sˈɛkʃənlʌ`)
     - `chloroplast க்கும் sunlight க்கும்` → `chloroplastக்கும் sunlightக்கும்`
     - `energy ஆல` → `energyயால`

---

## Quick Start

### 1. Build the Android App (Milestone 1 — Engine Bench)
Requires JDK 17+ and Android SDK (`compileSdk 37` minor `1`, `minSdk 26`, `targetSdk 35`; Gradle `9.9.3`, AGP `9.5.3`, Kotlin `2.5.0`):

```bash
./gradlew assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk` on an `arm64-v8a` Android device:
1. Toggle **Airplane Mode ON** to verify 100% offline operation.
2. Tap **Pick `.gguf`** and select your downloaded `.gguf` file via SAF (zero-copy File Descriptor).
3. Test the **Tamil-English TTS Voice Lab** or run the **1-Tap Contract Benchmarks**.
   *(Note: Until `PromptContract.kt` is migrated from v2 Qwen3 to v6 Gemma-2-2B, Milestone 1 benchmarks expect `eduslm_qwen3_1.7b_v2_q4_k_m.gguf` or require the Gemma-2-2B contract update documented in [`docs/PROMPT_CONTRACTS.md`](docs/PROMPT_CONTRACTS.md).)*

### 2. Test the Tamil-English Clitic TTS Normalizer Locally
Requires Python 3.10+ and `espeak-ng` installed on Linux/macOS:

```bash
python3 training/tamil_clitic_tts_normalizer.py
```

Expected output:
```text
IN : இந்த cross section ல நீங்க chloroplast க்கும் sunlight க்கும் தெரிஞ்சுப் பாருங்க.
TXT: இந்த cross sectionல நீங்க chloroplastக்கும் sunlightக்கும் தெரிஞ்சுப் பாருங்க.
IPA: ˈindʌ kɹˈɒs sˈɛkʃənlʌ nˈiːŋɡʌ klˈɔːɹəʊplˌastkkʉm sˈʌnlaɪtkkʉm tˈeɹiɲdʒʉp pˈaːɹʉŋɡʌ
```

### 3. Record Custom Tamil Nadu Dialect Voice Data (Optional Stage 2 Personalization)
Open [`training/tn_voice_recorder.html`](training/tn_voice_recorder.html) locally in any modern browser (zero server upload) to record the 100 Samacheer + spoken Tamil prompts from [`training/tn_dialect_recording_prompts.csv`](training/tn_dialect_recording_prompts.csv) as 22,050 Hz mono WAVs bundled into `my_voice_wavs.zip`.

---

## Repository Structure & Documentation Index

```text
.
├── README.md                                  # Project overview, architecture, metrics & quick start
├── AGENTS.md                                  # Exhaustive AI agent guide: constraints, drift, pitfalls & backlog
├── ARCHITECTURE.md                            # Original 6 GB RAM systems architecture & 5-pillar product spec
├── docs/
│   ├── MODEL_TRAINING_HISTORY.md              # Full v2 → v6 LLM chronicle, dataset stats, 1B wall proof & 8-test scorecard
│   ├── TTS_ARCHITECTURE.md                    # Piper VITS Stage 1 → 1b voice cloning, clitic sandhi & Sherpa-ONNX guide
│   ├── ANDROID_IMPLEMENTATION.md              # File-by-file Kotlin breakdown, Gradle config & M2–M5 implementation spec
│   └── PROMPT_CONTRACTS.md                    # Verbatim v2 Qwen3 vs v6 Gemma-2-2B wire specs, <<POINT>> & migration guide
├── app/
│   ├── build.gradle.kts                       # minSdk 26, targetSdk 35, arm64-v8a, llamacpp-kotlin:0.4.0
│   ├── proguard-rules.pro                     # Keeps org.nehuatl.llamacpp.**
│   └── src/main/
│       ├── AndroidManifest.xml                # largeHeap="true", TTS_SERVICE query
│       └── java/com/studycompanion/app/
│           ├── StudyCompanionApp.kt           # Lazy singletons + onTrimMemory() idle eviction hook
│           ├── MainActivity.kt                # Milestone 1 Engine Bench UI + Diagnostics HUD + TTS Voice Lab
│           ├── core/
│           │   ├── PromptContract.kt          # Prompt builder, 750-tok script-aware cap, <<POINT>> regex/strip
│           │   └── MemoryThermalMonitor.kt    # RAM/heap/thermal/Airplane-Mode monitor (4T → 2T throttle)
│           ├── engine/
│           │   ├── LlmBackend.kt              # LlmBackend interface + LlamaCppKotlinBackend (SAF FD, Double params)
│           │   ├── LlmEngineManager.kt        # Lane-3 single-thread dispatcher, 1 event collector, 2-min idle evict
│           │   └── SpeechOutputEngine.kt      # Offline Android TTS with SINGLE_TA / MICRO_PAUSE_TA / DUAL_VOICE_TA_EN
│           └── ui/theme/Theme.kt              # Dark, Light, and WCAG AAA High-Contrast (#000000 / #FFD600) themes
├── gradle/libs.versions.toml                  # Version catalog (AGP 9.5.3, Kotlin 2.5.0, Compose 1.13.0, llamacpp 0.4.0)
└── training/
    ├── README.md                              # Colab Pro training pipeline guide
    ├── 00_overnight_all_in_one_colab.ipynb    # Master overnight pipeline (TTS + Distillation + SFT + Dashboard)
    ├── 01_build_engmil_dataset_colab.ipynb    # v4 Piper-TTS spoken Tamil dataset builder (Samacheer PDFs + Aya)
    ├── 02_train_gemma3_sft_colab.ipynb        # v4 Gemma-3 student SFT + 8-test diagnostic suite + GGUF export
    ├── 03_train_tamil_piper_tts_colab.ipynb   # Piper VITS Tamil TTS trainer + Android Sherpa-ONNX bundler
    ├── 04_v5_mixed_en_ta_upgrade_colab.ipynb  # v5 selective mixed English+Tamil distillation & SFT upgrade
    ├── gemma3_1b_spoken_tamil_colab.ipynb     # Early Stage 1 spoken Tamil CPT + Engmil conversational SFT
    ├── spoken_tamil_pipeline.py               # Tamil Unicode/InDesign cleaner, colloquial scorer & legacy TTS linter
    ├── tamil_clitic_tts_normalizer.py         # Production Tamil-English morphophonemic clitic & IPA stress normalizer
    ├── tn_dialect_recording_prompts.csv       # 100 spoken TN Tamil + Samacheer English-terms recording prompts
    └── tn_voice_recorder.html                 # Offline browser 22,050 Hz WAV recorder for Stage 2 voice personalization
```
