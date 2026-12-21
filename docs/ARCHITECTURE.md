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

## Perencana: paket permintaan dan jawaban (M4)

Tidak ada kode jaringan dan tidak ada API key. Pengguna menjadi "kurir" antara aplikasi dan chatbot pilihannya (gratis atau berbayar), lewat layar `PlannerActivity`.

**M4a, paket permintaan** (`PlanRequestBuilder`): satu teks berisi empat bagian berurutan: `INSTRUKSI` (system prompt dari `PlannerPrompt`, sama persis dengan `docs/PLANNER_PROMPT.md`), `SKEMA PLAN` (isi `schema/plan.schema.json`, dikompakkan, dibaca dari assets), `INPUT` (durasi video, glosarium, segmen transkrip, satu baris JSON), dan `TUGAS`. Tombol Salin (clipboard) dan Bagikan (`ACTION_SEND`, tanpa integrasi aplikasi apa pun). Ada penanda panjang: peringatan di atas 60 ribu karakter, Bagikan dimatikan di atas 150 ribu, Salin di atas 400 ribu.

**M4b, jawaban** (`PlanSession`): jawaban yang ditempel diproses berurutan.

1. `JsonExtractor` mengambil objek `{...}` yang kurungnya seimbang (kalimat pembuka dan blok kode diabaikan). Jawaban terpotong terdeteksi sebagai kurung tidak seimbang. Isi JSON tidak diperbaiki otomatis.
2. `PlanJson` parse ketat (kotlinx.serialization): semua field wajib, field tambahan ditolak, angka dalam tanda kutip atau desimal ditolak.
3. `SubtitleSplitter` memecah subtitle > 84 karakter di batas kata (teks tidak diubah, waktu dibagi sebanding panjang). Hanya tata letak; kesalahan lain tidak diperbaiki.
4. `PlanValidator` memeriksa aturan Plan (lihat tabel di atas).
5. Lolos: Plan dinormalkan ulang dan disimpan ke `plan.json` di penyimpanan internal (bahan M5). Ditolak: `PlanCorrection` membuat pesan koreksi untuk dikirim ke chat AI yang sama.

Batas: maksimal 3 pesan koreksi. Jawaban pertama + 3 koreksi = 4 jawaban diperiksa; jika jawaban ke-4 masih ditolak, sesi gagal dan pengguna diminta memulai chat baru. Jawaban kosong tidak dihitung.

Bahan M4 (transkrip bersih + durasi + glosarium) disimpan oleh uji M3 ke `planner_input.json` hanya bila transkrip lolos validasi.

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
