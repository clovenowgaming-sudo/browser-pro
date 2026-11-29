# Browser Pro (Android)

Browser Android dengan UI mirip Chrome, plus panel **Console / DevTools** ala
PC (tombol F12) langsung di dalam WebView — bisa lihat log `console.log`,
lihat HTML halaman (Elements), lihat request yang dimuat (Network), dan
**menjalankan JavaScript langsung** di halaman yang sedang dibuka.

## Fitur

- Multi-tab (tab biasa & tab incognito)
- Address bar gabung dengan search (Google / Bing / DuckDuckGo, bisa diganti)
- Tombol back / forward / reload-stop, progress bar ala Chrome
- Bookmark (tambah & buka)
- Riwayat (history) + hapus semua
- Cari di halaman (find in page)
- Mode "Situs Desktop" (ganti User-Agent)
- Download file lewat `DownloadManager` (tersimpan di folder Downloads)
- Share URL
- **Console / DevTools (tombol "Console (F12)" di menu ⋮):**
  - Tab **Console** — menampilkan `console.log/warn/error` dari halaman,
    plus kolom input untuk menjalankan JavaScript apa pun di halaman
    (seperti console DevTools asli)
  - Tab **Elements** — menampilkan `outerHTML` halaman saat ini
  - Tab **Network** — log semua request (method + URL) yang dimuat WebView

## Struktur proyek

```
BrowserPro/
├── app/
│   ├── build.gradle
│   └── src/main/
│       ├── AndroidManifest.xml
│       ├── java/com/browserpro/app/
│       │   ├── MainActivity.kt      <- logika utama + console/devtools
│       │   ├── BrowserTab.kt
│       │   ├── PrefsManager.kt      <- bookmark & history (SharedPreferences)
│       │   └── TabAdapter.kt
│       └── res/
│           ├── layout/
│           ├── values/
│           ├── menu/
│           └── drawable/
├── build.gradle
├── settings.gradle
├── gradle.properties
└── .github/workflows/android-build.yml
```

## Build via GitHub Actions (tanpa perlu Android Studio)

1. Buat repo GitHub baru, lalu upload (push) semua isi folder ini ke repo
   tersebut (ke branch `main`).
2. Workflow `.github/workflows/android-build.yml` otomatis jalan setiap
   push ke `main` (atau jalankan manual lewat tab **Actions → Build Android
   APK → Run workflow**).
3. Setelah selesai, buka hasil run-nya, lalu download artifact
   **browser-pro-debug-apk** — isinya `app-debug.apk` yang tinggal
   di-install ke HP Android (minimal Android 7.0 / API 24).

Contoh lewat `gh` CLI dari Termux/terminal:

```bash
gh repo create browser-pro --public --source=. --push
gh workflow run android-build.yml
```

## Build manual (kalau punya Android Studio / Gradle + Android SDK)

```bash
./gradlew assembleDebug
# atau kalau tidak ada gradlew:
gradle assembleDebug
```

APK hasil build ada di `app/build/outputs/apk/debug/app-debug.apk`.

## Catatan

- Ikon aplikasi masih pakai ikon bawaan sistem Android (placeholder) supaya
  build tetap ringan tanpa aset gambar tambahan — bisa diganti sendiri lewat
  `android:icon` di `AndroidManifest.xml`.
- Tombol navigasi (←, →, ⟳, ⋮) memakai teks/simbol, bukan gambar, supaya
  tampilan tetap rapi di semua perangkat tanpa perlu file ikon tambahan.
- Mode incognito di sini menonaktifkan cache & tidak dicatat ke riwayat,
  namun belum memisahkan cookie/session sepenuhnya dari tab biasa.
