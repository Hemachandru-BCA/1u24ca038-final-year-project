"""
Spoken Tamil Nadu Dialect ("Pechu Tamil" + Phonetic Tamil-English / "Engmil")
Data Cleaning, Colloquial Scoring, TTS Linting, and Distillation Helpers.

Designed for Stage 1 training of Gemma-3-1B-it on Google Colab Pro,
targeting crystal-clear offline Android `ta-IN` Text-to-Speech output.
"""

from __future__ import annotations

import json
import re
import unicodedata
from dataclasses import dataclass
from pathlib import Path
from typing import Iterable, List, Dict, Tuple

# ---------------------------------------------------------------------------
# 1. Tamil Unicode Cleaning & InDesign Artifact Fixes
# ---------------------------------------------------------------------------

_SPLIT_VOWEL_RE = re.compile(r"([\u0BCA\u0BCB\u0BCC])[\uFFFD\sI|l]*\1")
_DUP_COMBINING_RE = re.compile(r"([\u0BBE-\u0BCD\u0BD7])\1+")
_URL_RE = re.compile(r"https?://\S+|www\.\S+", re.IGNORECASE)
_TIMESTAMP_RE = re.compile(r"\b\d{1,2}:\d{2}(?::\d{2})?\b")
_MARKDOWN_RE = re.compile(r"(\*\*|__|##+|```|`|\* |\-\s+)")
_MULTI_SPACE_RE = re.compile(r"[ \t]{2,}")
_MULTI_NEWLINE_RE = re.compile(r"\n{3,}")
_TAMIL_CHAR_RE = re.compile(r"[\u0B80-\u0BFF]")
_LATIN_WORD_RE = re.compile(r"\b[A-Za-z]{2,}\b")
_POINTER_TAG_RE = re.compile(r"<<POINT:\s*FIG_[A-Za-z0-9_]+\s*>>")

# Spoken TN Tamil (Pechu Tamil) high-signal markers
COLLOQUIAL_MARKERS = [
    "இருக்கு", "இருக்குது", "இருந்தது", "இருக்கேன்", "இருப்பாங்க",
    "பண்ற", "பண்ணி", "பண்ணு", "பண்ணலாம்", "பண்ணுவாங்க", "பண்ணினா",
    "சொல்லணும்னா", "சொல்ற", "சொல்லுங்க", "சொன்னா",
    "பாருங்க", "பார்த்தா", "பாத்தீங்கன்னா", "பாக்கலாம்",
    "நம்ம", "உங்களுக்கு", "நமக்கு", "அவங்க", "இவங்க",
    "என்னன்னா", "அதுக்கு", "இதுக்கு", "அதனால", "இதனால",
    "புரியுதா", "புரிஞ்சுதா", "தெரியுமா", "தெரியும்ல",
    "ரொம்ப", "கொஞ்சம்", "அப்புறம்", "இப்போ", "அப்போ",
    "மாதிரி", "மாரி", "வச்சு", "வச்சிருக்க", "எடுத்துக்கலாம்",
    "போகும்", "வரும்", "ஆகும்ல", "இல்லையா", "தானே", "ங்கிறது",
    "ஈஸியா", "சிம்பிளா", "எக்ஸாம்பிள்", "பேசிக்கலி",
]

# Stiff formal / literary Tamil (Senthamizh / news / legal) markers
LITERARY_MARKERS = [
    "உள்ளது", "உள்ளன", "செய்கிறது", "செய்யப்படுகிறது", "என்பதாகும்",
    "ஆகியவை", "மேலும்", "எனினும்", "ஆயினும்", "குறிப்பிடத்தக்கது",
    "தெரிவிக்கப்பட்டுள்ளது", "வழங்கப்படுகிறது", "அமைந்துள்ளது",
    "எனத் தெரிவிக்கப்பட்டது", "சட்டப்பிரிவு", "அரசாணை",
    "மாண்புமிகு", "திருமதி", "செய்தியாளர்",
]

