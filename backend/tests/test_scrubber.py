"""Pengujian unit untuk penyaring PII deterministik (akurasi penyamaran + latensi <1 ms)."""

from __future__ import annotations

import time
import unittest

from scrubber import scrub_agent_inputs, scrub_text, scrub_title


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
        twenty = "Kode 12345678901234567890"
        self.assertEqual(scrub_text(twenty), twenty)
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

    def test_masks_display_name_and_preserves_indonesian_financial_words(self) -> None:
        raw = "Transfer ke Budi Santoso untuk bayar sewa kos dan makan kopi bersama budi"
        self.assertEqual(
            scrub_text(raw, username="budis99", display_name="Budi Santoso"),
            "Transfer ke [NAME] untuk bayar sewa kos dan makan kopi bersama [NAME]",
        )
        # Nama yang mengandung kata finansial umum tidak boleh ikut menyamarkan judul transaksi.
        title = "Target dana tabungan liburan jepang dan bayar listrik"
        self.assertEqual(
            scrub_title(title, username="dana_user", display_name="Raka Dana"),
            title,
        )
        # Jika username berada di dalam display_name lengkap, nama lengkap diprioritaskan menjadi [NAME].
        self.assertEqual(
            scrub_text("Milik Budi Santoso oleh budi", username="budi", display_name="Budi Santoso"),
            "Milik [NAME] oleh [USERNAME]",
        )

    def test_scrub_title_masks_embedded_pii(self) -> None:
        title = "Sewa kos WA 0812-3456-7890 rekening 123456789012 a/n Rina Wijaya"
        self.assertEqual(
            scrub_title(title, username="rina_w", display_name="Rina Wijaya"),
            "Sewa kos WA [PHONE] rekening [ACCOUNT] a/n [NAME]",
        )

    def test_email_takes_precedence_over_username(self) -> None:
        raw = "Hubungi ager@gmail.com oleh ager"
        self.assertEqual(scrub_text(raw, username="ager"), "Hubungi [EMAIL] oleh [USERNAME]")

    def test_scrub_agent_inputs_handles_optional_constraint_and_display_name(self) -> None:
        goal, constraint = scrub_agent_inputs(
            "Saya ager (Budi Santoso) mau beli Rp200.000, WA 081234567890",
            None,
            username="ager",
            display_name="Budi Santoso",
        )
        self.assertEqual(goal, "Saya [USERNAME] ([NAME]) mau beli Rp200.000, WA [PHONE]")
        self.assertIsNone(constraint)

        goal2, constraint2 = scrub_agent_inputs(
            "Cek pembelian Rp200.000",
            "Transfer ke 1234567890123456 atau ager@example.com dari Budi",
            username="ager",
            display_name="Budi Santoso",
        )
        self.assertEqual(goal2, "Cek pembelian Rp200.000")
        self.assertEqual(constraint2, "Transfer ke [ACCOUNT] atau [EMAIL] dari [NAME]")

    def test_under_one_millisecond_average_latency(self) -> None:
        sample = (
            "Saya demo_f01 Budi Santoso (demo_f01@gmail.com, +62 812-3456-7890) mau beli barang Rp200.000 "
            "dan bayar sewa Rp350.000 pakai kartu 4111-1111-1111-1111 NIK 3201234567890001."
        )
        scrub_text(sample, username="demo_f01", display_name="Budi Santoso")
        iterations = 1000
        start = time.perf_counter()
        for _ in range(iterations):
            scrub_text(sample, username="demo_f01", display_name="Budi Santoso")
        avg_ms = (time.perf_counter() - start) * 1000 / iterations
        self.assertLess(avg_ms, 1.0, f"Average scrub latency {avg_ms:.4f} ms exceeded 1 ms")


if __name__ == "__main__":
    unittest.main()
