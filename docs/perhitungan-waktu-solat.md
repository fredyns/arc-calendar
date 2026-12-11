# Perhitungan Waktu Solat

Dokumen ini menjelaskan cara Calendar Watch menghitung lima waktu solat. Seluruh perhitungan
berjalan lokal di perangkat (tanpa jaringan) di
[`PrayerCalculator.kt`](../app/src/main/java/id/fredyns/calendar_watch/domain/PrayerCalculator.kt),
dan hasilnya dikalibrasi agar selisihnya paling banyak 1 menit dari jadwal Kemenag RI.

## Ringkasan

| Waktu   | Patokan astronomis                                              | Ihtiyat |
|---------|-----------------------------------------------------------------|---------|
| Subuh   | Matahari 20° di bawah ufuk, sebelum terbit                       | +2 mnt  |
| Dzuhur  | Matahari melintasi meridian (transit / tengah hari)              | +3 mnt  |
| Ashar   | Panjang bayangan = 1 × tinggi benda + bayangan saat Dzuhur (Syafi'i) | +2 mnt  |
| Maghrib | Matahari terbenam (tinggi pusat matahari −0,8333°)               | +2 mnt  |
| Isya    | Matahari 18° di bawah ufuk, setelah terbenam                     | +2 mnt  |

Setelah ihtiyat ditambahkan, hasil **dibulatkan ke atas** ke menit penuh.

Semua parameter ada di `PrayerParams` dan bisa diubah tanpa menyentuh rumus:

```kotlin
data class PrayerParams(
    val fajrAngle: Double = 20.0,        // Subuh
    val ishaAngle: Double = 18.0,        // Isya
    val asrShadowFactor: Double = 1.0,   // 1 = Syafi'i, 2 = Hanafi
    val sunsetAltitude: Double = -0.8333,
    val ihtiyatMinutes: Map<Prayer, Int> = ...,
)
```

## Masukan

- **Tanggal** (`LocalDate`) — hari yang dihitung.
- **Lokasi** (`GeoPoint`: lintang, bujur). Diambil dari
  [`LocationSource`](../app/src/main/java/id/fredyns/calendar_watch/data/LocationSource.kt):
  lokasi perangkat dibulatkan ke 0,01° (±1 km) dan tidak pernah dikirim ke mana pun. Tanpa izin
  lokasi, atau bila lokasi tersimpan tidak cocok dengan zona waktu perangkat, dipakai Jakarta
  (−6,18°, 106,83°).

Semua jam dihitung dalam **UTC** (jam desimal sejak 00:00 UTC tanggal tersebut), lalu diubah ke
`Instant`. Konversi ke waktu lokal (WIB/WITA/WIT) baru terjadi saat ditampilkan.

## Langkah 1 — Hari Julian

Tanggal diubah menjadi Hari Julian (JD) pada 00:00 UTC dengan algoritma Meeus standar
(`julianDay`). JD dipakai sebagai skala waktu kontinu untuk rumus posisi matahari.

## Langkah 2 — Posisi matahari

Fungsi `sun(jd)` memakai rumus ringkas dari US Naval Observatory (akurasi sekitar 1 menit busur,
cukup untuk keperluan jadwal solat). Dengan `d = JD − 2451545,0` (hari sejak epoch J2000):

```
g = 357,529 + 0,98560028·d          anomali rata-rata matahari
q = 280,459 + 0,98564736·d          bujur rata-rata matahari
L = q + 1,915·sin g + 0,020·sin 2g  bujur ekliptika sebenarnya
e = 23,439 − 0,00000036·d           kemiringan sumbu bumi (obliquity)

RA  = atan2(cos e · sin L, cos L) / 15     asensio rekta (jam)
δ   = asin(sin e · sin L)                   deklinasi matahari
EqT = q/15 − RA                             persamaan waktu (jam)
```

Dua besaran yang dipakai selanjutnya:

- **Deklinasi (δ)** — seberapa jauh matahari di utara/selatan ekuator langit. Menentukan
  seberapa tinggi matahari bisa naik di lokasi tertentu.
- **Persamaan waktu (EqT)** — selisih antara matahari sebenarnya dan "matahari rata-rata".
  Inilah yang membuat Dzuhur bergeser sekitar ±16 menit sepanjang tahun.

## Langkah 3 — Dzuhur (transit)

Matahari tepat di meridian ketika:

```
Dzuhur (UTC) = 12 − bujur/15 − EqT
```

`bujur/15` mengubah bujur (derajat) menjadi selisih jam terhadap Greenwich. Karena EqT sendiri
bergantung pada waktu, perhitungan diulang dua kali: EqT dihitung ulang pada perkiraan waktu
transit yang terakhir agar hasilnya konvergen.

## Langkah 4 — Sudut jam untuk waktu lainnya

Subuh, Ashar, Maghrib, dan Isya adalah saat matahari mencapai **ketinggian (altitude) tertentu**.
Jarak waktunya dari Dzuhur dihitung dari sudut jam (hour angle) H:

```
cos H = (sin h − sin δ · sin φ) / (cos δ · cos φ)

h = ketinggian matahari yang dicari
φ = lintang lokasi
δ = deklinasi matahari
```

Lalu `H/15` (jam) dikurangkan dari Dzuhur untuk waktu pagi (Subuh), atau ditambahkan untuk
waktu sore (Ashar, Maghrib, Isya).

Bila `cos H` di luar rentang −1…1, matahari tidak pernah mencapai ketinggian itu hari itu
(misalnya senja yang tak pernah gelap di lintang tinggi saat musim panas). Waktu tersebut
dilewati, bukan dipaksakan.

### Penghalusan (refine)

Deklinasi berubah sedikit sepanjang hari, jadi deklinasi saat Dzuhur tidak persis sama dengan
deklinasi saat Isya. Fungsi `refine` mengulang tiga kali:

1. Tebak awal: Dzuhur ± 6 jam.
2. Hitung δ pada waktu tebakan, hitung H, perbarui waktu = Dzuhur ± H.
3. Ulangi dengan waktu yang baru.

Tiga iterasi sudah cukup untuk akurasi di bawah satu detik.

## Langkah 5 — Ketinggian target tiap waktu

| Waktu   | Ketinggian h                         | Arah    |
|---------|--------------------------------------|---------|
| Subuh   | −20°                                 | pagi    |
| Maghrib | −0,8333°                             | sore    |
| Isya    | −18°                                 | sore    |
| Ashar   | `atan(1 / (k + tan|φ − δ|))`         | sore    |

**Maghrib −0,8333°**: matahari dianggap terbenam saat tepi atasnya menyentuh ufuk. Angka ini
gabungan jari-jari piringan matahari (±0,2667°) dan pembiasan atmosfer di ufuk (±0,5667°).

**Ashar**: waktu Ashar dimulai ketika bayangan benda sepanjang `k` kali tinggi benda ditambah
panjang bayangan saat Dzuhur. Saat Dzuhur, matahari berada `|φ − δ|` derajat dari zenit, sehingga
panjang bayangannya `tan|φ − δ|`. Ketinggian matahari yang menghasilkan bayangan sepanjang
`k + tan|φ − δ|` adalah `atan(1 / (k + tan|φ − δ|))`. Default `k = 1` (mazhab Syafi'i, yang
dipakai Kemenag); `k = 2` untuk Hanafi.

## Langkah 6 — Ihtiyat dan pembulatan

Ihtiyat adalah tambahan waktu untuk kehati-hatian, agar jadwal tidak mendahului waktu
sebenarnya karena perbedaan posisi di dalam kota, ketinggian tempat, atau pembulatan
koordinat. Setelah ihtiyat ditambahkan, hasil dibulatkan **ke atas** ke menit penuh
(`ceil`), mengikuti praktik Kemenag: waktu solat tidak boleh dibulatkan ke lebih awal.

```
detik  = jam_UTC × 3600 + ihtiyat × 60
menit  = ceil(detik / 60)
waktu  = 00:00 UTC + menit
```

Pengurangan kecil `1e-9` sebelum `ceil` mencegah nilai yang sudah tepat di menit penuh naik
satu menit akibat galat floating point.

## Contoh: Jakarta, 4 Desember 2026

Dengan lokasi (−6,1754°, 106,8272°), hasilnya sama dengan jadwal Kemenag (WIB, UTC+7):

| Subuh | Dzuhur | Ashar | Maghrib | Isya  |
|-------|--------|-------|---------|-------|
| 04:07 | 11:46  | 15:11 | 18:00   | 19:15 |

## Validasi

[`PrayerCalculatorTest`](../app/src/test/java/id/fredyns/calendar_watch/domain/PrayerCalculatorTest.kt)
membandingkan hasil dengan jadwal Kemenag untuk Jakarta (Desember dan Juni), Makassar, Jayapura,
Banda Aceh, dan Kupang, mencakup tiga zona waktu dan lintang utara maupun selatan. Selisih
terbesar yang diizinkan adalah 1 menit, karena koordinat acuan yang dipakai Kemenag untuk tiap
kota tidak diketahui persis.

Tes yang sama juga memeriksa `isPlausibleForZone`: lokasi ditolak bila `bujur/15` berbeda lebih
dari 3,5 jam dari offset zona waktu perangkat. Ini mencegah jadwal bergeser berjam-jam, misalnya
emulator dengan lokasi Amerika tetapi zona WIB.

## Pemakaian di aplikasi

[`DialDataLoader`](../app/src/main/java/id/fredyns/calendar_watch/data/DialDataLoader.kt) menghitung
jadwal untuk kemarin, hari ini, dan besok, agar titik waktu solat di dial tetap benar di sekitar
tengah malam dan di zona waktu yang berbeda dari UTC.

## Batasan

- Ketinggian tempat tidak diperhitungkan (Maghrib di dataran tinggi sebenarnya sedikit lebih
  lambat). Ihtiyat menutup sebagian selisih ini.
- Di lintang tinggi (di atas ±48°), Subuh atau Isya bisa tidak terdefinisi pada musim panas dan
  akan dilewati; belum ada metode pengganti seperti "sepertujuh malam" atau "sudut tengah".
- Imsak tidak dihitung (biasanya Subuh − 10 menit).
