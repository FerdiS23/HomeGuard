package com.ferdi_laptop.homeguard

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/**
 * Satu sumber kebenaran untuk seluruh halaman.
 *
 * Semua pesan MQTT masuk ke sini, disimpan, lalu disebarkan ke halaman yang sedang terbuka.
 * Dengan begitu Beranda, Riwayat, dan Statistik melihat data yang sama, dan data tetap
 * tercatat walaupun tidak ada halaman yang sedang menampilkannya.
 */
object HomeRepo {
    // Topik perintah AC. Ubah di sini bila topik di ESP32 berbeda.
    const val TOPIK_AC = "ruangtamu/ac"

    /** Suhu yang diatur untuk AC. Isi pesannya angka bulat derajat Celsius, misalnya 24. */
    const val TOPIK_AC_SUHU = "ruangtamu/suhu_ac"

    /**
     * Lampu 1: dapur + ruang depan (pintu masuk), relay pin 14 di ESP32.
     * Topik lengkap: smarthome/ferdi-pnup-01/dapur/lampu, isi "nyala" atau "mati".
     */
    const val TOPIK_LAMPU_DAPUR = "dapur/lampu"

    /**
     * Lampu 2: toilet, relay pin 18 di ESP32.
     * Topik lengkap: smarthome/ferdi-pnup-01/toilet/lampu, isi "nyala" atau "mati".
     */
    const val TOPIK_LAMPU_TOILET = "toilet/lampu"

    /** Kondisi sensor terakhir yang diterima dari rumah. */
    data class Sensor(
        val suhu: Double,
        val lembap: Double,
        val gas: Int,
        val daya: Double,
        val kwh: Double,
        val pintuTutup: Boolean,
        val terkunci: Boolean,
        val lampu: Boolean,
        val soket: Boolean,
        val ac: Boolean,
        val acSuhu: Int,
        val katup: Boolean,
        /** Status lampu dapur dari ESP32 (kolom "lampu_dapur"), null bila ESP32 belum mengirimnya. */
        val lampuDapur: Boolean?,
        /** Status lampu toilet dari ESP32 (kolom "lampu_toilet"), null bila ESP32 belum mengirimnya. */
        val lampuToilet: Boolean?,
        val waktu: Long
    )

    /** Nilai [gerak] sebelum ESP32 pernah mengirim data sensor gerak. */
    const val GERAK_TIDAK_ADA_DATA = -1

    /**
     * Nama kolom data gerak yang dikenali di JSON <BASE>/sensor, urut dari yang diutamakan.
     * ESP32 cukup mengirim salah satunya, misalnya "gerak":1 saat radar mendeteksi orang.
     * Data gerak juga boleh dikirim langsung ke topik <BASE>/gerak berisi "1" atau "0".
     */
    private val KUNCI_GERAK = listOf("gerak", "radar", "ada_orang", "orang", "presence", "motion", "pir")

    interface Pendengar {
        fun onDataBerubah()
    }

    private lateinit var app: Context
    private var siap = false
    private val pendengar = mutableListOf<Pendengar>()
    private val handler = Handler(Looper.getMainLooper())

    // ------------------------------------------------------------ keadaan
    var sensor: Sensor? = null
        private set

    var stateRumah: String = ""
        private set

    var terhubungBroker: Boolean = false
        private set

    /** True bila sudah lama tidak ada data sensor masuk, artinya perangkat rumah mungkin mati. */
    var rumahOffline: Boolean = false
        private set

    var peringatanTerakhir: RiwayatStore.Catatan? = null
        private set

    /** Sensor gerak (radar/PIR): 1 = ada gerakan, 0 = tidak ada, [GERAK_TIDAK_ADA_DATA] = belum ada data. */
    var gerak: Int = GERAK_TIDAK_ADA_DATA
        private set

    /** Waktu data gerak terakhir diterima (ms), 0 bila belum pernah. */
    var gerakDiperbarui: Long = 0L
        private set

    /** Waktu terakhir sensor mendeteksi gerakan (ms), 0 bila belum pernah sejak aplikasi dibuka. */
    var gerakTerakhir: Long = 0L
        private set

    /** Status lokasi tiap HP keluarga dari topik hp/<id>/status: id HP -> "home"/"away"/"near". */
    val statusHp: MutableMap<String, String> = java.util.concurrent.ConcurrentHashMap()

