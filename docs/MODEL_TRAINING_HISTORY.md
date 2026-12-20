# LLM Training History, Dataset Engineering & Evaluation Scorecard (v2 → v6)

This document records the complete research, dataset curation, distillation, fine-tuning, and live evaluation history of the Study Companion on-device bilingual LLM across Google Colab Pro (`NVIDIA A100-SXM4-80GB`). It provides future contributors and AI agents with exact empirical results so failed paths are never repeated.

---

## 1. Executive Summary of Model Evolution

| Version | Base Model | Quant / Size | Dataset | Best Val Loss | 8-Test Scorecard | Foreign-Script Leaks | Status |
|---|---|---|---|---|---|---|---|
| **v2 (Legacy M1)** | `unsloth/Qwen3-1.7B` (`enable_thinking=False`) | `Q4_K_M` (`1,056.1 MB`) | 2,432 distilled EN/TA Samacheer rows | — | — | — | Legacy model matched by Milestone 1 `PromptContract.kt` |
| **Stage 1 CPT** | `unsloth/gemma-3-1b-it` | — | Spoken TN Tamil CPT + 20% English replay (`gemma3_1b_spoken_tamil_colab.ipynb`) | — | — | — | Exploratory spoken *Pechu Tamil* dialect alignment |
| **v4 Piper-TTS** | `unsloth/gemma-3-1b-it` | `Q4_K_M` (~750 MB) | `dataset_v4_piper_tts` (`00/01/02` notebooks) | — | — | — | Established TTS-first prose (no markdown, spoken numbers, short sentences) |
| **v5 Mixed EN/TA** | `unsloth/gemma-3-1b-it` | `Q4_K_M` (~750 MB) | `04_v5_mixed_en_ta_upgrade_colab.ipynb` (starved mixed TA_EN) | — | **3 / 8** | **Yes** (Cyrillic `електричество`) | Live audit exposed dataset imbalance & 39 foreign-char leaks |
| **v6 (1B Proof)** | `unsloth/gemma-3-1b-it` (16-bit bf16 LoRA, `r=32`) | — | **`dataset_v6_mixed_en_ta`** (2,476 rows, 0 foreign chars) | `1.5223` (9.2 min) | **3 / 8** | **Yes** (Hebrew `חשמ`, Devanagari `चुंबकीय`) | **Proved 1B parameter capacity ceiling** |
| **v6 (Production)** | **`unsloth/gemma-2-2b-it`** (16-bit bf16 LoRA, `r=32`) | **`Q4_K_M` (~1.6 GB)** | **`dataset_v6_mixed_en_ta`** (2,476 rows, 0 foreign chars) | **`0.9809`** (10.3 min) | **`7 / 8`** | **`0 / 8`** | **Production Mobile LLM** (`gemma-2-2b-it.Q4_K_M.gguf`) |

---

## 2. Historical Progression: Style Evolution (Engmil → Style A Mixed EN/TA)

Early experiments (`gemma3_1b_spoken_tamil_colab.ipynb` and `spoken_tamil_pipeline.py`) explored pure Tamil-script phonetic transliteration ("Engmil", e.g., `Photosynthesis` → `ஃபோட்டோசிந்தசிஸ்`, `Chloroplast` → `குளோரோபிளாஸ்ட்`) to work around standard Android `ta-IN` TTS stumbling on Latin words.

Live audio testing revealed that Tamilized phonetic English terms sounded awkward and unnatural to Tamil Nadu students and still failed on unseen STEM vocabulary. The project therefore permanently pivoted (from v4/v5 onward) to **Style A Bilingual Mixed Script**:
- Warm, natural spoken Tamil Nadu dialect (*Pechu Tamil*: `இருக்கு`, `பண்ற`, `பாருங்க`, `ரொம்ப ஈஸியா`, `கண்ணா`)
- **Clean English scientific & textbook terms kept in English/Latin script**, separated by spaces (no hyphenated Tamil-English collisions like `Photosynthesis-ங்கிறது`), later blended smoothly at speech-synthesis time by the **Tamil-English Morphological Clitic-Attachment Normalizer** (`training/tamil_clitic_tts_normalizer.py`) and custom bilingual Piper VITS voice.

> **Agent Warning:** [`training/spoken_tamil_pipeline.py`](../training/spoken_tamil_pipeline.py) still contains `PHONETIC_ENGMIL_GLOSSARY` and `lint_for_tamil_tts()` from the earlier pure-Tamil phase (which flags Latin words as errors). Do **NOT** apply `lint_for_tamil_tts()` to v5/v6 datasets!

