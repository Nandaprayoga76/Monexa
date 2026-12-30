# Monexa

Asisten perencanaan arus kas personal berbasis **Agent-First** untuk kompetisi **Software Development · Tech League 2026 GDGoC IPB**.

Monexa memisahkan **penalaran AI** dari **aritmetika keuangan dan persistensi**: LLM hanya membantu memahami tujuan dan memilih opsi terverifikasi, seluruh perhitungan Rupiah dilakukan secara deterministik oleh Python (`backend/engine.py`), dan seluruh perubahan status disimpan secara ACID di PostgreSQL dengan persetujuan eksplisit manusia.

---

## Fitur Utama & Batasan Keamanan

- **Proyeksi *Digital Twin* 3 Skenario (Tanpa Probabilitas Palsu):**
  - `conservative`: mengecualikan pemasukan tidak pasti (`income_uncertain`).
  - `scheduled`: memasukkan pemasukan tidak pasti pada tanggal jatuh tempo (`due_date`).
  - `delayed`: menggeser pemasukan tidak pasti sebesar `+7` hari kalender.
  - Horizon valid: `14`, `30`, `60`, atau `90` hari (`Asia/Jakarta`, WIB).
- **Resolusi Konflik Tujuan (256 Kombinasi):** Mengevaluasi hingga `2⁸ = 256` kombinasi penundaan untuk maksimal 8 tujuan fleksibel non-berulang, disilangkan dengan aksi pembelian (*Pertahankan*, *Batasi ke ruang aman*, *Tunda +7h*, *Tunda +14h*), dan memeringkatkan maksimal 3 opsi aman berdasarkan prioritas tujuan (`1–5`) serta penalti penolakan dari `feedback_logs`.
- **Invarian Saldo Aktual:** `actual_balance_rp = opening_rp + Σ(realized_incomes) - Σ(realized_expenses)`. Agenda, pembelian hipotetis, draf AI, dan batas belanja tersimpan (`saved_plans`) tidak pernah mengubah saldo aktual.
- **Kontrol *Human-in-the-Loop*:**
  - *Consent Gate* per analisis (`llm_consent: true`, 2 tombol: **Izinkan Monexa AI** / **Batal**).
  - Tidak ada tool `approve_proposal`, `commit_plan`, atau `modify_balance` pada orkestrator agen.
  - Keputusan hanya dikomit manusia melalui `POST /api/decision` dengan `Idempotency-Key`, row locking `SELECT ... FOR UPDATE`, dan validasi versi (`409 STALE_VERSION`).
- **Privasi 2 Lapis & Anti-Abuse `<1 ms`:**
  1. Allowlist skema PostgreSQL ketat — kolom `username`, `email`, `title`, dan `note` tidak pernah dikirim ke LLM.
  2. Regex scrubber deterministik (`backend/scrubber.py`) menyamarkan email, nomor HP Indonesia (`+62`/`08...`), nomor rekening/NIK/kartu 10–19 digit, dan `username` pada input bebas.
  3. Gerbang ruang lingkup pra-LLM (`backend/core/guardrails.py`) memblokir permintaan pembuatan kode, ekstraksi kredensial/.env/prompt injection, non-goals, dan topik di luar arus kas, ditambah sanitizer pasca-keluaran.
- ***Permanent Non-Goals*:** Tanpa transfer dana nyata, tanpa pembayaran tagihan otomatis, tanpa scraping atau kredensial bank, tanpa nasihat investasi, dan tanpa klaim jaminan imbal hasil.

---

## Arsitektur Sistem & Pengungkapan Transparan AI

