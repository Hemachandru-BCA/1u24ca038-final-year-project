# Study Companion — On-Device LLM & Custom Bilingual TN Dialect TTS Training (`Colab Pro`)

This folder contains the Google Colab Pro (`A100-SXM4-80GB` / `L4`) training notebooks, Tamil-English TTS morphophonemic normalizer, and voice recording studio for **Study Companion** (targeting **6 GB RAM `arm64-v8a` Android phones** running 100% offline in Airplane Mode).

> [!NOTE]
> For complete empirical training results, v2 → v6 model evolution, the proof of the 1B parameter capacity ceiling, and full 8-test evaluation scorecards, see:
> - [`docs/MODEL_TRAINING_HISTORY.md`](../docs/MODEL_TRAINING_HISTORY.md)
> - [`docs/TTS_ARCHITECTURE.md`](../docs/TTS_ARCHITECTURE.md)
> - [`docs/PROMPT_CONTRACTS.md`](../docs/PROMPT_CONTRACTS.md)

---

## Current Production Models (Hosted Outside Git)

Large model weights (`*.gguf`, `*.onnx`, `*.ckpt`, `*.wav`, `*.mp3`) are excluded via `.gitignore` and tracked via:
- **Hugging Face Repo:** [`TheMasterJackElr/study-companion-tamil-bilingual-models`](https://huggingface.co/TheMasterJackElr/study-companion-tamil-bilingual-models) *(private; initialized with Model Card + `tts/tamil_clitic_tts_normalizer.py`; Drive weights sync via Colab Cell #0)*
- **Production Mobile LLM (v6):** **`Gemma-2-2B-it`** (`Q4_K_M`, ~1.6 GB) — bf16 LoRA (`r=32`, `alpha=32`, `lr=1.5e-4`, 3 epochs) trained on `dataset_v6_mixed_en_ta` (2,476 distilled Samacheer Kalvi rows, 0 foreign-char leaks); **`eval_loss = 0.9809`**, **`7/8`** scorecard, **`0/8` foreign-script leaks**.
- **Production Bilingual TTS (Stage 1b):** **Piper VITS** (`63.5 MB` `.onnx`, `< 120 MB` active RAM) — trained on 1,200 `SPRINGLab/IndicTTS_Tamil` studio male clips + ~440 `ChatterboxTTS` voice-cloned English Samacheer clips (`ta_studio_00024.wav` ref):
  - **Epoch 19 (`model.onnx`):** `val_mos = 3.4942`, `val_mel = 0.4232` *(+0.50 MOS over Stage 1)*
  - **Epoch 34 (`model_epoch34.onnx`):** `val_mel = 0.4194`, `val_mos = 3.2347`
  - **Post-Processing:** [`tamil_clitic_tts_normalizer.py`](tamil_clitic_tts_normalizer.py) fuses standalone Tamil case clitics onto preceding English nouns (`section ல` → `sectionல`, `chloroplast க்கும்` → `chloroplastக்கும்`, `energy ஆல` → `energyயால`) and collapses secondary primary stress marks (`sˈɛkʃənlˈʌ` → `sˈɛkʃənlʌ`).

---

## Files in `training/`

| File | Role & Stage |
|---|---|
| [`tamil_clitic_tts_normalizer.py`](tamil_clitic_tts_normalizer.py) | **Production TTS Normalizer:** Applies Tamil-English morphophonemic clitic attachment, *udampadumei* `ய்` glide sandhi, eSpeak `(͡e͡n)/(͡t͡a)` tag stripping, and single-word primary stress collapse (`python3 training/tamil_clitic_tts_normalizer.py`). |
| [`04_v5_mixed_en_ta_upgrade_colab.ipynb`](04_v5_mixed_en_ta_upgrade_colab.ipynb) | **Mixed EN+TA Selective Upgrade Notebook (v5 Base):** Selective English-term-enforced distillation & SFT pipeline. *(v6 extended this pipeline on A100 to `dataset_v6_mixed_en_ta` and upgraded the student backbone from `Gemma-3-1B-it` to **`Gemma-2-2B-it`** after proving the 1B capacity wall.)* |
| [`03_train_tamil_piper_tts_colab.ipynb`](03_train_tamil_piper_tts_colab.ipynb) | **Custom Piper VITS TTS Trainer & Export Pipeline:** Fine-tunes `OHF-Voice/piper1-gpl` (VITS) from `hi_IN-rohan` on `SPRINGLab/IndicTTS_Tamil` (Stage 1) and custom/cloned bilingual audio (Stage 1b/Stage 2), exporting `model.onnx`, `config.json`, `tokens.txt`, and `espeak-ng-data.tar.bz2`. |
| [`00_overnight_all_in_one_colab.ipynb`](00_overnight_all_in_one_colab.ipynb) | **All-in-One Master Pipeline (v4 Reference):** Runs Stage 1 Piper VITS in an isolated `/content/piper_venv`, Stage 2 `v4` distillation (`Gemma-3-12B/27B`), Stage 3 SFT + GGUF export, and Stage 4 morning dashboard in GPU-freed subprocesses. |
| [`01_build_engmil_dataset_colab.ipynb`](01_build_engmil_dataset_colab.ipynb) | **v4 Dataset Builder:** Extracts & cleans Samacheer Kalvi PDFs (`extracted_pdf_chunks.jsonl`, 68,726 chunks) + `CohereForAI/aya_dataset` and runs open-weights teacher distillation. |
| [`02_train_gemma3_sft_colab.ipynb`](02_train_gemma3_sft_colab.ipynb) | **v4 Student SFT & 8-Test Scorecard Notebook:** Trains `Gemma-3-1B/4B-it` with response-only loss masking and grades outputs on the 8-Test Study Companion Diagnostic Suite. |
| [`gemma3_1b_spoken_tamil_colab.ipynb`](gemma3_1b_spoken_tamil_colab.ipynb) | **Early Stage 1 Spoken Tamil CPT + Engmil SFT:** Historical notebook exploring pure Tamil-script spoken dialect CPT + 20% English replay. |
| [`spoken_tamil_pipeline.py`](spoken_tamil_pipeline.py) | **Tamil Cleaner & Legacy Linter:** Provides `clean_tamil_text()` (InDesign Tamil split-vowel & combining-mark fixes) and `colloquial_tn_score()`. *(Note: `lint_for_tamil_tts()` and `PHONETIC_ENGMIL_GLOSSARY` are legacy v1–v3 utilities that forbid Latin words — do NOT run them on v5/v6 mixed-script datasets.)* |
| [`tn_dialect_recording_prompts.csv`](tn_dialect_recording_prompts.csv) | **100-Prompt TN Dialect Recording Pack:** Spoken Tamil Nadu + Samacheer Science/Maths English-terms + Indian English prompts (`tn_001.wav`–`tn_100.wav`) for optional Stage 2 voice personalization. |
| [`tn_voice_recorder.html`](tn_voice_recorder.html) | **Offline Browser Voice Studio:** Zero-upload browser recorder producing 22,050 Hz mono WAVs bundled into `my_voice_wavs.zip` for all 100 prompts. |

---

## Critical Colab Pro Gotchas (Read Before Running)

1. **Always set `TORCH_FORCE_NO_WEIGHTS_ONLY_LOAD=1`** when running `piper_tts.train` or `piper_tts.train.export_onnx` on PyTorch 2.6+/2.14+.
2. **Build `espeakbridge` in `piper1-gpl`:** Run `python3 setup.py build_ext --inplace && pip install --no-deps --no-build-isolation -e /content/piper1-gpl` (building `monotonic_align` alone is insufficient).
3. **Avoid `get_chat_template` on `unsloth/gemma-2-2b-it` (Colab Python 3.13 + `protobuf==6.33.6`):** Format `<bos><start_of_turn>user\n...<end_of_turn>\n<start_of_turn>model\n` strings directly to avoid `fix_sentencepiece_tokenizer` descriptor crashes.
4. **Never pass raw CLI `espeak-ng -v ta --ipa=2` output into Piper:** Strip `(͡e͡n)` / `(͡t͡a)` tags via [`tamil_clitic_tts_normalizer.py`](tamil_clitic_tts_normalizer.py) or use `piper_tts.phonemize_espeak.EspeakPhonemizer('ta')` C-API directly.
5. **Never use `SPRINGLab/IndicTTS-English` for single-speaker VITS:** It mixes 26 speakers without speaker IDs; use `ChatterboxTTS` voice cloning from a single `IndicTTS_Tamil` studio male reference clip instead.

---

## Quick Start — Optional Stage 2 Custom Voice Personalization (~15–20 min on A100)

1. Open [`tn_voice_recorder.html`](tn_voice_recorder.html) locally in Chrome/Firefox and record the 100 prompts in a quiet room (~15 minutes total).
2. Download `my_voice_wavs.zip`, unzip, and upload the `.wav` files + `metadata.csv` (from [`tn_dialect_recording_prompts.csv`](tn_dialect_recording_prompts.csv)) to:
   `MyDrive/StudyCompanion_Tamil_TTS/my_voice_wavs/`
3. In [`03_train_tamil_piper_tts_colab.ipynb`](03_train_tamil_piper_tts_colab.ipynb) Cell 3, warm-start from your Stage 1b checkpoint (`dataset_mode = "custom_only"`, `extra_epochs = 150`) and re-export `model.onnx`.
