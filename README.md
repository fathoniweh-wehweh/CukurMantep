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

- [1] M0: proyek Android kosong (Kotlin, minSdk 30, arm64 only)
- [1] M1: parse + validasi Plan (unit test untuk `PlanValidator`)
- [1] M2: ekstrak audio 16 kHz mono
- [1] M3: transkripsi dengan whisper.cpp (model diunduh saat pertama kali)
- [1] M4a: bangun paket permintaan (prompt + skema + transkrip), tombol Salin/Bagikan
- [1] M4b: tempel jawaban -> ekstrak JSON -> validasi -> terima atau buat pesan koreksi (maks 3 kali)
- [1] M4c: transkripsi jalan di latar (foreground service, aman ditinggal), layar disederhanakan (satu tombol Kirim ke AI, jawaban terisi otomatis dari clipboard)
- [1] M4d: subtitle > 84 karakter dipecah otomatis (tata letak saja), pesan koreksi memuat panjang teks
- [1] M4e: versi APK naik otomatis tiap build (bisa menimpa APK lama), versi tampil di judul layar, validator: id klip minimal 1 dan maksimal 500 subtitle per klip
- [ ] M5: eksekutor potong video
- [ ] M6: subtitle
- [ ] M7a: teks wajib permanen + teks konteks per klip (Plan versi 2)
- [ ] M7b: satu alur kampanye: lampirkan syarat di chat AI, klip + caption langsung jadi di Download/CukurMantep
- [ ] M7c: mode manual tanpa AI perencana
- [ ] M7d: caption siap salin, daftar centang, riwayat klip
- [ ] M7e: opsional: 9:16, logo, gambar penutup
- [ ] M8: optimasi ukuran dan memori di perangkat 4 GB

## Lisensi

Belum dipilih. Tambahkan file `LICENSE` sebelum repo dipublikasikan secara luas.