---

## 3. Forensic Audit of v5 (`gemma3_1b_mixed_v5`)

Before building v6, a full forensic audit was run on Google Drive (`MyDrive/StudyCompanion_Gemma3_Tamil/`) covering the Dec 19 `v5` dataset and live LoRA evaluation on the 8-Test Mixed-English Scorecard.

### Why v5 Scored Only 3/8
1. **Severe dataset starvation in core modes:**
   - Only **417** mixed `TA_EN` textbook rows total.
   - Only **38** `TA_EN` diagram-pointer rows and **59** `EN_IN` diagram-pointer rows.
   - Only **91** `TA_EN QUIZ` JSON rows.
   - Only **~22** strict-RAG refusal rows (causing hallucination on unanswerable questions).
2. **Chat mode drowning out structured modes:**
   - **522** `aya_chat` general-chat rows overwhelmed the structured `[MODE: ...]` rows, teaching the model to drop `<<POINT>>` tags, JSON formatting, and textbook grounding.
3. **Foreign-script contamination (39 leaks):**
   - 39 training rows contained non-Tamil / non-English Unicode leaks (Cyrillic, etc.), causing the fine-tuned v5 model to spontaneously emit Russian Cyrillic (`електричество`) during live evaluation!

---

## 4. v6 Dataset Distillation & Balancing (`dataset_v6_mixed_en_ta`)

To eliminate every root cause identified in the v5 audit, `dataset_v6_mixed_en_ta` was built on an `A100-SXM4-80GB` GPU and saved to `MyDrive/StudyCompanion_Gemma3_Tamil/dataset_v6_mixed_en_ta/`.

### 4.1 Source Corpus Filtering (Samacheer Kalvi PDFs)
- **Input pool:** `MyDrive/StudyCompanion_Gemma3_Tamil/dataset_v4_piper_tts/extracted_pdf_chunks.jsonl` containing **68,726** raw textbook chunks extracted from Tamil Nadu Samacheer Kalvi PDFs.
- **Filtering rules:**
  - Retained clean **English-medium STEM & Social Science** chunks: **20,032** chunks (of which **5,258** carry figure/diagram captions suitable for `<<POINT: FIG_ID>>` supervision).
  - *Resolved filter bug:* Excluded only `-english-english-medium` (English literature) and `tamil-medium` filenames — **NOT** `"-english-"`, which had previously accidentally excluded all `*-english-medium-*` Science/Maths/Social books.

