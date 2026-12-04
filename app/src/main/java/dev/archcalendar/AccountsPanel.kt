package dev.archcalendar

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import dev.archcalendar.data.CalendarAccounts
import java.util.concurrent.Executor

/**
 * Panel "Akun & kalender": tambah akun Google lewat layar login Android, sync manual,
 * status sync, dan pilihan kalender yang ditampilkan di dial.
 */
class AccountsPanel(
    private val activity: Activity,
    private val accounts: CalendarAccounts,
    private val io: Executor,
    private val hasCalendarPermission: () -> Boolean,
    private val hasLocationPermission: () -> Boolean,
    private val requestPermissions: () -> Unit,
    private val onSelectionChanged: () -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var dialog: AlertDialog? = null
    private var container: LinearLayout? = null
    private var statusHandle: Any? = null
    private var data: List<CalendarAccounts.AccountInfo> = emptyList()

    fun show() {
        if (dialog?.isShowing == true) return
        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(8))
        }
        container = list
        dialog = AlertDialog.Builder(activity)
            .setTitle("Akun & kalender")
            .setView(ScrollView(activity).apply { addView(list) })
            .setNeutralButton("Tambah akun Google") { _, _ -> openAddAccount() }
            .setPositiveButton("Selesai", null)
            .setOnDismissListener { stopListening() }
            .show()
        startListening()
        reload()
    }

    /** Dipanggil Activity saat kembali ke depan atau data kalender berubah. */
    fun refreshIfShowing() {
        if (dialog?.isShowing == true) reload()
    }

    private fun reload() {
        io.execute {
            val loaded = if (hasCalendarPermission()) accounts.load() else emptyList()
            main.post {
                data = loaded
                render()
            }
        }
    }

    private fun render() {
        val list = container ?: return
        list.removeAllViews()

        if (!hasCalendarPermission() || !hasLocationPermission()) {
            val missing = buildList {
                if (!hasCalendarPermission()) add("kalender")
                if (!hasLocationPermission()) add("lokasi")
            }.joinToString(" dan ")
            list.addView(text("Izin $missing belum diberikan."))
            list.addView(button("Izinkan") { requestPermissions() })
            if (!hasCalendarPermission()) return
        }

        if (data.none { it.isGoogle }) {
            list.addView(text("Belum ada akun Google yang menyinkronkan kalender di HP ini. " +
                "Ketuk \"Tambah akun Google\" untuk login; kalender muncul setelah sync pertama."))
        }

        val selected = accounts.selectedCalendarIds
        for (info in data) {
            val syncing = runCatching { accounts.isSyncing(info.account) }.getOrDefault(false)
            val enabled = runCatching { accounts.isSyncEnabled(info.account) }.getOrDefault(false)

            list.addView(text(info.account.name, bold = true, topMargin = 16))
            val kind = if (info.isGoogle) "Google" else "Lokal / ${info.account.type}"
            val state = when {
                syncing -> "menyinkronkan…"
                !info.isGoogle -> "tersimpan di HP"
                enabled -> "sync otomatis aktif"
                else -> "sync otomatis mati"
            }
            list.addView(text("$kind · $state", muted = true))

            if (info.isGoogle) {
                val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                row.addView(button(if (syncing) "Menyinkronkan…" else "Sinkronkan sekarang") {
                    accounts.syncNow(info.account)
                    reload()
                }.apply { isEnabled = !syncing })
                if (!enabled) {
                    row.addView(button("Pengaturan sync") { open(accounts.syncSettingsIntent()) })
                }
                list.addView(row)
            }

            for (cal in info.calendars) {
                list.addView(CheckBox(activity).apply {
                    text = cal.name
                    isChecked = selected?.contains(cal.id) ?: true
                    buttonTintList = ColorStateList.valueOf(cal.color or 0xFF000000.toInt())
                    setOnCheckedChangeListener { _, _ -> saveSelection() }
                    tag = cal.id
                })
            }
        }
    }

    private fun saveSelection() {
        val list = container ?: return
        val ids = (0 until list.childCount)
            .map { list.getChildAt(it) }
            .filterIsInstance<CheckBox>()
            .filter { it.isChecked }
            .map { it.tag as Long }
            .toSet()
        accounts.selectedCalendarIds = ids
        onSelectionChanged()
    }

    private fun startListening() {
        val mask = ContentResolver.SYNC_OBSERVER_TYPE_ACTIVE or ContentResolver.SYNC_OBSERVER_TYPE_PENDING
        statusHandle = ContentResolver.addStatusChangeListener(mask) { main.post { refreshIfShowing() } }
    }

    private fun stopListening() {
        statusHandle?.let(ContentResolver::removeStatusChangeListener)
        statusHandle = null
    }

    private fun openAddAccount() = open(accounts.addGoogleAccountIntent())

    private fun open(intent: Intent) {
        try {
            activity.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(activity, "Pengaturan akun tidak tersedia di perangkat ini", Toast.LENGTH_LONG).show()
        }
    }

    private fun text(value: String, bold: Boolean = false, muted: Boolean = false, topMargin: Int = 4) =
        TextView(activity).apply {
            text = value
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (bold) 16f else 14f)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            if (muted) alpha = 0.7f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { setMargins(0, dp(topMargin), 0, 0) }
        }

    private fun button(label: String, onClick: () -> Unit) = Button(activity).apply {
        text = label
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun dp(v: Int) = (v * activity.resources.displayMetrics.density).toInt()
}
