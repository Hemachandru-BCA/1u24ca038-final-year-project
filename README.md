# Study Companion — Offline Bilingual AI Study Tutor (Android / Kotlin)

100% offline Android study & accessibility companion built for **6 GB RAM `arm64-v8a` smartphones** running completely in Airplane Mode. Supports Tamil Nadu Samacheer Kalvi textbooks in **Indian English (`EN_IN`)** and natural spoken **Tamil + English (`TA_EN`)**.

## Pretrained Models (Hosted on Hugging Face Hub)
Large model weights are excluded from Git and hosted on Hugging Face:
- **Model Repository:** [TheMasterJackElr/study-companion-tamil-bilingual-models](https://huggingface.co/TheMasterJackElr/study-companion-tamil-bilingual-models)
  - **Mobile LLM:** `llm/gemma-2-2b-it.Q4_K_M.gguf` (~1.6 GB, `Gemma-2-2B-it` fine-tuned in `bf16` LoRA on 2,476 distilled bilingual Samacheer Kalvi rows; `eval_loss = 0.9809`, `7/8` scorecard, zero foreign-script leaks)
  - **Custom Bilingual TTS:** `tts/ta_IN-tn_tutor-bilingual/` (`model.onnx` `63.5 MB` Epoch 19 `val_mos=3.4942`, `model_epoch34.onnx` Epoch 34 `val_mel=0.4194`, `config.json`, `tokens.txt`, `espeak-ng-data.tar.bz2`)

## Repository Structure
- `app/` — Native Android Jetpack Compose app (`PdfRenderer`, Room FTS5 BM25 RAG, `llamacpp-kotlin`, offline voice control & TTS)
- [ARCHITECTURE.md](ARCHITECTURE.md) — 6 GB RAM systems budget, concurrency lanes, and prompt contract
- `training/` — End-to-end Google Colab training pipelines:
  - `training/04_v5_mixed_en_ta_upgrade_colab.ipynb` — Selective mixed Tamil+English distillation & SFT
  - `training/03_train_tamil_piper_tts_colab.ipynb` — Piper VITS Tamil TTS training & Android Sherpa-ONNX export
  - `training/tamil_clitic_tts_normalizer.py` — Tamil-English morphophonemic clitic-attachment & stress-reduction normalizer (`section ல` → `sectionல`, `chloroplast க்கும்` → `chloroplastக்கும்`)
  - `training/tn_voice_recorder.html` — Offline browser voice recorder for custom dialect prompts
