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

## Kontrak Transkrip (M3)

Keluaran tahap transkripsi, dan bahan yang dikirim ke perencana:

```json
{
  "language": "id",
  "model": "base-q5_1",
  "segments": [
    { "start_ms": 0, "end_ms": 4200, "text": "..." }
  ]
}
```

- Waktu dalam milidetik, relatif terhadap video sumber.
- Keluaran mentah Whisper selalu lewat `TranscriptNormalizer` (urut, trim, buang anotasi non-ucapan seperti `[Musik]`, buang kredit subtitle hafalan Whisper, buang pengulangan macet, potong ke durasi, hilangkan tumpang tindih), lalu `TranscriptValidator`. Aturan lengkapnya ada di KDoc `TranscriptNormalizer`.
- Dekode Whisper: beam search lebar 5 (`NativeWhisperEngine.DEFAULT_BEAM_SIZE`; turunkan ke 1 untuk greedy jika terlalu lambat) dan prompt pembuka per bahasa (`WhisperPrompts`) yang dipasang di setiap jendela 30 detik (`carry_initial_prompt`) supaya ejaan, tanda baca, dan huruf kapital konsisten. Prompt Indonesia bergaya obrolan podcast/vlog, dan pengguna bisa mengisi glosarium (nama pembicara, istilah khas) yang ditambahkan ke prompt dalam batas panjang tetap. Glosarium yang sama diteruskan ke perencana (lihat `docs/PLANNER_PROMPT.md`), yang merapikan teks subtitle dari konteks.
- Model diunduh oleh `ModelManager` ke penyimpanan internal: HTTPS saja, bisa dilanjutkan, dicek SHA-256, dan URL dikunci ke satu commit Hugging Face. Default `base-q5_1` (sekitar 60 MB), opsi cepat `tiny-q5_1` (sekitar 32 MB).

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
