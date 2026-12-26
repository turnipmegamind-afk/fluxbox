# Fluxbox

Pengelola unduhan multi-koneksi dengan browser bawaan. Kotlin, Jetpack Compose, tanpa server dan tanpa pelacak.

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

## Batasan

- Android 8 dan 9 tanpa folder pilihan: file disimpan di folder Download milik aplikasi (ikut terhapus saat
  uninstall). Pilih folder di Pengaturan agar tersimpan di tempat publik.
- Android 15 membatasi foreground service `dataSync` 6 jam per 24 jam. Unduhan dijeda bila batas tercapai.
- Android dapat menunda pekerjaan terjadwal atau pemulihan di latar belakang (penghemat baterai).
- Bila server tidak mengirim ETag maupun Last-Modified, resume hanya memeriksa ukuran file. Isi SHA-256
  untuk file penting.

## Privasi

Tidak ada akun, analitik, atau server milik aplikasi. Aplikasi hanya terhubung ke alamat yang Anda unduh
(termasuk tujuan redirect-nya). Browser bawaan terhubung ke situs yang Anda buka dan mesin pencari
yang dipilih; Android System WebView mengikuti kebijakannya sendiri (misalnya Safe Browsing). Riwayat dan
header disimpan lokal dan tidak ikut backup.

## Lisensi

MIT. Lihat [LICENSE](LICENSE).
