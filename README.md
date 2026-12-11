# AkiraCode

Aplikasi Android AI Coding Agent mandiri (self-contained APK, tanpa server lokal eksternal) dengan tampilan gelap minimalis ala Antigravity, mendukung Android 10–17.

## Fitur Utama

- **Custom Base URL & API Key + Auto-Load Models:** Ambil seluruh daftar model otomatis dari `GET {baseUrl}/models` (OpenAI-compatible), simpan aman di `EncryptedSharedPreferences`.
- **Model Routing Fleksibel:**
  - **Fixed (Default):** Satu model utama untuk semua tugas.
  - **Auto-Route per Tugas:** Otomatis memilih model untuk *Coding*, *Planning*, *Fast*, dan *Vision* (bisa mapping manual atau auto-detect).
  - **Per-Agent Override:** Tiap agen paralel di Agent Manager bisa menggunakan model berbeda.
- **Agent Manager & Editor View:** Jalankan banyak agen AI paralel di background (`AkiraAgentService`), lengkapi dengan file explorer, code editor, diff viewer, dan lampiran file/gambar di chat.
- **Artifacts & Komentar Revisi:** Agen membuat bukti kerja (`PLAN`, `DIFF`, `SCREENSHOT`, `NOTE`). Komentar yang ditulis pengguna di artifact otomatis memicu agen melakukan revisi.
- **Browser QA Otomatis:** Android WebView terintegrasi (`BrowserController`) yang dapat dikendalikan agen (navigasi, klik, ketik, eval JS, baca console log, ambil screenshot ke Artifacts).
- **Terminal Mandiri + Self-Installing Userspace ARM64:** Eksekusi perintah shell langsung di dalam app, plus 1-tap installer bootstrap ARM64 (`files/usr/bin`) untuk memasang `git`, `python`, `nodejs`, `bash` tanpa root/Termux.
- **Sistem Skills (`SKILL.md`):** Kelola skill lokal & global, toggle aktif/nonaktif, buat baru, atau pasang langsung dari URL/GitHub.
- **AkiraCode CLI (`cli/akiracode.mjs`):** Versi terminal pendamping untuk developer.

## Build APK via GitHub Actions

1. Push repositori ini ke GitHub.
2. Workflow `.github/workflows/build-apk.yml` otomatis menjalankan unit test (`:app:testDebugUnitTest`), verifikasi CLI, dan build `AkiraCode-debug.apk` serta `AkiraCode-release.apk`.
3. Unduh APK dari tab **Actions -> Artifacts** (atau **Releases** saat push tag `v*`).

## Menjalankan AkiraCode CLI

```bash
node cli/akiracode.mjs config "https://api.openai.com/v1" "sk-..." "gpt-4.1"
node cli/akiracode.mjs models
node cli/akiracode.mjs skills
node cli/akiracode.mjs run "Periksa struktur folder ini"
```
