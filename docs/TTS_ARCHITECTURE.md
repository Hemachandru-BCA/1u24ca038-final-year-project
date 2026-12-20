# Bilingual Tamil + English TTS Architecture (Piper VITS & Morphophonemic Clitic Blending)

This document specifies the complete offline Text-to-Speech (TTS) architecture for **Study Companion**, covering the current Milestone 1 Android `TextToSpeech` voice lab, the custom single-speaker bilingual **Piper VITS** neural model trained in Stage 1 → Stage 1b, the **Tamil-English Morphological Clitic-Attachment & IPA Stress Normalizer**, and the Android `Sherpa-ONNX` integration checklist.

---

## 1. The Problem: Why Stock Android TTS Fails for Bilingual Tamil-English Tutoring

In Milestone 1, [`SpeechOutputEngine.kt`](../app/src/main/java/com/studycompanion/app/engine/SpeechOutputEngine.kt) implemented three blending strategies on top of Android's built-in offline `TextToSpeech` engine (`ta-IN` and `en-IN`):
1. **`SINGLE_TA` ("Standard `ta-IN`"):** Passes the entire mixed sentence to Android `ta-IN`. Result: smooth Tamil, but heavily distorted/robotic English terms (`Photosynthesis`, `chloroplast`, `Ohm's law`).
2. **`MICRO_PAUSE_TA` ("Pause-Split `ta-IN`"):** Splits Tamil and English runs with `splitTamilAndEnglishRuns()` and injects `45 ms` pauses before English words (`90 ms` between sentences). Result: reduces slurring, still robotic on English.
3. **`DUAL_VOICE_TA_EN` ("Dual-Voice `ta-IN` + `en-IN`"):** Switches locales dynamically per run (`ta-IN` for Tamil, `en-IN` at `0.96x` rate for English). Result: crisp individual words, **but jarring speaker/timbre jumps mid-sentence** because `ta-IN` and `en-IN` are completely different voice actors with different pitch contours and latency pauses.

**Goal:** Synthesize mixed Tamil + English sentences as **one continuous waveform in a single warm Indian male tutor voice**, running 100% offline in **`< 120 MB` RAM** (`~63.5 MB` ONNX model).

---

## 2. Stage 1 Piper VITS (Tamil-Only) & Root-Cause Failure Forensics

Using `OHF-Voice/piper1-gpl` (VITS architecture, 22,050 Hz) on Colab Pro A100:
- **Warm-Start Checkpoint:** `hi_IN-rohan` (Indian male Piper voice transferring clean Indic retroflexes and Indian English IPA).
- **Stage 1 Dataset:** Single male studio speaker from IIT Madras `SPRINGLab/IndicTTS_Tamil` (48 kHz studio audio resampled to 22,050 Hz mono PCM_16).
- **Stage 1 Best Checkpoint:** `epoch=54-val_mel=0.4314.ckpt` (`val_mos = 2.9928`).

### Why Stage 1 Sounded Horrible on Mixed Tamil + English (2 Root Causes)
User audition feedback on Stage 1: *"the english sounds very robotic and mushy, the tamil is smooth but it too gets mushy and blended together with the english between words."*

Forensic investigation uncovered **two separate bugs**:
1. **Critical `espeak-ng` CLI Language-Switch Tag Leak:**
   - Running CLI `espeak-ng -v ta --ipa=2` on mixed Tamil+English emits literal language-switch marker tags `(͡e͡n)` and `(͡t͡a)` around every English phrase.
   - Because individual ASCII letters `e`, `n`, `t`, `a` happen to exist inside Piper's `phoneme_id_map`, passing raw CLI IPA straight into Piper caused the VITS model to **literally speak `"en..."` and `"...ta"` syllables at every English word boundary!**
   - **Verified Fix:** `piper_tts.phonemize_espeak.EspeakPhonemizer('ta')` (C-API) emits clean unified IPA with **zero `(en)/(ta)` tags** and **0 missing phonemes** in `phoneme_id_map`. When using CLI `espeak-ng` (e.g., in standalone tools), ALWAYS strip tags first:
     ```python
     ipa = re.sub(r"\([^)]*\)", "", raw_ipa).replace("\u0361", "").replace("\u200d", "")
     ```
