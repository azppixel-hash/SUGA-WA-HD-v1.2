# SugaWAHD — Build APK melalui GitHub Actions

1. Buat repository GitHub baru (mis. `SugaWAHD`).
2. Ekstrak ZIP proyek, lalu unggah **isi folder** `SugaWAHD-Android/` ke root repository (pastikan `.github/workflows/build.yml` berada di root repo).
3. Buka tab **Actions** → workflow **Build APK** → **Run workflow**. Workflow juga berjalan otomatis saat ada push ke branch `main`.
4. Setelah job hijau, buka hasil run → bagian **Artifacts** → unduh `SugaWAHD-debug-apk`.
5. Ekstrak artifact dan pasang `app-debug.apk` di Android. Ini APK debug untuk uji coba, bukan APK release bertanda tangan Play Store.

Backend berada di folder terpisah `SugaWAHD-Backend/`; deploy/jalankan backend tersebut di perangkat/server yang menjalankan sesi Baileys. APK Android saja tidak menjalankan backend WhatsApp.

## Privasi Status
Aplikasi membaca kategori `status` dari `fetchPrivacySettings(true)` dan mengirim perubahan lewat `updateStatusPrivacy()`, kemudian membaca ulang untuk konfirmasi. Baileys tidak menyediakan daftar JID pengecualian/pilihan khusus melalui API tersebut; kelola daftar nama itu di aplikasi WhatsApp resmi.
