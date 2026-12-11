package id.fredyns.calendar_watch

import android.Manifest
import android.accounts.AccountManager
import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.app.WallpaperManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.PopupMenu
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import id.fredyns.calendar_watch.data.AppTheme
import id.fredyns.calendar_watch.data.BackgroundStore
import id.fredyns.calendar_watch.data.CalendarAccounts
import id.fredyns.calendar_watch.data.CalendarSource
import id.fredyns.calendar_watch.data.LocationSource
import id.fredyns.calendar_watch.data.ThemeMode
import id.fredyns.calendar_watch.domain.DialConfig
import id.fredyns.calendar_watch.lock.LockScreenService
import id.fredyns.calendar_watch.domain.PrayerCalculator
import id.fredyns.calendar_watch.domain.PrayerTime
import id.fredyns.calendar_watch.domain.RenderPlan
import id.fredyns.calendar_watch.render.DialPalette
import id.fredyns.calendar_watch.wallpaper.DialWallpaperService
import id.fredyns.calendar_watch.widget.DialWidget
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.Executors

/** Satu halaman: jam dial lengkap dengan jarum detik, agenda kalender, dan titik salat. */
class MainActivity : Activity() {

    private val config = DialConfig()
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val calculator = PrayerCalculator()

    private lateinit var clockView: ClockView
    private lateinit var status: TextView
    private lateinit var wallpaperButton: TextView
    private lateinit var themeButton: ImageButton
    private lateinit var lockButton: ImageButton
    private lateinit var backgroundButton: ImageButton
    private lateinit var backgroundImage: ImageView
    private lateinit var backgroundScrim: View
    private lateinit var root: LinearLayout
    private lateinit var page: FrameLayout
    private lateinit var backgroundStore: BackgroundStore
    private lateinit var palette: DialPalette
    private lateinit var accountList: LinearLayout
    private lateinit var accountTitle: TextView
    private lateinit var calendarSource: CalendarSource
    private lateinit var locationSource: LocationSource
    private lateinit var calendarAccounts: CalendarAccounts
    private lateinit var accountsPanel: AccountsPanel

    private var calendarResult = CalendarSource.Result(emptyList(), emptyList(), granted = false)
    private var prayers: List<PrayerTime> = emptyList()
    private var prayerDate: LocalDate? = null
    private var prayerZone: ZoneId? = null