2. **Zero English Acoustic Training Data:**
   - `IndicTTS_Tamil` contains 100% formal Tamil and **zero English training audio**. The decoder had never seen English consonant clusters (`kl`, `pl`, `st`, `kʃ`, `θ`) in the Tamil speaker's voice, causing mushy formant collapse on English terms.

---

## 3. Stage 1b: Single-Speaker Bilingual Dataset via ChatterboxTTS Voice Cloning

### Why `SPRINGLab/IndicTTS-English` Was Rejected
`SPRINGLab/IndicTTS-English` (78 GB) has **no speaker ID column** and mixes 26 different speakers. Mixing multiple speakers into a single-speaker VITS model destroys voice identity and convergence.

### Unified Single-Speaker Cloning Pipeline (Verified Natural by User Audition)
Instead, we synthesized an English dataset **in the exact voice of the `IndicTTS_Tamil` male studio speaker**:
1. **Reference Speaker Prompt:** `ta_studio_00024.wav` — an 8.6-second studio-clean `IndicTTS_Tamil` male clip.
2. **Voice Cloner:** **`ChatterboxTTS`** (`exaggeration = 0.30`, `cfg_weight = 0.6`), parallelized across **4 GPU workers** on A100-80GB.
3. **Combined Unified Dataset (~1,640 clips total):**
   - **1,200** real studio Tamil male clips from `SPRINGLab/IndicTTS_Tamil` (bit-exact duration verified).
   - **~440** voice-cloned English Samacheer Kalvi science/maths/tutoring clips matching the same speaker timbre.
4. **Acoustic Normalization:** Every single clip (both real Tamil and cloned English) was resampled to **22,050 Hz, mono, PCM_16** and loudness-matched to **`-20 dBFS`** so there is zero volume or room-tone discontinuity between Tamil and English words.

---

## 4. Stage 1b Piper VITS Training Results & Checkpoint Selection

Warm-started from Stage 1 (`epoch=54-val_mel=0.4314.ckpt`, `val_mos = 2.9928`) and fine-tuned for **35 epochs** (`batch_size = 32`, `TORCH_FORCE_NO_WEIGHTS_ONLY_LOAD=1`) on the unified bilingual dataset:

| Checkpoint | Export Filename | Size | `val_mel` (Lower = Better) | `val_mos` (Higher = Better) | Acoustic Characteristics |
|---|---|---:|---:|---:|---|
| Stage 1 Baseline (Epoch 54) | *(Tamil-only)* | 63.5 MB | `0.4314` | `2.9928` | Smooth Tamil only; robotic English |
| **Stage 1b Epoch 19** | **`model.onnx`** *(Default)* | **63.5 MB** | `0.4232` | **`3.4942`** (**+0.50 MOS!**) | Warmest natural prosody & timbre; best overall listening comfort |
| **Stage 1b Epoch 34** | **`model_epoch34.onnx`** | **63.5 MB** | **`0.4194`** *(Best spectral fit)* | `3.2347` | Crisper consonant articulation on English STEM words; benefits strongly from clitic blending |

### Tuned Synthesis & Prosody Hyperparameters (Eliminating Monotone / Word-Mushing)
Raw Piper default synthesis (`length_scale = 1.0`, `noise_w = 0.8`) ran too fast on mixed Tamil-English, causing words to blend together monotonously. A/B user listening tests converged on the following tuned inference parameters:

| Parameter | Value | Acoustic Effect |
|---|---:|---|
| `length_scale` | **`1.18`** | ~18% slower, clearer classroom pacing so every Tamil & English syllable resolves cleanly |
| `noise_scale` | **`0.667`** | Balanced expressive pitch variation without metallic artifacts |
| `noise_w` | **`0.85`** | Natural phoneme duration variability (reduces robotic monotone) |
| Clause / comma pause (`,`) | **`140 ms`** silence | Clean breathing pause between clauses (split on commas, synthesize per clause, stitch with 140 ms zero-samples) |
| Sentence pause (`.`, `?`, `!`, `।`) | **`300 ms`** silence | Clear cognitive break between teaching points |

---

## 5. Tamil-English Morphological Clitic-Attachment & IPA Stress Normalizer