```text
Android Native Client (Kotlin · Jetpack Compose · Material 3)
  Retrofit/OkHttp · Kotlinx Serialization · DataStore + Google Tink AEAD
                              │
                              ▼ HTTPS + JSON (Bearer JWT & Idempotency-Key)
Backend Monolith (Django 5.2 LTS · Django Ninja · Gunicorn)
  ├── Auth & Tenant Guard (PyJWT + RefreshToken rotation + 403 isolation)
  ├── Deterministic Cash Engine (backend/engine.py — pure Python integer IDR)
  ├── Scrubber & Guardrails (backend/scrubber.py, backend/core/guardrails.py)
  ├── Agent Orchestrator (backend/core/orchestrator.py, agent_tools.py)
  └── Atomic Decision & Mutation Service (row lock + optimistic version)
        │                                       │
        ▼ psycopg3 / ORM                        ▼ Server-Only API Keys
  PostgreSQL 16+ (ACID, JSONB)        4-Tier LLM Failover Router
```

### Pengungkapan Transparan 4-Tier AI Failover (untuk Juri)

Di sisi backend (`backend/core/llm/registry.py`), orkestrator menggunakan rantai failover 4-tier dengan anggaran waktu bersama **20 detik**, batas **5 giliran tool**, dan *circuit breaker* per `(provider, model)`:

1. **Tier 1 (Primary):** DeepSeek API via format OpenAI-compatible (`deepseek-flash`)
2. **Tier 2 (Secondary):** Google Gemini via SDK resmi `google-genai` (`gemini-3.8-flash`, mode `VALIDATED`)
3. **Tier 3 (Tertiary):** Google Gemini via SDK resmi `google-genai` (`gemini-3.1-flash`, mode `VALIDATED`)
4. **Tier 4 (Fallback Non-AI):** Simulasi lokal deterministik `backend/engine.py` (`mode="local_fallback"`)

> **Abstraksi UI:** Antarmuka Android selalu menampilkan **`Monexa Cloud AI`** tanpa menyebut nama model maupun penyedia di layar pengguna (sesuai `APP_NAME`). Nama model dan SDK diungkapkan secara transparan di README dan Proposal Teknis.

---

## Struktur Repositori

```text
.
├── AGENTS.md           # Konvensi penamaan, arsitektur, dan aturan kontribusi
├── README.md           # Dokumentasi utama, arsitektur, setup & pengujian
├── .env.example        # Template variabel lingkungan (APP_NAME, DB_*, API keys)
├── .gitignore          # Mengecualikan .env, .jks, local.properties, .sql, __pycache__
├── pytest.ini          # Konfigurasi pengujian pytest backend
├── requirements.txt    # Dependensi Python backend
├── fixtures/           # Fixture pengujian kanonis (F01, F02, edge cases)
├── backend/
│   ├── engine.py       # Mesin arus kas deterministik (pure Python stdlib)
│   ├── scrubber.py     # Scrubber PII regex deterministik (<1 ms)
│   ├── config/         # Settings, URLs, WSGI/ASGI Django
│   ├── core/           # Models, API Ninja, schemas, auth, services, llm/, guardrails
│   └── tests/          # Unit test (test_*.py) dan suite integrasi PostgreSQL (api_*_test.py)
└── android/            # Klien Android native (Kotlin + Jetpack Compose + Material 3)
```

---

## Panduan Menjalankan Backend Lokal

### Prasyarat
- Python **3.12+**
- PostgreSQL **16+**

### Langkah Setup
1. Instal dependensi backend:
   ```bash
   pip install -r requirements.txt
   ```
2. Salin `.env.example` menjadi `.env` (jangan pernah commit `.env`):
   ```bash
   cp .env.example .env
   ```
   Isi `DATABASE_URL` (atau `DB_HOST`, `DB_PORT`, `DB_USER`, `DB_PASS`, `DB_NAME`), `DJANGO_SECRET_KEY`, dan `JWT_SECRET_KEY` (wajib acak minimal 32 byte saat `APP_ENV=production`).  
   `DEEPSEEK_API_KEY` dan `GEMINI_API_KEY` bersifat opsional untuk uji lokal — bila kosong, orkestrator otomatis memakai fallback Tier 4 (`engine.py`).
3. Jalankan migrasi dan seed akun demo sintetis (`demo_f01`, `demo_b`):
   ```bash
   python backend/manage.py migrate
   python backend/manage.py seed_demo_users
   ```
4. Jalankan server pengembangan:
   ```bash
   python backend/manage.py runserver 0.0.0.0:8000
   ```
