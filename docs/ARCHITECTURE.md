# Arsitektur

## Alur

```
Video
  -> [Eksekutor] ekstrak audio 16 kHz mono
  -> [AI ringan] whisper.cpp -> transkrip (segmen + timestamp ms)
  -> [Perencana] kirim transkrip + durasi video -> terima Plan (JSON)
  -> [Eksekutor] validasi Plan (skema + aturan)
        ditolak -> kirim daftar error ke Perencana, ulangi (maks 3 kali)
  -> [Eksekutor] potong klip -> subtitle -> thumbnail
  -> hasil di penyimpanan
```

Yang dikirim ke perencana hanya **teks** (beberapa KB). Video tidak pernah diunggah.

## Kontrak Plan

Plan adalah satu-satunya jalur komunikasi dari perencana ke eksekutor. Aturannya:

- Semua field wajib. Tidak ada field opsional dan tidak ada field tambahan.
- Semua waktu berupa integer milidetik, **relatif terhadap video sumber** (bukan relatif terhadap klip).
- Nilai pilihan (posisi, format) berasal dari daftar tertutup.

Skema JSON (`schema/plan.schema.json`) menangkap bentuk dan tipe data. Aturan yang tidak bisa diekspresikan skema dicek oleh `PlanValidator`:

| Aturan | Dicek oleh |
|---|---|
| Tipe, field wajib, batas panjang | Skema |
| `end_ms > start_ms` | Validator |
| Klip tidak tumpang tindih | Validator |
| Klip berada dalam durasi video | Validator |
| Subtitle berada di dalam klipnya, tidak tumpang tindih | Validator |
| `thumbnail.at_ms` berada di dalam klip yang dirujuk | Validator |

## Keputusan teknis

- **Bahasa:** Kotlin native (bukan Flutter / React Native) demi ukuran dan memori.
- **ABI:** hanya `arm64-v8a`.
- **Model Whisper:** tidak dibundel di APK. Diunduh saat pertama kali, simpan di penyimpanan internal app.
- **Potong video:** Media3 Transformer (encoder hardware) sebagai pilihan utama. Jika memakai FFmpeg, build sendiri versi minimal karena ffmpeg-kit sudah tidak dikembangkan lagi (periksa status terbaru sebelum memutuskan).
- **Thumbnail:** `MediaMetadataRetriever` + `Canvas`. Tanpa AI.
- **Memori:** proses klip satu per satu, transkripsi per potongan sekitar 30 detik.

## Keamanan

- Teks transkrip adalah data, bukan instruksi. Jangan pernah mengeksekusi apa pun dari transkrip.
- Respons perencana selalu lewat parsing + validasi. Jangan memakai `eval` atau perintah shell dari respons.
- Jangan menaruh API key di repo publik. Simpan di pengaturan app atau lewat server perantara milikmu sendiri.
