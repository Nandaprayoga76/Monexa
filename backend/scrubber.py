"""Penyaring PII deterministik berbasis regex (<1 ms, tanpa Presidio).

Menyamarkan email, nomor ponsel Indonesia (+62/628/08...), nomor rekening/NIK/kartu
10-19 digit, username, dan nama tampilan pengguna pada teks bebas maupun judul item
sebelum dikirim ke agen AI.
"""

from __future__ import annotations

import re

EMAIL_RE = re.compile(r"(?i)\b[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}\b")

# Nomor ponsel Indonesia: +62 8..., 628..., atau 08... dengan spasi/tanda hubung/titik opsional.
ID_PHONE_RE = re.compile(
    r"(?<!\d)(?:\+62[\s.-]?|(?<!\+)62(?=\s*8)|0)8(?:[\s.-]?\d){7,13}(?!\d)"
)

# Kandidat deret angka dengan spasi/tanda hubung opsional (difilter ke 10-19 digit di callback).
# Menghindari pencocokan nominal Rupiah berformat titik seperti "Rp10.000.000.000".
ACCOUNT_CANDIDATE_RE = re.compile(r"(?<![A-Za-z0-9])\d(?:[ -]?\d){9,22}(?![A-Za-z0-9])")

NAME_TOKEN_RE = re.compile(r"[A-Za-zÀ-ÖØ-öø-ÿ]{3,}")

SAFE_FINANCIAL_WORDS = frozenset({
    "bayar",
    "makan",
    "sewa",
    "kopi",
    "tagihan",
    "dana",
    "target",
    "tabungan",
    "buku",
    "belanja",
    "honor",
    "gaji",
    "uang",
    "hari",
    "besok",
    "lusa",
    "minggu",
    "bulan",
    "tahun",
    "kos",
    "kost",
    "listrik",
    "internet",
    "ojek",
    "transport",
    "laptop",
    "kamera",
    "liburan",
    "jepang",
    "darurat",
})

_PLACEHOLDER_WORDS = frozenset({"email", "phone", "account", "username", "name"})


def _mask_phone(match: re.Match[str]) -> str:
    text = match.group(0)
    digits = "".join(c for c in text if c.isdigit())
    # Awalan +62/62 menambah 1 digit dibanding awalan 0 (nomor nasional 08... panjangnya 10-14 digit).
    if digits.startswith("62"):
        valid = 11 <= len(digits) <= 15
    else:
        valid = 10 <= len(digits) <= 14
    return "[PHONE]" if valid else text


def _mask_account(match: re.Match[str]) -> str:
    text = match.group(0)
    start = match.start()
    prefix = match.string[max(0, start - 3) : start].lower()
    if prefix.endswith("rp") or prefix.endswith("rp "):
        return text
    digit_count = sum(1 for c in text if c.isdigit())
    return "[ACCOUNT]" if 10 <= digit_count <= 19 else text


def _compile_word_pattern(terms: list[str]) -> re.Pattern[str]:
    ordered = sorted(terms, key=len, reverse=True)
    joined = "|".join(re.escape(t) for t in ordered)
    return re.compile(rf"(?<![A-Za-z0-9_\[])(?:{joined})(?![A-Za-z0-9_\]])", re.IGNORECASE)


def scrub_text(
    text: str,
    username: str | None = None,
    display_name: str | None = None,
) -> str:
    """Samarkan PII terstruktur dan identitas pengguna tanpa merusak nominal Rupiah atau tanggal ISO."""
    if not text:
        return text

    # Urutan penting: email -> telepon -> rekening/NIK/kartu -> nama lengkap -> username -> token nama.
    cleaned = EMAIL_RE.sub("[EMAIL]", text)
    cleaned = ID_PHONE_RE.sub(_mask_phone, cleaned)
    cleaned = ACCOUNT_CANDIDATE_RE.sub(_mask_account, cleaned)

    clean_username = username.strip() if username else ""
    clean_display = " ".join(display_name.split()) if display_name else ""

    if clean_display:
        display_lower = clean_display.lower()
        is_single_safe_word = (
            " " not in clean_display
            and (display_lower in SAFE_FINANCIAL_WORDS or display_lower in _PLACEHOLDER_WORDS)
        )
        # Jika nama tampilan identik dengan username, prioritaskan label [USERNAME].
        if not is_single_safe_word and display_lower != clean_username.lower():
            cleaned = _compile_word_pattern([clean_display]).sub("[NAME]", cleaned)

    if clean_username:
        cleaned = _compile_word_pattern([clean_username]).sub("[USERNAME]", cleaned)

    if clean_display:
        username_lower = clean_username.lower()
        token_set: set[str] = set()
        for tok in NAME_TOKEN_RE.findall(clean_display):
            tok_lower = tok.lower()
            if (
                tok_lower in SAFE_FINANCIAL_WORDS
                or tok_lower in _PLACEHOLDER_WORDS
                or tok_lower == username_lower
            ):
                continue
            token_set.add(tok)
        if token_set:
            cleaned = _compile_word_pattern(list(token_set)).sub("[NAME]", cleaned)

    return cleaned


def scrub_title(
    title: str,
    username: str | None = None,
    display_name: str | None = None,
) -> str:
    """Samarkan PII di dalam judul transaksi, agenda, atau target sebelum masuk konteks LLM."""
    return scrub_text(title, username=username, display_name=display_name)


def scrub_agent_inputs(
    goal_text: str,
    user_constraint: str | None = None,
    username: str | None = None,
    display_name: str | None = None,
) -> tuple[str, str | None]:
    scrubbed_goal = scrub_text(goal_text, username=username, display_name=display_name)
    scrubbed_constraint = (
        scrub_text(user_constraint, username=username, display_name=display_name)
        if user_constraint is not None
        else None
    )
    return scrubbed_goal, scrubbed_constraint