5. Buka dokumentasi kontrak OpenAPI 3.1 interaktif di `http://localhost:8000/api/docs`.

> **Kebijakan Produksi `/api/demo/*`:** Saat `APP_ENV=production`, endpoint `/api/demo/reset-f01` otomatis nonaktif kecuali `ENABLE_DEMO_ENDPOINTS=true` diaktifkan secara eksplisit (mis. untuk penjurian), dan tetap dibatasi khusus akun `is_demo=True`.

---

## Menjalankan Suite Pengujian & Matriks F01

### Unit Test Pure-Python
```bash
PYTHONPATH=backend python -m unittest discover -s backend/tests -p "test_*.py" -v
```
*(Di Windows PowerShell: `$env:PYTHONPATH="backend"; python -m unittest discover -s backend/tests -p "test_*.py" -v`.)*

### Suite Integrasi PostgreSQL (`pytest`)
```bash
pytest backend/tests/ -v
```
Mencakup autentikasi PyJWT & rotasi refresh token, isolasi lintas akun (`403`), optimistic locking (`409 STALE_VERSION`), idempotensi (`Idempotency-Key`), validasi `llm_consent: true` (`422`), privasi PII, batas 5 giliran / 20 detik, anti-abuse guardrail, dan failover/fallback.

### Angka Referensi Kanonis F01 (Horizon 14 Hari)
Hari `H`: saldo aktual `Rp500.000`, cadangan minimum `Rp100.000`, sewa tetap `Rp350.000` (`H+1`), honor tidak pasti `Rp300.000` (`H+2`):

| Skenario | Akhir `H` | Akhir `H+1` (Setelah Sewa) | Akhir `H+2` (Honor Masuk) | Akhir `H+2` (Tanpa Honor) |
| :--- | ---: | ---: | ---: | ---: |
| Belanja `Rp200.000` hari ini | `Rp300.000` | **`−Rp50.000`** *(Defisit: `−Rp150.000`)* | `Rp250.000` | `−Rp50.000` |
| Tunggu honor masuk *(bersyarat)* | `Rp500.000` | `Rp150.000` | `Rp250.000` | `Rp150.000` |
| **Batas belanja `Rp50.000` hari ini** | `Rp450.000` | **`Rp100.000`** *(Aman)* | `Rp400.000` | `Rp100.000` |

---

## Panduan Build & Instalasi Android (`android/`)

### Prasyarat
- Android Studio terbaru / JDK **17**
- Gradle **9.5.1**, AGP **9.3.3**, `compileSdk = 36`, `minSdk = 26`

### Konfigurasi Lokal
1. Salin `android/local.properties.example` menjadi `android/local.properties` (jangan di-commit ke Git).
2. Isi `sdk.dir`, `APP_NAME=Monexa`, dan `API_BASE_URL` (akhiri dengan `/`):
   - Emulator debug ke backend lokal: `http://10.0.2.2:8000/api/`
   - Build `release`: **wajib HTTPS** (build Gradle akan menolak otomatis jika URL bukan `https://`).
3. Jalankan unit test Android atau buka folder `android/` di Android Studio:
   ```powershell
   cd android
   .\gradlew.bat testDebugUnitTest
   ```

Token JWT di perangkat disimpan aman menggunakan **Jetpack DataStore + Google Tink AEAD** (`datastore-tink`) dengan master key berbasis Android Keystore.

---

## Unduh Release APK & Tangkapan Layar (Pratinjau Tanpa-Login)

> **Status:** *Akan dilengkapi pada Hari 10 (3 Januari 2027) saat APK Release Candidate bertanda tangan diunggah ke GitHub Releases dan halaman landing statis tanpa-login dipublikasikan untuk QR Poster.*
>
> - **Tautan Release APK:** *(Placeholder — Hari 10)*
> - **Halaman Pratinjau Tanpa-Login (QR Poster):** *(Placeholder — Hari 10)*
> - **Tangkapan Layar & Video Demo 135 Detik:** *(Placeholder — Hari 10)*
