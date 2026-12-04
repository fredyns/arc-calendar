# Rencana Pengembangan Calendar & Prayer Lockscreen

Versi 1.0 · 4 Desember 2026 · Bahasa: Kotlin · Target uji utama: Vivo Y400 dengan OriginOS 6 sebagaimana disebutkan pengguna.

Dokumen ini adalah rencana implementasi, bukan bukti aplikasi sudah berjalan pada perangkat. Diagram pendamping: [calendar-prayer-lockscreen.mmd](calendar-prayer-lockscreen.mmd). Aturan terbaru pengguna mengesampingkan saran lama tentang steps, baterai, titik salat berikutnya yang lebih besar, dan penanda yang sudah lewat.

## 1. Hasil yang dituju dan ruang lingkup

Aplikasi Android native menampilkan jam analog 12 jam, agenda kalender sebagai busur konsentris, dan waktu salat sebagai titik hijau. Compose digunakan untuk pengaturan dan preview; Android Canvas digunakan untuk renderer yang juga dipakai WallpaperService. Data tersedia offline setelah sinkronisasi pertama. Tidak membutuhkan backend sendiri.

MVP mencakup onboarding, pemilihan wilayah salat, pemilihan kalender, pengaturan posisi/ukuran dial, preview dengan waktu simulasi, daftar agenda, cache, serta diagnosis kompatibilitas wallpaper. Nama agenda disembunyikan secara default pada permukaan lockscreen; pengguna dapat mengaktifkannya secara eksplisit. Warna dan waktu tetap dapat ditampilkan tanpa judul.

Tidak ada steps, indikator baterai, sensor aktivitas, atau dial 24 jam dalam MVP. Alarm/azan, editor kalender, tema Vivo proprietary, root, dan pengganti autentikasi sistem berada di luar lingkup.

## 2. Aturan desain yang mengikat

| ID | Aturan | Perilaku yang harus terlihat |
|---|---|---|
| D01 | Angka 1–12 | Semua angka muncul sekali; 12 di atas; jam tetap memakai jarum jam dan menit. |
| D02 | Tanpa steps/baterai | Tidak ada angka, ikon, izin, atau pengambilan data terkait fitur tersebut. |
| D03 | Horizon setengah terbuka | Hanya waktu dalam `[N, N+12h)` ditampilkan, dengan N = snapshot now yang sama untuk seluruh frame. |
| D04 | Hilangkan masa lalu | Event berakhir `<=N` dan salat `<N` tidak tampil; event aktif dimulai visualnya di N. |
| D05 | Opacity berbasis waktu | Setiap bagian busur 0 sampai +6h alpha 1; setelah +6h turun linear menuju 0 pada +12h. Bukan satu alpha untuk seluruh event. |
| D06 | Prayer dots | Hanya Subuh, Dzuhur, Ashar, Maghrib, Isya; hijau, diameter identik, termasuk salat berikutnya. Alpha mengikuti waktu titik. |
| D07 | Urutan layer | Dari atas: prayer dots, kalender, angka jam. Titik boleh menutupi ring kalender terluar. |
| D08 | Overlap kalender | Event yang waktunya tumpang tindih memakai ring berbeda; tambah ring otomatis. |
| D09 | All-day | Tampil di daftar, tanpa busur durasi. Bila ada all-day relevan, tampilkan satu lingkaran tipis penuh pada edge terluar. |
| D10 | Lebih dari horizon | Kalender/salat pada tepat +12h atau sesudahnya tidak ditampilkan, termasuk dalam daftar horizon. |

Keputusan detail untuk menghilangkan ambiguitas: edge berarti perimeter lingkaran dial, bukan bingkai persegi layar. Indikator all-day adalah status tanggal, sehingga berupa lingkaran penuh dengan alpha tetap dan tidak mengikuti fade waktu. Ia merupakan pengecualian eksplisit bagi visual berbasis waktu; tidak mewakili event 24 jam. Gunakan satu indikator meskipun ada beberapa all-day. Daftar all-day mencakup rentang tanggal yang beririsan dengan horizon; label “hari ini”/“besok” membedakannya saat melewati tengah malam. Ini pilihan implementasi yang dapat disesuaikan saat review desain.

Contoh wajib: now 10:00, horizon berakhir 22:00. Event 08:00–20:00 menjadi busur 10:00–20:00: penuh 10:00–16:00 lalu fade 16:00–20:00. Bagian fade mengikuti fungsi global 16:00–22:00; **jangan menambahkan busur kosong 20:00–22:00**. Event 21:00–23:00 hanya tampak 21:00–22:00, dan event mulai 22:00 tidak tampak.

