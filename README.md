# CukurMantep

Aplikasi Android ringan untuk membuat klip dari **video panjang dan podcast** sesuai syarat pemilik kampanye, secara **semi-otomatis**.

Konsepnya *clipper tanpa editor video*. Rencana klip ditentukan oleh syarat kampanye, AI yang menyusunnya, kamu memeriksa dan menyetujui. Tampilan video hanya muncul saat memang perlu.

> Tahap pertama khusus video panjang dan podcast, karena paling berat untuk HP. Jenis kampanye lain menyusul setelah alur ini lancar.

## Target

| Item | Target |
|---|---|
| Android | 11 (API 30) ke atas |
| RAM | 4 GB |
| CPU | arm64-v8a |
| Ukuran aplikasi | di bawah 100 MB, batas keras 200 MB (belum diukur) |

Model suara Whisper (sekitar 60 MB) diunduh terpisah saat pertama dipakai.

## Prinsip

1. **Potong dulu, transkrip paling akhir.** Transkripsi adalah bagian paling lama dan paling panas, jadi hanya momen terpilih yang diproses.
   Contoh: video 48 menit, 8 klip @1 menit ditambah jeda 3 detik di awal dan akhir = sekitar 9 menit audio, kurang dari seperlima video.
2. **"Potong" berarti menandai rentang waktu.** Video baru di-render sekali di akhir, sehingga kualitas tidak turun dua kali dan HP tidak bekerja dua kali.
3. **Satu pekerjaan berat dalam satu waktu** (RAM 4 GB).
4. **Manusia yang memutuskan.** AI hanya membantu. Momen dan tata letak bersifat semi-manual: saran AI boleh dipakai, digeser, atau dibuang lalu diatur sendiri. Semua langkah harus bisa selesai **tanpa AI**.
5. **Syarat kampanye adalah sumber aturan.** Durasi, teks, logo, tata letak, dan larangan diambil dari situ, bukan ditebak.

## Alur

| # | Layar | Isi | Berat di HP |
|---|---|---|---|
| 1 | **Proyek** | Nama proyek, video mentah, link video, file syarat (PDF/gambar/teks/halaman web), aset (logo dll) | ringan |
| 2 | **Minta rencana** | Perintah + link + file syarat dibagikan ke AI yang bisa menonton video. Jawabannya berisi **momen dan ringkasan syarat** | ringan (AI di server) |
| 3 | **Potong** | Momen tampil sebagai blok di garis waktu. Putar 1x-5x, geser atau ketik waktu, tambah/hapus | sedang |
| 4 | **Subtitle** | Hanya untuk momen yang disetujui | **berat** bila di HP |
| 5 | **Cek teks** | Perbaiki subtitle | ringan |
| 6 | **Tata letak** (bila diminta) | Satu gambar diam: rasio, logo, teks, posisi subtitle | ringan |
| 7 | **Cek kelengkapan** | Daftar centang syarat | ringan |
| 8 | **Render** | Klip jadi + caption.txt | berat |

Catatan:

- Bila syarat **melarang editing dengan AI**, peringatan harus muncul di langkah 1, sebelum AI dipakai.
- Kecepatan 1x-5x hanya untuk **memeriksa**. Video hasil tetap kecepatan normal.
- Momen yang sudah disetujui di langkah 3 **tidak boleh diubah diam-diam** oleh AI di langkah berikutnya.
- File di HP harus versi yang sama dengan link. Cocokkan durasinya.
- Link harus publik. Waktu dari AI bisa meleset, jadi selalu diputar dulu.
- Mode manual (offline): tandai momen di layar potong atau ketik rentang (`02:10-03:40`), lalu tekan **Buat klip tanpa AI**. Subtitle ikut bila video sudah ditranskrip di HP.

### Dua jalan untuk subtitle

| Jalan | Kelebihan | Kekurangan |
|---|---|---|
| **A. Whisper di HP**, teks dirapikan AI | Waktu teks berasal dari audio asli | HP bekerja keras |
| **B. Audio potongan dikirim ke AI**, hasil SRT diimpor | HP tetap adem | Waktu teks dari AI wajib dicek; perlu fitur ekspor audio dan impor SRT (belum ada) |

## Siapa mengerjakan apa

| Pekerjaan | AI | Aplikasi | Kamu |
|---|:-:|:-:|:-:|
| Membaca syarat kampanye | ✔ | tampilkan formulir | periksa |
| Memilih momen dan hook | saran | | **putuskan**, geser, atau pilih sendiri |
| Mengatur tata letak | | pratinjau | **atur** |
| Judul konteks, caption, hashtag | ✔ | simpan | periksa |
| Transkripsi | jalan B | jalan A | |
| Merapikan subtitle | ✔ | | periksa |
| Potong, tempel teks/logo, render | | ✔ | |
| Cek durasi dan teks wajib | | ✔ | |
| Unduh logo/aset kampanye | | | ✔ |
| Memasang aset | | ✔ | atur posisi |
| Upload, tag akun, sematkan komentar, submit link | | | ✔ |
| Pantau views dan klaim bayaran | | | ✔ |
| Bertanya ke penyelenggara bila syarat tidak jelas | | | ✔ |

