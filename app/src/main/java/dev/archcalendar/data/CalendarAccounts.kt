package dev.archcalendar.data

import android.accounts.Account
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.CalendarContract
import android.provider.Settings

/**
 * Akun dan kalender yang tersinkron di perangkat. Login dan sinkronisasi dikerjakan oleh Android
 * (akun Google bawaan); aplikasi hanya membuka layar login sistem, memicu sync, dan membaca status.
 * Tidak ada token atau kata sandi yang disimpan aplikasi.
 */
class CalendarAccounts(private val context: Context) {

    data class CalendarInfo(val id: Long, val name: String, val color: Int)

    data class AccountInfo(val account: Account, val calendars: List<CalendarInfo>) {
        val isGoogle get() = account.type == GOOGLE_TYPE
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
        return rows.groupBy({ it.first }, { it.second })
            .map { (account, calendars) -> AccountInfo(account, calendars) }
            .sortedWith(compareBy({ !it.isGoogle }, { it.account.name }))
    }

    fun isSyncEnabled(account: Account): Boolean =
        ContentResolver.getMasterSyncAutomatically() &&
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
     * Saat aplikasi dibuka: minta sync untuk akun Google yang auto-sync kalendernya aktif,
     * maksimal sekali per [minIntervalMillis].
     */
    fun syncOnOpen(accounts: List<AccountInfo>, minIntervalMillis: Long) {
        val now = System.currentTimeMillis()
        if (now - prefs.getLong("last_open_sync", 0L) < minIntervalMillis) return
        prefs.edit().putLong("last_open_sync", now).apply()
        accounts.filter { it.isGoogle && isSyncEnabled(it.account) }.forEach {
            ContentResolver.requestSync(
                it.account, CalendarContract.AUTHORITY,
                Bundle().apply { putBoolean(ContentResolver.SYNC_EXTRAS_EXPEDITED, true) },
            )
        }
    }

    /** Kalender terpilih; null berarti belum diatur (pakai semua kalender yang visible). */
    var selectedCalendarIds: Set<Long>?
        get() = if (!prefs.getBoolean("configured", false)) null
        else prefs.getStringSet("selected", emptySet())!!.mapNotNull { it.toLongOrNull() }.toSet()
        set(value) {
            prefs.edit().apply {
                if (value == null) {
                    remove("selected").putBoolean("configured", false)
                } else {
                    putStringSet("selected", value.map { it.toString() }.toSet()).putBoolean("configured", true)
                }
            }.apply()
        }

    fun addGoogleAccountIntent(): Intent =
        Intent(Settings.ACTION_ADD_ACCOUNT).putExtra(Settings.EXTRA_ACCOUNT_TYPES, arrayOf(GOOGLE_TYPE))

    fun syncSettingsIntent(): Intent =
        Intent(Settings.ACTION_SYNC_SETTINGS).putExtra(Settings.EXTRA_AUTHORITIES, arrayOf(CalendarContract.AUTHORITY))

    companion object {
        const val GOOGLE_TYPE = "com.google"
    }
}