## 3. Verifikasi dokumentasi dan status kepastian

Dokumentasi web primer diperiksa pada 4 Desember 2026. Fakta platform dibedakan dari keputusan desain dan hal yang memerlukan perangkat fisik.

| Topik | Temuan terverifikasi dan implikasi |
|---|---|
| Live wallpaper | Service perlu `BIND_WALLPAPER`, intent service wallpaper, metadata XML, dan `onCreateEngine()`. Engine dapat berjumlah lebih dari satu; jangan menyimpan state Surface global. [WallpaperService](https://developer.android.com/reference/android/service/wallpaper/WallpaperService) |
| Memasang wallpaper | `ACTION_CHANGE_LIVE_WALLPAPER` dengan `EXTRA_LIVE_WALLPAPER_COMPONENT` membuka preview untuk konfirmasi sistem. `FLAG_LOCK` tidak membuktikan semua OEM mengizinkan lockscreen-only live wallpaper. Pada API 34+, `getWallpaperInfo(FLAG_LOCK)` dapat membantu diagnosis dengan package visibility yang benar; nilai null bukan bukti tunggal kegagalan. [WallpaperManager](https://developer.android.com/reference/android/app/WallpaperManager) |
| Lifecycle | `onVisibilityChanged` membedakan terlihat/tersembunyi; hentikan render saat tersembunyi. Callback flag wallpaper tersedia mulai API 34. [WallpaperService.Engine](https://developer.android.com/reference/android/service/wallpaper/WallpaperService.Engine) |
| Activity di lockscreen | `setShowWhenLocked(true)` menampilkan resumed Activity di atas lockscreen; ini bukan pengganti keyguard. Peluncuran Activity dari background dibatasi. [Activity](https://developer.android.com/reference/android/app/Activity#setShowWhenLocked(boolean)), [Background activity starts](https://developer.android.com/guide/components/activities/background-starts) |
| Kalender | Calendar Provider memerlukan izin baca untuk query langsung. Gunakan Instances untuk setiap occurrence, termasuk event berulang. [Calendar Provider](https://developer.android.com/identity/providers/calendar-provider) |
| Background sync | PeriodicWorkRequest minimum 15 menit dan eksekusinya dapat tertunda oleh optimasi daya. Karena itu bukan penggerak jarum, fade, atau batas horizon. [PeriodicWorkRequest](https://developer.android.com/reference/androidx/work/PeriodicWorkRequest) |
| EQuran | Kontrak endpoint, nama wilayah, periode bulanan, dan format waktu dikonfirmasi; rincian integrasi di bagian 6. [API Jadwal Shalat](https://equran.id/apidev/shalat) |
| OriginOS | Halaman resmi menunjukkan kustomisasi lockscreen, tetapi tidak membuktikan API publik untuk memasukkan renderer ini atau mematikan jam sistem di Y400. [OriginOS 6](https://www.vivo.com/pg/originos) |

Catatan SDK terkini: halaman [setup Android 17](https://developer.android.com/about/versions/17/setup-sdk) yang diperiksa masih menyebut paket Cinnamon Bun Preview dan Build-Tools 37.x. Jangan menyimpulkan status stabil hanya dari nomor versi atau tanggal. Saat kickoff, catat SDK stabil yang benar-benar tersedia di SDK Manager, versi AGP/Kotlin/Compose yang kompatibel, lalu kunci dependency. Usulan minSdk 26; compileSdk stabil terbaru dan targetSdk mengikuti kebutuhan distribusi yang diverifikasi pada saat rilis. Catat API level sebenarnya di Y400; nama OriginOS tidak cukup untuk menentukannya.

Belum dilakukan: panggilan langsung endpoint POST EQuran, uji respons produksi, pengujian APK, inspeksi tema Vivo, pengukuran daya, atau pembuktian lockscreen di perangkat. Endpoint dan contoh di dokumen bersumber dari dokumentasi; contract smoke test menjadi tugas milestone data.

## 4. Gerbang PoC WallpaperService dan feasibility lockscreen

Kerjakan sebelum integrasi data lengkap, estimasi 2–3 hari kerja. Gunakan data dummy agar kegagalan OEM tidak bercampur dengan kegagalan kalender/jaringan.

1. Catat model code, region ROM, build OriginOS, API level, patch keamanan, resolusi, density, serta tema/launcher aktif. Periksa fitur `android.software.live_wallpaper` dan tersedianya handler preview intent.
2. Buat APK minimal: angka 1–12, jarum, dua busur overlap, lima titik hijau ukuran identik, edge all-day, dan list contoh. Tambahkan pengaturan offset/scale agar aman dari jam sistem, fingerprint, kamera, notifikasi, serta crop/zoom wallpaper.
3. Deklarasikan exported wallpaper service yang dilindungi `android.permission.BIND_WALLPAPER`, intent `android.service.wallpaper.WallpaperService`, dan metadata XML `<wallpaper>`. Permission ini adalah proteksi binding service, bukan runtime permission yang diminta pengguna.
4. Buka preview melalui WallpaperManager dari layar konfigurasi. Rekam pilihan yang benar-benar disediakan picker: home, home+lock, atau lock saja. Jangan mengasumsikan flag dapat memaksa pilihan OEM; jangan memakai hidden API.
5. Implementasikan `onCreateEngine`, surface lifecycle, `onVisibilityChanged`, resize, dan cleanup. Render ulang segera saat terlihat kembali dengan now baru. Uji engine preview dan engine aktif bersamaan.
6. Uji lock/unlock minimal 20 siklus, fingerprint/PIN, notifikasi, sleep/wake, reboot, mode hemat daya, perubahan wallpaper, dan proses dihentikan sistem. Bedakan process death dari force-stop; setelah force-stop, buka aplikasi lagi sesuai perilaku Android.
7. Periksa jam bawaan: apakah bisa diperkecil/disembunyikan lewat pengaturan resmi? Jika tidak, uji layout berdampingan dan dokumentasikan batasannya. AOD diuji terpisah; wallpaper lockscreen tidak berarti renderer tampil di AOD.
8. Simpan screenshot/video, log lifecycle tanpa judul agenda, tabel hasil, dan keputusan kelayakan.

| Hasil PoC | Keputusan |
|---|---|
| Live wallpaper terlihat pada lockscreen, autentikasi normal, layout layak | GO untuk MVP lockscreen. Home+lock dapat diterima bila lock-only tidak tersedia dan konsekuensinya dijelaskan di konfigurasi. |
| Terlihat tetapi jam sistem tidak bisa dihilangkan | GO bersyarat hanya jika layout kompromi direview dan diterima; jangan menyebutnya pengganti jam native. |
| Hanya berfungsi di home atau tertutup tema OEM | NO-GO untuk target lockscreen pada firmware tersebut. Simpan renderer untuk preview/home; keputusan perubahan lingkup diperlukan sebelum MVP lockscreen dilanjutkan. |
| Activity showWhenLocked dapat tampil | Hanya eksperimen/manual preview; bukan fallback otomatis yang setara. Pembatasan background dan lifecycle membuatnya tidak menjamin muncul setiap layar dikunci. |

Jangan menjadikan accessibility service, overlay permission, full-screen intent, penonaktifan keyguard, atau permintaan pengecualian baterai sebagai trik default untuk mengganti lockscreen. Masalah yang benar-benar ditemukan di PoC harus punya bukti dan solusi spesifik.

## 5. Arsitektur dan model data

Alur utama: sumber data → repository → snapshot domain immutable → layout waktu/ring → renderer Canvas → wallpaper atau preview Compose. Pemisahan ini memungkinkan pengujian algoritma tanpa perangkat dan mencegah query/jaringan di render thread.

| Komponen | Tanggung jawab |
|---|---|
| `app/settings` | Compose, pemilihan kota/zone dan kalender, permission flow, status cache, preview waktu simulasi. |
| `data/prayer` | Retrofit/OkHttp, DTO adapter tervalidasi, Room, retry dan WorkManager. |
| `data/calendar` | ContentResolver, Instances, ContentObserver, snapshot lokal terbatas. |
| `data/preferences` | DataStore: wilayah, ZoneId wilayah, ZoneId dial, kalender, ukuran, posisi, privasi. |
| `domain` | Clock injectable, normalisasi, clipping, alpha, ring allocation, pemilihan all-day. Kotlin tanpa ketergantungan Canvas. |
| `render` | RenderPlan, pengukuran geometri, layer, teks, busur dan titik; tidak melakukan I/O. |
| `wallpaper` | Engine per Surface, lifecycle scope, penjadwalan frame, snapshot subscription. |

Mulai sebagai satu app module dengan batas package; ekstrak module jika build/test membutuhkannya. Gunakan coroutines/Flow dan structured concurrency. Wallpaper tidak bergantung pada ViewModel milik Activity; masing-masing Engine memiliki scope dan state render sendiri.

Model minimum:

- `CalendarOccurrence(key, calendarId, begin: Instant, end: Instant, title?, displayColor, isAllDay)`. Key: eventId + begin asli occurrence; tidak menggunakan begin hasil clip.
- `AllDayOccurrence(key, startDate: LocalDate, endDateExclusive: LocalDate, title?)`. Range tanggal dipertahankan terpisah dari waktu salat dan timed event.
- `PrayerDay(regionKey, date, regionZoneId, fiveTimes, fetchedAt, schemaVersion)`. Waktu lokal wilayah dikonversi menjadi Instant sebelum digabung dengan kalender.
- `ClockSnapshot(now, displayZone, timedEvents, allDayEvents, prayers, dataStatus, preferences)`.
- `RenderPlan(numbers, hands, arcs[occurrenceKey, ringIndex, s, e, color], dots[instant, radius, alpha], edgeVisible, agendaRows)`.
- `DataStatus`: fresh/cache/stale/missing/error; UI konfigurasi menampilkan penyebab tanpa menghalangi jam.

MVP menggunakan zona dial Indonesia: Asia/Jakarta, Asia/Makassar, atau Asia/Jayapura. Pilihan awal mengikuti perangkat jika cocok, selain itu pengguna memilih. Zona wilayah salat tetap eksplisit; jangan menganggap semua kota WIB. Jika zona wilayah berbeda dari dial, convert melalui Instant dan tampilkan label zona di pengaturan/list. Dukungan dial zona dengan transisi DST ditunda: jam lokal 12 jam dapat memetakan waktu berulang ke sudut sama; tidak boleh mengklaim algoritma ini menangani DST tanpa rancangan tambahan.

## 6. Integrasi API EQuran dan cache offline

Kontrak terverifikasi: base `https://equran.id/api/v2/shalat`, tanpa API key. `GET /provinsi`; `POST /kabkota` body `{"provinsi":"Jawa Barat"}`; `POST` base dengan body contoh berikut. Gunakan nama wilayah persis dari respons, bukan ID buatan. Respons dibungkus `code/message/data`; jadwal berada pada `data.jadwal[]`. Delapan waktu berupa `HH:mm`; renderer mengambil subuh, dzuhur, ashar, maghrib, isya. Bulan/tahun dikirim eksplisit. [Dokumentasi EQuran](https://equran.id/apidev/shalat)

```json
{
  "provinsi": "Jawa Barat",
  "kabkota": "Kota Bogor",
  "bulan": 12,
  "tahun": 2026
}
```

Rancangan aplikasi, bukan jaminan layanan:

1. Unduh bulan berjalan dan bulan berikutnya saat setup/perubahan wilayah, sehingga horizon yang melintasi tanggal/bulan/tahun tetap lengkap. Fetch tambahan hanya jika horizon belum tercakup.
2. Cache Room memakai kunci provinsi+kabkota+tahun+bulan dan tanggal; simpan fetchedAt, provenance, schemaVersion, serta ZoneId pilihan wilayah. Penggantian wilayah tidak boleh mencampur data kota lama.
3. Validasi HTTP, `code`, wilayah/periode balasan, tanggal valid, kelengkapan hari, dan parsing waktu. Abaikan field tambahan; respons invalid tidak menimpa cache baik. Update satu bulan secara transaksional.
4. Usulan TTL refresh 24 jam; ini kebijakan aplikasi, bukan SLA atau batas request API. Unique periodic work harian dengan network constraint, exponential backoff+jitter dan hormati Retry-After jika ada. Refresh tambahan saat aplikasi dibuka/cache hilang; hindari duplikasi request.
5. Saat offline, jadwal cache untuk tanggal yang benar tetap dipakai dan ditandai cache/stale di pengaturan. Jangan menggeser jadwal kemarin menjadi hari ini. Jika tanggal belum tersedia, hilangkan titik yang datanya tidak ada, tampilkan status data di konfigurasi; jam dan kalender tetap hidup.
6. Simpan hanya metadata region yang diperlukan; tidak perlu GPS atau izin lokasi untuk pemilihan kota manual. Kalender pribadi tidak dikirim ke EQuran. Rate limit/SLA/ketentuan atribusi perlu dicek sebelum distribusi karena tidak ditetapkan oleh halaman yang diperiksa.

## 7. Calendar Provider

Minta `READ_CALENDAR` dari Activity saat pengguna mengaktifkan fitur. Tidak perlu `WRITE_CALENDAR`. Bila ditolak/dicabut, render jam dan salat tetap berjalan; kosongkan snapshot agenda serta hentikan query yang memerlukan izin. Tangani `SecurityException` bila izin berubah di tengah query. [Calendar Provider](https://developer.android.com/identity/providers/calendar-provider)

Query `CalendarContract.Instances` untuk rentang waktu terbatas agar recurrence dan exception dikerjakan provider. Ambil event ID, calendar ID, begin/end, title, all-day, status, dan display color; filter kalender yang dipilih dan event canceled. Gunakan fallback warna kalender jika warna occurrence tidak tersedia. Provider hanya berisi kalender yang tersimpan/tersinkron di perangkat; aplikasi ini bukan sinkronisasi Google Calendar langsung.

Lakukan query IO async. ContentObserver memicu refresh dengan debounce; refresh juga saat Engine visible, tanggal/zona/waktu berubah, dan izin/pilihan kalender berubah. Query ulang sebelum buffer horizon habis, misalnya saat visible tiap 5 menit; filtering domain selalu menggunakan horizon persis 12 jam. Daftarkan observer selama diperlukan, lepaskan saat scope selesai.

Untuk all-day, normalisasikan representasi tanggal UTC provider menjadi LocalDate, dengan akhir eksklusif; jangan menganggapnya timed event pukul 00:00 lokal. Pertahankan arti tanggal, lalu cek irisan dengan tanggal lokal yang dilintasi horizon. Verifikasi field dan representasi provider pada perangkat. [Calendar event columns](https://developer.android.com/reference/android/provider/CalendarContract.EventsColumns)

Usulan cache kalender: snapshot terbatas dalam memori; jangan menyimpan duplikat judul di Room secara default. Setelah process death, query ulang sebelum menampilkan agenda. Sebelum unlock pertama setelah reboot, credential-encrypted storage dapat belum tersedia: tampilkan jam saja dan muat data setelah user unlocked. Jangan memindahkan agenda privat ke device-protected storage untuk mengejar tampilan dini.

## 8. Algoritma waktu, opacity, dan geometri

Gunakan Instant untuk perbandingan dan Duration untuk horizon. Ambil N satu kali per RenderPlan, bukan pada setiap item. Gunakan Clock yang dapat diganti FakeClock di test.

```text
H = N + 12 jam
F = N + 6 jam
untuk setiap timed occurrence dengan begin < end:
    s = max(begin, N)
    e = min(end, H)
    simpan hanya bila s < e
untuk setiap waktu salat p:
    simpan hanya bila N <= p dan p < H
alpha(t) = 1                              bila N <= t <= F
           (H - t) / durasi(6 jam)        bila F < t < H
           0                              selainnya
```

Alpha dipakai terhadap warna kalender/hijau dasar yang opaque; jangan mengalikannya lagi dengan alpha keseluruhan layer. Dot memakai alpha pada Instant miliknya, dengan diameter awal usulan 8dp untuk semua salat. Tepat N disertakan; sesaat setelah N, titik tersebut hilang pada refresh berikutnya.

Sudut Android Canvas: 0° di kanan, searah jarum jam. Dengan detik lokal sejak 00:00 pada zona dial:

```text
theta(t) = ((secondsOfDay(t) mod 43200) / 43200) * 360 - 90
sweep(s,e) = durationSeconds(s,e) / 43200 * 360
```

Pada zona Indonesia tanpa DST, pemetaan selaras dengan angka jam. Sudut awal boleh negatif; sweep tetap positif. Event melewati pukul 12 atau 00 tidak boleh menghasilkan sweep negatif. Jika renderer memerlukan pecahan busur, pecah di seam 12 dan batas F sambil mempertahankan identitas ring occurrence.

Untuk fade yang benar, gunakan segmen busur pendek dengan alpha dihitung pada waktu tiap segmen; awal implementasi maksimum 0,5° atau 1 menit per segmen, lalu kalibrasi visual/performa. Pecah tepat pada F dan H. Hindari satu gradient yang dimulai ulang per event atau artefak sweep gradient pada seam. Gunakan butt cap untuk clipping/batas horizon; round cap dapat meluber ke waktu yang sudah lewat atau membuat dua event berdampingan tampak bertabrakan.

Event zero/negative duration tidak dibuat busur; catat diagnostik lokal. Timed event zero-duration pada horizon dapat menjadi baris “waktu” di list tanpa panjang busur buatan. Timed list mengikuti clipping yang sama, mengurutkan s lalu e lalu key; tampilkan status sedang berlangsung dan waktu asli bila relevan. List panjang memakai jumlah baris yang muat dan label jumlah tambahan; daftar penuh ada di aplikasi.

## 9. Alokasi ring dan urutan menggambar

Gunakan interval partitioning atas rentang hasil clip `[s,e)`, sebelum membagi busur menjadi segmen alpha/seam.

```text
sort intervals by (s ascending, e ascending, stableKey)
active = minHeap(end, ringIndex)
free = minHeap(ringIndex)
nextRing = 0
for interval in sorted:
    while active.min.end <= interval.s:
        free.push(active.pop.ringIndex)
    ring = free.popMin() if available else nextRing++
    assign entire occurrence to ring
    active.push(interval.e, ring)
```

Ini menghasilkan jumlah ring minimum untuk interval linear: sama dengan maksimum concurrency. Kompleksitas O(n log n), memori O(n). Dua event dengan end pertama sama dengan start kedua boleh memakai ring yang sama; butt cap mencegah benturan ujung. Jangan menguji overlap hanya dari sudut modulo 12 jam. Urutan key yang tetap menjaga determinisme; perubahan data/horizon dapat menyebabkan realokasi, sehingga MVP tidak menganimasikan perpindahan ring yang mengaburkan waktu.

Radius: `r(i)=rBase+i*(strokeWidth+gap)`. Seluruh ring masuk ke area dial di dalam edge all-day. Prayer dots ditempatkan pada radius ring kalender terluar yang dialokasikan (atau radius default bila kosong), sehingga boleh menutup busur. Sisakan ruang setengah diameter dot, stroke edge, dan padding sebelum edge. Usulan stroke 3dp, gap 2dp, edge 1dp; semua dibulatkan terhadap density secara konsisten.

Tangani kepadatan secara eksplisit: hitung ruang radius sebelum draw; kurangi gap lalu stroke sampai batas keterbacaan yang diuji, sesuaikan dial jika tersedia. Jangan menaruh dua event overlap pada ring yang sama atau memotong ring tanpa pemberitahuan. Target awal perangkat: minimal 12 event serentak dapat terbaca. Jika jumlah melebihi kapasitas fisik setelah kompresi, tampilkan indikator overflow dan daftar lengkap dalam aplikasi; ini degradasi yang harus didokumentasikan, bukan klaim memenuhi visual semua ring. Batas kapasitas final ditetapkan dari pengujian Y400 sebelum rilis.

Urutan draw belakang → depan:

1. Background, dasar dial, jarum, angka 1–12.
2. Busur kalender menurut ring dan segmen alpha, lalu edge indikator all-day.
3. Prayer dots hijau, semua radius dot sama.
4. Tanggal/list pada area terpisah yang tidak berpotongan dial.

Dengan demikian prioritas salat > kalender > angka tetap berlaku. Nomor yang berpotensi tertutup tetap diuji keterbacaannya melalui layout/padding; jangan membalik layer untuk memperbaikinya.

## 10. Refresh, performa, dan izin

- Saat visible, usulan tick 1 detik untuk pembaruan jarum dan filter; jam tanpa jarum detik tidak membutuhkan 60fps. Bangun ulang layout jika snapshot, now, atau ukuran memerlukannya; cache teks/angka dan objek Paint/Path.
- Terapkan batas perubahan event/salat tepat saat diperlukan ketika visible; latency penghapusan target <=1 detik. Saat hidden/surface destroyed, batalkan seluruh tick/frame dan cleanup observer sesuai scope. Saat resume, ambil now baru sebelum frame pertama; jangan mengandalkan worker yang tertunda.
- Hindari permanent wake lock, exact alarm, dan foreground service tambahan untuk jam. WorkManager hanya untuk refresh data; tidak digunakan agar wallpaper terus hidup.
- Runtime permission minimum: READ_CALENDAR opsional. Manifest jaringan: INTERNET, ACCESS_NETWORK_STATE bila dipakai network checks. Tidak meminta sensor, lokasi, overlay, accessibility, atau notifikasi untuk fungsi inti.
- Respond terhadap perubahan tanggal, waktu manual, zona dial, locale, surface/crop dan preferensi. Broadcast waktu diterima hanya sesuai lifecycle yang didukung; revalidasi saat visible adalah jalur pemulihan utama.
- Jangan log judul/lokasi agenda atau respons kalender mentah. Penyimpanan privat app, hapus snapshot saat izin dicabut; status diagnostik memakai jumlah dan kode error.

## 11. Rencana pengujian

### Pengujian domain dan rendering

| Kasus | Hasil wajib |
|---|---|
| N=10:00, event 08–20 | Clip 10–20; alpha penuh hingga 16; alpha 18=2/3, alpha 20=1/3 sebagai nilai fungsi pada endpoint. Tidak ada busur 20–22. |
| Event berakhir tepat N | Tidak tampil. |
| Event mulai tepat N | Tampil dari N. |
| Event mulai tepat H, salat tepat H | Tidak tampil. |
| Salat tepat N lalu N+1 detik | Pada N tampil, setelahnya hilang; diameter tetap. |
| N+6h, +9h, mendekati +12h | Alpha 1, 0,5, mendekati 0; fungsi sama untuk semua event dan dot. |
| Event menutupi seluruh horizon | Busur hampir/satu putaran dengan clipping endpoint dan alpha seam benar; tidak ada cap yang meluber ke masa lalu. |
| N=23:00, event 22–02, salat besok | Event clip 23–02; waktu besok berasal dari tanggal/cache yang benar. |
| Batas bulan/tahun | Memakai dua bulan cache bila diperlukan; tidak ada fetch pada render thread. |
| Overlap A10–12, B11–13, C12–14 | Dua ring; A dan C boleh berbagi; B terpisah. |
| Identik/nested/bersambung | Semua interval overlap terpisah; interval bersambung boleh berbagi ring. |
| Banyak event | Jumlah ring = peak concurrency; uji 1/5/12/50 overlap dan jalur overflow. |
| All-day tunggal/multi-day/beberapa | Tidak ada busur durasi; list benar; satu full edge; hilang setelah akhir tanggal eksklusif. |
| Salat di atas busur/angka | Pixel penanda hijau berada di depan; ukuran sama walau alpha berbeda. |

Tambahkan property tests: semua arc berada dalam horizon; s<e; tidak ada pasangan overlap pada ring sama; alpha non-increasing terhadap waktu dan selalu [0,1]; ring count optimal; hasil deterministik untuk input yang diacak lalu disortir. Golden/screenshot test dengan FakeClock menguji seam 12, fade, layer, stroke clipping, angka, dan ukuran dot pada beberapa density.

### Pengujian integrasi data dan Android

- EQuran: smoke test nyata saat implementasi, fixture respons yang sudah disanitasi, malformed JSON, field tambahan, hari hilang, waktu invalid, HTTP error, timeout, throttling, offline dan transaksi cache gagal. Jangan mengunci test pada jam salat contoh.
- Calendar: event berulang, exception/canceled, dua kalender, warna, edit/hapus ketika visible, all-day lintas tanggal, izin ditolak/dicabut, query gagal. Bandingkan hasil dengan aplikasi kalender sumber di perangkat.
- Lifecycle: preview+active Engine, resize, engine destruction, process death, reboot sebelum/sesudah unlock, switch tema, hemat daya, perubahan waktu/zone. Pastikan tidak ada task render setelah hidden.
- Perangkat: Y400 firmware sasaran wajib; emulator hanya membuktikan API dasar. Ulangi suite feasibility setelah pembaruan firmware OriginOS.
- Performa target awal: p95 draw <=16ms pada ukuran dial produksi dengan 100 occurrence, 12 concurrency, dan lima titik; tidak ada I/O di render thread, crash/ANR/leak dalam soak 24 jam.
- Daya: bandingkan wallpaper statis vs app dalam tiga pengulangan kondisi layar/jaringan/kecerahan identik, masing-masing visible 60 menit dan screen-off 8 jam. Catat mAh/energi jika tersedia; target awal overhead screen-off <=1 poin persentase/8 jam, lalu evaluasi noise pengukuran. Ini target pengujian, bukan hasil yang sudah dicapai.

## 12. Milestones, dependency, dan keluaran

Estimasi 17–24 hari kerja untuk satu developer Android berpengalaman, di luar waktu tunggu perangkat/keputusan lingkup. Estimasi dimulai setelah lingkungan build siap.

| Milestone | Estimasi | Keluaran dan syarat keluar |
|---|---|---|
| M0: feasibility | 2–3 hari | APK dummy + bukti Y400; keputusan GO/bersyarat/NO-GO tertulis. Fitur data menunggu keputusan ini. |
| M1: renderer/domain | 3–4 hari | Jam 1–12, clipping, alpha per waktu, allocator, edge/list dummy; unit dan golden tests lulus. |
| M2: kalender | 3–4 hari | READ_CALENDAR, Instances/observer, recurrence, all-day, izin dicabut; cocok dengan kalender perangkat. |
| M3: salat/offline | 3–4 hari | Contract smoke test, pemilihan wilayah+zone, Room, dua bulan, worker/retry; airplane mode lulus. |
| M4: produk/lifecycle | 3–4 hari | Compose setup, preview, posisi dial, privasi, diagnostics, recovery; seluruh rule desain terintegrasi. |
| M5: validasi rilis | 3–5 hari | Soak/performa/daya, regresi firmware sasaran, signed APK, panduan install dan keterbatasan terdokumentasi. |

Urutan M2/M3 dapat dipertukarkan setelah M1, tetapi integrasi akhir menunggu keduanya. Bila M0 NO-GO, hentikan komitmen pengembangan lockscreen; serahkan bukti dan opsi perubahan lingkup untuk keputusan pengguna. Home-only bukan keberhasilan acceptance lockscreen.

## 13. Acceptance criteria rilis

- [ ] AC01: bukti video/screenshot aplikasi benar-benar terlihat pada lockscreen Vivo Y400, mencatat firmware/region/API level dan pilihan picker yang dipakai; tidak cukup preview atau emulator.
- [ ] AC02: PIN/fingerprint dan notifikasi sistem berfungsi; keberadaan jam bawaan serta keterbatasan AOD dijelaskan. GO bersyarat mempunyai persetujuan layout konkret.
- [ ] AC03: semua angka 1–12 tampil dan tidak ada steps/baterai di produk.
- [ ] AC04: clipping/horizon `[N,N+12h)` serta penghapusan item lewat lulus kasus batas; saat visible perubahan tercermin <=1 detik.
- [ ] AC05: alpha global penuh sampai +6h, 0,5 pada +9h, menuju 0 pada +12h, untuk bagian busur dan titik; tidak dihitung relatif ke awal event.
- [ ] AC06: lima jenis salat yang relevan tampil sebagai titik hijau berdiameter sama, tanpa mewajibkan selalu ada lima titik dalam horizon; layer salat > kalender > angka.
- [ ] AC07: allocator optimal dan bebas overlap dalam ring; kapasitas minimum 12 event serentak terbukti pada layout Y400, serta jalur overflow terdokumentasi dan terlihat.
- [ ] AC08: all-day hanya list plus satu thin full edge; tanggal multi-day/akhir eksklusif benar dan tidak menghasilkan arc durasi.
- [ ] AC09: sesudah cache pertama, mode pesawat tetap menampilkan salat untuk tanggal tersimpan; batas tengah malam/bulan/tahun benar; data hilang tidak dibuat-buat.
- [ ] AC10: Calendar Provider memproses recurrence/update/delete, permission denial/revocation tidak membuat crash dan tidak meninggalkan agenda lama.
- [ ] AC11: renderer berhenti saat hidden, resume segera menghitung ulang now; multi-Engine, reboot/unlock dan process death lulus; force-stop dicatat sebagai kasus berbeda.
- [ ] AC12: target performa dan pengukuran daya M5 dilaporkan; perbedaan dari target memiliki alasan dan keputusan rilis tertulis.
- [ ] AC13: tidak ada query/network di render thread, tidak ada kebocoran agenda ke API/log, dan mode privasi default teruji.
- [ ] AC14: APK, catatan versi, panduan setup/pemulihan, daftar firmware teruji, sumber API, serta batasan diketahui tersedia.

## 14. Paket penyerahan implementasi berikutnya

Source Kotlin/Gradle dengan versi terkunci; APK bertanda tangan; test fixtures dan laporan domain/render/integrasi; bukti kelayakan lockscreen; baseline daya/performa; panduan memilih live wallpaper dan kalender/wilayah; daftar keterbatasan firmware. Dokumen rencana dan diagram ini menjadi referensi keputusan, bukan pengganti hasil PoC.
