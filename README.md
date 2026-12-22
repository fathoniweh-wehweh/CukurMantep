# CukurMantep

Aplikasi Android ringan untuk memotong video otomatis dan menambah subtitle.

> Nama proyek masih placeholder. Ganti sesuai keinginan.

## Target

| Item | Target |
|---|---|
| Android | 11 (API 30) ke atas |
| RAM | 4 GB |
| Ukuran APK | di bawah 100 MB (batas keras 200 MB) |
| Arsitektur CPU | arm64-v8a saja |

## Prinsip desain

Aplikasi dibagi menjadi tiga bagian dengan tugas yang tegas:

1. **Transkripsi** (di perangkat): AI ringan (whisper.cpp, model kecil) mengubah audio menjadi teks + timestamp.
2. **Perencana** (di luar perangkat): AI yang jauh lebih cerdas membaca transkrip lalu menghasilkan **Plan** berupa JSON kaku.
3. **Eksekutor** (di perangkat): kode biasa, tanpa AI. Memvalidasi Plan lalu menjalankan potong video dan subtitle.

Aturan emas: eksekutor **tidak menebak**. Plan yang tidak valid ditolak, dan alasannya dikirim balik ke perencana untuk diperbaiki.

Detail: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)

## Isi repo

```
schema/plan.schema.json       Skema JSON Plan (kontrak utama)
examples/plan.example.json    Contoh Plan valid
docs/ARCHITECTURE.md          Alur kerja dan keputusan teknis
docs/PLANNER_PROMPT.md        Prompt untuk AI perencana
app/src/main/java/...         Model Plan dan validator (Kotlin murni)
```

## Roadmap

Fokus: clipper **podcast / konten kreator**. Bukan editor video: tampilan edit hanya muncul bila perlu.

### Sudah ada di kode (uji ulang di HP sebelum dianggap selesai)

- [x] M0-M4: proyek, validasi Plan, ekstrak audio, transkripsi, kirim/terima Plan
- [x] M5: potong klip ke Download/CukurMantep
- [x] M6: subtitle, gaya, dan editor teks subtitle
- [x] Teks wajib + teks konteks, syarat kampanye lewat lampiran di chat AI, salin caption

### T: Transkripsi ringan (sekarang)

- [ ] T1: potongan 120 dtk, lalu catat "Info teknis" sebelum dan sesudah
- [ ] T2: pakai instruksi ARM (dotprod) sesuai kemampuan HP
- [ ] T3: pilihan "Akurat (base)" / "Cepat (tiny)"
- [ ] T4: impor subtitle SRT/VTT, sehingga transkripsi dilewati
- [ ] T5: simpan hasil per potongan, bisa dilanjutkan bila proses terhenti
- [ ] T6: tempel rentang klip, hanya itu yang ditranskrip (kode ada, uji di HP)

### M7: "1 Persiapan" (satu layar)

- [ ] Pilih video, lalu tiga bagian: Subtitle, Tata letak, Syarat kampanye
- [ ] Tambah file syarat (PDF/gambar/teks), ikut terlampir saat Kirim ke AI
- [ ] Hasil bacaan AI jadi formulir yang bisa diperiksa dan diubah
- [ ] Daftar centang untuk syarat yang tidak bisa dikerjakan aplikasi
- [ ] Peringatan bila syarat membatasi AI (memberi tahu, tidak melarang)
- [ ] Mode manual: isi formulir sendiri, tanpa AI perencana, subtitle opsional

### M8: Tata letak sederhana

- [ ] Preset 9:16: potong tengah, latar blur, atau dua pembicara atas-bawah
- [ ] Geser posisi potongan, posisi subtitle (atas/tengah/bawah)
- [ ] Impor logo (PNG), pilih sudut dan ukuran
- [ ] Gambar/kartu penutup
- [ ] Pratinjau satu frame (tanpa timeline)

### M9: Optimasi ukuran, memori, dan baterai di HP 4 GB

### Nanti (belum dikerjakan)

Kampanye musik (audio), video musik, film, dan mode edit saja.

## Lisensi

Belum dipilih. Tambahkan file `LICENSE` sebelum repo dipublikasikan secara luas.
