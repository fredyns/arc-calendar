package id.fredyns.calendar_watch.lock

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import java.lang.ref.WeakReference

/**
 * Layanan aksesibilitas yang hanya mengunci layar ([GLOBAL_ACTION_LOCK_SCREEN], Android 9+), sama seperti
 * menekan tombol power: sidik jari dan wajah tetap bisa membuka kunci. Tidak menerima event dan tidak
 * membaca isi layar (lihat res/xml/lock_service.xml).
 */
class LockScreenService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = WeakReference(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance?.get() === this) instance = null
        super.onDestroy()
    }

    companion object {
        private var instance: WeakReference<LockScreenService>? = null

        val isSupported: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P

        /** Kunci layar sekarang; false bila layanan belum dinyalakan pengguna atau Android di bawah 9. */
        fun lock(): Boolean {
            if (!isSupported) return false
            val service = instance?.get() ?: return false
            return service.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        }

        /** Layanan sudah dinyalakan di Pengaturan › Aksesibilitas (walau mungkin belum terhubung). */
        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ) ?: return false
            val name = "${context.packageName}/${LockScreenService::class.java.name}"
            return enabled.split(':').any { it.equals(name, ignoreCase = true) }
        }
    }
}
