# Calendar Watch

Jam analog untuk Android yang menampilkan agenda 12 jam ke depan sebagai busur di sekeliling dial,
lengkap dengan titik waktu salat. Tampilan yang sama bisa dipasang sebagai live wallpaper di
lockscreen dan sebagai widget di layar utama.

<p align="center">
  <img src="docs/screenshot.png" alt="Tampilan Calendar Watch: jam analog dengan busur agenda, titik waktu salat, dan gambar latar" width="320">
  <img src="docs/screenshot_1.png" alt="Tema gelap dengan gambar latar: dasar dial berupa lapisan gelap transparan tanpa blur" width="320">
</p>

## Fitur

- **Agenda sebagai busur.** Acara dari kalender di perangkat digambar sebagai busur pada dial,
  hanya untuk 12 jam ke depan. Busur tampil penuh sampai 6 jam ke depan, lalu memudar hingga hilang
  di jam ke-12. Acara yang waktunya bertabrakan memakai ring berbeda, maksimal 4 ring.
- **Daftar agenda dan tanggal di dalam dial.** Maksimal 3 agenda terdekat beserta jamnya, dan
  hari serta tanggal di bagian bawah.
- **Titik waktu salat.** Subuh, Dzuhur, Ashar, Maghrib, dan Isya tampil sebagai titik hijau di
  tepi dial. Jadwalnya dihitung sendiri di perangkat tanpa internet, dikalibrasi agar selisihnya
  paling banyak 1 menit dari jadwal Kemenag RI. Lihat
  [Perhitungan Waktu Solat](docs/perhitungan-waktu-solat.md).
- **Google, Outlook, dan Exchange.** Kalender dibaca dari akun yang sudah tersinkron di Android.
  Kalender Outlook ditandai dengan garis titik-titik di tengah busurnya.
- **Live wallpaper lockscreen.** Dial tampil di lockscreen dan diperbarui tiap menit.
- **Widget layar utama.** Dial tanpa jarum detik untuk layar utama.
- **Gambar latar.** Pilih foto sendiri sebagai latar aplikasi dan lockscreen.
- **Tema gelap, terang, atau mengikuti sistem.**
- **Tombol kunci layar.** Mengunci layar dari aplikasi, sama seperti menekan tombol power.

## Privasi

Calendar Watch tidak meminta izin internet. Kalender, lokasi, dan jadwal salat dibaca dan dihitung
di perangkat, dan tidak dikirim ke mana pun.

| Izin | Kegunaan |
|---|---|
| Kalender (`READ_CALENDAR`) | Membaca agenda dari akun yang tersinkron |
| Lokasi perkiraan (`ACCESS_COARSE_LOCATION`) | Menghitung jadwal salat. Lokasi dibulatkan ke ±1 km. Tanpa izin ini, dipakai Jakarta. |
| Status sinkronisasi (`READ_SYNC_SETTINGS`, `READ_SYNC_STATS`) | Menampilkan apakah akun kalender sedang tersinkron |
| Layanan aksesibilitas (opsional) | Hanya untuk tombol kunci layar. Tidak membaca isi layar. |

## Kebutuhan

- Android 8.0 (API 26) atau lebih baru
- Android Studio dengan JDK 17 atau lebih baru untuk membangun

## Membangun

```powershell
./gradlew assembleDebug
```

APK debug tersimpan di `app/build/outputs/apk/debug/app-debug.apk`. Untuk memasangnya ke perangkat
atau emulator yang tersambung:

```powershell
./gradlew installDebug
```

Menjalankan unit test:

```powershell
./gradlew testDebugUnitTest
```

Kalau Gradle mengeluh butuh JVM 17, arahkan `JAVA_HOME` ke JDK bawaan Android Studio, misalnya
`C:\Program Files\Android\Android Studio\jbr`.

## Struktur kode

Package: `id.fredyns.calendar_watch`

| Folder | Isi |
|---|---|
| `domain/` | Logika murni: penyusunan ring dan busur (`DialPlanner`), perhitungan waktu salat (`PrayerCalculator`), konstanta dial (`DialConfig`) |
| `data/` | Sumber data: kalender, akun, lokasi, tema, dan gambar latar |
| `render/` | Penggambar dial di Canvas, dipakai bersama oleh aplikasi, wallpaper, dan widget |
| `wallpaper/` | Live wallpaper untuk lockscreen |
| `widget/` | Widget layar utama |
| `lock/` | Layanan aksesibilitas untuk tombol kunci layar |

## Dokumen lain

- [Rencana pengembangan](rencana-calendar-prayer-lockscreen.md): aturan desain dan konstanta dial
- [Perhitungan Waktu Solat](docs/perhitungan-waktu-solat.md): metode dan parameter perhitungan
