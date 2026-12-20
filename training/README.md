# Study Companion — On-Device LLM + Custom TN Dialect TTS Training (`Colab Pro`)

This folder contains the complete, 100% offline-ready Colab Pro training pipeline for **Study Companion** (designed to fit comfortably on **6 GB RAM Android phones**):

1. **Style A Spoken Tamil Nadu LLM (`Gemma-3-1B-it` / `4B-it`)** — Natural spoken TN Tamil (*Pechu Tamil*) + clean English scientific terms separated by spaces (no hyphenated hybrids, no stiff *Senthamizh*, no forced slang).
2. **Custom Neural TN Dialect + English TTS (`Piper VITS` → Android `Sherpa-ONNX`)** — Single ~55 MB `.onnx` voice (`<120 MB` active RAM) that synthesizes mixed Tamil + English sentences as **one continuous waveform** with **zero mid-sentence language-switch stutter**.

---

## Files

| File | Purpose |
|---|---|
| [`00_overnight_all_in_one_colab.ipynb`](00_overnight_all_in_one_colab.ipynb) | **All-in-One Overnight Master Notebook *(Recommended)*:** Runs **Stage 1 (Custom Piper VITS TTS)** in an isolated `/content/piper_venv`, **Stage 2 (Fresh `v4` 3,500-row Piper-TTS Distillation)** and **Stage 3 (`Gemma-3-1B/4B` SFT + GGUF)** in clean GPU-freed subprocesses, plus **Stage 4 Morning Dashboard** with live `Sherpa-ONNX` audio playback + `OVERNIGHT_REPORT.md` (roughly 3.5–5 hrs on A100; `PREFLIGHT_SMOKE_TEST` mode takes ~25–40 min. Colab Pro has no background execution, so keep the tab open.). |
| [`03_train_tamil_piper_tts_colab.ipynb`](03_train_tamil_piper_tts_colab.ipynb) | **Standalone Custom TN Dialect TTS Trainer & Sherpa-ONNX Exporter (Path A):** Fine-tunes `OHF-Voice/piper1-gpl` (VITS) on single-speaker studio Tamil (`SPRINGLab/IndicTTS_Tamil` or `ai4bharat/Rasa`) and/or your own TN dialect voice recordings, injects official `Sherpa-ONNX` metadata into `model.onnx`, bundles `tokens.txt` + `espeak-ng-data/`, and lets you audition 6 live sentences inside Colab via `sherpa-onnx`. |
| [`tn_dialect_recording_prompts.csv`](tn_dialect_recording_prompts.csv) | **100-Sentence TN Dialect Recording Pack:** Ready-to-record spoken Tamil Nadu + Samacheer Science/Maths English-terms + Indian English tutoring prompts (`tn_001.wav`–`tn_100.wav`) for Stage 2 dialect personalization. |
| [`01_build_engmil_dataset_colab.ipynb`](01_build_engmil_dataset_colab.ipynb) | **Fresh v4 LLM Dataset Builder (Tailored for Piper VITS TTS):** Writes clean `dataset_v4_piper_tts/` (zero old v3 contamination; auto-reuses cached 173-PDF text chunks). Enforces spoken verbalization of all digits/formulas/units, short VITS-friendly sentences (`<=26` words), warm TN *Pechu Tamil* + space-separated English science terms, zero hyphen/glued hybrids, zero Tamilized English, and auto-plays Cell 8 preview rows through your custom `Sherpa-ONNX` voice! |
| [`02_train_gemma3_sft_colab.ipynb`](02_train_gemma3_sft_colab.ipynb) | **Student SFT Trainer & GGUF Exporter (`v4_piper_tts`):** Trains `Gemma-3-1B-it` (~750 MB `Q4_K_M`) or `4B-it` (~2.4 GB) on `dataset_v4_piper_tts/`, grades all 8 unseen tests against the Piper-TTS acoustic scorecard, auto-auditions the trained student via your custom `Sherpa-ONNX` voice, and exports GGUF to Drive. |
| [`spoken_tamil_pipeline.py`](spoken_tamil_pipeline.py) | Shared Tamil cleaner and colloquial-vs-*Senthamizh* helper utilities. |

---

## Quick Start — Path A: Custom TN Dialect Piper TTS on Colab Pro

### Stage 1 — Zero-Recording Studio Tamil Base (~60–90 min on A100)
1. Upload [`03_train_tamil_piper_tts_colab.ipynb`](03_train_tamil_piper_tts_colab.ipynb) to [Google Colab](https://colab.research.google.com/) and choose **A100 GPU** (or **L4 GPU**).
2. Keep default Cell 3 settings:
   - `dataset_mode = "indictts_male"` *(IIT Madras `SPRINGLab/IndicTTS_Tamil` studio 48 kHz single male speaker — ungated!)*
   - `warmstart_preset = "hi_IN-rohan"` *(Indian male Piper checkpoint — transfers clean Indic + Indian-English IPA)*
   - *(Tip: set `max_clips = 1200` and `extra_epochs = 25` if you want a fast ~20-minute end-to-end smoke test first!)*
3. Run **Cells 1 → 8**:
   - **Cell 4** lets you listen to 3 preprocessed dataset clips before GPU training starts.
   - **Cell 7** exports the complete drop-in Android bundle (`model.onnx`, `tokens.txt`, `espeak-ng-data/`) to `MyDrive/StudyCompanion_Tamil_TTS/android_export/ta_IN-tn_tutor-medium/`.
   - **Cell 8** synthesizes and plays 6 Study Companion sentences using **`sherpa-onnx`** right inside Colab so you hear the exact Android output!

### Stage 2 — Personalize to Authentic Spoken Tamil Nadu Dialect (~15–20 min on A100)
Because studio datasets (`IndicTTS_Tamil`) are mostly formal Tamil, Stage 2 adapts your Stage 1 checkpoint to **real spoken Tamil Nadu dialect + smooth English technical terms**:
1. Record the 100 prompts in [`tn_dialect_recording_prompts.csv`](tn_dialect_recording_prompts.csv) in a quiet room (phone voice recorder held ~15 cm away, calm natural teacher tone — ~15 minutes total recording!).
2. Upload the `.wav` files + `metadata.csv` (copy of `tn_dialect_recording_prompts.csv`) to:
   `MyDrive/StudyCompanion_Tamil_TTS/my_voice_wavs/`
3. In Cell 3 of Notebook 03, switch just 3 lines:
   ```python
   "dataset_mode": "custom_only",
   "warmstart_preset": "stage1_tamil",
   "extra_epochs": 150,
   ```
4. Re-run **Cells 4 → 8** and audition your authentic TN dialect voice right in Cell 8!
