package id.fredyns.calendar_watch.render

/**
 * Tempat jam digambar. Satu [DialRenderer] dipakai ketiganya; perbedaan kemampuan tiap tempat dikumpulkan
 * di sini, bukan di flag terpisah yang diset pemanggil.
 *
 * Ada tidaknya gambar latar ([DialRenderer.hasBackdrop]) adalah data, bukan profil: aplikasi dan wallpaper
 * mengisinya bila pengguna memasang gambar latar, widget tidak pernah.
 */
enum class DialSurface(
    /** Jarum detik: hanya bila jam digambar ulang tiap detik. */
    val showSecondHand: Boolean,
    /** Dasar dial hanya lapisan warna tembus, sehingga yang di belakang bitmap (wallpaper home) terlihat. */
    val translucentBase: Boolean,
) {
    /** Halaman aplikasi: digambar tiap detik, bagian dial yang diam di-cache per menit (lihat ClockView). */
    APP(showSecondHand = true, translucentBase = false),

    /** Live wallpaper lockscreen/home: digambar saat menit berganti atau ada batas acara/salat. */
    WALLPAPER(showSecondHand = false, translucentBase = false),

    /** Widget home: bitmap lapisan bawah dan atas, jarum jam dan menit diputar AnalogClock sistem. */
    WIDGET(showSecondHand = false, translucentBase = true),
}
