# Panduan Deployment Docker (Mac Mini)

Setup ini menjalankan **PostgreSQL 16** dan backend **Django 5.2 + Django Ninja + Gunicorn** dalam container multi-arsitektur (`linux/arm64` untuk Apple Silicon Mac Mini dan `linux/amd64`), dengan dua pilihan akses HTTPS publik: **Cloudflare Tunnel** (direkomendasikan, tanpa port-forwarding) atau **Caddy** (Let's Encrypt otomatis).

## 1. Siapkan `.env`

Salin `.env.example` menjadi `.env`, lalu isi minimal nilai berikut:

```bash
cp .env.example .env
```

Buat kunci acak minimal 32 byte untuk `DJANGO_SECRET_KEY` dan `JWT_SECRET_KEY`:

```bash
openssl rand -hex 32
openssl rand -hex 32
```

Contoh konfigurasi produksi:

```dotenv
APP_NAME=Monexa
APP_ENV=production
DEBUG=false
ALLOWED_HOSTS=api.domain-kamu.com,localhost,127.0.0.1
CSRF_TRUSTED_ORIGINS=https://api.domain-kamu.com
SECURE_SSL_REDIRECT=true

DB_NAME=cashflow
DB_USER=cashflow
DB_PASS=ganti-dengan-password-kuat

DJANGO_SECRET_KEY=hasil-openssl-pertama
JWT_SECRET_KEY=hasil-openssl-kedua

# Aktifkan hanya untuk akun is_demo=True saat pengujian/penjurian.
ENABLE_DEMO_ENDPOINTS=true
DEMO_F01_PASSWORD=ganti-password-demo-f01
DEMO_B_PASSWORD=ganti-password-demo-b

DEEPSEEK_API_KEY=
GEMINI_API_KEY=
```

> Catatan: Jangan pernah menaruh `.env`, dump PostgreSQL, atau API key ke Git.

## 2. Jalankan Container

### Opsi A — Cloudflare Tunnel (direkomendasikan untuk Mac Mini rumahan)

1. Buat tunnel di Cloudflare Zero Trust dashboard dan arahkan hostname publik (mis. `https://api.domain-kamu.com`) ke `http://backend:8000`.
2. Isi `CLOUDFLARE_TUNNEL_TOKEN=...` di `.env`.
3. Jalankan:

```bash
docker compose --profile tunnel up -d --build
```

### Opsi B — Caddy (jika Mac Mini memiliki IP publik + port 80/443 terbuka)

1. Arahkan DNS A/AAAA `PUBLIC_DOMAIN` ke Mac Mini.
2. Isi `PUBLIC_DOMAIN=api.domain-kamu.com` di `.env`.
3. Jalankan:

```bash
docker compose --profile caddy up -d --build
```

### Opsi C — Lokal saja (tanpa HTTPS publik)

```bash
docker compose up -d --build
```

## 3. Verifikasi Live

Ganti `https://api.domain-kamu.com` sesuai hostname aktif:

```bash
curl -fsS https://api.domain-kamu.com/healthz
curl -fsS https://api.domain-kamu.com/api/openapi.json | head -c 300
curl -fsS -X POST https://api.domain-kamu.com/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"username":"demo_f01","password":"<DEMO_F01_PASSWORD>"}'
```

Buka juga `https://api.domain-kamu.com/api/docs` di browser untuk memeriksa dokumentasi OpenAPI 3.1.

## 4. Cadangan PostgreSQL Terjadwal

Beri izin eksekusi skrip sekali, lalu jalankan manual atau jadwalkan lewat `cron` / `launchd`:

```bash
chmod +x docker/backup_postgres.sh
./docker/backup_postgres.sh
```

Contoh `crontab -e` untuk backup harian pukul 03:00 WIB:

```cron
0 3 * * * cd /path/ke/repo && /bin/sh docker/backup_postgres.sh >> ./backups/backup.log 2>&1
```

## 5. Sinkronkan ke Klien Android

Isi `android/local.properties` (jangan di-commit ke Git):

```properties
APP_NAME=Monexa
API_BASE_URL=https://api.domain-kamu.com/api/
DEMO_F01_PASSWORD=<DEMO_F01_PASSWORD>
DEMO_B_PASSWORD=<DEMO_B_PASSWORD>
```
