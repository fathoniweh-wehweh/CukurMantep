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
2. **Klip digandakan dulu, baru diolah.** Potongan dirender menjadi file pendek (bingkai dan gambar), lalu transkrip dan render final bekerja dari file itu, bukan dari video panjang.
3. **Satu pekerjaan berat dalam satu waktu** (RAM 4 GB).
4. **Manusia yang memutuskan.** AI hanya membantu. Momen dan tata letak bersifat semi-manual: saran AI boleh dipakai, digeser, atau dibuang lalu diatur sendiri. Semua langkah harus bisa selesai **tanpa AI**.
5. **Syarat kampanye adalah sumber aturan.** Durasi, teks, logo, tata letak, dan larangan diambil dari situ, bukan ditebak.

## Alur

| # | Layar | Isi | Berat di HP |
|---|---|---|---|
| 1 | **Proyek** | Nama, video, link, file syarat, momen dari AI atau potong rata | ringan |
| 2 | **Tata letak** | Bingkai, logo, teks wajib, posisi subtitle (pratinjau saja) | ringan |
| 3 | **Potong** | Pilih atau loncat ke clip, geser tepinya, render satu clip ke `siap-transkrip` | **berat** |
| 4 | **Transkrip** | Satu klip jadi setiap kali (maks 3 menit), periksa teks | **berat** |
| 5 | **Render** | Render final: teks wajib, teks konteks, dan subtitle, hasil ke `siap-upload` | **berat** |

Area yang sudah dirender ditandai kuning di garis waktu. Klip baru boleh memakai ulang paling banyak separuhnya. Tanda ini berlaku per proyek dan ikut hilang saat proyeknya dihapus.

Kelima langkah ada di kepala aplikasi dan bisa diketuk langsung. Transkripsi dan render tidak bisa berjalan bersamaan. Klip diproses satu per satu: daftar siap transkrip, periksa teks, kirim ke siap render.

Catatan:

- Bila syarat **melarang editing dengan AI**, peringatan harus muncul di layar Proyek, sebelum AI dipakai.
- Tombol `<` `||` `>` (lambat 5x, normal, cepat 5x) hanya untuk **memeriksa**. Video hasil tetap kecepatan normal.
- Momen yang sudah disetujui di langkah 3 **tidak boleh diubah diam-diam** oleh AI di langkah berikutnya.
- File di HP harus versi yang sama dengan link. Cocokkan durasinya.
- Link harus publik. Waktu dari AI bisa meleset, jadi selalu diputar dulu.
- Mode manual (offline): tandai momen di layar potong atau ketik rentang (`02:10-03:40`), lalu tekan **Buat klip tanpa AI**. Subtitle ikut bila video sudah ditranskrip di HP.

## Siapa mengerjakan apa

| Pekerjaan | AI | Aplikasi | Kamu |
|---|:-:|:-:|:-:|
| Membaca syarat kampanye | ✔ | tampilkan formulir | periksa |
| Memilih momen dan hook | saran | | **putuskan**, geser, atau pilih sendiri |
| Mengatur tata letak | | pratinjau | **atur** |
| Judul konteks, caption, hashtag | ✔ | simpan | periksa |
| Transkripsi (paling akhir, per klip) | | ✔ | pilih klip |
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

## Layar editor

Satu layar: bilah atas (Home, Pengaturan, Simpan), pratinjau video, **dek** (trek, garis waktu, dan tombol fiturnya), panel aset, dan bilah pengaturan kanan.

Di dialog **Pengaturan** (ikon roda gigi):

| Baris | Arti |
|---|---|
| **Multi trek video** | menyalakan trek video tambahan di garis waktu |
| **Fix Trek dan timeline: Mati (terkunci)** | bawaan; posisi dan ukuran dek tetap, seperti biasa |
| **Fix Trek dan timeline: Aktif (bebas diatur)** | dek trek dan garis waktu bisa dipindah dan diubah ukurannya |

Saat mode bebas aktif:

- pegangan `⇅ Geser · cubit = ukuran` muncul di atas dek; tarik dengan satu jari untuk memindahkan, cubit dua jari untuk memperbesar atau memperkecil;
- **Ukuran dek (%)** 60 sampai 180 dan **Tinggi trek (%)** 100 sampai 220 (dibatasi ruang yang tersedia di layar) mengatur hal yang sama lewat slider;
- **Kembalikan posisi dek** mengembalikan posisi dan ukuran ke semula.

Yang ikut bergerak dan berubah ukuran adalah seluruh isi dek: semua trek, garis waktu, dan tombol fitur di sampingnya. Dek dijaga tetap sebagian di layar (geser paling jauh 35 persen) supaya pegangannya tidak hilang. Setelan ini disimpan per proyek dan ikut ke proyek baru.

## Folder proyek

```
Download/CukurMantep/<nama proyek>/
  video-asli/   video sumber + link.txt
  aset/         logo, ornamen, musik, teks_wajib.txt
  syarat/       file prosedur + syarat.txt
  siap-transkrip/  klip berbingkai dari langkah 3 (boleh dihapus setelah upload)
  siap-upload/     klip final + caption
```

## Status

Lihat [docs/ROADMAP.md](docs/ROADMAP.md).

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