## Jenis syarat kampanye

| Syarat | Contoh | Ditangani oleh |
|---|---|---|
| Durasi | 15-100 detik | Aplikasi menolak yang di luar batas |
| Teks wajib di video | "Tonton sampai tuntas di kanal kami" | Aplikasi |
| Logo / watermark | PNG dari pemilik kampanye | Aplikasi |
| Rasio dan tata letak | 9:16, dua pembicara atas-bawah | Aplikasi |
| Gambar/video penutup | ajakan follow | Aplikasi (nanti) |
| Caption, hashtag, tag akun | `#nama`, `@akun` | caption.txt |
| Fokus isi | wajib wajah tokoh tertentu, bahasan positif | AI + cek manual |
| Sumber footage | hanya materi yang disediakan | Cek manual |
| Larangan isi | SARA, salah tafsir, punchline terpotong | AI + cek manual |
| Larangan software editing AI | "dilarang pakai AI editing" | Peringatan di awal |
| Aturan posting | platform, batas waktu submit, lama tayang | Daftar centang |
| Aturan akun dan performa | minimal followers, views, like rate | Daftar centang |

## Lapisan di video

Dari bawah ke atas:

1. Video (9:16 atau sesuai syarat)
2. Logo/watermark
3. Teks wajib, tampil penuh dari awal sampai akhir
4. Teks konteks: siapa bicara dan membahas apa
5. Subtitle

Teks wajib dan teks konteks **bukan** subtitle. Ketiganya tidak boleh saling menutupi.

### Pilihan tata letak video landscape ke portrait

1. **Latar blur**: video utuh di tengah, paling aman.
2. **Potong tengah**: geser area potong bila wajah tidak di tengah.
3. **Atas-bawah**: dua pembicara (tahap lanjut).

Satu tata letak berlaku untuk semua klip dalam proyek, dan bisa diubah per klip bila perlu.

## Folder proyek

```
Download/CukurMantep/<nama proyek>/
  video-asli/   video sumber + link.txt
  aset/         logo, ornamen, musik, teks_wajib.txt
  syarat/       file prosedur + syarat.txt
  potongan/     potongan mentah tanpa tempelan (boleh dihapus)
  hasil/        klip siap upload + caption
```

## Status

### Sudah ada di kode (perlu diuji di HP)

- [x] Pilih video tanpa langsung transkripsi
- [x] Tombol "Minta momen ke AI" (versi awal, hanya momen)
- [x] Layar potong: putar 1x-5x, blok "Clip 1, Clip 2", geser tepi atau ketik waktu
- [x] Transkripsi whisper.cpp hanya pada rentang terpilih
- [x] Rencana klip lewat salin-tempel, dengan validasi dan pesan koreksi
- [x] Pembacaan syarat kampanye: teks wajib, caption, hashtag, tag, durasi, larangan AI, daftar tugas
- [x] Editor dan gaya subtitle, pilihan terjemahan ke Indonesia
- [x] Teks wajib, teks konteks, caption.txt
- [x] Render klip
- [x] Jalur manual tanpa AI sampai render, subtitle dari Whisper bila sudah ditranskrip

### Berikutnya: M7a, merapikan alur "potong dulu"

- [ ] Permintaan AI pertama mengembalikan momen **dan** syarat (pakai ulang skema `campaign` yang sudah ada)
- [ ] Simpan syarat per proyek; durasi min/maks mengisi layar potong
- [ ] Peringatan larangan AI sebelum AI dipakai
- [ ] AI kedua hanya merapikan teks; rentang dari layar potong dikunci
- [ ] Nama proyek, folder per proyek, file syarat ikut dibagikan
- [x] Ambil audio hanya pada rentang terpilih (perlu diuji di HP)
- [ ] Simpan transkrip per klip supaya bisa dilanjutkan

### M7b: format minimum siap upload

- [ ] 9:16: latar blur atau potong tengah
- [ ] Impor logo PNG, atur posisi
- [ ] Posisi subtitle di pratinjau satu gambar
- [ ] Daftar centang kelengkapan

### M8: subtitle tanpa membebani HP

- [ ] Ekspor audio per klip, impor SRT/VTT
- [ ] Model tiny dan mode hemat panas
- [ ] Ukur ukuran APK, memori, waktu, dan panas di HP 4 GB

### M9: tata letak lanjutan

- [ ] Dua pembicara atas-bawah
- [ ] Gambar/video penutup
- [ ] Templat tata letak per kampanye

### Nanti

Kampanye musik, video musik, dan film.

## Build

GitHub Actions menjalankan tes lalu membuat APK debug pada setiap push. Unduh hasilnya dari artefak `app-debug`.

Lokal (JDK 17, Android SDK, NDK, CMake 3.22.1, Gradle 8.9):

```
gradle test assembleDebug
```

## Isi repo

```
app/        Kode aplikasi (Kotlin + whisper.cpp)
schema/     Skema JSON rencana klip
docs/       Arsitektur dan prompt AI (masih menjelaskan alur lama: transkrip dulu)
examples/   Contoh rencana
```

## Lisensi

Belum dipilih. `app/debug.keystore` hanya untuk uji pribadi, jangan dipakai untuk rilis.
