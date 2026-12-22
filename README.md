# CukurMantep

Aplikasi Android ringan untuk membuat klip dari **video panjang dan podcast**, secara semi-otomatis.

Konsepnya: **clipper tanpa editor video**. Layar edit hanya muncul kalau memang perlu.

## Target

| Item | Target |
|---|---|
| Android | 11 (API 30) ke atas |
| RAM | 4 GB |
| Ukuran APK | di bawah 100 MB (batas keras 200 MB) |
| CPU | arm64-v8a |

## Prinsip: potong dulu, baru transkrip

Transkripsi di HP adalah bagian paling lama dan paling panas. Jadi yang ditranskrip hanya momen yang akan dipakai, bukan seluruh video.

Contoh: video 48 menit, 8 klip @1 menit (plus jeda 3 detik di awal dan akhir) = sekitar 9 menit audio, kira-kira seperlima pekerjaan transkripsi penuh.

"Potong" di sini berarti **menandai rentang waktu**, belum membuat file video. Video hanya di-render sekali di akhir, sehingga kualitas tidak turun dua kali dan HP tidak bekerja dua kali.

## Alur

1. **Proyek baru.** Isi nama proyek, pilih video di HP, tempel link YouTube, tambahkan file syarat kampanye (PDF/gambar/teks).
2. **AI ke-1: pilih momen.** Aplikasi membuat teks permintaan. Kirim ke AI yang bisa menonton video dari link (mis. Gemini), lampirkan file syarat. Jawabannya (JSON) ditempel kembali.
3. **Cek momen.** Daftar klip dengan tombol putar, centang pakai/buang, geser awal/akhir beberapa detik.
4. **Transkripsi di HP**, hanya momen yang dicentang.
5. **AI ke-2: rapikan subtitle.** Kirim teks klip ke chat yang sama.
6. **Cek subtitle dan syarat.**
7. **Tata letak** (hanya bila perlu).
8. **Render** ke folder siap upload.

Catatan:

- File video di HP harus versi yang sama dengan link. Kalau durasinya beda, semua waktu akan meleset.
- Link harus video publik. Waktu dari AI bisa meleset beberapa detik, karena itu ada langkah 3.
- Mode manual tetap ada: tempel rentang sendiri (`02:10-03:40`), tanpa AI.

### Hasil

```
Download/CukurMantep/Video Panjang dan Podcast/<nama proyek>/
  siap-upload/   klip jadi + caption.txt
  potongan/      potongan mentah (opsional)
```

## Siapa mengerjakan apa

| Pekerjaan | AI luar | Aplikasi | Kamu |
|---|:-:|:-:|:-:|
| Membaca syarat kampanye | ✔ | | periksa |
| Memilih momen dan hook | ✔ | | setujui |
| Teks konteks, caption, hashtag, tag | ✔ | simpan | periksa |
| Transkripsi | | ✔ | |
| Memperbaiki teks subtitle | ✔ | | periksa |
| Potong, tempel teks wajib dan subtitle | | ✔ | |
| Cek durasi minimal/maksimal | | ✔ | |
| Menyediakan logo atau aset kampanye | | tempel | impor |
| Upload, tag akun, klaim views | | | ✔ |
| Tanya penyelenggara bila syarat tidak jelas | | | ✔ |

## Syarat kampanye

Syarat ditentukan pemilik kampanye. AI membacanya, lalu aplikasi menampilkannya sebagai formulir yang bisa diperiksa. Jenis yang umum:

| Syarat | Ditangani |
|---|---|
| Tulisan wajib sepanjang video | Aplikasi |
| Durasi minimal/maksimal | Aplikasi |
| Caption, hashtag, tag, ajakan | caption.txt |
| Logo, watermark, gambar penutup | Aplikasi (M8) |
| Rasio 9:16 dan tata letak | Aplikasi (M8) |
| Larangan isi (salah tafsir, SARA, punchline terpotong) | AI + dicek kamu |
| Aturan posting dan views | Daftar centang |

**Penting:** sebagian kampanye melarang software editing AI (mis. "AI/Opus Clip editing software"). Alur ini memakai AI untuk memilih momen dan merapikan subtitle. Tanyakan dulu ke penyelenggara apakah itu termasuk. Kalau ya, pakai mode manual.

## Jawaban AI ke-1 (rancangan)

```json
{
  "campaign": {
    "persistent_text": "Nonton Full di YouTube Paraswara",
    "min_seconds": 15,
    "max_seconds": 0,
    "caption": "...",
    "hashtags": ["#ParaWarga"],
    "tags": ["@weareparaswara"],
    "todo": ["..."],
    "ai_ban": "..."
  },
  "clips": [
    { "id": 1, "start": "02:10", "end": "03:05", "angle": "Curhat tanggal tua", "context_text": "..." }
  ]
}
```

Aplikasi memvalidasi jawaban. Yang tidak valid ditolak dan pesan koreksinya dikirim balik ke AI. Aplikasi tidak menebak.

## Roadmap

### Sudah ada di kode (perlu diuji di HP)

- [x] Ekstrak audio, transkripsi whisper.cpp per potongan 120 detik
- [x] Kirim/terima rencana lewat salin-tempel, dengan validasi
- [x] Potong klip, subtitle, gaya, dan editor teks subtitle
- [x] Teks wajib, teks konteks, caption dari syarat kampanye
- [x] Transkripsi hanya pada rentang yang ditempel
- [x] Varian CPU ARM dipilih otomatis (ggml)

### M7: alur "potong dulu"

- [ ] Nama proyek dan folder hasil per proyek
- [ ] Permintaan AI ke-1 (link + syarat, tanpa transkrip) dan pembaca jawabannya
- [ ] Daftar momen: putar, centang, geser waktu
- [ ] Ambil audio hanya pada rentang (sekarang seluruh video)
- [x] Momen berdekatan yang melebur tetap bisa jadi klip terpisah
- [x] Tombol "Minta momen ke AI" (versi awal: jawaban ditempel ke kolom rentang)
- [ ] Simpan transkrip per klip, bisa dilanjutkan bila terhenti
- [ ] Permintaan AI ke-2 (rapikan subtitle)
- [ ] Peringatan bila syarat membatasi AI, sebelum AI ke-1 dipakai

### M8: tata letak dan aset

- [ ] 9:16: latar blur, potong tengah, atau dua pembicara atas-bawah
- [ ] Geser posisi potongan; posisi subtitle
- [ ] Impor logo PNG dan gambar penutup
- [ ] Pratinjau satu frame (tanpa timeline)

### M9: ringan dan adem

- [ ] Mode hemat panas (2 thread) dan pilihan model cepat (tiny)
- [ ] Impor SRT/VTT, transkripsi dilewati
- [ ] Ukur ukuran APK, memori, dan baterai di HP 4 GB

### Nanti

Kampanye musik, video musik, film, dan mode edit saja.

## Isi repo

```
app/        Kode aplikasi (Kotlin + whisper.cpp)
schema/     Skema JSON rencana klip
docs/       Arsitektur dan prompt AI
examples/   Contoh rencana
```

## Lisensi

Belum dipilih. Tambahkan file `LICENSE`. `app/debug.keystore` hanya untuk uji pribadi, jangan dipakai untuk rilis.
