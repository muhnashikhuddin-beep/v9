# Kalender Falak v39

Proyek Android *Kalender Falak* siap build otomatis melalui **GitHub Actions** (tanpa perlu install Android Studio).

## Pembaruan Utama (v39)
- **Pilihan Standar Imkan Rukyah pada Semua Metode Ijtima' (Hisab Qath'i, Hisab Taqribi Al Anwar & Jean Meeus):**
  - Tersedia 2 pilihan standar di panel tarik atas Ijtima' (`Atur ▾`) dan **Pengaturan → 3. Ijtima'**:
    1. **MABIMS (`Irtifa' ≥ 3°` & `Elongasi ≥ 6,4°`):** 2 kotak utama bawah menampilkan **Irtifa'** dan **Elongasi**.
    2. **Standar `2° & ≥ 8 Jam` (`Irtifa' ≥ 2°` & `Sa'ah ilal Ghurub ≥ 8 jam`):** 2 kotak utama bawah menampilkan **Irtifa'** dan **Sa'ah ilal Ghurub**.
  - Pewarnaan mandiri per kotak (**Hijau** lolos, **Kuning + `Cek Daerah Lain →`** sebagian Indonesia imkan, **Merah** tidak imkan seluruh Indonesia), keputusan awal bulan, dan pemindaian 134 markaz Indonesia otomatis menyesuaikan standar aktif.
- **Elongasi pada Hisab Taqribi Al Anwar:**
  - Dihitung otomatis dari data kitab (`Δλ = Sa'ah ilal Ghurub ÷ Hisshah as-Sa'ah`, `β = 'Ardh al-Qamar` Tabel No. 9 sebelum *munhat*, `cos EL = cos Δλ × cos β`), tampil di kotak utama (saat standar MABIMS), di baris kartu rukyat (saat standar 2° & ≥ 8 jam), serta pada baris tambahan di Rincian 23 Langkah Taqribi.
- **Tabel Rincian Hisab Taqribi Al Anwar Responsif (HP vs Tablet):**
  - Pada layar **HP (`< 768px`)**, garis pembatas kolom uraian dan kolom angka tetap sejajar tepat **50:50**.
  - Pada layar **Tablet (`≥ 768px`)**, **Jadual Harakat Taqribi** membentang rapi penuh **100%** tanpa perlu geser samping dan **23 Langkah Taqribi** memakai proporsi kolom lapang (`7% / 58% / 35%`).

## Cara Build APK di GitHub
1. Unggah seluruh isi folder proyek ini ke repositori GitHub Anda.
2. Buka tab **Actions** pada repositori GitHub Anda.
3. Pilih workflow **Build Kalender Falak APK** lalu tunggu selesai (hijau).
4. Unduh file **`Kalender-Falak-APK`** (`Kalender-Falak-v39.apk`) pada bagian **Artifacts**.