    // ------------------------------------------------------------ pemasangan
    fun siapkan(ctx: Context) {
        if (siap) return
        siap = true
        app = ctx.applicationContext

        MqttManager.onStatus = { tersambung ->
            terhubungBroker = tersambung
            // Setiap tersambung ulang, status HP ini dikirim lagi agar ESP32 tahu HP ini masih aktif
            if (tersambung) StatusHp.ulang(app)
            beriTahu()
        }
        MqttManager.onMessage = { topic, payload -> terima(topic, payload) }

        MqttManager.connect(app)
        handler.post(pengawas)
    }

    fun daftar(p: Pendengar) {
        if (!pendengar.contains(p)) pendengar.add(p)
    }

    fun lepas(p: Pendengar) {
        pendengar.remove(p)
    }

    private fun beriTahu() {
        // Salin dulu agar aman bila ada halaman yang melepas diri saat dipanggil
        pendengar.toList().forEach { it.onDataBerubah() }
    }

    // ------------------------------------------------------------ perintah
    /**
     * Mengirim perintah ke ESP32 dan mencatatnya ke tabel log_perintah.
     * [sumber]: "aplikasi", "skenario", atau "notifikasi".
     */
    fun kirim(subTopic: String, pesan: String, sumber: String = "aplikasi") {
        MqttManager.publish(subTopic, pesan)
        catatPerintah(subTopic, pesan, sumber)
    }

    private fun catatPerintah(subTopic: String, pesan: String, sumber: String) {
        val (perangkat, perintah) = when (subTopic) {
            "ruangtamu/lampu" -> "lampu" to pesan
            "ruangtamu/soket" -> "soket" to pesan
            TOPIK_AC -> "ac" to pesan
            TOPIK_AC_SUHU -> "ac" to "suhu $pesan"
            // Dicatat sebagai perangkat "lampu" dengan nama ruangan, seperti "suhu 24" pada AC
            TOPIK_LAMPU_DAPUR -> "lampu" to "dapur $pesan"
            TOPIK_LAMPU_TOILET -> "lampu" to "toilet $pesan"
            "cmd/gas" -> "katup_gas" to (if (pesan == "open") "buka" else "tutup")
            else -> return   // status lokasi (hp/<id>/status, user/status) bukan perintah perangkat
        }
        Akun.catatPerintah(app, perangkat, perintah, sumber)
    }

    // ------------------------------------------------------------ pesan masuk
    private fun terima(topic: String, payload: String) {
        when {
            topic.contains("/hp/") && topic.endsWith("/status") -> {
                val idHp = topic.substringAfter("/hp/").substringBefore("/status")
                if (payload.isBlank()) statusHp.remove(idHp) else statusHp[idHp] = payload
                beriTahu()
            }

            topic.endsWith("/state") -> {
                stateRumah = payload
                beriTahu()
            }

            topic.endsWith("/alert") -> simpanPeringatan(payload)
            topic.endsWith("/sensor") -> simpanSensor(payload)

            // Topik khusus gerak: ESP32 bisa langsung mengirim "1"/"0" saat radar berubah
            topic.endsWith("/gerak") -> {
                val g = nilaiGerak(payload)
                if (g != GERAK_TIDAK_ADA_DATA) {
                    perbaruiGerak(g)
                    beriTahu()
                }
            }
        }
    }

    // ------------------------------------------------------------ sensor gerak
    private fun bacaGerak(j: JSONObject): Int {
        for (k in KUNCI_GERAK) {
            if (!j.has(k) || j.isNull(k)) continue
            return nilaiGerak(j.opt(k).toString())
        }
        return GERAK_TIDAK_ADA_DATA
    }

    /** Menerima 1/0, true/false, atau teks seperti "ada"/"tidak". */
    private fun nilaiGerak(teks: String): Int = when (teks.trim().lowercase()) {
        "1", "true", "ya", "ada", "on", "detected", "terdeteksi" -> 1
        "0", "false", "tidak", "kosong", "off", "none" -> 0
        else -> teks.trim().toIntOrNull()?.let { if (it > 0) 1 else 0 } ?: GERAK_TIDAK_ADA_DATA
    }

    private fun perbaruiGerak(g: Int) {
        val kini = System.currentTimeMillis()
        gerak = g
        gerakDiperbarui = kini
        if (g == 1) gerakTerakhir = kini
    }

