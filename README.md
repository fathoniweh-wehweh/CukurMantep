# CukurMantep

Editor video ringan untuk Android. Dibuat supaya tetap lancar di perangkat sederhana.

| Item | Target |
|---|---|
| Android | 11 (API 30) ke atas |
| RAM | 4 GB |
| CPU | arm64-v8a |
| Ukuran aplikasi | di bawah 100 MB, batas 200 MB |

## Roadmap

Tanda: [x] sudah jadi dan terbukti di HP, [ ] belum dibuat.

### Penyatuan trek video

- [x] 1. Hapus kode trek video kedua (sementara hanya ada satu trek video)
- [ ] 2. Jadikan kode trek video sebagai cetakan yang bisa dipakai berkali-kali
- [ ] 3. Nyalakan lagi "Tambah trek video" dari cetakan itu, untuk pratinjau dan ekspor
- [ ] 4. Uji di HP: semua fitur sama di setiap trek, ekspor sama dengan pratinjau

### Sesudahnya

- [ ] Rapikan tampilan editor
- [ ] Ukur ukuran aplikasi, memori, dan panas

## Build

GitHub Actions menjalankan tes lalu membuat APK debug. Unduh hasilnya dari artefak `app-debug`.

## Lisensi

Belum dipilih. `app/debug.keystore` hanya untuk uji pribadi.