    private val calendarObserver = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            main.removeCallbacks(reloadCalendarTask)
            main.postDelayed(reloadCalendarTask, 1000)
        }
    }
    private val reloadCalendarTask = Runnable { reloadCalendar() }
    private val periodicCalendar = object : Runnable {
        override fun run() {
            reloadCalendar()
            main.postDelayed(this, Duration.ofMinutes(5).toMillis())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        palette = AppTheme.palette(this)
        // Tema Activity menentukan warna dialog (panel akun, menu tema) dan ikon status bar.
        setTheme(
            if (palette.isDark) android.R.style.Theme_DeviceDefault_NoActionBar
            else android.R.style.Theme_DeviceDefault_Light_NoActionBar,
        )
        super.onCreate(savedInstanceState)
        calendarSource = CalendarSource(this)
        locationSource = LocationSource(this, config)
        calendarAccounts = CalendarAccounts(this)
        backgroundStore = BackgroundStore(this)
        accountsPanel = AccountsPanel(
            activity = this,
            accounts = calendarAccounts,
            io = io,
            hasCalendarPermission = calendarSource::hasPermission,
            hasLocationPermission = locationSource::hasPermission,
            requestPermissions = ::requestPermissionsOrOpenSettings,
            chooseAccount = { startActivityForResult(calendarAccounts.chooseAccountIntent(), REQUEST_ACCOUNT) },
            onSelectionChanged = ::reloadCalendar,
        )

        // Baris tombol atas (48dp + margin 4dp) dijaga bebas dari dial, supaya tombol latar di tengah
        // tetap terlihat walau card akun tinggi (banyak akun) dan area jam menyusut.
        clockView = ClockView(this).apply { setPalette(palette); topReserve = dp(52) }
        themeButton = iconButton(R.drawable.ic_theme, "Tema") { showThemeMenu(it) }
        lockButton = iconButton(R.drawable.ic_lock, "Kunci layar") { lockScreen() }
        backgroundButton = iconButton(R.drawable.ic_background, "Latar") { showBackgroundMenu(it) }
        val clockArea = FrameLayout(this).apply {
            addView(clockView, FrameLayout.LayoutParams(-1, -1))
            addView(lockButton, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.START).apply {
                setMargins(dp(8), 0, 0, 0)
            })
            addView(backgroundButton, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.CENTER_HORIZONTAL))
            addView(themeButton, FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP or Gravity.END).apply {
                setMargins(0, 0, dp(8), 0)
            })
        }
        status = TextView(this).apply {
            setTextColor(palette.statusText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { accountsPanel.show() }
        }
        val accountCard = buildAccountCard()
        wallpaperButton = TextView(this).apply {
            text = "Pasang jam di lockscreen ›"
            setTextColor(palette.cardText)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(4))
            setOnClickListener { openWallpaperPicker() }
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(palette.background) // sama dengan latar ClockView; transparan bila ada gambar latar
            addView(clockArea, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(accountCard, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(24), dp(8), dp(24), 0) })
            addView(wallpaperButton, LinearLayout.LayoutParams(-1, -2))
            addView(status, LinearLayout.LayoutParams(-1, -2))
        }
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars()).let { intArrayOf(it.top, it.bottom) }
            } else {
                @Suppress("DEPRECATION")
                intArrayOf(insets.systemWindowInsetTop, insets.systemWindowInsetBottom)
            }
            clockView.setPadding(0, bars[0], 0, 0)
            (themeButton.layoutParams as FrameLayout.LayoutParams).topMargin = bars[0] + dp(4)
            themeButton.requestLayout()
            for (button in listOf(lockButton, backgroundButton)) {
                (button.layoutParams as FrameLayout.LayoutParams).topMargin = bars[0] + dp(4)
                button.requestLayout()
            }
            status.setPadding(dp(16), dp(12), dp(16), dp(12) + bars[1])
            insets
        }
        // Gambar latar (centerCrop) dan scrim tipis di belakang seluruh halaman.
        backgroundImage = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            visibility = View.GONE
        }
        backgroundScrim = View(this).apply {
            setBackgroundColor(palette.backgroundScrim)
            visibility = View.GONE
        }
        page = FrameLayout(this).apply {
            addView(backgroundImage, FrameLayout.LayoutParams(-1, -1))
            addView(backgroundScrim, FrameLayout.LayoutParams(-1, -1))
            addView(root, FrameLayout.LayoutParams(-1, -1))
        }
        setContentView(page)
        loadBackground()
        applySystemBarAppearance() // butuh decor view, jadi setelah setContentView.

        clockView.onTick = ::onTick
        // Hanya diminta otomatis sekali; berikutnya lewat panel "Akun & kalender".
        if (!askedBefore()) requestMissingPermissions()
        dismissKeyguardIfFromWallpaper(intent)
    }

    private fun iconButton(icon: Int, description: String, onClick: (View) -> Unit) = ImageButton(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(palette.number)
        background = null
        contentDescription = description
        setPadding(dp(12), dp(12), dp(12), dp(12))
        setOnClickListener(onClick)
    }

    /** Menu latar di tengah atas: pilih gambar dari galeri atau kembali ke latar polos. */
    private fun showBackgroundMenu(anchor: View) {
        val popup = PopupMenu(this, anchor)
        popup.menu.add(0, MENU_PICK_BACKGROUND, 0, "Pilih gambar latar…")
        if (backgroundStore.hasImage) popup.menu.add(0, MENU_CLEAR_BACKGROUND, 1, "Hapus gambar latar")
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                MENU_PICK_BACKGROUND -> pickBackground()
                MENU_CLEAR_BACKGROUND -> io.execute {
                    backgroundStore.clear()
                    main.post { loadBackground() }
                }
            }
            true
        }
        popup.show()
    }

    private fun pickBackground() {
        // Photo picker (Android 13+) tidak butuh izin galeri; versi lama memakai pemilih dokumen.
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Intent(MediaStore.ACTION_PICK_IMAGES)
        } else {
            Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
        }
        try {
            startActivityForResult(intent, REQUEST_BACKGROUND)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, "Pemilih gambar tidak tersedia", Toast.LENGTH_LONG).show()
        }
    }

    private fun saveBackground(uri: Uri) {
        val metrics = resources.displayMetrics
        val maxSide = maxOf(metrics.widthPixels, metrics.heightPixels)
        io.execute {
            val ok = backgroundStore.save(uri, maxSide)
            main.post {
                if (!ok) Toast.makeText(this, "Gambar tidak bisa dibuka", Toast.LENGTH_LONG).show()
                loadBackground()
            }
        }
    }

    /** Pasang gambar latar (bila ada) di halaman dan kaca dial; wallpaper memuatnya sendiri saat tampil. */
    private fun loadBackground() {
        io.execute {
            val backdrop = backgroundStore.backdrop()
            main.post {
                if (isDestroyed) return@post
                val visible = if (backdrop != null) View.VISIBLE else View.GONE
                backgroundImage.setImageBitmap(backdrop?.image)
                backgroundImage.visibility = visible
                backgroundScrim.visibility = visible
                root.setBackgroundColor(if (backdrop != null) Color.TRANSPARENT else palette.background)
                clockView.setBackdrop(backdrop)
            }
        }
    }

    /**
     * Tombol gembok di kiri atas: kunci layar lewat [LockScreenService]. Bila layanan belum dinyalakan,
     * jelaskan dulu lalu buka Pengaturan › Aksesibilitas.
     */
    private fun lockScreen() {
        if (!LockScreenService.isSupported) {
            Toast.makeText(this, "Kunci layar dari aplikasi butuh Android 9 atau lebih baru", Toast.LENGTH_LONG).show()
            return
        }
        if (LockScreenService.lock()) return
        if (LockScreenService.isEnabled(this)) {
            // Sudah dinyalakan tapi sistem belum menyambungkan layanannya (mis. sesaat setelah update aplikasi).
            Toast.makeText(this, "Layanan kunci layar sedang disiapkan, coba lagi sebentar", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Nyalakan kunci layar")
            .setMessage(
                "Agar tombol ini bisa mengunci layar, nyalakan \"${getString(R.string.lock_service_label)}\" " +
                    "di Pengaturan › Aksesibilitas (cukup sekali).\n\n" +
                    "Android akan memperingatkan bahwa layanan aksesibilitas bisa melihat layar. Layanan ini " +
                    "hanya dipakai untuk mengunci layar dan tidak membaca isi layar. Sidik jari dan wajah tetap " +
                    "bisa dipakai untuk membuka kunci.",
            )
            .setPositiveButton("Buka pengaturan") { _, _ ->
                try {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                } catch (_: ActivityNotFoundException) {
                    Toast.makeText(this, "Pengaturan aksesibilitas tidak tersedia", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    /** Menu tema di kanan atas: Gelap, Terang, atau ikuti sistem. Berlaku juga untuk widget dan wallpaper. */
    private fun showThemeMenu(anchor: View) {
        val current = AppTheme.mode(this)
        val popup = PopupMenu(this, anchor)
        THEME_LABELS.forEachIndexed { i, (mode, label) ->
            popup.menu.add(THEME_GROUP, i, i, label).apply {
                isCheckable = true
                isChecked = mode == current
            }
        }
        popup.menu.setGroupCheckable(THEME_GROUP, true, true)
        popup.setOnMenuItemClickListener { item ->
            val mode = THEME_LABELS[item.itemId].first
            if (mode != current) {
                AppTheme.setMode(this, mode)
                DialWidget.requestRefresh(this)
                recreate()
            }
            true
        }
        popup.show()
    }

    private fun applySystemBarAppearance() {
        val light = !palette.isDark
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
                WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
            window.insetsController?.setSystemBarsAppearance(if (light) mask else 0, mask)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (light) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dismissKeyguardIfFromWallpaper(intent)
    }

    /** Dibuka dari tap di lockscreen: agenda baru tampil setelah pengguna membuka kunci (rencana D11). */
    private fun dismissKeyguardIfFromWallpaper(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_FROM_WALLPAPER, false) != true) return
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (keyguard.isKeyguardLocked) keyguard.requestDismissKeyguard(this, null)
    }

    private fun isOurWallpaperActive(): Boolean {
        val ours = ComponentName(this, DialWallpaperService::class.java)
        val manager = WallpaperManager.getInstance(this)
        val home = manager.wallpaperInfo?.component
        val lock = if (Build.VERSION.SDK_INT >= 34) manager.getWallpaperInfo(WallpaperManager.FLAG_LOCK)?.component else null
        return home == ours || lock == ours
    }

    /** Buka pratinjau live wallpaper; pengguna memilih home, lockscreen, atau keduanya di picker sistem. */
    private fun openWallpaperPicker() {
        val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER).putExtra(
            WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
            ComponentName(this, DialWallpaperService::class.java),
        )
        try {
            startActivity(direct)
        } catch (_: ActivityNotFoundException) {
            runCatching { startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)) }
        }
    }

    override fun onResume() {
        super.onResume()
        recomputePrayers()
        main.post(periodicCalendar)
        if (calendarSource.hasPermission()) {
            contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, calendarObserver)
        }
        locationSource.refresh { changed -> if (changed) recomputePrayers() else updateStatus() }
        if (calendarSource.hasPermission()) {
            io.execute { calendarAccounts.syncOnOpen(calendarAccounts.load(), OPEN_SYNC_INTERVAL_MS) }
        }
        accountsPanel.refreshIfShowing()
        wallpaperButton.visibility = if (isOurWallpaperActive()) View.GONE else View.VISIBLE
        clockView.start()
    }

    override fun onPause() {
        clockView.stop()
        main.removeCallbacks(periodicCalendar)
        main.removeCallbacks(reloadCalendarTask)
        contentResolver.unregisterContentObserver(calendarObserver)
        super.onPause()
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    @Deprecated("API platform Activity; cukup untuk satu hasil pemilih akun.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_BACKGROUND) {
            if (resultCode == RESULT_OK) data?.data?.let(::saveBackground)
            return
        }
        if (requestCode != REQUEST_ACCOUNT || resultCode != RESULT_OK) return
        val name = data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME) ?: return
        accountsPanel.show()
        accountsPanel.onAccountChosen(name)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (calendarSource.hasPermission()) {
            contentResolver.registerContentObserver(CalendarContract.CONTENT_URI, true, calendarObserver)
        }
        reloadCalendar()
        locationSource.refresh { changed -> if (changed) recomputePrayers() else updateStatus() }
        accountsPanel.refreshIfShowing()
    }

    /** Dipanggil tiap detik: ganti tanggal/zona, dan cek lokasi bila salat berikutnya < 30 menit. */
    private fun onTick(plan: RenderPlan) {
        val zone = ZoneId.systemDefault()
        if (plan.now.atZone(zone).toLocalDate() != prayerDate || zone != prayerZone) {
            recomputePrayers()
            return
        }
        val next = prayers.filter { it.time >= plan.now }.minByOrNull { it.time } ?: return
        val untilNext = Duration.between(plan.now, next.time)
        if (untilNext < config.prayerRecheckWindow && locationSource.lastCheckedPrayer != next.time) {
            locationSource.lastCheckedPrayer = next.time
            locationSource.refresh { changed -> if (changed) recomputePrayers() }
        }
    }

    private fun recomputePrayers() {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val point = locationSource.saved().point
        prayers = (-1L..1L).flatMap { calculator.timesFor(today.plusDays(it), point) }
        prayerDate = today
        prayerZone = zone
        pushData()
    }

    private fun reloadCalendar() {
        val now = Instant.now()
        io.execute {
            val result = calendarSource.load(
                now.minus(Duration.ofDays(1)),
                now.plus(Duration.ofDays(2)),
                calendarAccounts.hiddenCalendarIds,
            )
            main.post {
                calendarResult = result
                pushData()
                accountsPanel.refreshIfShowing()
                DialWidget.requestRefresh(this)
            }
        }
        reloadAccounts()
    }

    /** Card di bawah jam: judul "Account" dan daftar akun yang terhubung, rata tengah. */
    private fun buildAccountCard(): LinearLayout {
        accountList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(palette.card)
                cornerRadius = dp(16).toFloat()
            }
            accountTitle = TextView(this@MainActivity).apply {
                text = "Account"
                setTextColor(palette.cardTitle)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
            }
            addView(accountTitle, LinearLayout.LayoutParams(-1, -2))
            addView(accountList, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
            setOnClickListener { accountsPanel.show() }
        }
    }

    private fun reloadAccounts() {
        io.execute {
            val names = if (calendarSource.hasPermission()) {
                calendarAccounts.load().map { it.account.name }.distinct()
            } else {
                emptyList()
            }
            main.post { showAccounts(names) }
        }
    }

    private fun showAccounts(names: List<String>) {
        accountList.removeAllViews()
        // Card hanya memuat MAX_CARD_ACCOUNTS nama agar tingginya tetap; sisanya cukup jumlah di judul
        // (daftar lengkap ada di panel "Akun & kalender").
        accountTitle.text = if (names.size > MAX_CARD_ACCOUNTS) "Account (${names.size})" else "Account"
        val rows = names.ifEmpty { listOf("Belum ada akun terhubung") }.take(MAX_CARD_ACCOUNTS)
        for (name in rows) {
            accountList.addView(TextView(this).apply {
                text = name
                setTextColor(if (names.isEmpty()) palette.statusText else palette.cardText)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                gravity = Gravity.CENTER
                setPadding(0, dp(2), 0, dp(2))
            }, LinearLayout.LayoutParams(-1, -2))
        }
    }

    private fun pushData() {
        clockView.setData(calendarResult.timed, calendarResult.allDay, prayers)
        updateStatus()
    }

    private fun updateStatus() {
        val saved = locationSource.saved()
        val location = when (saved.source) {
            LocationSource.Source.AUTO ->
                "Lokasi %.2f, %.2f".format(Locale.US, saved.point.lat, saved.point.lon)
            LocationSource.Source.DEFAULT -> "Lokasi default Jakarta"
        }
        val calendar = if (calendarResult.granted) {
            "${calendarResult.timed.size + calendarResult.allDay.size} agenda"
        } else {
            "Kalender belum diizinkan"
        }
        status.text = "$location · $calendar · Akun & kalender ›"
    }

    private fun requestPermissionsOrOpenSettings() {
        val missing = missingPermissions()
        if (missing.isEmpty()) return
        val canAsk = missing.any { shouldShowRequestPermissionRationale(it) }
        if (canAsk || !askedBefore()) {
            requestMissingPermissions()
        } else {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)),
            )
        }
    }

    private fun missingPermissions() = listOf(
        Manifest.permission.READ_CALENDAR,
        Manifest.permission.ACCESS_COARSE_LOCATION,
    ).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }

    private fun requestMissingPermissions() {
        val missing = missingPermissions()
        if (missing.isEmpty()) return
        getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply()
        requestPermissions(missing.toTypedArray(), 1)
    }

    private fun askedBefore() = getPreferences(MODE_PRIVATE).getBoolean("asked", false)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        /** Ditandai oleh live wallpaper saat dial diketuk. */
        const val EXTRA_FROM_WALLPAPER = "id.fredyns.calendar_watch.FROM_WALLPAPER"
        private val OPEN_SYNC_INTERVAL_MS = Duration.ofMinutes(15).toMillis()
        private const val REQUEST_ACCOUNT = 2
        private const val MAX_CARD_ACCOUNTS = 2
        private const val REQUEST_BACKGROUND = 3
        private const val MENU_PICK_BACKGROUND = 1
        private const val MENU_CLEAR_BACKGROUND = 2
        private const val THEME_GROUP = 1
        private val THEME_LABELS = listOf(
            ThemeMode.DARK to "Gelap",
            ThemeMode.LIGHT to "Terang",
            ThemeMode.SYSTEM to "Ikuti sistem",
        )
    }
}
