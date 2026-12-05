# Rencana Pengembangan Calendar & Prayer Lockscreen

Versi 1.1 · 4 Desember 2026 · Bahasa: Kotlin · Target uji utama: Vivo Y400 dengan OriginOS 6.

Dokumen ini adalah rencana implementasi, bukan bukti aplikasi sudah berjalan pada perangkat. Diagram pendamping: [calendar-prayer-lockscreen.mmd](calendar-prayer-lockscreen.mmd). Referensi visual: [Smartwatch Calendar Rings at 10_10.png](Smartwatch%20Calendar%20Rings%20at%2010_10.png).

### Perubahan dari v1.0

- Jadwal salat dihitung sendiri di perangkat; API EQuran, Retrofit, Room, dan WorkManager dihapus. Tidak ada izin INTERNET.
- Lokasi: bila waktu salat berikutnya kurang dari 30 menit lagi dan lokasi sudah berpindah jauh, jadwal dihitung ulang.
- Titik salat tetap tampil sampai 1 jam setelah waktunya, lalu hilang.
- Fade memakai satu `SweepGradient` sebagai mask: penuh sampai +6 jam, turun ke 0 tepat di +12 jam, sehingga area tepat di belakang jarum menjadi jeda kosong.
- Jarum detik hanya di layar aplikasi; tidak ada di lockscreen, wallpaper home, maupun widget.
- Konstanta `MAX_CALENDAR_RINGS` = 4. Ring 0 paling luar, tumbuh ke dalam, dengan preferensi ring sebelumnya.
- Sentuhan pada dial membuka aplikasi utama.
- Daftar agenda dan tanggal berada di dalam dial, mengikuti gambar referensi.
- Ditambahkan widget layar utama sebagai permukaan kedua sekaligus cadangan bila lockscreen NO-GO.
- Gambar ulang per menit + tepat di batas berikutnya (bukan tiap detik) untuk wallpaper; `lockHardwareCanvas()`; `onComputeColors()`.
- Zona dial mengikuti zona perangkat; pemilihan zona dial dihapus.
- Validasi rilis diringankan untuk proyek dengan satu perangkat target.

## 1. Hasil yang dituju dan ruang lingkup

Aplikasi Android native menampilkan jam analog 12 jam, agenda kalender sebagai busur konsentris, dan waktu salat sebagai titik hijau. Satu renderer Canvas dipakai di tiga permukaan:

| Permukaan | Peran | Jarum detik | Pembaruan |
|---|---|---|---|
| Layar aplikasi (Activity, Compose) | Tampilan lengkap, daftar agenda penuh, pengaturan, preview waktu simulasi | Ya | Tiap 1 detik saat terlihat |
| Live wallpaper (lockscreen, dan home bila OEM menerapkan ke keduanya) | Permukaan utama MVP | Tidak | Tiap ganti menit + tepat di batas berikutnya |
| Widget layar utama (AppWidget) | Permukaan kedua; cadangan bila lockscreen NO-GO | Tidak | Jarum oleh sistem; busur di batas berikutnya, latensi menit |

Semua data dihitung atau dibaca di perangkat; tidak ada backend dan tidak ada akses jaringan.

MVP mencakup onboarding, sumber lokasi (otomatis atau manual), pemilihan kalender, pengaturan posisi/ukuran dial, preview, daftar agenda, diagnosis kompatibilitas wallpaper, dan widget. Judul agenda disembunyikan secara default pada lockscreen dan widget; pengguna dapat mengaktifkannya secara eksplisit. Warna dan waktu tetap ditampilkan tanpa judul.

Tidak ada steps, indikator baterai, sensor aktivitas, atau dial 24 jam. Alarm/azan, editor kalender, tema Vivo proprietary, root, dan pengganti autentikasi sistem berada di luar lingkup.

## 2. Aturan desain yang mengikat

| ID | Aturan | Perilaku yang harus terlihat |
|---|---|---|
| D01 | Angka dan jarum | Angka 1–12 masing-masing sekali, 12 di atas. Jarum jam dan menit di semua permukaan; jarum detik hanya di layar aplikasi. |
| D02 | Tanpa steps/baterai | Tidak ada angka, ikon, izin, atau pengambilan data terkait fitur tersebut. |
| D03 | Horizon setengah terbuka | Kalender dan salat yang akan datang hanya ditampilkan dalam `[N, N+12h)`, dengan N = snapshot now yang sama untuk seluruh frame. |
| D04 | Hilangkan masa lalu | Event berakhir `<=N` tidak tampil; event aktif dimulai visualnya di N. Titik salat tampil selama `N < p+1h`, lalu hilang. |
| D05 | Opacity berbasis waktu | Satu mask global: alpha 1 pada `[N, N+6h]`, turun linear ke 0 tepat di N+12h. Area tepat di belakang jarum (sekitar +11h sampai +12h) praktis kosong dan menjadi jeda yang memisahkan masa depan jauh dari saat ini. |
| D06 | Prayer dots | Hanya Subuh, Dzuhur, Ashar, Maghrib, Isya; hijau, diameter identik. Titik yang akan datang mengikuti mask D05. Titik yang sudah lewat (maksimal 1 jam) berada di jeda kosong di belakang jarum dan digambar dengan `PRAYER_PAST_ALPHA`. |
| D07 | Urutan layer | Dari atas: prayer dots, kalender, jarum, angka jam, teks dalam dial. Titik boleh menutupi ring kalender terluar. |
| D08 | Overlap kalender | Event yang waktunya tumpang tindih memakai ring berbeda, maksimal `MAX_CALENDAR_RINGS` (default 4). Ring 0 paling luar. Kelebihan masuk overflow. |
| D09 | All-day | Tampil di daftar, tanpa busur durasi. Bila ada all-day relevan, tampilkan satu lingkaran tipis penuh pada edge terluar dengan alpha tetap. |
| D10 | Lebih dari horizon | Kalender/salat pada tepat +12h atau sesudahnya tidak ditampilkan, termasuk dalam daftar horizon. |
| D11 | Sentuhan | Ketukan pada area dial membuka aplikasi utama. Agenda baru tampil setelah keyguard dibuka oleh pengguna. |
| D12 | Teks dalam dial | Daftar agenda (maksimal `AGENDA_MAX_ROWS` baris + "+N lainnya") di bagian atas dalam dial dan tanggal di bagian bawah, seperti gambar referensi. |

