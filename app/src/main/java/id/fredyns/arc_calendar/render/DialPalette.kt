package id.fredyns.arc_calendar.render

/** Warna dial dan halaman untuk tema gelap atau terang. Warna kalender dan titik salat tidak berubah. */
data class DialPalette(
    val isDark: Boolean,
    /** Latar halaman aplikasi dan wallpaper di luar dial. */
    val background: Int,
    val dialFill: Int,
    /** Lapisan warna di atas latar buram dial bila ada gambar latar (kaca gelap/terang). */
    val dialGlass: Int,
    /** Lapisan tipis di atas gambar latar agar teks halaman tetap terbaca. */
    val backgroundScrim: Int,
    val rim: Int,
    val tick: Int,
    val minuteTick: Int,
    val number: Int,
    val hand: Int,
    val agendaText: Int,
    val mutedText: Int,
    val dateText: Int,
    /** Card dan teks halaman aplikasi. */
    val card: Int,
    val cardTitle: Int,
    val cardText: Int,
    val statusText: Int,
) {
    companion object {
        val DARK = DialPalette(
            isDark = true,
            background = 0xFF0B0D14.toInt(),
            dialFill = 0xFF000000.toInt(),
            dialGlass = 0x40000000, // hitam 25%
            backgroundScrim = 0x40000000,
            rim = 0x26FFFFFF,
            tick = 0xFFFFFFFF.toInt(),
            minuteTick = 0xFF808080.toInt(),
            number = 0xFFFFFFFF.toInt(),
            hand = 0xFFFFFFFF.toInt(),
            agendaText = 0xFFCFCFCF.toInt(),
            mutedText = 0xB3FFFFFF.toInt(),
            dateText = 0xFFFFFFFF.toInt(),
            card = 0xFF15181E.toInt(),
            cardTitle = 0xFFFFFFFF.toInt(),
            cardText = 0xFFCFCFCF.toInt(),
            statusText = 0x99FFFFFF.toInt(),
        )

        val LIGHT = DialPalette(
            isDark = false,
            background = 0xFFEEF0F4.toInt(),
            dialFill = 0xFFFFFFFF.toInt(),
            dialGlass = 0x4DFFFFFF, // putih 30%
            backgroundScrim = 0x40FFFFFF,
            rim = 0x33000000,
            tick = 0xFF1A1C22.toInt(),
            minuteTick = 0xFF9A9A9A.toInt(),
            number = 0xFF1A1C22.toInt(),
            hand = 0xFF1A1C22.toInt(),
            agendaText = 0xFF4A4D55.toInt(),
            mutedText = 0xB3000000.toInt(),
            dateText = 0xFF1A1C22.toInt(),
            card = 0xFFFFFFFF.toInt(),
            cardTitle = 0xFF1A1C22.toInt(),
            cardText = 0xFF4A4D55.toInt(),
            statusText = 0x99000000.toInt(),
        )
    }
}
