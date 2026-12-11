package id.fredyns.calendar_watch.data

import android.accounts.Account
import android.accounts.AccountManager
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.Settings

/**
 * Akun dan kalender yang tersinkron di perangkat. Login dan sinkronisasi dikerjakan oleh Android
 * (akun Google bawaan, aplikasi Outlook, akun Exchange); aplikasi hanya membuka layar login sistem,
 * memicu sync, dan membaca status.
 * Tidak ada token atau kata sandi yang disimpan aplikasi.
 */
class CalendarAccounts(private val context: Context) {

    data class CalendarInfo(val id: Long, val name: String, val color: Int)

    data class AccountInfo(val account: Account, val calendars: List<CalendarInfo>) {
        val isGoogle get() = account.type == GOOGLE_TYPE

        /** Akun Outlook (aplikasi Outlook) atau Exchange (akun bawaan HP / Gmail / Samsung Email). */
        val isMicrosoft get() = isMicrosoftType(account.type)

        /** Nama penyedia untuk ditampilkan. */
        val providerLabel: String
            get() = when {
                isGoogle -> "Google"
                account.type.contains("outlook", ignoreCase = true) -> "Outlook"
                isMicrosoft -> "Exchange"
                account.type == CalendarContract.ACCOUNT_TYPE_LOCAL -> "Lokal"
                else -> account.type
            }
    }

    private val prefs = context.getSharedPreferences("calendar_accounts", Context.MODE_PRIVATE)

    fun load(): List<AccountInfo> {
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR,
        )
        val rows = mutableListOf<Pair<Account, CalendarInfo>>()
        try {
            context.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI, projection, null, null,
                "${CalendarContract.Calendars.ACCOUNT_NAME}, ${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME}",
            )?.use { c ->
                while (c.moveToNext()) {
                    val account = Account(c.getString(1) ?: "?", c.getString(2) ?: "?")
                    val color = if (c.isNull(4)) CalendarSource.DEFAULT_COLOR else c.getInt(4)
                    rows += account to CalendarInfo(c.getLong(0), c.getString(3) ?: "(tanpa nama)", color)
                }
            }
        } catch (_: SecurityException) {
            return emptyList()
        }
        val grouped = rows.groupBy({ it.first }, { it.second })
        // Akun yang dipilih pengguna tetap tampil walau belum punya kalender (sync belum pernah jalan).
        val chosen = chosenAccounts().filter { it !in grouped }.associateWith { emptyList<CalendarInfo>() }
        return (grouped + chosen)
            .map { (account, calendars) -> AccountInfo(account, calendars) }
            .sortedWith(compareBy({ !it.isGoogle }, { it.account.name }))
    }

    /** Akun Google yang dipilih lewat pemilih akun Android (memberi aplikasi akses melihat akun itu). */
    fun chosenAccounts(): Set<Account> =
        prefs.getStringSet("chosen_accounts", emptySet())!!.map { Account(it, GOOGLE_TYPE) }.toSet()

    fun addChosenAccount(name: String) {
        val names = prefs.getStringSet("chosen_accounts", emptySet())!! + name
        prefs.edit().putStringSet("chosen_accounts", names).apply()
    }

    fun chooseAccountIntent(): Intent = AccountManager.newChooseAccountIntent(
        null, null, arrayOf(GOOGLE_TYPE), null, null, null, null,
    )

    /**
     * Aplikasi pihak ketiga tidak dapat menyalakan sync kalender akun Google (Android mengabaikan
     * setIsSyncable/setSyncAutomatically untuk adapter milik aplikasi lain; terbukti di emulator API 37).
     * Yang bisa dilakukan: buka aplikasi Google Calendar sekali, atau nyalakan "Kalender" di pengaturan akun.
     */
    fun googleCalendarLaunchIntent(): Intent? =
        context.packageManager.getLaunchIntentForPackage(GOOGLE_CALENDAR_PACKAGE)

    /** Aplikasi Outlook, tempat "Sync calendars" dinyalakan; null bila tidak terpasang. */
    fun outlookLaunchIntent(): Intent? =
        context.packageManager.getLaunchIntentForPackage(OUTLOOK_PACKAGE)

    /** Akun punya sync adapter kalender (Google, Outlook, Exchange); akun lokal tidak. */
    fun hasSyncAdapter(account: Account): Boolean =
        ContentResolver.getIsSyncable(account, CalendarContract.AUTHORITY) > 0

    fun isSyncEnabled(account: Account): Boolean =
        ContentResolver.getMasterSyncAutomatically() &&
            ContentResolver.getIsSyncable(account, CalendarContract.AUTHORITY) > 0 &&
            ContentResolver.getSyncAutomatically(account, CalendarContract.AUTHORITY)

    fun isSyncing(account: Account): Boolean =
        ContentResolver.isSyncActive(account, CalendarContract.AUTHORITY) ||
            ContentResolver.isSyncPending(account, CalendarContract.AUTHORITY)

    /** Sync manual atas permintaan pengguna (mengabaikan pengaturan auto-sync, sesuai perilaku Android). */
    fun syncNow(account: Account) {
        val extras = Bundle().apply {
            putBoolean(ContentResolver.SYNC_EXTRAS_MANUAL, true)
            putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true)
        }
        ContentResolver.requestSync(account, CalendarContract.AUTHORITY, extras)
    }

    /**
     * Saat aplikasi dibuka: minta sync untuk setiap akun yang auto-sync kalendernya aktif (Google, Outlook,
     * Exchange), maksimal sekali per [minIntervalMillis]. Akun lokal tidak punya sync adapter sehingga terlewati.
     */
    fun syncOnOpen(accounts: List<AccountInfo>, minIntervalMillis: Long) {
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("last_open_sync", 0L) < minIntervalMillis) return
        prefs.edit().putLong("last_open_sync", now).apply()
        accounts.filter { runCatching { isSyncEnabled(it.account) }.getOrDefault(false) }.forEach {
            // Adapter milik aplikasi lain (mis. Outlook) boleh menolak; abaikan dan lanjut ke akun berikutnya.
            runCatching {
                ContentResolver.requestSync(
                    it.account, CalendarContract.AUTHORITY,
                    Bundle().apply { putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true) },
                )
            }
        }
    }

    /**
     * Kalender yang disembunyikan pengguna. Disimpan sebagai daftar yang dikecualikan (bukan yang dipilih),
     * agar kalender baru, misalnya setelah akun Google pertama kali tersinkron, langsung tampil.
     */
    var hiddenCalendarIds: Set<Long>
        get() = prefs.getStringSet("hidden", emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()
        set(value) {
            prefs.edit()
                .putStringSet("hidden", value.map { it.toString() }.toSet())
                .remove("selected")
                .remove("configured")
                .apply()
        }

    fun syncSettingsIntent(): Intent =
        Intent(Settings.ACTION_SYNC_SETTINGS).putExtra(Settings.EXTRA_AUTHORITIES, arrayOf(CalendarContract.AUTHORITY))

    companion object {
        const val GOOGLE_TYPE = "com.google"
        const val GOOGLE_CALENDAR_PACKAGE = "com.google.android.calendar"
        const val OUTLOOK_PACKAGE = "com.microsoft.office.outlook"

        /** Tipe akun Outlook (aplikasi Outlook) atau Exchange (akun bawaan HP / Gmail / Samsung Email). */
        fun isMicrosoftType(type: String?): Boolean = type != null &&
            (type.contains("microsoft", ignoreCase = true) || type.contains("exchange", ignoreCase = true))
    }
}