Keputusan detail: edge berarti perimeter lingkaran dial, bukan bingkai persegi layar. Indikator all-day adalah status tanggal, sehingga berupa lingkaran penuh beralpha tetap dan dikecualikan dari mask D05. Satu indikator meskipun ada beberapa all-day. Daftar all-day mencakup rentang tanggal yang beririsan dengan horizon; label "hari ini"/"besok" membedakannya saat melewati tengah malam.

Contoh wajib: now 10:00, horizon berakhir 22:00. Event 08:00–20:00 menjadi busur 10:00–20:00: penuh 10:00–16:00 lalu fade 16:00–20:00 mengikuti fungsi global 16:00–22:00; **jangan menambahkan busur kosong 20:00–22:00**. Event 21:00–23:00 hanya tampak 21:00–22:00 dengan alpha sangat rendah, dan event mulai 22:00 tidak tampak. Dzuhur 09:30 masih tampil di belakang jarum sampai 10:30.

## 3. Konstanta

Semua nilai berada di satu objek konfigurasi domain (`DialConfig`) agar mudah diubah dan diuji. Nilai dp dibulatkan terhadap density secara konsisten.

| Konstanta | Default | Catatan |
|---|---|---|
| `HORIZON` | 12 jam | Sama dengan satu putaran dial. |
| `FADE_START` | 6 jam | Alpha mulai turun. |
| `MAX_CALENDAR_RINGS` | 4 | Ruang radius untuk 4 ring selalu dicadangkan, sehingga tata letak dial tidak bergeser. |
| `PRAYER_PAST_VISIBLE` | 1 jam | Titik salat hilang setelah `p + 1h`. |
| `PRAYER_PAST_ALPHA` | 1.0 | Alpha titik yang sudah lewat; dapat diturunkan bila perlu dibedakan. |
| `PRAYER_RECHECK_WINDOW` | 30 menit | Jendela cek lokasi sebelum salat berikutnya. |
| `LOCATION_RECALC_DISTANCE_KM` | 25 km | ±1 menit pergeseran waktu salat pada arah timur–barat di khatulistiwa. |
| `LOCATION_MAX_AGE` | 15 menit | Lokasi terakhir yang lebih tua dari ini memicu permintaan lokasi baru. |
| `AGENDA_MAX_ROWS` | 3 | Baris daftar di dalam dial. |
| `RING_STROKE` / `RING_GAP` / `EDGE_STROKE` | 5dp / 2dp / 1dp | Dari uji visual emulator; dikalibrasi ulang di Y400. |
| `DOT_DIAMETER` | 10dp | Sama untuk semua titik salat. |
| `IHTIYAT` | 2 menit | Parameter awal metode Kemenag; dikalibrasi di M3. |

## 4. Status verifikasi platform

Baris bertanda **v1.0** diperiksa terhadap dokumentasi primer pada 4 Desember 2026. Baris bertanda **M0** belum diverifikasi dan menjadi item uji perangkat.

