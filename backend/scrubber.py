"""Penyaring PII deterministik berbasis regex (<1 ms, tanpa Presidio).

Menyamarkan email, nomor ponsel Indonesia (+62/628/08...), nomor rekening/NIK/kartu
10-19 digit, dan username pengguna terautentikasi pada input teks bebas untuk agen AI.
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


def scrub_text(text: str, username: str | None = None) -> str:
    if not text:
        return text

    # Urutan penting: email -> nomor telepon -> rekening/NIK/kartu -> username.
    cleaned = EMAIL_RE.sub("[EMAIL]", text)
    cleaned = ID_PHONE_RE.sub(_mask_phone, cleaned)
    cleaned = ACCOUNT_CANDIDATE_RE.sub(_mask_account, cleaned)

    if username:
        stripped = username.strip()
        if stripped:
            user_re = re.compile(
                rf"(?<![A-Za-z0-9_]){re.escape(stripped)}(?![A-Za-z0-9_])",
                re.IGNORECASE,
            )
            cleaned = user_re.sub("[USERNAME]", cleaned)

    return cleaned


def scrub_agent_inputs(
    goal_text: str,
    user_constraint: str | None = None,
    username: str | None = None,
) -> tuple[str, str | None]:
    scrubbed_goal = scrub_text(goal_text, username=username)
    scrubbed_constraint = (
        scrub_text(user_constraint, username=username) if user_constraint is not None else None
    )
    return scrubbed_goal, scrubbed_constraint