# Reference Phonetic Tamil-English ("Engmil") pronunciation dictionary
# Uses Grantha letters (ஃப, ஸ, ஷ, ஜ, ஹ) so Android `ta-IN` TTS speaks crisp English loanwords
PHONETIC_ENGMIL_GLOSSARY: Dict[str, str] = {
    "Photosynthesis": "ஃபோட்டோசிந்தசிஸ்",
    "Chloroplast": "குளோரோபிளாஸ்ட்",
    "Chlorophyll": "குளோரோஃபில்",
    "Oxygen": "ஆக்ஸிஜன்",
    "Carbon dioxide": "கார்பன் டை ஆக்சைடு",
    "Hydrogen": "ஹைட்ரஜன்",
    "Glucose": "குளுக்கோஸ்",
    "ATP": "ஏ.டி.பி.",
    "DNA": "டி.என்.ஏ.",
    "Force": "ஃபோர்ஸ்",
    "Gravity": "கிராவிட்டி",
    "Friction": "ஃபிரிக்ஷன்",
    "Inertia": "இனர்ஷியா",
    "Acceleration": "ஆக்ஸிலரேஷன்",
    "Voltage": "வோல்டேஜ்",
    "Current": "கரண்ட்",
    "Resistance": "ரெசிஸ்டன்ஸ்",
    "Electron": "எலக்ட்ரான்",
    "Proton": "புரோட்டான்",
    "Molecule": "மாலிக்யூல்",
    "Temperature": "டெம்பரேச்சர்",
    "Pressure": "பிரஷர்",
    "Process": "புராசஸ்",
    "Example": "எக்ஸாம்பிள்",
    "Formula": "ஃபார்முலா",
    "Simple": "சிம்பிள்",
    "Easy": "ஈஸி",
    "Concept": "கான்செப்ட்",
    "Chapter": "சாப்டர்",
    "Exam": "எக்ஸாம்",
}


def clean_tamil_text(text: str) -> str:
    """Normalize Tamil Unicode and strip web/PDF/caption noise."""
    if not text:
        return ""
    text = unicodedata.normalize("NFC", text)
    text = _URL_RE.sub("", text)
    text = _TIMESTAMP_RE.sub("", text)
    text = _SPLIT_VOWEL_RE.sub(r"\1", text)
    text = _DUP_COMBINING_RE.sub(r"\1", text)
    text = text.replace("\uFFFD", "").replace("\u200B", "")
    text = _MULTI_SPACE_RE.sub(" ", text)
    text = _MULTI_NEWLINE_RE.sub("\n\n", text)
    return text.strip()


def tamil_char_ratio(text: str) -> float:
    """Fraction of non-whitespace characters that fall in the Tamil Unicode block."""
    non_ws = [c for c in text if not c.isspace()]
    if not non_ws:
        return 0.0
    tamil_count = sum(1 for c in non_ws if "\u0B80" <= c <= "\u0BFF")
    return tamil_count / len(non_ws)


def colloquial_tn_score(text: str) -> float:
    """
    Returns a score in [-1.0, +1.0]:
      > +0.15 : Natural spoken TN Tamil (Pechu Tamil)
      ~  0.00 : Neutral / mixed
      < -0.15 : Stiff formal / literary Tamil (Senthamizh / news)
    """
    if not text or len(text) < 40:
        return -1.0
    col_hits = sum(text.count(m) for m in COLLOQUIAL_MARKERS)
    lit_hits = sum(text.count(m) for m in LITERARY_MARKERS)
    total = col_hits + lit_hits
    if total == 0:
        return 0.0
    return (col_hits - lit_hits) / total


def is_good_spoken_tamil_passage(
    text: str,
    min_chars: int = 120,
    max_chars: int = 6000,
    min_tamil_ratio: float = 0.65,
    min_colloquial_score: float = 0.05,
) -> bool:
    """Filter predicate for selecting natural spoken TN Tamil passages for CPT."""
    cleaned = clean_tamil_text(text)
    if not (min_chars <= len(cleaned) <= max_chars):
        return False
    if tamil_char_ratio(cleaned) < min_tamil_ratio:
        return False
    if colloquial_tn_score(cleaned) < min_colloquial_score:
        return False
    return True


# ---------------------------------------------------------------------------
# 2. Android `ta-IN` TTS Readiness Linter
# ---------------------------------------------------------------------------

@dataclass
class TtsLintReport:
    ok: bool
    has_markdown: bool
    latin_leaks: List[str]
    tamil_ratio: float
    colloquial_score: float
    max_sentence_words: int
    issues: List[str]