### Linguistic Motivation
The v6 LLM intentionally outputs space-separated English terms and Tamil case suffixes (`section ல`, `chloroplast க்கும்`, `sunlight க்கும்`, `passage ல`, `glucose தான்`) to prevent tokenizer fragmentation and hyphen collisions.

However, in authentic spoken Tamil Nadu Tamil, **Tamil case suffixes and particles are agglutinative clitics** — they NEVER stand as independently stressed words! Speaking `section ல` as two separate stressed words (`sˈɛkʃən` + pause + `lˈʌ`) sounds artificial and choppy, whereas a native Tamil speaker fuses them into a single phonological word:
- `section ல` → **`sectionல`** (one primary stress on `sec-`, unstressed `-ல`)
- `chloroplast க்கும் sunlight க்கும்` → **`chloroplastக்கும் sunlightக்கும்`**
- `energy ஆல` → **`energyயால`** (Tamil *udampadumei* `ய்` glide inserted after front-vowel ending `y/i/ee/ea/ey` before a vowel-initial suffix!)

### Reference Implementation ([`training/tamil_clitic_tts_normalizer.py`](../training/tamil_clitic_tts_normalizer.py))

The production normalizer runs in **two stages** before feeding phoneme IDs to Piper VITS:

#### Stage A: `apply_tamil_english_grammar(text)` (Morphophonemic Clitic Fusion)
Matches `\b([A-Za-z][A-Za-z0-9']*)\s+(TAMIL_CLITICS)(?=[\s,.!?]|$)` across 36 common spoken & literary Tamil case suffixes, pluralizers, quotatives, and emphatic particles:
- **Locative / Ablative:** `லிருந்து`, `லயும்`, `லதான்`, `லேயே`, `லேயும்`, `லெ`, `ல`, `இல்`, `இலிருந்து`
- **Dative / Benefactive:** `க்காக`, `க்கான`, `க்கும்`, `க்கு`, `க்கே`
- **Plural + Cases:** `களோட`, `களால`, `களுக்கு`, `களை`, `களும்`, `கள்`
- **Spoken Quotatives / Complementizers:** `ங்கிறது`, `ங்கிற`, `ன்னும்`, `ன்னு`, `ன்னா`, `னு`, `னா`
- **Accusative / Genitive / Instrumental:** `ஐயும்`, `ஐ`, `ஓடது`, `ஓட`, `உடைய`, `ஆலும்`, `ஆல`
- **Emphatic / Additive Particles:** `தான்`, `தானே`, `உம்`, `யும்`, `வும்`, `கூட`

When the English word ends in a front vowel regex `(?:y|i|ee|ea|ey)$` (case-insensitive) AND the Tamil suffix begins with a vowel, the *udampadumei* `ய்` glide table (`VOWEL_INIT_GLIDE_MAP`) automatically applies:
- `ஐ` → `யை`, `ஐயும்` → `யையும்`
- `ஓட` → `யோட`, `ஓடது` → `யோடது`
- `ஆல` → `யால`, `ஆலும்` → `யாலும்`
- `உம்` → `யும்`, `இல்` → `யில்`, `இலிருந்து` → `யிலிருந்து`

#### Stage B: `strip_secondary_word_stress(ipa)` (Phonological-Word Stress Collapse)
Even after text fusion (`sectionல`), `espeak-ng -v ta` detects the Latin→Tamil script transition internally and emits **two primary stress marks** inside the single token (`sˈɛkʃənlˈʌ`).

`strip_secondary_word_stress()` walks the NFD-normalized IPA string and keeps **only the first primary stress mark (`ˈ`)** per whitespace/punctuation-delimited phonological word:
- Before: `sˈɛkʃənlˈʌ` (choppy double stress)
- After:  **`sˈɛkʃənlʌ`** (one smooth, natural Tamil-English phonological word!)

