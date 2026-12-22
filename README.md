# CukurMantep

Aplikasi Android ringan untuk membuat klip dari **video panjang dan podcast** sesuai syarat pemilik kampanye, secara semi-otomatis.

Konsepnya **clipper tanpa editor video**: tidak ada timeline. Kamu memeriksa dan menyetujui, layar tata letak hanya dibuka bila perlu.

## Target

| Item | Target |
|---|---|
| Android | 11 (API 30) ke atas |
| RAM | 4 GB |
| Ukuran aplikasi | di bawah 100 MB (batas keras 200 MB), perlu diukur |
| CPU | arm64-v8a |

Model suara Whisper diunduh terpisah saat pertama dipakai (sekitar 60 MB).

## Prinsip: potong dulu, baru transkrip

Transkripsi di HP adalah bagian paling lama dan paling panas, jadi hanya momen terpilih yang ditranskrip. Contoh: dari video 48 menit diambil 8 klip @1 menit (plus jeda 3 detik di awal dan akhir), berarti sekitar 9 menit audio, kira-kira seperlima pekerjaan penuh.

"Potong" berarti **menandai rentang waktu**. Video di-render sekali di akhir, sehingga kualitas tidak turun dua kali.

## Alur

1. **Proyek.** Isi nama proyek, pilih video mentah, tempel link YouTube, masukkan file syarat (PDF/gambar/teks) dan aset (logo dll). Belum ada transkripsi.
2. **Minta momen ke AI.** Aplikasi membagikan perintah + link + file syarat ke AI yang bisa menonton video (mis. Gemini). Jawabannya ditempel kembali.
3. **Cek momen** di layar potong. Putar 1x-5x, geser awal/akhir atau ketik waktunya, tambah/hapus clip.
4. **Subtitle**, hanya untuk momen terpilih. Pilih salah satu:
   - di HP (Whisper), lalu teksnya dirapikan AI; atau
   - audio potongan dikirim ke AI, hasil SRT diimpor. HP tetap adem, tetapi waktu teksnya wajib dicek.
5. **Cek subtitle.**
6. **Tata letak** (bila perlu).
7. **Cek kelengkapan** kampanye.
8. **Render** ke folder hasil.

Mode manual: tempel rentang sendiri (`02:10-03:40`), tanpa AI.

Catatan:
- File di HP harus versi yang sama dengan link. Bandingkan durasinya.
- Link harus publik. Waktu dan isi jawaban AI bisa salah, jadi selalu diputar dulu.

### Folder hasil

```
Download/CukurMantep/Video Panjang dan Podcast/<nama proyek>/
  siap-upload/   klip jadi + caption.txt
  potongan/      audio/potongan mentah
```

## Siapa mengerjakan apa

| Pekerjaan | AI | Aplikasi | Manual |
|---|:-:|:-:|:-:|
| Membaca syarat kampanye | ✔ | tampilkan formulir | periksa |
| Memilih momen dan hook | ✔ | | setujui |
| Teks konteks dan caption | ✔ | simpan | periksa |
| Transkripsi | opsi | opsi | |
| Merapikan subtitle | ✔ | | periksa |
| Potong, tempel teks/logo, render | | ✔ | |
| Cek durasi dan teks wajib | | ✔ | |
| Logo dan aset kampanye | | pasang | unduh dan impor |
| Upload, tag, klaim views | | | ✔ |
| Bertanya ke penyelenggara | | | ✔ |

## Lapisan di video

1. Video (9:16)
2. Logo/watermark (bila diminta)
3. Teks wajib, mis. "Nonton Full di YouTube Paraswara", tampil penuh dari awal sampai akhir
4. Teks konteks: siapa bicara dan membahas apa
5. Subtitle

Teks wajib dan teks konteks **bukan** subtitle. Ketiganya tidak boleh saling menutupi.

## Jenis syarat kampanye

| Syarat | Ditangani |
|---|---|
| Teks wajib, durasi min/maks | Aplikasi |
| Logo, watermark, posisi tertentu | Aplikasi |
| Rasio dan tata letak | Aplikasi |
| Gambar/video penutup | Aplikasi (M8) |
| Caption, hashtag, tag, ajakan | caption.txt |
| Hanya boleh dari aset yang diberikan | Cek manual |
| Larangan isi (SARA, salah tafsir, punchline terpotong) | AI + cek manual |
| Aturan views dan posting | Daftar centang |
| Larangan software editing AI | Peringatan sebelum AI dipakai |

**Penting:** sebagian kampanye melarang software editing AI. Alur ini memakai AI untuk memilih momen dan subtitle, dan aplikasi ini sendiri memakai Whisper (AI). Tanyakan ke penyelenggara sebelum membuat klip. Mode manual tanpa subtitle otomatis adalah pilihan paling aman.

## Status dan roadmap

### Sudah ada di kode (perlu diuji di HP)
- [x] Ekstrak audio dan transkripsi whisper.cpp
- [x] Transkripsi hanya pada rentang yang ditempel
- [x] Tombol "Minta momen ke AI" (versi awal)
- [x] Rencana klip lewat salin-tempel, dengan validasi
- [x] Potong klip, gaya dan editor subtitle
- [x] Teks wajib, teks konteks, caption

### M7a: alur "potong dulu"
- [x] "Pilih video" tidak langsung transkripsi (perlu diuji di HP)
- [ ] Nama proyek dan folder per proyek
- [ ] Simpan file syarat di proyek, ikut dibagikan ke AI
- [ ] AI ke-1 mengembalikan momen **dan** syarat (JSON)
- [x] Layar potong: putar 1x-5x, garis waktu per clip, geser atau ketik waktu (perlu diuji di HP)
- [ ] Ambil audio hanya pada rentang (sekarang seluruh video)
- [ ] Simpan transkrip per klip
- [ ] Peringatan larangan AI

### M7b: format minimum siap upload
- [ ] 9:16: latar blur atau potong tengah
- [ ] Impor logo PNG, pilih posisi
- [ ] Posisi subtitle
- [ ] Pratinjau satu frame
- [ ] Daftar centang kelengkapan

### M8: tata letak lanjutan
- [ ] Dua pembicara atas-bawah, geser area potong
- [ ] Gambar/video penutup
- [ ] Templat tata letak per kampanye

### M9: ringan dan adem
- [ ] Impor SRT/VTT
- [ ] Mode hemat panas dan model tiny
- [ ] Ukur ukuran aplikasi, memori, baterai di HP 4 GB

### Nanti
Kampanye musik, video musik, dan film.

## Isi repo

```
app/        Kode aplikasi (Kotlin + whisper.cpp)
schema/     Skema JSON rencana klip
docs/       Arsitektur dan prompt AI
examples/   Contoh rencana
```

## Lisensi

Belum dipilih. `app/debug.keystore` hanya untuk uji pribadi, jangan dipakai untuk rilis.
