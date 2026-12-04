package dev.archcalendar

import android.Manifest
import android.accounts.AccountManager
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.TextView
import dev.archcalendar.data.CalendarAccounts
import dev.archcalendar.data.CalendarSource
import dev.archcalendar.data.LocationSource
import dev.archcalendar.domain.DialConfig
import dev.archcalendar.domain.PrayerCalculator
import dev.archcalendar.domain.PrayerTime
import dev.archcalendar.domain.RenderPlan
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
        super.onCreate(savedInstanceState)
        calendarSource = CalendarSource(this)
        locationSource = LocationSource(this, config)
        calendarAccounts = CalendarAccounts(this)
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

        clockView = ClockView(this)
        status = TextView(this).apply {
            setTextColor(0x99FFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { accountsPanel.show() }
        }
        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(clockView, FrameLayout.LayoutParams(-1, -1))
            addView(status, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        }
        root.setOnApplyWindowInsetsListener { _, insets ->
            val bars = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                insets.getInsets(WindowInsets.Type.systemBars()).let { intArrayOf(it.top, it.bottom) }
            } else {
                @Suppress("DEPRECATION")
                intArrayOf(insets.systemWindowInsetTop, insets.systemWindowInsetBottom)
            }
            clockView.setPadding(0, bars[0], 0, bars[1] + dp(48))
            status.setPadding(dp(16), dp(12), dp(16), dp(12) + bars[1])
            insets
        }
        setContentView(root)

        clockView.onTick = ::onTick
        // Hanya diminta otomatis sekali; berikutnya lewat panel "Akun & kalender".
        if (!askedBefore()) requestMissingPermissions()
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
            }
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

    private companion object {
        val OPEN_SYNC_INTERVAL_MS = Duration.ofMinutes(15).toMillis()
        const val REQUEST_ACCOUNT = 2
    }
}
