# Fluxbox

Pengelola unduhan multi-koneksi. Kotlin, Jetpack Compose, tanpa server dan tanpa pelacak.

> Ganti nama aplikasi sebelum mendistribusikannya secara luas.

## Fitur

- 1 sampai 16 koneksi per file (HTTP Range), otomatis satu koneksi bila server tidak mendukung.
- Resume setelah jeda, aplikasi ditutup paksa, atau jaringan putus, divalidasi dengan ETag atau Last-Modified.
- Antrean, retry dengan exponential backoff, batas kecepatan total dan per file, jadwal (jeda waktu, Wi-Fi, saat mengisi daya).
- Header kustom (User-Agent, Referer, Cookie), verifikasi SHA-256 opsional.
- Terima tautan dari Share, "Buka dengan", clipboard (dengan konfirmasi), `fluxbox://add?url=...`, dan pintasan Tambah URL.
- Kategori, pencarian, filter, urutan, buka, bagikan, hapus. Tema terang, gelap, atau ikut sistem.

## Browser bawaan

Ikon bola dunia di layar utama. WebView sistem dengan bar alamat di bawah, tab, bookmark, riwayat, cari di
halaman, mode desktop, pemblokir iklan sederhana, dan pilihan mesin pencari. File yang diunduh dari halaman
masuk ke antrean beserta Cookie, Referer, dan User-Agent setelah dikonfirmasi.

Belum didukung: mode penyamaran, unduhan `blob:`/`data:` dan hasil formulir POST. Sebagian situs (misalnya
login Google) menolak WebView.

## Arsitektur

| Paket | Isi |
|---|---|
| `core` | Kotlin murni: segmentasi, engine, parsing header, state machine, pembatas kecepatan |
| `data` | Room, DataStore, OkHttp, penyimpanan file, `Coordinator` (pemilik antrean) |
| `service`, `work` | Foreground service dan WorkManager |
| `ui` | Compose, MVVM dengan `SavedStateHandle` |

Selama mengunduh, data ditulis ke satu file `.part` dengan offset per segmen (tanpa langkah merge), lalu
disalin ke folder tujuan. Saat penyalinan, ruang kosong sementara dibutuhkan sebesar ukuran file.

## Batasan yang perlu diketahui

- Android 8 dan 9 tanpa folder pilihan: file disimpan di folder Download milik aplikasi (ikut terhapus saat
  uninstall). Pilih folder di Pengaturan agar tersimpan di tempat publik.
- Android 15 membatasi foreground service `dataSync` 6 jam per 24 jam. Unduhan dijeda bila batas tercapai.
- Android dapat menunda pekerjaan terjadwal atau pemulihan di latar belakang (penghemat baterai).
- Bila server tidak mengirim ETag maupun Last-Modified, resume hanya memeriksa ukuran file. Isi SHA-256
  untuk file penting.
- Favicon tidak diambil (sehingga Coil tidak dipakai).

## Build lokal

Butuh JDK 17 dan Android SDK 35 (Android Studio sudah cukup).

```bash
./gradlew test assembleDebug
./gradlew assembleRelease
```

## Membuat keystore

```bash
keytool -genkeypair -v -keystore release.jks -alias fluxbox -keyalg RSA -keysize 4096 -validity 10000
cp keystore.properties.example keystore.properties   # lalu isi kata sandinya
```

Simpan `release.jks` di tempat aman. Jangan pernah di-commit.

## GitHub Secrets

Repo > Settings > Secrets and variables > Actions.

| Nama | Isi |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | hasil `base64 -w0 release.jks` (macOS: `base64 -i release.jks`) |
| `ANDROID_KEYSTORE_PASSWORD` | kata sandi keystore |
| `ANDROID_KEY_ALIAS` | `fluxbox` |
| `ANDROID_KEY_PASSWORD` | kata sandi key |

Tanpa secrets, APK ditandatangani kunci debug. Kunci debug di CI berbeda setiap build, sehingga APK baru
tidak bisa menimpa yang lama.

## Merilis

```bash
git tag v1.0.0
git push origin v1.0.0
```

Format tag `vMAJOR.MINOR.PATCH` menentukan `versionName` dan `versionCode`.

## Privasi

Tidak ada akun, analitik, atau server milik aplikasi. Aplikasi hanya terhubung ke alamat yang Anda unduh
(termasuk tujuan redirect-nya). Browser bawaan terhubung ke situs yang Anda buka dan mesin pencari
yang dipilih; Android System WebView mengikuti kebijakannya sendiri (misalnya Safe Browsing). Riwayat dan header disimpan lokal dan tidak ikut backup.

## Lisensi

MIT. Lihat [LICENSE](LICENSE).