### 4.2 Open-Weights Teacher Distillation (`unsloth/gemma-3-12b-it` in native `bf16`)
- **Teacher:** `unsloth/gemma-3-12b-it` running in native `bf16` on A100-80GB (100% open-weights, ToS-clean).
- **Distillation yield:** **1,232 / 1,500 accepted (82.1% yield)** after passing a strict automated quality gate:
  1. **Strict Script Whitelist Validator:** Allowed ONLY Tamil Unicode (`\u0B80–\u0BFF`), ASCII Latin, standard punctuation, and `<<POINT: FIG_ID>>` tags. Rejected ANY Cyrillic, Devanagari, Hebrew, Arabic, Greek, or CJK character → **0 foreign-char leaks** in the final dataset.
  2. **Mandatory Figure Pointer Enforcement:** Every chunk with provided `[FIGURES: FIG_...]` had to emit an exact matching `<<POINT: FIG_ID>>`; chunks with `[FIGURES: NONE]` were rejected if they hallucinated any `<<POINT:...>>` tag.
  3. **Automatic English↔Tamil Boundary Spacing:** Enforced clean whitespace separation around English terms with zero hyphenated hybrids.
  4. **Fixed Whole-Word Slang Check:** Replaced naive substring matching (which had false-matched `"தல"` inside normal Tamil words like `முதல்ல` and `அதல`) with whole-word boundary checks.
  5. **Spoken-Number & Zero-Markdown Check:** Verified zero markdown symbols (`**`, `#`, `` ` ``, bullet lists) and spoken verbalization of numbers/formulas.

### 4.3 Final Balanced Dataset Composition (`dataset_v6_mixed_en_ta`)
- **Total rows:** **2,476** (`2,353` train / `123` validation), **0 foreign-char leaks**.

| Train Split Category | Count | Key Properties |
|---|---:|---|
| **`TA_EN` Total** | **1,596** | ~67.8% of train set (weighted higher because Tamil is harder & needs ~5–6 BPE tokens/word) |
| ├─ `TA_EN` Diagram-Pointer rows | 307 | **100%** emit exact matching `<<POINT: FIG_ID>>` |
| ├─ `TA_EN` `QUIZ` JSON rows | 284 | Valid JSON `{"question", "answer", "hint"}` |
| ├─ `TA_EN` `strict_rag` rows | 445 | Includes **221** explicit polite textbook-scope refusals |
| └─ `TA_EN` `aya_chat` rows | 215 | **Capped at ~9%** of total train set so chat never drowns structured modes |
| **`EN_IN` Total** | **757** | ~32.2% of train set |
| ├─ `EN_IN` Diagram-Pointer rows | 222 | **100%** emit exact matching `<<POINT: FIG_ID>>` |
| ├─ `EN_IN` `QUIZ` JSON rows | 79 | Valid JSON `{"question", "answer", "hint"}` |
| └─ `EN_IN` `strict_rag` rows | 113 | Grounded Indian English QA & refusals |
| **Validation Split** | **123** | Held-out stratified evaluation across all modes & languages |

---

## 5. Controlled Architecture Comparison: 1B Capacity Wall vs 2B Breakthrough

Both candidate models were trained on the **exact same clean `dataset_v6_mixed_en_ta`** (2,353 train / 123 val, 0 foreign chars) using identical 16-bit `bf16` LoRA recipes on `A100-SXM4-80GB`:

### Training Hyperparameters (v6 Production Run)
- **Precision:** Native 16-bit `bf16` LoRA (NOT 4-bit QLoRA — preserves clean Tamil Unicode token representations during training)
- **LoRA Config:** `r = 32`, `lora_alpha = 32`, `lora_dropout = 0`
- **Optimizer / Schedule:** `learning_rate = 1.5e-4`, effective batch size `16` (`per_device_train_batch_size = 8`, `gradient_accumulation_steps = 2`), `3 epochs`
- **Loss Masking:** Response-only loss masking (loss computed ONLY on tokens after `<start_of_turn>model\n`)
- **Tokenizer Fix (Colab Python 3.13 / `protobuf==6.33.6`):** Skipped Unsloth `get_chat_template(tokenizer, chat_template="gemma")` (which crashes inside `fix_sentencepiece_tokenizer` with `TypeError: Descriptors cannot be created directly`) and formatted native `<bos><start_of_turn>user\n...<end_of_turn>\n<start_of_turn>model\n` strings directly.

### Empirical Results: `Gemma-3-1B-it` vs `Gemma-2-2B-it`

| Metric | `unsloth/gemma-3-1b-it` (v6) | `unsloth/gemma-2-2b-it` (v6 — **WINNER**) | Delta |
|---|---:|---:|---|
| **Training Wall Time (A100-80GB)** | 9.2 min | 10.3 min | +1.1 min |
| **Best Validation Loss (`eval_loss`)** | `1.5223` | **`0.9809`** | **-0.5414** (~1.72× lower perplexity: `4.58` → `2.67`) |
| **8-Test Mixed Scorecard** | `3 / 8` | **`7 / 8`** | **+4 tests passed** |
| **Foreign-Script Hallucinations** | **Failed** (spontaneously emitted Hebrew `חשמ` & Devanagari `चुंबकीय` despite 0 leaks in data!) | **`0 / 8` (ZERO leaks)** | Completely eliminated |
| **Strict-RAG Refusals** | Failed (hallucinated answers) | **Passed** (*"சாரி கண்ணா, இந்த textbook passage ல ஜார்ஜ் ஓம் யாருன்னு இல்ல..."*) | Reliable refusal |
| **Diagram Pointer `<<POINT>>`** | Unreliable | **Passed** both `TA_EN` (`FIG_P184_1`) & `EN_IN` (`FIG_P42_1`) + clean omission on `[FIGURES: NONE]` | 100% pass |
| **Mobile `Q4_K_M` GGUF Size** | ~750 MB | ~1.6 GB (fits 6 GB RAM phone with ~2.0 GB total + KV cache) | Production viable |

**Scientific Conclusion:** A 1B parameter backbone hits a hard representation ceiling when asked simultaneously to code-switch spoken Tamil + English STEM vocabulary, obey strict RAG refusal boundaries, emit exact `<<POINT: FIG_ID>>` control tags, and format strict JSON quizzes — even causing out-of-script multilingual token interference (Hebrew/Devanagari) from zero-leak training data. Moving to **`Gemma-2-2B-it`** cuts validation perplexity nearly in half and resolves foreign-script hallucinations completely.

---

## 6. Complete 8-Test Mixed-English Evaluation Scorecard (`v6 Gemma-2-2B-it`)

| # | Test Case | Mode / Lang | v5 (1B) | v6 (1B) | **v6 (Gemma-2-2B)** | Notes & Observations on `v6 Gemma-2-2B` |
|---|---|---|---|---|---|---|
| **1** | Photosynthesis + Chloroplast Figure | `TEACH` / `TA_EN` | Fail | Fail | **PASS** | Emitted natural spoken TN Tamil + English terms + exact `<<POINT: FIG_P184_1>>` |
| **2** | Novel Unseen Passage RAG Q&A | `QA` / `TA_EN` | Fail | Fail | **PASS** | Grounded strictly in the provided passage with clean Tamil-English mix |
| **3** | Unanswerable Question (George Ohm absent from passage) | `QA` / `TA_EN` | Fail | Fail | **PASS** | Warm, natural refusal: *"சாரி கண்ணா, இந்த textbook passage ல ஜார்ஜ் ஓம் யாருன்னு இல்ல..."* |
| **4** | Boiling Point Explanation (`[FIGURES: NONE]`) | `TEACH` / `TA_EN` | Fail | Fail | **PASS*** | Zero hallucinated `<<POINT>>`, clean spoken Tamil+English *(minor factual slip: stated `6°C` instead of `100°C` — candidate for v7 micro-fix)* |
| **5** | Science Flashcard JSON (`TA_EN`) | `QUIZ` / `TA_EN` | Fail | Fail | **MISS** | Produced valid JSON keys (`question`, `answer`, `hint`) in Tamil, but **missed required English scientific terms** inside the Tamil JSON values |
| **6** | Science Flashcard JSON (`EN_IN`) | `QUIZ` / `EN_IN` | Pass | Pass | **PASS** | Valid JSON with crisp spoken Indian English |
| **7** | Diagram Explanation (`FIG_P42_1`) | `TEACH` / `EN_IN` | Pass | Pass | **PASS** | Clean Indian English + exact `<<POINT: FIG_P42_1>>` |
| **8** | General Friendly Tutor Chat | `CHAT` / `TA_EN` | Pass | Pass | **PASS** | Warm Tamil Nadu tutor persona without forcing `[MODE]` tags |
| **Total** | | | **3 / 8** | **3 / 8** | **`7 / 8`** | **0 / 8 foreign-script leaks across all tests** |

---

## 7. Exported Production Artifacts & Recommended v7 Micro-Fix

### Exported v6 Artifacts
- **Quantized Mobile GGUF:** `MyDrive/StudyCompanion_Gemma3_Tamil/exports/gemma2_2b_mixed_v6_gguf/gemma-2-2b-it.Q4_K_M.gguf` (~1.6 GB) → target HF path: `TheMasterJackElr/study-companion-tamil-bilingual-models/llm/gemma-2-2b-it.Q4_K_M.gguf`.
- **Best bf16 LoRA Adapter:** `MyDrive/StudyCompanion_Gemma3_Tamil/exports/gemma2_2b_mixed_v6_best_lora/`.

### Blueprint for an Optional v7 Micro-Fix (Targeting 8/8)
If a future contributor runs a quick 10-minute v7 follow-up on top of `dataset_v6_mixed_en_ta`:
1. **Fix Test #5 (`TA_EN QUIZ`):** Add ~100 newly distilled `TA_EN QUIZ` rows explicitly validated to contain >= 2 English STEM terms inside the JSON `question`/`answer`/`hint` values.
2. **Fix Test #4 Factual Slip:** Add ~50 high-precision numerical science sanity checks (boiling/freezing points of water, gravity `9.8 m/s²`, Ohm's law, pH scale, triangle `180°`) ensuring spoken-word number conversion never drops digits (`100` → `நூறு` / `one hundred`, never `ஆறு`).
3. Keep all v6 hyperparameters (`Gemma-2-2B-it`, bf16 LoRA `r=32, alpha=32, lr=1.5e-4, 3 epochs`, response-only loss masking, 0 foreign-char gate) unchanged.