def lint_for_tamil_tts(response: str) -> TtsLintReport:
    """
    Validates that a model output is clean for Android offline `ta-IN` TTS
    using pure Tamil-script phonetic Tanglish ("Engmil").
    """
    body = _POINTER_TAG_RE.sub("", response).strip()
    has_md = bool(_MARKDOWN_RE.search(body))
    latin_leaks = _LATIN_WORD_RE.findall(body)
    t_ratio = tamil_char_ratio(body)
    c_score = colloquial_tn_score(body)

    sentences = [s.strip() for s in re.split(r"[.?!।]+", body) if s.strip()]
    max_words = max((len(s.split()) for s in sentences), default=0)

    issues: List[str] = []
    if has_md:
        issues.append("Contains markdown symbols (must be zero-markdown spoken prose)")
    if latin_leaks:
        issues.append(f"Contains Latin words that may glitch ta-IN TTS: {latin_leaks[:6]}")
    if t_ratio < 0.75:
        issues.append(f"Low Tamil script ratio ({t_ratio:.2f} < 0.75)")
    if c_score < 0.0:
        issues.append(f"Sounds too formal/Senthamizh (colloquial_score={c_score:+.2f})")
    if max_words > 30:
        issues.append(f"Long sentence ({max_words} words) — shorter sentences pause better in TTS")

    return TtsLintReport(
        ok=len(issues) == 0,
        has_markdown=has_md,
        latin_leaks=latin_leaks,
        tamil_ratio=t_ratio,
        colloquial_score=c_score,
        max_sentence_words=max_words,
        issues=issues,
    )


# ---------------------------------------------------------------------------
# 3. Distillation System Prompt (for generating 5k–15k Stage 1B / Stage 2 rows)
# ---------------------------------------------------------------------------

ENGMIL_DISTILLATION_SYSTEM_PROMPT = """
You are an expert Tamil Nadu tutor and voice-script writer.
Convert the given topic or textbook excerpt into a natural spoken conversation
between a Tamil Nadu student and a friendly Tamil anna/akka tutor.

STRICT RULES FOR THE TUTOR'S SPOKEN OUTPUT (Android ta-IN TTS target):
1. Write 100% in Tamil Unicode script — ZERO English/Latin letters in the spoken text.
2. Speak like a real friendly Tamil Nadu person (colloquial Pechu Tamil):
   - Use natural spoken verbs: இருக்கு, பண்றது, பண்ணி, பாருங்க, சொல்லணும்னா, புரியுதா, நம்ம, ரொம்ப, ஈஸியா.
   - NEVER use stiff textbook Senthamizh like உள்ளது, செய்கிறது, என்பதாகும், குறிப்பிடத்தக்கது.
3. For English technical/everyday words that Tamil speakers naturally use, write them
   phonetically in Tamil script using clear Grantha letters (ஃப, ஸ, ஷ, ஜ, ஹ):
   - Force -> ஃபோர்ஸ், Voltage -> வோல்டேஜ், Current -> கரண்ட், Oxygen -> ஆக்ஸிஜன்,
     Chloroplast -> குளோரோபிளாஸ்ட், Photosynthesis -> ஃபோட்டோசிந்தசிஸ்,
     Example -> எக்ஸாம்பிள், Simple -> சிம்பிள், Process -> புராசஸ்.
4. ZERO markdown symbols (no **, *, #, -, numbered lists, or backticks).
5. Keep sentences short and rhythmic (8–18 words per sentence) so TTS breathes naturally.
6. Only include <<POINT: FIG_ID>> if a figure ID was explicitly provided.
""".strip()


def write_jsonl(path: str | Path, rows: Iterable[dict]) -> int:
    count = 0
    with open(path, "w", encoding="utf-8") as f:
        for row in rows:
            f.write(json.dumps(row, ensure_ascii=False) + "\n")
            count += 1
    return count


def inspect_corpus_file(path: str | Path, sample_limit: int = 2000) -> Tuple[int, int, float]:
    """Quick CLI helper to inspect how much of a raw text/JSONL file is spoken TN Tamil."""
    total = 0
    kept = 0
    scores: List[float] = []
    p = Path(path)
    with p.open("r", encoding="utf-8", errors="ignore") as f:
        for line in f:
            if total >= sample_limit:
                break
            line = line.strip()
            if not line:
                continue
            if p.suffix == ".jsonl":
                obj = json.loads(line)
                text = obj.get("text") or obj.get("transcript") or ""
            else:
                text = line
            total += 1
            sc = colloquial_tn_score(text)
            scores.append(sc)
            if is_good_spoken_tamil_passage(text):
                kept += 1
    avg = sum(scores) / len(scores) if scores else 0.0
    return total, kept, avg


if __name__ == "__main__":
    sample = (
        "ஹாய்! ஃபோட்டோசிந்தசிஸ்-ங்கிறது ரொம்ப சிம்பிளான புராசஸ். "
        "பிளான்ட்ஸ் சன்லைட், தண்ணி, கார்பன் டை ஆக்சைடு மூணையும் வச்சு "
        "தனக்கு தேவையான ஃபுட்டை தானே பிரிப்பேர் பண்ணிக்கும். "
        "இது குளோரோபிளாஸ்ட் உள்ளே நடக்கும். ஈஸியா புரிஞ்சுதா?"
    )
    report = lint_for_tamil_tts(sample)
    print("Sample TTS Lint Report:", report)