| Topik | Temuan dan implikasi | Status |
|---|---|---|
| Live wallpaper | Service perlu `BIND_WALLPAPER`, intent service wallpaper, metadata XML, dan `onCreateEngine()`. Engine dapat lebih dari satu; jangan menyimpan state Surface global. [WallpaperService](https://developer.android.com/reference/android/service/wallpaper/WallpaperService) | v1.0 |
| Memasang wallpaper | `ACTION_CHANGE_LIVE_WALLPAPER` + `EXTRA_LIVE_WALLPAPER_COMPONENT` membuka preview sistem. `FLAG_LOCK` tidak membuktikan OEM mengizinkan lockscreen-only. Pada API 34+, `getWallpaperInfo(FLAG_LOCK)` membantu diagnosis; null bukan bukti tunggal kegagalan. [WallpaperManager](https://developer.android.com/reference/android/app/WallpaperManager) | v1.0 |
| Lifecycle | `onVisibilityChanged` membedakan terlihat/tersembunyi; hentikan render saat tersembunyi. [WallpaperService.Engine](https://developer.android.com/reference/android/service/wallpaper/WallpaperService.Engine) | v1.0 |
| Kanvas hardware | `SurfaceHolder.lockHardwareCanvas()` (API 26) agar `saveLayer` + `SweepGradient` + `DST_IN` dirender GPU. | M0 |
| Warna sistem | `Engine.onComputeColors()` mengembalikan `WallpaperColors` gelap agar jam/notifikasi sistem memakai teks terang. | M0 |
| Sentuhan wallpaper | Home: launcher biasanya meneruskan tap lewat `onCommand(COMMAND_TAP)` atau `onTouchEvent`. Lockscreen: SystemUI umumnya tidak meneruskan sentuhan ke wallpaper. Memulai Activity dari engine terkena [pembatasan background activity start](https://developer.android.com/guide/components/activities/background-starts). | M0 |
| Lokasi dari wallpaper | Izin lokasi "saat aplikasi digunakan" mungkin tidak berlaku untuk proses wallpaper yang tidak punya Activity terlihat. | M0 |
| Kalender | Calendar Provider memerlukan izin baca. Gunakan Instances untuk setiap occurrence, termasuk event berulang. [Calendar Provider](https://developer.android.com/identity/providers/calendar-provider) | v1.0 |
| Widget | `AnalogClock` didukung di RemoteViews; ikon jarum/dial kustom tersedia sejak API 31. Bitmap RemoteViews punya batas memori. | M0 |
| Activity di lockscreen | `setShowWhenLocked(true)` bukan pengganti keyguard. `KeyguardManager.requestDismissKeyguard()` meminta pengguna membuka kunci. [Activity](https://developer.android.com/reference/android/app/Activity#setShowWhenLocked(boolean)) | v1.0 |
| OriginOS | Halaman resmi menunjukkan kustomisasi lockscreen, tetapi tidak membuktikan API publik untuk renderer ini atau mematikan jam sistem di Y400. [OriginOS 6](https://www.vivo.com/pg/originos) | v1.0 |

Saat kickoff, catat SDK stabil yang tersedia di SDK Manager, versi AGP/Kotlin/Compose yang kompatibel, lalu kunci dependency. minSdk 26; widget hanya didaftarkan pada API 31+. Catat API level sebenarnya di Y400.

## 5. Gerbang PoC M0: wallpaper, sentuhan, lokasi, widget

Kerjakan sebelum integrasi data, estimasi 3 hari kerja, dengan data dummy agar kegagalan OEM tidak bercampur dengan kegagalan kalender.

1. Catat model code, region ROM, build OriginOS, API level, patch keamanan, resolusi, density, serta tema/launcher aktif. Periksa fitur `android.software.live_wallpaper` dan handler preview intent.
2. Buat APK minimal: angka 1–12, jarum jam/menit, dua busur overlap dengan mask `SweepGradient`, lima titik hijau (satu di antaranya sudah lewat), edge all-day, dan daftar contoh di dalam dial. Gunakan `lockHardwareCanvas()`. Tambahkan offset/scale agar aman dari jam sistem, fingerprint, kamera, dan notifikasi.
3. Deklarasikan wallpaper service yang dilindungi `android.permission.BIND_WALLPAPER` dengan metadata XML `<wallpaper>`, dan terapkan `onComputeColors()`.
4. Buka preview melalui WallpaperManager. Rekam pilihan yang disediakan picker: home, home+lock, atau lock saja. Jangan memakai hidden API.
5. Implementasikan surface lifecycle, `onVisibilityChanged`, resize, dan cleanup. Uji engine preview dan engine aktif bersamaan.
6. Uji lock/unlock 20 siklus, fingerprint/PIN, notifikasi, sleep/wake, reboot, mode hemat daya, perubahan wallpaper, dan proses dihentikan sistem.
7. Periksa jam bawaan: bisa diperkecil/disembunyikan lewat pengaturan resmi? Jika tidak, uji layout berdampingan. AOD diuji terpisah.
8. **Sentuhan:** apakah tap sampai ke engine di lockscreen dan di home? Apakah engine bisa memulai Activity, dan apakah Activity dengan `requestDismissKeyguard()` meminta PIN/fingerprint? Bila tap di lockscreen tidak sampai, periksa apakah pintasan lockscreen resmi OriginOS dapat membuka aplikasi.
9. **Lokasi:** dengan izin coarse "saat aplikasi digunakan", apakah `getLastKnownLocation`/`getCurrentLocation` berhasil dari engine saat lockscreen terlihat? Catat hasilnya untuk keputusan di bagian 7.
10. **Widget:** AppWidget dengan tiga lapis (bitmap bawah, `AnalogClock` tanpa jarum detik, bitmap atas) di launcher OriginOS; tap membuka aplikasi; cek apakah widget tetap diperbarui setelah beberapa jam.
11. Simpan screenshot/video, log lifecycle tanpa judul agenda, tabel hasil, dan keputusan kelayakan.

| Hasil PoC | Keputusan |
|---|---|
| Wallpaper terlihat pada lockscreen, autentikasi normal, layout layak | GO untuk MVP lockscreen. Home+lock dapat diterima bila lock-only tidak tersedia dan konsekuensinya dijelaskan. |
| Terlihat tetapi jam sistem tidak bisa dihilangkan | GO bersyarat bila layout kompromi direview dan diterima. |
| Hanya berfungsi di home atau tertutup tema OEM | NO-GO lockscreen pada firmware tersebut. Opsi: widget layar utama + layar aplikasi sebagai produk utama; perlu keputusan pengguna. |
| Tap di lockscreen tidak sampai ke engine | Tidak memblokir. D11 berlaku di home, widget, dan aplikasi; lockscreen memakai pintasan OEM bila ada. Batasan didokumentasikan. |
| Lokasi tidak tersedia dari engine | Tidak memblokir. Pilih salah satu jalur di bagian 7 (cek saat aplikasi dibuka, atau izin lokasi latar belakang). |

Jangan menjadikan accessibility service, overlay permission, full-screen intent, penonaktifan keyguard, atau pengecualian baterai sebagai trik default.

## 6. Arsitektur dan model data

Alur utama: sumber data → repository → snapshot domain immutable → layout waktu/ring → renderer Canvas → wallpaper, widget, atau layar aplikasi. Tidak ada query atau perhitungan berat di render thread.

| Komponen | Tanggung jawab |
|---|---|
| `app` | Compose: layar dial utama (dengan jarum detik), daftar agenda penuh, pengaturan, izin, preview waktu simulasi. |
| `data/location` | LocationManager (tanpa Google Play Services), lokasi manual, pemicu hitung ulang. |
| `data/calendar` | ContentResolver, Instances, ContentObserver, snapshot dalam memori. |
| `data/preferences` | DataStore: lokasi perhitungan (dibulatkan), kalender terpilih, ukuran, posisi, privasi. |
| `domain/prayer` | Perhitungan waktu salat murni Kotlin; parameter Kemenag. |
| `domain/dial` | Clock injectable, clipping, ring allocation, overflow, pemilihan all-day, batas waktu berikutnya. |
| `render` | RenderPlan → Canvas; mask gradient; tidak melakukan I/O. |
| `wallpaper` | Engine per Surface, scope lifecycle, penjadwalan frame, sentuhan. |
| `widget` | AppWidgetProvider, RemoteViews tiga lapis, alarm pembaruan inexact. |

Mulai sebagai satu app module dengan batas package. Gunakan coroutines/Flow dan structured concurrency. Wallpaper dan widget tidak bergantung pada ViewModel Activity.

Model minimum:

- `CalendarOccurrence(key, calendarId, begin: Instant, end: Instant, title?, displayColor, isAllDay)`. Key: eventId + begin asli occurrence.
- `AllDayOccurrence(key, startDate: LocalDate, endDateExclusive: LocalDate, title?)`.
- `PrayerLocation(lat, lon, source: AUTO|MANUAL, obtainedAt)`. Disimpan dibulatkan ke 0,01°.
- `PrayerDay(date, location, zone, fiveTimes: Map<Prayer, Instant?>, paramsVersion)`. Waktu yang tidak terdefinisi (lintang ekstrem) bernilai null dan tidak digambar.
- `ClockSnapshot(now, zone, timedEvents, allDayEvents, prayers, locationStatus, preferences)`.
- `RenderPlan(numbers, hands, showSecondHand, arcs[occurrenceKey, ringIndex, s, e, color], overflowCount, upcomingDots[instant], pastDots[instant], edgeVisible, agendaRows, dateLabel, nextBoundary)`.

Zona dial selalu mengikuti zona perangkat (`ZoneId.systemDefault()`), dan perubahan zona memicu perhitungan ulang. Dial 12 jam belum menangani transisi DST (jam berulang dipetakan ke sudut sama); ini batasan untuk zona di luar Indonesia.

## 7. Jadwal salat: perhitungan lokal dan lokasi

### Perhitungan

Implementasi sendiri di `domain/prayer`, tanpa jaringan: deklinasi matahari dan equation of time dari tanggal Julian, transit (Dzuhur), sudut jam untuk ketinggian matahari tertentu.

| Waktu | Parameter awal |
|---|---|
| Subuh | Matahari −20° |
| Dzuhur | Transit matahari |
| Ashar | Panjang bayangan = 1× benda + bayangan saat transit (Syafi'i) |
| Maghrib | Terbenam (−0,833°, refraksi + semidiameter) |
| Isya | Matahari −18° |
| Semua | + `IHTIYAT`, lalu dibulatkan ke atas ke menit |

Parameter ini adalah titik awal. Di M3, kalibrasi terhadap jadwal resmi Kemenag untuk minimal 6 kota di tiga zona (misalnya Banda Aceh, Jakarta, Bogor, Makassar, Kupang, Jayapura) dan tiga bulan berbeda; target selisih ≤1 menit. Data referensi disimpan sebagai fixture test, bukan diambil saat runtime. Library `adhan` boleh dipakai di test sebagai pembanding, bukan dependency produksi.

Perhitungan untuk hari ini dan besok hanya butuh mikrodetik, jadi tidak perlu cache tabel. Hitung ulang saat tanggal berubah, zona berubah, lokasi berubah, atau parameter berubah.

### Sumber lokasi

- **Otomatis:** `ACCESS_COARSE_LOCATION` opsional (akurasi kota sudah cukup). Diminta dari Activity saat pengguna mengaktifkan.
- **Manual:** daftar ibu kota provinsi yang dibundel (koordinat diperiksa saat implementasi) atau input lintang/bujur. Dipakai bila izin ditolak.
- Lokasi tidak pernah dikirim ke mana pun dan tidak dicatat di log.

### Pemicu hitung ulang karena berpindah lokasi

```text
next = waktu salat berikutnya setelah N
bila mode otomatis dan (next - N) < PRAYER_RECHECK_WINDOW
   dan belum dicek untuk 'next' ini:
    loc = lastKnown bila umurnya < LOCATION_MAX_AGE, selain itu getCurrentLocation (daya rendah)
    tandai 'next' sudah dicek
    bila jarak(loc, lokasi perhitungan) > LOCATION_RECALC_DISTANCE_KM:
        simpan loc, hitung ulang hari ini dan besok, bangun ulang snapshot
```

Pengecekan dijalankan saat engine wallpaper terlihat, saat aplikasi dibuka, dan saat zona waktu berubah. Satu pengecekan per waktu salat mencegah permintaan lokasi berulang. Gagal mendapat lokasi berarti tetap memakai lokasi terakhir dan status ditampilkan di pengaturan.

Bila M0 membuktikan lokasi tidak tersedia dari proses wallpaper, ada dua jalur yang perlu diputuskan pengguna:

1. **Tanpa izin latar belakang (default):** pengecekan hanya saat aplikasi dibuka atau saat Activity aktif. Lebih sederhana dan privat, tetapi perpindahan tidak terdeteksi selama aplikasi tidak dibuka.
2. **`ACCESS_BACKGROUND_LOCATION`:** pengguna memilih "Izinkan sepanjang waktu" di pengaturan sistem. Pemicu bekerja dari wallpaper, dengan konsekuensi izin yang lebih sensitif.

## 8. Calendar Provider

Minta `READ_CALENDAR` dari Activity saat pengguna mengaktifkan fitur. Tidak perlu `WRITE_CALENDAR`. Bila ditolak/dicabut, jam dan salat tetap berjalan; kosongkan snapshot agenda. Tangani `SecurityException` bila izin berubah di tengah query.

Query `CalendarContract.Instances` untuk rentang waktu terbatas agar recurrence dan exception dikerjakan provider. Ambil event ID, calendar ID, begin/end, title, all-day, status, dan display color; filter kalender terpilih dan event canceled. Fallback ke warna kalender. Provider hanya berisi kalender yang tersinkron di perangkat.

Query IO async. ContentObserver memicu refresh dengan debounce; refresh juga saat engine terlihat, tanggal/zona/waktu berubah, dan izin/pilihan kalender berubah. Query ulang tiap 5 menit saat terlihat; filtering domain selalu memakai horizon persis 12 jam.

### Akun Google dan sinkronisasi

Login dan sinkronisasi kalender Google memakai akun bawaan Android, bukan Google Calendar API langsung. Aplikasi tidak menyimpan kata sandi atau token, tidak butuh Google Cloud Console, dan tetap tanpa izin INTERNET.

- Panel "Akun & kalender" (ketuk baris status di bawah dial) menampilkan akun yang punya kalender di perangkat (tabel `Calendars`) ditambah akun Google yang dipilih pengguna, sehingga tidak perlu `GET_ACCOUNTS`.
- "Hubungkan akun Google" membuka pemilih akun Android (`AccountManager.newChooseAccountIntent`, tipe `com.google`). Pemilih ini juga menyediakan "Tambah akun", dan login dikerjakan layar Google milik sistem. Memilih akun memberi aplikasi akses melihat akun itu, sehingga akun tampil walau kalendernya belum pernah tersinkron.
- Batasan terverifikasi di emulator API 37: aplikasi pihak ketiga tidak dapat menyalakan sync kalender akun Google. `setIsSyncable`/`setSyncAutomatically` diabaikan (status tetap tidak aktif), sehingga upaya itu tidak dipakai. Bila sync kalender akun belum aktif, panel menjelaskan langkahnya dan menyediakan tombol ke pengaturan sync serta "Buka Google Calendar" (aplikasi itu menyiapkan sync kalender saat pertama dibuka). Pada HP tanpa aplikasi/adapter Google Calendar, kalender Google tidak tersedia lewat Calendar Provider.
- "Sinkronkan sekarang" memanggil `ContentResolver.requestSync` dengan `SYNC_EXTRAS_MANUAL` + `EXPEDITED`. Saat aplikasi dibuka, sync biasa diminta untuk akun Google yang auto-sync kalendernya aktif, maksimal sekali per 15 menit.
- Status "sync otomatis aktif/mati" dan "menyinkronkan…" dibaca dengan izin normal `READ_SYNC_SETTINGS` dan `READ_SYNC_STATS`. Bila auto-sync mati, tombol membuka pengaturan sync sistem; aplikasi tidak mengubah pengaturan itu sendiri.
- Kalender yang ditampilkan dapat dipilih per kalender. Yang disimpan adalah daftar kalender yang disembunyikan (`CALENDAR_ID NOT IN …`), sehingga kalender baru, misalnya setelah akun Google tersinkron pertama kali, langsung tampil tanpa perlu dicentang.
- Data yang selesai disinkronkan masuk lewat ContentObserver yang sudah ada.

All-day dinormalisasi dari tanggal UTC provider menjadi LocalDate dengan akhir eksklusif; jangan dianggap event 00:00 lokal. Verifikasi representasi provider di perangkat. [Calendar event columns](https://developer.android.com/reference/android/provider/CalendarContract.EventsColumns)

Snapshot kalender hanya di memori; tidak disimpan ke disk. Sebelum unlock pertama setelah reboot, tampilkan jam dan salat saja (lokasi perhitungan disimpan di device-protected storage bila perlu, karena bukan data agenda); agenda dimuat setelah pengguna membuka kunci.

## 9. Algoritma waktu, opacity, dan geometri

Gunakan Instant untuk perbandingan dan Duration untuk horizon. Ambil N satu kali per RenderPlan dengan Clock yang dapat diganti FakeClock di test.

```text
H = N + HORIZON
F = N + FADE_START
untuk setiap timed occurrence dengan begin < end:
    s = max(begin, N); e = min(end, H)
    simpan hanya bila s < e
untuk setiap waktu salat p:
    upcoming bila N <= p dan p < H
    past     bila p < N dan N < p + PRAYER_PAST_VISIBLE
alpha(t) = 1                       bila N <= t <= F
           (H - t) / (H - F)       bila F < t < H
           0                       selainnya
```

Sudut Android Canvas: 0° di kanan, searah jarum jam. Dengan detik lokal sejak 00:00:

```text
theta(t) = ((secondsOfDay(t) mod 43200) / 43200) * 360 - 90
sweep(s,e) = durationSeconds(s,e) / 43200 * 360
```

Sweep selalu positif; event melewati pukul 12 tidak boleh menghasilkan sweep negatif. Event yang menutupi seluruh horizon menjadi lingkaran penuh dengan ujung tepat di jarum.

### Mask fade dengan satu SweepGradient

Karena alpha hanya bergantung pada waktu, dan dalam 12 jam setiap waktu punya satu sudut, fade cukup diterapkan sekali untuk seluruh lapisan:

```text
layer = canvas.saveLayer(dialBounds)
    gambar semua busur kalender (opaque, butt cap)
    gambar titik salat upcoming (opaque)
    mask = SweepGradient(cx, cy,
             colors    = [hitam α1, hitam α1, hitam α0],
             positions = [0.0,      0.5,      1.0])
    mask.localMatrix = rotate(theta(N))
    paint.xfermode = PorterDuff DST_IN
    canvas.drawCircle(cx, cy, rOuter + margin, paint)
canvas.restoreToCount(layer)
```

Posisi 0,5 = 180° = +6 jam; posisi 1,0 = 360° = +12 jam dengan alpha 0. Lompatan dari alpha 0 ke 1 terjadi tepat di sudut jarum, sehingga sisi belakang jarum menjadi jeda kosong. Ini menggantikan pemecahan busur menjadi segmen 0,5° di v1.0.

Event zero/negative duration tidak dibuat busur. Daftar timed mengikuti clipping yang sama, diurutkan s, e, key; tampilkan status sedang berlangsung.

## 10. Alokasi ring dan urutan menggambar

Interval partitioning atas rentang hasil clip `[s,e)`, dengan preferensi ring sebelumnya agar busur tidak melompat antar-frame:

```text
sort intervals by (s, e, stableKey)
active = minHeap(end, ring); free = sortedSet(0 until MAX_CALENDAR_RINGS)
for interval in sorted:
    while active.min.end <= interval.s: free.add(active.pop.ring)
    bila free kosong: overflow += 1 (tidak digambar, tetap di daftar); lanjut
    prev = previousRing[interval.key]
    ring = prev bila prev ada di free, selain itu free.min
    free.remove(ring); assign ring; active.push(interval.e, ring)
previousRing = hasil assign
```

Semua ring 0..max−1 dianggap tersedia sejak awal (ruangnya memang dicadangkan). Akibatnya event yang sedang berjalan selalu bisa tetap di ring sebelumnya selama ring itu bebas, dan overflow hanya terjadi bila lebih dari `MAX_CALENDAR_RINGS` event berjalan bersamaan. Konsekuensinya, nomor ring yang dipakai tidak selalu serapat mungkin (misalnya event tunggal tetap di ring 1 setelah tetangganya selesai); ini dipilih demi stabilitas visual.

Radius: `r(i) = rRing0 - i*(RING_STROKE + RING_GAP)`, dengan ring 0 paling luar. Karena ruang untuk `MAX_CALENDAR_RINGS` selalu dicadangkan, angka jam dan teks tidak bergeser dan tidak perlu kompresi dinamis. Edge all-day berada di luar ring 0. Titik salat berada di radius ring 0, sehingga posisinya tetap.

Overflow: event ke-5 dan seterusnya yang serentak tidak digambar sebagai busur, tetap masuk daftar, dan jumlahnya ditampilkan di baris "+N lainnya".

Urutan draw belakang → depan:

1. Background dan dasar dial.
2. Teks dalam dial: daftar agenda (atas) dan tanggal (bawah).
3. Angka 1–12 dan tick.
4. Jarum jam, menit, dan jarum detik (hanya layar aplikasi).
5. Edge all-day (alpha tetap).
6. Layer mask: busur kalender + titik salat upcoming, lalu `DST_IN` gradient.
7. Titik salat past dengan `PRAYER_PAST_ALPHA`.

## 11. Permukaan tampilan, pembaruan, dan sentuhan

### Live wallpaper

- Saat terlihat, jadwalkan frame berikutnya pada waktu paling awal dari: ganti menit berikutnya, akhir event berikutnya, `p + PRAYER_PAST_VISIBLE` berikutnya, atau pergantian tanggal. `RenderPlan.nextBoundary` menghitungnya. Latensi perubahan ≤1 detik tanpa tick per detik.
- Saat hidden/surface destroyed, batalkan semua jadwal dan observer. Saat terlihat lagi, ambil N baru sebelum frame pertama.
- `setTouchEventsEnabled(true)`; tap tunggal di dalam lingkaran dial (bukan seluruh layar) memulai `MainActivity`. Di lockscreen, Activity memanggil `requestDismissKeyguard()` sebelum menampilkan agenda. Perilaku sebenarnya bergantung hasil M0.
- `onComputeColors()` mengembalikan warna gelap tanpa `HINT_SUPPORTS_DARK_TEXT`.
- Implementasi awal (`DialWallpaperService`): dial di tengah layar, diameter 90% sisi terpendek, tanpa jarum detik. Data (kalender dan jadwal salat dari lokasi tersimpan) dimuat saat terlihat dan saat kalender berubah; engine tidak meminta lokasi sendiri. Tap di home datang lewat `COMMAND_TAP`, di tempat lain lewat `onTouchEvent`. Aplikasi menampilkan "Pasang jam di lockscreen ›" selama wallpaper ini belum aktif.
- Hasil emulator (API 37, Pixel launcher): picker menawarkan home, lock saja, atau keduanya; wallpaper tampil di lockscreen di bawah jam dan notifikasi sistem. Tap di lockscreen **tidak** sampai ke engine (keyguard hanya menampilkan "Swipe up to open"), jadi D11 di lockscreen tetap harus diuji di Y400.

### Layar aplikasi

- Dial penuh dengan jarum detik, tick 1 detik selaras batas detik, hanya saat Activity resumed.
- Daftar agenda lengkap (termasuk overflow), status lokasi dan izin, pengaturan, preview waktu simulasi.

### Widget layar utama

- RemoteViews tiga lapis dalam FrameLayout: bitmap bawah (dasar, teks, angka) → `AnalogClock` dengan dial transparan dan tanpa jarum detik → bitmap atas (edge, busur, titik).
- Bitmap atas diperbarui di `nextBoundary` memakai alarm inexact (tanpa izin exact alarm), plus `updatePeriodMillis` 30 menit sebagai cadangan, dan setiap kali engine wallpaper terlihat bila wallpaper juga aktif. Latensi busur dan titik dapat beberapa menit; jarum tetap akurat karena digerakkan sistem.
- Ukuran bitmap dibatasi agar di bawah batas memori RemoteViews.
- Tap pada widget membuka aplikasi melalui `PendingIntent`.

## 12. Izin, privasi, dan performa

- Runtime permission: `READ_CALENDAR` opsional, `ACCESS_COARSE_LOCATION` opsional (diminta otomatis hanya saat pertama dibuka; berikutnya lewat panel), `ACCESS_BACKGROUND_LOCATION` hanya bila jalur 2 di bagian 7 dipilih. Izin normal tambahan: `READ_SYNC_SETTINGS`, `READ_SYNC_STATS`. Tidak ada INTERNET, sensor, overlay, accessibility, notifikasi, atau exact alarm.
- Tidak ada wake lock permanen, foreground service, atau WorkManager untuk jam.
- Jangan log judul/lokasi agenda, koordinat, atau respons kalender mentah. Status diagnostik memakai jumlah dan kode error.
- Target performa: p95 draw ≤16ms di Y400 dengan 4 ring penuh, lima titik, dan teks; tidak ada I/O di render thread. Cache objek Paint, Path, dan layout teks.

## 13. Rencana pengujian

### Domain dan rendering

| Kasus | Hasil wajib |
|---|---|
| N=10:00, event 08–20 | Clip 10–20; alpha 1 hingga 16; 18 → 2/3; 20 → 1/3. Tidak ada busur 20–22. |
| Event berakhir tepat N / mulai tepat N / mulai tepat H | Tidak tampil / tampil dari N / tidak tampil. |
| Alpha di +6h, +9h, mendekati +12h | 1; 0,5; mendekati 0. Tepat setelah jarum alpha 1. |
| Salat p = N | Tampil sebagai upcoming. |
| Salat p = N − 59 menit / N − 60 menit | Tampil (past) / hilang. |
| Salat tepat H | Tidak tampil. |
| N=23:00, event 22–02, salat besok | Event clip 23–02; waktu besok dihitung untuk tanggal besok. |
| Overlap A10–12, B11–13, C12–14 | Dua ring; A dan C boleh berbagi. |
| 5 event serentak | 4 ring terisi, overflow = 1, event kelima ada di daftar. |
| Event aktif kehilangan tetangga | Tetap di ring sebelumnya bila ring itu masih bebas. |
| All-day tunggal/multi-day/beberapa | Tanpa busur; satu edge penuh; hilang setelah tanggal akhir eksklusif. |
| Jarum detik | Ada di RenderPlan aplikasi, tidak ada di wallpaper/widget. |
| `nextBoundary` | Menit berikutnya, atau lebih awal bila ada event berakhir / titik salat kedaluwarsa. |

Property tests: semua busur dalam horizon; s<e; tidak ada overlap pada ring sama; ring < `MAX_CALENDAR_RINGS` atau overflow; overflow hanya bila concurrency > max; hasil deterministik. Satu set screenshot test dengan FakeClock di density Y400 untuk seam jarum, fade, layer, dan ukuran titik.

### Jadwal salat dan lokasi

- Perhitungan vs fixture Kemenag: 6 kota × 3 bulan, selisih ≤1 menit setelah kalibrasi.
- Pergantian tanggal, bulan, tahun; perubahan zona (WIB → WITA).
- Pemicu lokasi dengan FakeClock + lokasi palsu: 31 menit sebelum salat → tidak cek; 29 menit → cek sekali; jarak 24 km → tidak hitung ulang; 26 km → hitung ulang; cek kedua untuk salat yang sama → dilewati.
- Izin lokasi ditolak/dicabut → lokasi manual dipakai, tidak crash.

### Integrasi Android (di Y400)

- Calendar: event berulang, exception/canceled, dua kalender, warna, edit/hapus saat terlihat, izin dicabut. Bandingkan dengan aplikasi kalender di perangkat.
- Lifecycle wallpaper: preview + engine aktif, resize, process death, reboot sebelum/sesudah unlock, ganti tema, hemat daya.
- Sentuhan: tap di home, lockscreen (sesuai hasil M0), dan widget membuka aplikasi; keyguard tetap meminta autentikasi.
- Widget: pembaruan busur setelah event berakhir dan setelah beberapa jam idle.
- Daya: satu malam (8 jam layar mati) dengan aplikasi aktif dibandingkan dengan wallpaper statis. Laporkan selisih persentase baterai; target ≤1 poin.

## 14. Milestones

Estimasi 15–19 hari kerja untuk satu developer Android berpengalaman, setelah lingkungan build siap. Lebih rendah dari v1.0 karena API/cache/validasi berat dihapus, tetapi ditambah widget, perhitungan salat sendiri, dan lokasi.

| Milestone | Estimasi | Keluaran dan syarat keluar |
|---|---|---|
| M0: feasibility | 3 hari | APK dummy + bukti Y400 untuk wallpaper, sentuhan, lokasi, widget; keputusan tertulis. |
| M1: domain/renderer | 3 hari | Clipping, mask gradient, allocator dengan max ring dan sticky, `nextBoundary`, teks dalam dial; unit dan screenshot test lulus. |
| M2: kalender | 3 hari | READ_CALENDAR, Instances/observer, recurrence, all-day, izin dicabut. |
| M3: salat + lokasi | 2–3 hari | Perhitungan lokal terkalibrasi, lokasi manual/otomatis, pemicu 30 menit/25 km, jalur lokasi sesuai hasil M0. |
| M4: aplikasi + wallpaper | 2–3 hari | Layar aplikasi dengan jarum detik, pengaturan, privasi, lifecycle, sentuhan, `onComputeColors`. |
| M5: widget | 1–2 hari | AppWidget tiga lapis, alarm inexact, tap membuka aplikasi. |
| M6: validasi | 1–2 hari | Uji perangkat, satu malam daya, signed APK, panduan dan batasan. |

M2 dan M3 dapat dikerjakan paralel setelah M1. Bila M0 NO-GO untuk lockscreen, M5 (widget) dan layar aplikasi menjadi produk utama setelah keputusan pengguna.

## 15. Acceptance criteria rilis

- [ ] AC01: bukti video/screenshot di lockscreen Vivo Y400 dengan firmware/region/API level dan pilihan picker; bukan preview atau emulator.
- [ ] AC02: PIN/fingerprint dan notifikasi berfungsi; jam bawaan dan AOD dijelaskan.
- [ ] AC03: angka 1–12 tampil; jarum detik hanya di layar aplikasi; tidak ada steps/baterai.
- [ ] AC04: horizon `[N,N+12h)`; event lewat hilang; saat terlihat, perubahan tercermin ≤1 detik di wallpaper.
- [ ] AC05: alpha 1 sampai +6h, 0,5 di +9h, 0 di +12h; jeda kosong di belakang jarum terlihat.
- [ ] AC06: titik salat hijau berdiameter sama; tampil sampai `p+1h` lalu hilang; layer salat > kalender > jarum > angka.
- [ ] AC07: maksimal `MAX_CALENDAR_RINGS` ring; allocator bebas overlap; overflow terlihat di daftar; busur tidak melompat ring tanpa alasan.
- [ ] AC08: all-day hanya daftar + satu edge penuh; tanggal akhir eksklusif benar.
- [ ] AC09: jadwal salat tanpa jaringan, selisih ≤1 menit dari fixture Kemenag; hitung ulang saat <30 menit sebelum salat dan pindah >25 km (dalam batas jalur lokasi yang dipilih).
- [ ] AC10: recurrence/update/delete kalender benar; izin kalender/lokasi dicabut tidak menyebabkan crash atau data lama.
- [ ] AC11: render berhenti saat hidden; resume menghitung N baru; reboot/unlock dan process death lulus.
- [ ] AC12: tap pada dial (home, widget, dan lockscreen bila didukung) membuka aplikasi; keyguard tetap meminta autentikasi.
- [ ] AC13: widget menampilkan dial tanpa jarum detik dan memperbarui busur setelah event berakhir.
- [ ] AC14: tidak ada jaringan, tidak ada I/O di render thread, tidak ada agenda/koordinat di log; privasi default teruji.
- [ ] AC15: APK bertanda tangan, catatan versi, panduan setup, daftar firmware teruji, dan batasan diketahui tersedia.

## 16. Paket penyerahan

Source Kotlin/Gradle dengan versi terkunci; APK bertanda tangan; fixture dan laporan test; bukti kelayakan M0; hasil uji daya satu malam; panduan memilih live wallpaper, widget, kalender, dan lokasi; daftar batasan firmware. Dokumen dan diagram ini menjadi referensi keputusan, bukan pengganti hasil PoC.