### Verified Worked Example
Running `python3 training/tamil_clitic_tts_normalizer.py`:
```text
IN : இந்த cross section ல நீங்க chloroplast க்கும் sunlight க்கும் தெரிஞ்சுப் பாருங்க.
TXT: இந்த cross sectionல நீங்க chloroplastக்கும் sunlightக்கும் தெரிஞ்சுப் பாருங்க.
IPA: ˈindʌ kɹˈɒs sˈɛkʃənlʌ nˈiːŋɡʌ klˈɔːɹəʊplˌastkkʉm sˈʌnlaɪtkkʉm tˈeɹiɲdʒʉp pˈaːɹʉŋɡʌ
```

---

## 6. Android Deployment & `Sherpa-ONNX` Integration Spec

### Bundle Contents (`ta_IN-tn_tutor-bilingual/`)
Located on Google Drive at `MyDrive/StudyCompanion_Tamil_TTS/android_export/ta_IN-tn_tutor-bilingual/` (target HF path: `tts/ta_IN-tn_tutor-bilingual/`):
- `model.onnx` (`63.5 MB`) — Epoch 19 (`val_mos = 3.4942`, default)
- `model_epoch34.onnx` (`63.5 MB`) — Epoch 34 (`val_mel = 0.4194`, optional alternative)
- `config.json` — Piper VITS audio config (`sample_rate: 22050`, `phoneme_id_map`, `espeak.voice: "ta"`)
- `tokens.txt` — `Sherpa-ONNX` phoneme-to-ID mapping table
- `espeak-ng-data.tar.bz2` — Compiled eSpeak-NG phoneme/lexicon tables

### Kotlin Porting Checklist for Future Agents
1. **Port `training/tamil_clitic_tts_normalizer.py` → `app/src/main/java/com/studycompanion/app/core/TamilCliticNormalizer.kt`:**
   - Keep `TAMIL_CLITICS` ordered longest-first (matching the Python regex alternation order so `லிருந்து` matches before `ல` and `க்கும்` matches before `க்கு`).
   - Run `PromptContract.stripPointerTags()` **first**, then `TamilCliticNormalizer.applyTamilEnglishGrammar()`, then split into sentences (`300 ms` silence) and comma clauses (`140 ms` silence).
2. **Investigate & Resolve Open `sherpa-onnx` Frontend Issue:**
   - **Known issue from Colab:** The Python `sherpa-onnx` wheel raised `phoneme_codepoints is empty, no lexicon, and no frontend available` (returning 0 samples, `sr = 0`) even after adding `phoneme_type=espeak`, `add_blank=0`, `has_espeak=1`, `voice=ta` metadata to `model.onnx`.
   - **Two verified Android integration paths:**
     - **Path A (Android `sherpa-onnx` AAR):** Verify that `espeak-ng-data.tar.bz2` is extracted so `phontab`, `phondata`, `phonindex`, `intonations` live directly at the root of `dataDir` (no double-nested `espeak-ng-data/espeak-ng-data/`), and verify all required Piper ONNX metadata keys (`model_type="vits"`, `comment="piper"`, `voice="ta"`, `has_espeak="1"`, `phoneme_type="espeak"`, `sample_rate="22050"`, `n_speakers="1"`, `add_blank="0"`). Note: `sherpa-onnx`'s internal C++ eSpeak frontend will automatically benefit from Stage A (`applyTamilEnglishGrammar`), though it does not apply Stage B (`stripSecondaryWordStress`) unless patched or bypassed.
     - **Path B (Direct `onnxruntime-android` + eSpeak-NG JNI — 100% Parity):** Mirrors the exact verified Python `onnxruntime` pipeline: run `applyTamilEnglishGrammar()` → `espeak-ng` IPA → strip `(en)/(ta)` + `stripSecondaryWordStress()` → map via `config.json`'s `phoneme_id_map` (inserting `0` pad IDs between phonemes, `1` BOS, `2` EOS) → feed `(input, input_lengths, scales=[noise_scale=0.667, length_scale=1.18, noise_w=0.85])` into `OrtSession` → stream `22,050 Hz` PCM_16 to Android `AudioTrack`.
3. **Maintain Fallback Behind a Clean `TtsBackend` Interface:**
   - Keep the existing Android `TextToSpeech` implementation in [`SpeechOutputEngine.kt`](../app/src/main/java/com/studycompanion/app/engine/SpeechOutputEngine.kt) as a zero-download fallback when the user has not yet downloaded the `63.5 MB` Piper ONNX bundle.
