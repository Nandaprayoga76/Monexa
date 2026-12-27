"""Unit tests for the deterministic PII scrubber (masking accuracy + <1 ms latency)."""

from __future__ import annotations

import time
import unittest

from scrubber import scrub_agent_inputs, scrub_text


class ScrubberTests(unittest.TestCase):
    def test_masks_emails(self) -> None:
        raw = "Kirim bukti ke adrian.lksm+test@gmail.com atau kutha@example.co.id"
        self.assertEqual(scrub_text(raw), "Kirim bukti ke [EMAIL] atau [EMAIL]")

    def test_masks_indonesian_phones(self) -> None:
        cases = [
            ("Hubungi +62 812-3456-7890", "Hubungi [PHONE]"),
            ("WA +6281234567890 ya", "WA [PHONE] ya"),
            ("Nomor 0812 3456 7890", "Nomor [PHONE]"),
            ("Telp 085712345678", "Telp [PHONE]"),
            ("Kontak 6281398765432", "Kontak [PHONE]"),
        ]
        for raw, expected in cases:
            with self.subTest(raw=raw):
                self.assertEqual(scrub_text(raw), expected)

    def test_masks_account_nik_card_10_to_19_digits(self) -> None:
        cases = [
            ("Rekening 1234567890", "Rekening [ACCOUNT]"),
            ("NIK 3201234567890001", "NIK [ACCOUNT]"),
            ("Kartu 4111-1111-1111-1111", "Kartu [ACCOUNT]"),
            ("VA 8808 1234 5678 9012 345", "VA [ACCOUNT]"),
        ]
        for raw, expected in cases:
            with self.subTest(raw=raw):
                self.assertEqual(scrub_text(raw), expected)

    def test_preserves_rupiah_dates_and_out_of_range_digits(self) -> None:
        raw = "Beli barang Rp200.000 pada 2026-12-27, cadangan Rp100.000, kode 123456789"
        self.assertEqual(scrub_text(raw), raw)
        # 20 digits exceeds the 10-19 digit rule and must not be partially masked.
        twenty = "Kode 12345678901234567890"
        self.assertEqual(scrub_text(twenty), twenty)
        # Currency prefixed with Rp stays intact.
        big_rp = "Target Rp10000000000"
        self.assertEqual(scrub_text(big_rp), big_rp)

    def test_masks_authenticated_username_without_partial_word_hits(self) -> None:
        raw = "Akun demo_f01 dan @DEMO_F01 milik manager ager"
        self.assertEqual(
            scrub_text(raw, username="demo_f01"),
            "Akun [USERNAME] dan @[USERNAME] milik manager ager",
        )
        self.assertEqual(
            scrub_text("manager ager", username="ager"),
            "manager [USERNAME]",
        )

    def test_email_takes_precedence_over_username(self) -> None:
        raw = "Hubungi ager@gmail.com oleh ager"
        self.assertEqual(scrub_text(raw, username="ager"), "Hubungi [EMAIL] oleh [USERNAME]")

    def test_scrub_agent_inputs_handles_optional_constraint(self) -> None:
        goal, constraint = scrub_agent_inputs(
            "Saya ager mau beli Rp200.000, WA 081234567890",
            None,
            username="ager",
        )
        self.assertEqual(goal, "Saya [USERNAME] mau beli Rp200.000, WA [PHONE]")
        self.assertIsNone(constraint)

        goal2, constraint2 = scrub_agent_inputs(
            "Cek pembelian Rp200.000",
            "Transfer ke 1234567890123456 atau ager@example.com",
            username="ager",
        )
        self.assertEqual(goal2, "Cek pembelian Rp200.000")
        self.assertEqual(constraint2, "Transfer ke [ACCOUNT] atau [EMAIL]")

    def test_under_one_millisecond_average_latency(self) -> None:
        sample = (
            "Saya demo_f01 (demo_f01@gmail.com, +62 812-3456-7890) mau beli barang Rp200.000 "
            "dan bayar sewa Rp350.000 pakai kartu 4111-1111-1111-1111 NIK 3201234567890001."
        )
        # Warm-up run
        scrub_text(sample, username="demo_f01")
        iterations = 1000
        start = time.perf_counter()
        for _ in range(iterations):
            scrub_text(sample, username="demo_f01")
        avg_ms = (time.perf_counter() - start) * 1000 / iterations
        self.assertLess(avg_ms, 1.0, f"Average scrub latency {avg_ms:.4f} ms exceeded 1 ms")


if __name__ == "__main__":
    unittest.main()
