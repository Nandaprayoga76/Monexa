# Android Client Skeleton

Kerangka aplikasi Android native (`Kotlin`, `Jetpack Compose`, `Material 3`, `MVVM`, `StateFlow`, `Coroutines/Flow`, `Retrofit`, `OkHttp`, `Kotlinx Serialization`, dan `Jetpack DataStore + Google Tink (Android Keystore)`).

## Persiapan Lokal

1. Salin `local.properties.example` menjadi `local.properties` (jangan di-commit ke Git).
2. Isi `sdk.dir`, `APP_NAME` (selaras dengan `.env` backend), dan `API_BASE_URL` (akhiri dengan `/`):
   - Emulator ke server lokal: `http://10.0.2.2:8000/api/` (diizinkan hanya pada build `debug` melalui `app/src/debug/res/xml/network_security_config.xml`).
   - Produksi: wajib **HTTPS**.
3. Wrapper `gradlew` dan `gradlew.bat` sudah tersedia untuk Gradle `9.5.1` (dengan pin `distributionSha256Sum` di `gradle/wrapper/gradle-wrapper.properties`), AGP `9.3.3` (built-in Kotlin), JDK `17`, dan `compileSdk = 36`. Jalankan `.\gradlew.bat testDebugUnitTest` (Windows) atau buka folder `android/` di Android Studio.

## Struktur Paket (`com.cashflow.app`)

- `core/config/` — konfigurasi runtime dari `BuildConfig` (`APP_NAME`, `API_BASE_URL`, `<APP_NAME> Cloud AI`).
- `core/format/` — pemformat Rupiah berbasis `Long` (`Rp500.000` / `−Rp50.000`) dan tanggal `YYYY-MM-DD` zona `Asia/Jakarta`.
- `core/security/` — `TokenStore` berbasis Jetpack DataStore + Google Tink AEAD (`datastore-tink`) dengan master key Android Keystore.
- `data/remote/` — `ApiService`, interceptor Bearer JWT + auto-refresh `401`, interceptor `Idempotency-Key`, dan `dto/ApiDtos.kt`.
- `data/repository/` — `AuthRepository` dan `CashflowRepository`.
- `ui/navigation/` — rute bertipe kuat (`Login`, `Workspace`, `Execution`, `Ledger`) dan `AppNavGraph`.
- `ui/theme/` — palet warna, tipografi, dan tema Material 3.
- `ui/components/` — tempat komponen UI bersama (`ConsentBottomSheet`, `WatchdogBanner`, dan lain-lain).
- `ui/screens/` — 4 modul MVVM (`login/`, `workspace/`, `execution/`, `ledger/`).
