package id.fredyns.calendar_watch

import android.accounts.Account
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
import id.fredyns.calendar_watch.data.CalendarAccounts
import java.util.concurrent.Executor

/**
 * Panel "Akun & kalender": tambah akun Google lewat layar login Android, petunjuk kalender Outlook, sync manual,
 * status sync, dan pilihan kalender yang ditampilkan di dial.
 */
class AccountsPanel(
    private val activity: Activity,
    private val accounts: CalendarAccounts,
    private val io: Executor,
    private val hasCalendarPermission: () -> Boolean,
    private val hasLocationPermission: () -> Boolean,
    private val requestPermissions: () -> Unit,
    private val chooseAccount: () -> Unit,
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
            .setNeutralButton("Hubungkan akun Google", null)
            .setPositiveButton("Selesai", null)
            .setOnDismissListener { stopListening() }
            .show()
        // Tombol netral tidak menutup panel; akun yang dipilih langsung tampil di panel.
        dialog?.getButton(AlertDialog.BUTTON_NEUTRAL)?.setOnClickListener { chooseAccount() }
        startListening()
        reload()
    }

    /** Dipanggil Activity setelah pengguna memilih akun di pemilih akun Android. */
    fun onAccountChosen(name: String) {
        accounts.addChosenAccount(name)
        val account = Account(name, CalendarAccounts.GOOGLE_TYPE)
        if (runCatching { accounts.isSyncEnabled(account) }.getOrDefault(false)) accounts.syncNow(account)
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

        if (data.none { it.isGoogle || it.isMicrosoft }) {
            list.addView(text("Belum ada akun Google yang terhubung. Ketuk \"Hubungkan akun Google\" " +
                "untuk memilih akun yang sudah login di HP, atau menambah akun baru."))
        }

        val hidden = accounts.hiddenCalendarIds
        for (info in data) {
            val syncing = runCatching { accounts.isSyncing(info.account) }.getOrDefault(false)
            val enabled = runCatching { accounts.isSyncEnabled(info.account) }.getOrDefault(false)
            val synced = info.isGoogle || runCatching { accounts.hasSyncAdapter(info.account) }.getOrDefault(false)

            list.addView(text(info.account.name, bold = true, topMargin = 16))
            val state = when {
                syncing -> "menyinkronkan…"
                !synced -> "tersimpan di HP"
                enabled -> "sync otomatis aktif"
                else -> "sync otomatis mati"
            }
            list.addView(text("${info.providerLabel} · $state", muted = true))

            if (info.isGoogle) {
                val row = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
                if (enabled) {
                    row.addView(button(if (syncing) "Menyinkronkan…" else "Sinkronkan sekarang") {
                        accounts.syncNow(info.account)
                        reload()
                    }.apply { isEnabled = !syncing })
                } else {
                    row.addView(button("Pengaturan sync") { open(accounts.syncSettingsIntent()) })
                    accounts.googleCalendarLaunchIntent()?.let { launch ->
                        row.addView(button("Buka Google Calendar") { open(launch) })
                    }
                }
                list.addView(row)
                if (!enabled) {
                    list.addView(text(
                        "Sync kalender akun ini belum aktif, dan aplikasi lain tidak diizinkan Android " +
                            "menyalakannya. Nyalakan \"Kalender\" di Pengaturan › Akun › Google › Sinkronisasi akun, " +
                            "atau buka aplikasi Google Calendar sekali agar sync kalender disiapkan.",
                        muted = true,
                    ))
                }
                if (info.calendars.isEmpty()) {
                    list.addView(text(
                        if (syncing) "Mengambil daftar kalender…" else "Belum ada kalender; menunggu sync pertama.",
                        muted = true,
                    ))
                }
            } else if (synced) {
                // Outlook, Exchange, atau penyedia lain dengan sync adapter sendiri.
                list.addView(if (enabled) {
                    button(if (syncing) "Menyinkronkan…" else "Sinkronkan sekarang") {
                        accounts.syncNow(info.account)
                        reload()
                    }.apply { isEnabled = !syncing }
                } else {
                    button("Pengaturan sync") { open(accounts.syncSettingsIntent()) }
                })
                if (!enabled) {
                    list.addView(text(
                        if (info.isMicrosoft) {
                            "Sync kalender akun ini mati. Nyalakan \"Sync calendars\" di aplikasi Outlook " +
                                "(Pengaturan › akun), atau \"Kalender\" di Pengaturan › Akun."
                        } else {
                            "Sync kalender akun ini mati. Nyalakan \"Kalender\" di Pengaturan › Akun."
                        },
                        muted = true,
                    ))
                }
            }

            for (cal in info.calendars) {
                list.addView(CheckBox(activity).apply {
                    text = cal.name
                    isChecked = cal.id !in hidden
                    buttonTintList = ColorStateList.valueOf(cal.color or 0xFF000000.toInt())
                    setOnCheckedChangeListener { _, _ -> saveSelection() }
                    tag = cal.id
                })
            }
        }

        // Outlook tidak lewat pemilih akun: kalendernya masuk ke HP lewat aplikasi Outlook sendiri.
        if (data.none { it.isMicrosoft }) {
            list.addView(text("Kalender Outlook", bold = true, topMargin = 20))
            val outlook = accounts.outlookLaunchIntent()
            list.addView(text(
                if (outlook != null) {
                    "Kalender Outlook belum masuk ke HP. Di aplikasi Outlook, buka Pengaturan, pilih akun, " +
                        "nyalakan \"Sync calendars\", lalu izinkan akses Kalender. " +
                        "Kalendernya akan muncul di sini dengan sendirinya."
                } else {
                    "Pasang aplikasi Outlook, lalu di Pengaturan › akun nyalakan \"Sync calendars\". " +
                        "Kalendernya akan muncul di sini dengan sendirinya."
                },
                muted = true,
            ))
            outlook?.let { launch -> list.addView(button("Buka Outlook") { open(launch) }) }
        }
    }

    private fun saveSelection() {
        val list = container ?: return
        val hidden = (0 until list.childCount)
            .map { list.getChildAt(it) }
            .filterIsInstance<CheckBox>()
            .filter { !it.isChecked }
            .map { it.tag as Long }
            .toSet()
        accounts.hiddenCalendarIds = hidden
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