    private fun simpanPeringatan(payload: String) {
        val tipe: String
        val pesan: String
        try {
            val j = JSONObject(payload)
            tipe = j.optString("type")
            pesan = j.optString("msg")
        } catch (e: Exception) {
            return
        }

        RiwayatStore.tambah(app, tipe, pesan)
        peringatanTerakhir = RiwayatStore.Catatan(System.currentTimeMillis(), tipe, pesan)
        Akun.catatPeringatan(app, tipe, pesan)

        if (Prefs.notifPeringatan(app)) {
            HomeNotifier.tampilkanPeringatan(app, tipe, pesan)
        }
        beriTahu()
    }

    private fun simpanSensor(payload: String) {
        val j = try {
            JSONObject(payload)
        } catch (e: Exception) {
            return
        }

        sensor = Sensor(
            suhu = j.optDouble("suhu", Double.NaN),
            lembap = j.optDouble("lembap", Double.NaN),
            gas = j.optInt("gas", -1),
            daya = j.optDouble("daya", Double.NaN),
            kwh = j.optDouble("kwh", Double.NaN),
            pintuTutup = j.optInt("pintu_tutup") == 1,
            terkunci = j.optInt("terkunci") == 1,
            lampu = j.optInt("lampu") == 1,
            soket = j.optInt("soket") == 1,
            ac = j.optInt("ac") == 1,
            acSuhu = j.optInt("ac_suhu", -1),
            katup = j.optInt("gas_valve") == 1,
            lampuDapur = if (j.has("lampu_dapur")) j.optInt("lampu_dapur") == 1 else null,
            lampuToilet = if (j.has("lampu_toilet")) j.optInt("lampu_toilet") == 1 else null,
            waktu = System.currentTimeMillis()
        )

        val g = bacaGerak(j)
        if (g != GERAK_TIDAK_ADA_DATA) perbaruiGerak(g)

        if (rumahOffline) {
            rumahOffline = false   // data masuk lagi, rumah kembali terhubung
        }

        // SampelStore memakai JSONObject yang menolak NaN, jadi nilai yang tidak terbaca diganti 0.
        // Dibungkus try agar kegagalan pencatatan statistik tidak pernah menghentikan aplikasi.
        fun aman(x: Double) = if (x.isNaN()) 0.0 else x
        try {
            SampelStore.catat(
                app,
                aman(j.optDouble("suhu", Double.NaN)),
                aman(j.optDouble("lembap", Double.NaN)),
                aman(j.optDouble("daya", Double.NaN)),
                aman(j.optDouble("kwh", Double.NaN))
            )
        } catch (e: Exception) {
            // abaikan
        }
        beriTahu()
    }

    // ------------------------------------------------------------ pengawas data
    /**
     * Memeriksa tiap 20 detik apakah data sensor masih mengalir.
     * Status "Terhubung" hanya berarti HP tersambung ke broker, bukan perangkat rumah masih hidup.
     */
    private val pengawas = object : Runnable {
        override fun run() {
            val s = sensor
            val ambang = Prefs.ambangOffline(app) * 1000L
            val offlineBaru = s != null && System.currentTimeMillis() - s.waktu > ambang

            if (offlineBaru != rumahOffline) {
                rumahOffline = offlineBaru
                if (offlineBaru) {
                    RiwayatStore.tambah(app, "OFFLINE", "Tidak ada data dari perangkat rumah")
                    Akun.catatPeringatan(app, "OFFLINE", "Tidak ada data dari perangkat rumah")
                    if (Prefs.notifPeringatan(app)) {
                        HomeNotifier.tampilkanPeringatan(
                            app, "OFFLINE", "Tidak ada data dari perangkat rumah"
                        )
                    }
                }
                beriTahu()
            }
            handler.postDelayed(this, 20_000L)
        }
    }

    /** Keterangan singkat kondisi rumah untuk ditampilkan di header Beranda. */
    fun ringkasan(ctx: Context): Pair<String, Int> {
        val s = sensor
        return when {
            s == null -> "Menunggu data sensor" to R.color.hg_dot_wait
            rumahOffline -> "Perangkat rumah tidak mengirim data" to R.color.hg_dot_off
            s.gas > Prefs.ambangGas(ctx) -> "Kadar gas tinggi, periksa segera" to R.color.hg_dot_off
            stateRumah == "AWAY" && gerak == 1 ->
                "Ada gerakan saat rumah kosong" to R.color.hg_dot_off
            stateRumah == "AWAY" && !(s.pintuTutup && s.terkunci) ->
                "Pintu belum tertutup dan terkunci" to R.color.hg_dot_wait

            else -> "Semua kondisi aman" to R.color.hg_dot_ok
        }
    }
}