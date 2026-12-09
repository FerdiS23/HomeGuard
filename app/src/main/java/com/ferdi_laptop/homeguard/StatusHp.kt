package com.ferdi_laptop.homeguard

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location

/**
 * Status lokasi HP ini untuk ESP32: "home", "away", atau "near".
 *
 * Setiap HP keluarga mengirim ke topiknya sendiri, misalnya
 *   smarthome/ferdi-pnup-01/hp/hp-1a2b3c4d5e6f7a8b/status = away
 * sebagai pesan retained. ESP32 berlangganan hp/+/status, menyimpan status
 * tiap HP, lalu Mode Pergi hanya aktif bila tidak ada satu HP pun yang "home"
 * dan radar tidak mendeteksi orang.
 *
 * Topik lama "user/status" tetap ikut dikirim agar ESP32 versi lama masih jalan.
 */
object StatusHp {

    const val HOME = "home"
    const val AWAY = "away"
    const val NEAR = "near"

    /** Lokasi terakhir yang lebih tua dari ini tidak dipakai untuk menebak status. */
    private const val UMUR_LOKASI_MAKS_MS = 30 * 60 * 1000L

    fun topik(ctx: Context): String = "hp/${Prefs.idHp(ctx)}/status"

    /** Dipanggil saat geofence, tombol uji, atau Mode Pergi mengubah status HP ini. */
    fun kirim(ctx: Context, status: String) {
        val app = ctx.applicationContext
        Prefs.setStatusLokasi(app, status)
        MqttManager.publish(topik(app), status, simpan = true)
        MqttManager.publish("user/status", status)   // untuk ESP32 versi lama
    }

    /**
     * Mengirim ulang status terakhir (detak berkala dan saat tersambung ke broker),
     * supaya ESP32 tahu HP ini masih aktif.
     * Bila lokasi terakhir HP masih baru, status dihitung ulang dari jarak ke rumah.
     */
    @SuppressLint("MissingPermission")
    fun ulang(ctx: Context) {
        val app = ctx.applicationContext
        if (!Akun.sudahMasuk(app)) return

        val rumah = GeofenceHelper.ambilRumah(app)
        if (rumah == null || !GeofenceHelper.adaIzinLokasi(app)) {
            kirimTersimpan(app)
            return
        }

        try {
            com.google.android.gms.location.LocationServices
                .getFusedLocationProviderClient(app)
                .lastLocation
                .addOnSuccessListener { lokasi ->
                    val baru = lokasi != null &&
                            System.currentTimeMillis() - lokasi.time < UMUR_LOKASI_MAKS_MS
                    if (baru) {
                        kirim(app, dariJarak(app, lokasi!!, rumah))
                    } else {
                        kirimTersimpan(app)
                    }
                }
                .addOnFailureListener { kirimTersimpan(app) }
        } catch (e: Exception) {
            kirimTersimpan(app)
        }
    }

    private fun kirimTersimpan(app: Context) {
        val status = Prefs.statusLokasi(app)
        if (status.isNotBlank()) {
            MqttManager.publish(topik(app), status, simpan = true)
        }
    }

    private fun dariJarak(ctx: Context, lokasi: Location, rumah: Pair<Double, Double>): String {
        val jarak = FloatArray(1)
        Location.distanceBetween(lokasi.latitude, lokasi.longitude, rumah.first, rumah.second, jarak)
        return when {
            jarak[0] <= Prefs.radiusRumah(ctx) -> HOME
            jarak[0] <= Prefs.radiusDekat(ctx) -> NEAR
            else -> AWAY
        }
    }

    /**
     * Menghapus status HP ini dari broker, dipakai saat keluar akun.
     * Pesan kosong yang retained membuat broker membuang status lama,
     * sehingga ESP32 tidak lagi menghitung HP ini.
     */
    fun hapus(ctx: Context) {
        val app = ctx.applicationContext
        MqttManager.publish(topik(app), "", simpan = true)
        Prefs.hapusStatusLokasi(app)
    }

    /** Menghapus status HP lain dari broker, dipakai pemilik saat mencabut HP keluarga. */
    fun hapusHpLain(idHp: String) {
        if (idHp.isNotBlank()) MqttManager.publish("hp/$idHp/status", "", simpan = true)
    }
}
