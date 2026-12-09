package com.ferdi_laptop.homeguard

/**
 * Memahami perintah suara untuk lampu, misalnya:
 *   "matikan lampu"              -> lampu biasa (ruang tamu)
 *   "nyalakan lampu dapur"       -> lampu dapur + ruang depan (relay pin 14)
 *   "matikan lampu toilet"       -> lampu toilet (relay pin 18)
 *   "matikan lampu dapur dan toilet" -> dua lampu sekaligus
 *   "matikan semua lampu"        -> lampu biasa, dapur, dan toilet
 *
 * Kata "lampu" tanpa nama ruangan selalu berarti lampu biasa,
 * supaya lampu dapur dan lampu toilet tidak ikut berubah tanpa disebut.
 */
object PerintahSuara {

    enum class Lampu(val topik: String, val nama: String) {
        BIASA("ruangtamu/lampu", "lampu"),
        DAPUR(HomeRepo.TOPIK_LAMPU_DAPUR, "lampu dapur"),
        TOILET(HomeRepo.TOPIK_LAMPU_TOILET, "lampu toilet")
    }

    data class Hasil(val lampu: Set<Lampu>, val nyala: Boolean)

    private val KATA_NYALA = listOf("nyalakan", "hidupkan", "nyalain", "hidupin", "nyala", "hidup", "on")
    private val KATA_MATI = listOf("matikan", "padamkan", "matiin", "mati", "padam", "off")

    private val KATA_DAPUR = listOf("dapur", "ruang depan", "depan", "pintu masuk")
    private val KATA_TOILET = listOf("toilet", "wc", "kamar mandi", "kamar kecil")
    private val KATA_BIASA = listOf("ruang tamu", "biasa", "utama")
    private val KATA_SEMUA = listOf("semua", "seluruh")
    private val KATA_LAMPU = listOf("lampu", "lampunya")

    /** Mengembalikan null bila kalimat bukan perintah lampu yang dikenali. */
    fun pahami(teks: String): Hasil? {
        // Huruf kecil, tanda baca jadi spasi, diapit spasi agar pencocokan per kata
        val t = " " + teks.lowercase()
            .replace(Regex("[^a-z0-9 ]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim() + " "

        fun posisi(kata: List<String>): Int? =
            kata.mapNotNull { k -> t.indexOf(" $k ").takeIf { it >= 0 } }.minOrNull()

        fun ada(kata: List<String>) = posisi(kata) != null

        // Kata perintah yang disebut paling awal yang dipakai
        val posNyala = posisi(KATA_NYALA)
        val posMati = posisi(KATA_MATI)
        val nyala = when {
            posNyala == null && posMati == null -> return null
            posMati == null -> true
            posNyala == null -> false
            else -> posNyala < posMati
        }

        val lampu: Set<Lampu> = when {
            ada(KATA_SEMUA) -> Lampu.values().toSet()
            ada(KATA_BIASA) || ada(KATA_DAPUR) || ada(KATA_TOILET) -> buildSet {
                if (ada(KATA_BIASA)) add(Lampu.BIASA)
                if (ada(KATA_DAPUR)) add(Lampu.DAPUR)
                if (ada(KATA_TOILET)) add(Lampu.TOILET)
            }
            ada(KATA_LAMPU) -> setOf(Lampu.BIASA)
            else -> return null
        }
        return Hasil(lampu, nyala)
    }

    /** Kalimat balasan, misalnya "Lampu dapur dan lampu toilet dimatikan". */
    fun keterangan(h: Hasil): String {
        val nama = Lampu.values().filter { it in h.lampu }.map { it.nama }
        val gabung = when (nama.size) {
            1 -> nama[0]
            2 -> "${nama[0]} dan ${nama[1]}"
            else -> nama.dropLast(1).joinToString(", ") + ", dan " + nama.last()
        }
        return gabung.replaceFirstChar { it.uppercase() } + if (h.nyala) " dinyalakan" else " dimatikan"
    }
}
