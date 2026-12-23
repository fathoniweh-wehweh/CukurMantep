# Roadmap CukurMantep: video panjang (di atas 10 menit)

Target: Android 11, RAM 4 GB. Ukuran aplikasi di bawah 100 MB (batas 200 MB).

## Alur kerja

```
1. Proyek          video asli + link, aset, syarat
2. Tata letak      diatur di video asli, hanya pratinjau (belum render)
3. Potong          tandai klip, simpan potongan sementara ke potongan/
4. Transkrip       satu potongan demi satu, lalu periksa teks
5. Render          sekali: potongan + tata letak + subtitle -> hasil/
```

Aturan supaya ringan:

- Video panjang tidak pernah di-render utuh. Tata letak disimpan sebagai pengaturan.
- Hanya satu pekerjaan berat dalam satu waktu.
- Render akhir mengambil dari video asli, supaya kualitas tidak turun dua kali.

## Tahapan

Tanda: [x] kode sudah ada, [ ] belum. Kode yang baru ditulis tetap perlu dibuktikan di HP.

### Tahap 0: buktikan yang sekarang

- [ ] Build update terbaru lolos di GitHub Actions
- [ ] Podcast di atas 20 menit, 2 klip: waktu subtitle pas
- [ ] Catat lama proses, memori, dan panas HP

### Tahap 1: tata letak

- [x] Logo/ornamen (maks 4) dan teks wajib dengan pratinjau
- [ ] Rasio 9:16: latar blur atau potong tengah, bisa digeser
- [ ] Posisi subtitle terlihat di pratinjau tata letak
- [ ] Tata letak jadi layar/tab tersendiri sebelum memotong
- [ ] Musik latar dengan pengatur volume (bila diminta kampanye)

### Tahap 2: potong dulu

- [x] Tandai klip di garis waktu
- [x] Potongan mentah ke potongan/ (sekarang baru dibuat saat render akhir)
- [ ] Pindahkan pembuatan potongan ke tahap ini, sebelum transkrip

### Tahap 3: transkrip per potongan

- [x] Hanya suara di rentang klip yang diproses
- [ ] Transkrip dari file di potongan/, satu per satu
- [ ] Simpan teks tiap potongan, bisa dilanjutkan bila terhenti
- [ ] Jeda otomatis bila HP terlalu panas

### Tahap 4: render

- [x] Render klip satu per satu
- [ ] Lewati klip yang sudah jadi bila render diulang
- [ ] Cek kelengkapan syarat sebelum render

### Tahap 5: selesai untuk video panjang

- [ ] Satu proyek penuh dari awal sampai hasil/ tanpa crash
- [ ] Ukuran APK diukur
- [ ] Baru lanjut ke jenis kliping lain
