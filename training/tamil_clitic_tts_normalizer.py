"""Tamil-English Morphological Clitic-Attachment & IPA Stress Normalizer for Piper VITS TTS.

Applies authentic Tamil morphophonemic sandhi rules (*udampadumei* glides + case-clitic fusion)
and single-word primary-stress reduction so English technical terms blend smoothly with Tamil
grammatical suffixes (e.g. `section ல` -> `sectionல`, `chloroplast க்கும்` -> `chloroplastக்கும்`,
`energy ஆல` -> `energyயால`).
"""

import re
import subprocess
import unicodedata

TAMIL_CLITICS = (
    "லிருந்து|லயும்|லதான்|லேயே|லேயும்|லெ|ல|"
    "க்காக|க்கான|க்கும்|க்கு|க்கே|"
    "களோட|களால|களுக்கு|களை|களும்|கள்|"
    "ங்கிறது|ங்கிற|ன்னும்|ன்னு|ன்னா|னு|னா|"
    "ஐயும்|ஐ|ஓடது|ஓட|உடைய|ஆலும்|ஆல|இல்|இலிருந்து|"
    "தான்|தானே|உம்|யும்|வும்|கூட"
)

VOWEL_INIT_GLIDE_MAP = {
    "ஐ": "யை",
    "ஐயும்": "யையும்",
    "ஓட": "யோட",
    "ஓடது": "யோடது",
    "ஆல": "யால",
    "ஆலும்": "யாலும்",
    "உம்": "யும்",
    "இல்": "யில்",
    "இலிருந்து": "யிலிருந்து",
}

_CLITIC_RE = re.compile(
    rf"(\b[A-Za-z][A-Za-z0-9']*)\s+({TAMIL_CLITICS})(?=[\s,.!?]|$)"
)
_FRONT_VOWEL_END_RE = re.compile(r"(?:y|i|ee|ea|ey)$", re.IGNORECASE)


def apply_tamil_english_grammar(text: str) -> str:
    """Fuse standalone Tamil case suffixes/clitics onto preceding English terms."""
    def _fuse(match: re.Match) -> str:
        eng, suf = match.group(1), match.group(2)
        if _FRONT_VOWEL_END_RE.search(eng) and suf in VOWEL_INIT_GLIDE_MAP:
            suf = VOWEL_INIT_GLIDE_MAP[suf]
        return eng + suf

    return _CLITIC_RE.sub(_fuse, text)


def strip_secondary_word_stress(ipa: str) -> str:
    """Keep only the first primary stress mark (ˈ) inside each phonological word."""
    out = []
    seen_primary = False
    for ch in ipa:
        if ch in (" ", ",", ".", "!", "?", ";", ":"):
            seen_primary = False
            out.append(ch)
        elif ch == "ˈ":
            if not seen_primary:
                seen_primary = True
                out.append(ch)
        else:
            out.append(ch)
    return "".join(out)


def text_to_blended_ipa(clause: str, voice: str = "ta") -> str:
    """Convert mixed Tamil+English text into clean Piper VITS IPA with clitic blending."""
    fused = apply_tamil_english_grammar(clause)
    res = subprocess.run(
        ["espeak-ng", "-v", voice, "--ipa=2", "-q", fused],
        capture_output=True,
        text=True,
        check=True,
    )
    # Strip espeak CLI language-switch tags like (͡e͡n) / (͡t͡a) and tie bars
    ipa = re.sub(r"\([^)]*\)", "", res.stdout)
    ipa = ipa.replace("\u0361", "").replace("\u200d", "")
    ipa = unicodedata.normalize("NFD", re.sub(r"\s+", " ", ipa).strip())
    return strip_secondary_word_stress(ipa)


if __name__ == "__main__":
    sample = "இந்த cross section ல நீங்க chloroplast க்கும் sunlight க்கும் தெரிஞ்சுப் பாருங்க."
    print("IN :", sample)
    print("TXT:", apply_tamil_english_grammar(sample))
    print("IPA:", text_to_blended_ipa(sample))
