package id.fredyns.calendar_watch.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Looper
import id.fredyns.calendar_watch.domain.DialConfig
import id.fredyns.calendar_watch.domain.GeoPoint
import id.fredyns.calendar_watch.domain.distanceKm
import id.fredyns.calendar_watch.domain.isPlausibleForZone
import java.time.Instant
import java.time.ZoneId

/**
 * Lokasi untuk perhitungan salat (rencana bagian 7). Disimpan dibulatkan 0,01°, tidak pernah dikirim ke mana pun.
 * Tanpa izin: memakai lokasi tersimpan atau Jakarta sebagai default. Lokasi yang tidak cocok dengan zona
 * waktu perangkat diabaikan (lihat [isPlausibleForZone]).
 */
class LocationSource(private val context: Context, private val config: DialConfig = DialConfig()) {

    enum class Source { AUTO, DEFAULT }

    data class Saved(val point: GeoPoint, val source: Source)

    private val prefs = context.getSharedPreferences("prayer_location", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(LocationManager::class.java)

    fun hasPermission() =
        context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun saved(): Saved {
        if (!prefs.contains("lat")) return Saved(JAKARTA, Source.DEFAULT)
        val point = GeoPoint(prefs.getFloat("lat", 0f).toDouble(), prefs.getFloat("lon", 0f).toDouble())
        // Lokasi lama bisa tidak cocok lagi bila zona waktu perangkat berubah.
        if (!matchesDeviceZone(point)) return Saved(JAKARTA, Source.DEFAULT)
        return Saved(point, Source.valueOf(prefs.getString("source", Source.AUTO.name)!!))
    }

    private fun matchesDeviceZone(point: GeoPoint): Boolean {
        val offset = ZoneId.systemDefault().rules.getOffset(Instant.now()).totalSeconds
        return isPlausibleForZone(point, offset)
    }

    /** Waktu salat terakhir yang sudah memicu cek lokasi, agar hanya satu cek per waktu salat. */
    var lastCheckedPrayer: Instant?
        get() = prefs.getLong("checked_prayer", 0L).takeIf { it > 0 }?.let(Instant::ofEpochMilli)
        set(value) = prefs.edit().putLong("checked_prayer", value?.toEpochMilli() ?: 0L).apply()

    /**
     * Ambil lokasi (lastKnown bila cukup baru, selain itu satu permintaan baru), lalu simpan bila
     * belum ada lokasi otomatis atau sudah berpindah lebih dari ambang. Callback: true bila lokasi berubah.
     */
    fun refresh(onDone: (changed: Boolean) -> Unit) {
        if (!hasPermission()) {
            onDone(false)
            return
        }
        val last = lastKnown()
        val fresh = last != null &&
            System.currentTimeMillis() - last.time < config.locationMaxAge.toMillis()
        if (fresh) {
            onDone(store(last!!))
        } else {
            requestCurrent { loc -> onDone(loc?.let(::store) ?: last?.let(::store) ?: false) }
        }
    }

    private fun store(location: Location): Boolean {
        val point = GeoPoint(round2(location.latitude), round2(location.longitude))
        if (!matchesDeviceZone(point)) return false
        val current = saved()
        val moved = current.source != Source.AUTO ||
            distanceKm(current.point, point) > config.locationRecalcDistanceKm
        if (moved) {
            prefs.edit()
                .putFloat("lat", point.lat.toFloat())
                .putFloat("lon", point.lon.toFloat())
                .putString("source", Source.AUTO.name)
                .apply()
        }
        return moved
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(): Location? = try {
        manager.getProviders(true)
            .mapNotNull { manager.getLastKnownLocation(it) }
            .maxByOrNull { it.time }
    } catch (_: SecurityException) {
        null
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun requestCurrent(onResult: (Location?) -> Unit) {
        val enabled = manager.getProviders(true)
        val provider = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { it in enabled }
        if (provider == null) {
            onResult(null)
            return
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                manager.getCurrentLocation(provider, null, context.mainExecutor) { onResult(it) }
            } else {
                manager.requestSingleUpdate(provider, object : LocationListener {
                    override fun onLocationChanged(location: Location) = onResult(location)
                }, Looper.getMainLooper())
            }
        } catch (_: SecurityException) {
            onResult(null)
        } catch (_: IllegalArgumentException) {
            onResult(null)
        }
    }

    private fun round2(v: Double) = Math.round(v * 100.0) / 100.0

    companion object {
        val JAKARTA = GeoPoint(-6.18, 106.83)
    }
}
