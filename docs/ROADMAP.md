# Roadmap CukurMantep

Satu fokus: **video panjang dan podcast** di Android 11, RAM 4 GB.
Ukuran aplikasi di bawah 100 MB (batas 200 MB).

## Aturan

- Offline dan semi-otomatis. Semua tahap harus bisa selesai tanpa AI.
- Satu pekerjaan berat dalam satu waktu. Klip diproses satu per satu.
- Video panjang tidak pernah di-render utuh.

Tanda: [x] kode ada dan terbukti di HP, [~] kode ada tapi belum diuji, [ ] belum dibuat.

## 1. Tampilan awal (proyek dan aset)

- [~] Nama proyek, video, link, file syarat
- [~] Folder per proyek

## 2. Tata letak video

- [~] Layar tersendiri sebelum memotong
- [~] Bingkai: asli, 9:16 potong (bisa digeser), 9:16 utuh
- [~] Logo/ornamen (maks 4), teks wajib
- [~] Subtitle dan teks wajib: font, warna, gaya, ukuran sendiri-sendiri
- [~] Teks dan gambar bisa digeser dengan jari
- [ ] Latar blur untuk 9:16 utuh

## 3. Potong dan seleksi

- [~] Garis waktu, putar 1x-5x, geser atau ketik waktu
- [~] Pratinjau sama dengan bingkai tahap 2
- [ ] Potongan dibuat di tahap ini, sebelum transkrip

## 4. Transkrip, lalu hasil

- [~] Layar tersendiri setelah potong, tidak di halaman depan
- [~] Whisper di HP, satu klip setiap kali, maksimal 3 menit
- [~] Periksa teks, lalu render klip satu per satu
- [~] Teks tiap klip disimpan, bisa dilanjutkan
- [ ] Jeda bila HP terlalu panas

## Syarat selesai

- [ ] Satu proyek dari awal sampai `hasil/` tanpa crash
- [ ] Ukuran APK, lama proses, memori, dan panas sudah diukur di HP

Setelah itu baru jenis kliping lain.
