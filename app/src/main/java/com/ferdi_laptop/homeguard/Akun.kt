package com.ferdi_laptop.homeguard

import android.content.Context
import android.location.Geocoder
import android.os.Build
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Akun yang sedang masuk, beserta sinkronisasi data rumah dengan server.
 *
 * Aturan sinkronisasi:
 *  - Data di HP tetap dipakai sehari-hari, jadi aplikasi tetap jalan walau server mati.
 *  - Setiap kali pengaturan atau lokasi rumah disimpan, datanya dikirim ke server.
 *  - Saat masuk di HP lain, data rumah diambil dari server.
 */
object Akun {

    private const val NAMA = "homeguard_akun"
    private const val K_TOKEN = "token"
    private const val K_NAMA = "nama"
    private const val K_EMAIL = "email"
    private const val K_PERAN = "peran"
    private const val K_BELUM_TERKIRIM = "belum_terkirim"

    // Antrean catatan yang belum terkirim ke server (riwayat peringatan dan log perintah)
    private const val K_ANTRE_RIWAYAT = "antre_riwayat"
    private const val K_ANTRE_PERINTAH = "antre_perintah"
    private const val BATAS_ANTRE = 500
    private const val PER_KIRIM = 200
    private val kunciAntre = Any()
    private val sedangKirim = mapOf(
        K_ANTRE_RIWAYAT to AtomicBoolean(false),
        K_ANTRE_PERINTAH to AtomicBoolean(false)
    )

    /**
     * Alamat API HomeGuard (Cloudflare Tunnel ke VM master).
     * Alamat ini tetap dan tidak bisa diubah dari aplikasi.
     * Bila alamat tunnel berganti, ubah di sini lalu build ulang aplikasi.
     */
    const val SERVER_BAWAAN = "https://homeguards.my.id"

    private val utama = Handler(Looper.getMainLooper())

    private fun p(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(NAMA, Context.MODE_PRIVATE)

    // ------------------------------------------------------------ keadaan
    fun token(ctx: Context): String? = p(ctx).getString(K_TOKEN, null)?.takeIf { it.isNotBlank() }

    fun sudahMasuk(ctx: Context): Boolean = token(ctx) != null

    fun nama(ctx: Context): String = p(ctx).getString(K_NAMA, "") ?: ""

    fun email(ctx: Context): String = p(ctx).getString(K_EMAIL, "") ?: ""

    /** "pemilik" bila masuk dengan email dan sandi, "anggota" bila bergabung lewat kode pairing. */
    fun peran(ctx: Context): String = p(ctx).getString(K_PERAN, "pemilik") ?: "pemilik"

    fun pemilik(ctx: Context): Boolean = peran(ctx) != "anggota"

    /** Selalu memakai alamat bawaan; alamat lama yang pernah disimpan di HP diabaikan. */
    @Suppress("UNUSED_PARAMETER")
    fun alamatServer(ctx: Context): String = SERVER_BAWAAN

    private fun perangkat(): String = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    // ------------------------------------------------------------ masuk & daftar
    /** [selesai] menerima null bila berhasil, atau pesan kesalahan bila gagal. */
    fun masuk(ctx: Context, email: String, password: String, selesai: (String?) -> Unit) {
        val isi = JSONObject()
            .put("email", email)
            .put("password", password)
            .put("perangkat", perangkat())
            .put("id_hp", Prefs.idHp(ctx))

        ApiClient.panggil(alamatServer(ctx), "masuk.php", "POST", isi) { hasil ->
            when (hasil) {
                is ApiClient.Hasil.Gagal -> selesai(hasil.pesan)
                is ApiClient.Hasil.Berhasil -> {
                    simpanSesi(ctx, hasil.data)
                    val rumah = hasil.data.optJSONObject("rumah")
                    if (rumah != null && !rumah.isNull("latitude")) {
                        // Server sudah tahu rumahnya: data server yang dipakai
                        terapkanRumah(ctx, rumah)
                    } else {
                        // Server belum pernah diisi: data yang sudah ada di HP dikirim ke server
                        kirimRumah(ctx)
                    }
                    sinkronRiwayat(ctx)
                    selesai(null)
                }
            }
        }
    }

    fun daftar(ctx: Context, nama: String, email: String, password: String, selesai: (String?) -> Unit) {
        val isi = JSONObject()
            .put("nama", nama)
            .put("email", email)
            .put("password", password)
            .put("perangkat", perangkat())

        ApiClient.panggil(alamatServer(ctx), "daftar.php", "POST", isi) { hasil ->
            when (hasil) {
                is ApiClient.Hasil.Gagal -> selesai(hasil.pesan)
                is ApiClient.Hasil.Berhasil -> {
                    // Pengguna diminta masuk sendiri setelah mendaftar, jadi sesi yang
                    // dibuat server saat mendaftar langsung ditutup dan tidak disimpan di HP.
                    val tokenDaftar = hasil.data.optString("token")
                    if (tokenDaftar.isNotBlank()) {
                        ApiClient.panggil(alamatServer(ctx), "keluar.php", "POST", null, tokenDaftar) { }
                    }
                    // Riwayat yang sudah ada di HP diantrekan, lalu terkirim ke akun ini setelah masuk.
                    // Data rumah di HP ikut terkirim saat masuk pertama kali (lihat fungsi masuk).
                    RiwayatStore.ambil(ctx).forEach {
                        tambahKeAntrean(ctx, K_ANTRE_RIWAYAT, itemRiwayat(it.tipe, it.pesan, it.waktu))
                    }
                    selesai(null)
                }
            }
        }
    }

    private fun simpanSesi(ctx: Context, data: JSONObject) {
        val user = data.optJSONObject("user")
        p(ctx).edit()
            .putString(K_TOKEN, data.optString("token"))
            .putString(K_NAMA, user?.optString("nama").orEmpty())
            .putString(K_EMAIL, user?.optString("email").orEmpty())
            .putString(K_PERAN, if (data.optString("peran") == "anggota") "anggota" else "pemilik")
            .apply()
    }

    // ------------------------------------------------------------ HP keluarga
    /**
     * Menggabungkan HP ini ke rumah pemilik memakai kode pairing 6 angka.
     * Data rumah (lokasi, radius, topik MQTT) diambil dari akun pemilik.
     * [selesai] menerima null bila berhasil, atau pesan kesalahan bila gagal.
     */
    fun gabung(ctx: Context, kode: String, selesai: (String?) -> Unit) {
        val isi = JSONObject()
            .put("kode", kode)
            .put("id_hp", Prefs.idHp(ctx))
            .put("perangkat", perangkat())

        ApiClient.panggil(alamatServer(ctx), "gabung.php", "POST", isi) { hasil ->
            when (hasil) {
                is ApiClient.Hasil.Gagal -> selesai(hasil.pesan)
                is ApiClient.Hasil.Berhasil -> {
                    simpanSesi(ctx, hasil.data)
                    // Anggota memakai data rumah milik pemilik, tidak mengirim data dari HP-nya
                    hasil.data.optJSONObject("rumah")?.let { terapkanRumah(ctx, it) }
                    sinkronRiwayat(ctx)
                    selesai(null)
                }
            }
        }
    }

    /** Pemilik membuat kode pairing. Data berisi "kode", "kedaluwarsa" (ms), "berlaku_menit". */
    fun buatKodePairing(ctx: Context, selesai: (ApiClient.Hasil) -> Unit) =
        panggilDenganToken(ctx, "buat_kode.php", "POST", JSONObject(), selesai)

    /** Daftar HP yang terhubung ke rumah ini. Data berisi "daftar" dan "peran_saya". */
    fun daftarHp(ctx: Context, selesai: (ApiClient.Hasil) -> Unit) =
        panggilDenganToken(ctx, "hp.php", "GET", null, selesai)

    /** Pemilik mencabut HP keluarga. Data berisi "id_hp" HP yang dicabut. */
    fun cabutHp(ctx: Context, idSesi: Int, selesai: (ApiClient.Hasil) -> Unit) =
        panggilDenganToken(ctx, "hp.php", "POST", JSONObject().put("id", idSesi), selesai)

    // ------------------------------------------------------------ keluar
    /**
     * Keluar dari akun. Data rumah di HP ikut dihapus, supaya akun berikutnya
     * di HP ini tidak melihat rumah milik orang lain.
     */
    fun keluar(ctx: Context) {
        val token = token(ctx)
        val server = alamatServer(ctx)
        if (token != null) {
            // Sesi di server dihapus di latar belakang; hasilnya tidak perlu ditunggu
            ApiClient.panggil(server, "keluar.php", "POST", null, token) { }
        }
        hapusDataLokal(ctx)
    }

    fun hapusDataLokal(ctx: Context) {
        // Status lokasi HP ini dihapus dari broker, supaya ESP32 tidak lagi menghitung HP ini
        StatusHp.hapus(ctx)

        p(ctx).edit()
            .remove(K_TOKEN).remove(K_NAMA).remove(K_EMAIL).remove(K_PERAN).remove(K_BELUM_TERKIRIM)
            .remove(K_ANTRE_RIWAYAT).remove(K_ANTRE_PERINTAH)
            .apply()

        HomeService.hentikan(ctx)
        GeofenceHelper.hapus(ctx)
        RiwayatStore.kosongkan(ctx)
        SampelStore.kosongkan(ctx)
        Prefs.hapusPin(ctx)

        Prefs.setNamaRumah(ctx, "")
        Prefs.setRadiusRumah(ctx, Prefs.RADIUS_RUMAH_BAWAAN)
        Prefs.setRadiusDekat(ctx, Prefs.RADIUS_DEKAT_BAWAAN)
        Prefs.setAmbangGas(ctx, Prefs.AMBANG_GAS_BAWAAN)
        Prefs.setTarifKwh(ctx, Prefs.TARIF_BAWAAN)
    }

    // ------------------------------------------------------------ data rumah
    /** Menerapkan data rumah dari server ke HP. */
    fun terapkanRumah(ctx: Context, r: JSONObject) {
        if (!r.isNull("nama_rumah")) Prefs.setNamaRumah(ctx, r.optString("nama_rumah"))
        Prefs.setRadiusRumah(ctx, r.optInt("radius_rumah", Prefs.RADIUS_RUMAH_BAWAAN))
        Prefs.setRadiusDekat(ctx, r.optInt("radius_dekat", Prefs.RADIUS_DEKAT_BAWAAN))
        Prefs.setAmbangGas(ctx, r.optInt("ambang_gas", Prefs.AMBANG_GAS_BAWAAN))
        Prefs.setTarifKwh(ctx, r.optDouble("tarif_kwh", Prefs.TARIF_BAWAAN.toDouble()).toFloat())

        if (!r.isNull("latitude") && !r.isNull("longitude")) {
            GeofenceHelper.simpanRumah(ctx, r.optDouble("latitude"), r.optDouble("longitude"))
            if (GeofenceHelper.adaIzinLokasi(ctx)) GeofenceHelper.daftarkan(ctx) { _, _ -> }
        }

        // Topik MQTT milik rumah ini, supaya tiap akun memantau ESP32 rumahnya sendiri
        if (!r.isNull("topik_mqtt")) {
            val topik = r.optString("topik_mqtt").trim()
            if (topik.isNotBlank() && topik != MqttManager.BASE) {
                MqttManager.simpanKonfigurasi(
                    ctx, MqttManager.HOST, MqttManager.PORT, MqttManager.USERNAME,
                    MqttManager.PASSWORD, topik, MqttManager.TLS
                )
            }
        }
    }

    /**
     * Mengirim data rumah di HP ke server.
     * [selesai] menerima null bila terkirim, atau pesan kesalahan bila gagal.
     */
    fun kirimRumah(ctx: Context, selesai: ((String?) -> Unit)? = null) {
        val app = ctx.applicationContext
        val token = token(app)
        if (token == null) {
            selesai?.invoke("Belum masuk ke akun")
            return
        }

        val lokasi = GeofenceHelper.ambilRumah(app)
        val isi = JSONObject()
            .put("nama_rumah", Prefs.namaRumah(app))
            .put("radius_rumah", Prefs.radiusRumah(app))
            .put("radius_dekat", Prefs.radiusDekat(app))
            .put("ambang_gas", Prefs.ambangGas(app))
            .put("tarif_kwh", Prefs.tarifKwh(app).toDouble())
            .put("topik_mqtt", MqttManager.BASE)
        val server = alamatServer(app)

        Thread {
            if (lokasi != null) {
                isi.put("latitude", lokasi.first).put("longitude", lokasi.second)
                cariAlamat(app, lokasi.first, lokasi.second)?.let { isi.put("alamat", it) }
            }
            val hasil = ApiClient.kirimLangsung(server, "rumah.php", "POST", isi, token)
            val pesan = (hasil as? ApiClient.Hasil.Gagal)?.pesan

            // Diingat bila gagal, supaya dikirim ulang saat aplikasi dibuka lagi
            p(app).edit().putBoolean(K_BELUM_TERKIRIM, pesan != null).apply()
            utama.post { selesai?.invoke(pesan) }
        }.start()
    }

    /**
     * Dipanggil saat aplikasi dibuka.
     * Mengirim ulang data yang tertunda, atau mengambil data terbaru dari server.
     * [sesiBerakhir] dipanggil bila server menolak tokennya.
     */
    fun segarkan(ctx: Context, sesiBerakhir: () -> Unit) {
        val app = ctx.applicationContext
        val token = token(app) ?: return

        // Catatan yang tertunda dikirim, lalu riwayat diselaraskan dengan server
        kirimAntrean(app, K_ANTRE_PERINTAH)
        sinkronRiwayat(app)

        if (p(app).getBoolean(K_BELUM_TERKIRIM, false)) {
            kirimRumah(app)
            return
        }

        ApiClient.panggil(alamatServer(app), "rumah.php", "GET", null, token) { hasil ->
            when (hasil) {
                is ApiClient.Hasil.Berhasil -> {
                    val r = hasil.data.optJSONObject("rumah")
                    if (r != null && !r.isNull("latitude")) terapkanRumah(app, r)
                }

                is ApiClient.Hasil.Gagal -> if (hasil.kode == 401) {
                    hapusDataLokal(app)
                    sesiBerakhir()
                }
                // Kesalahan lain (server mati, beda jaringan) diabaikan: aplikasi tetap jalan
            }
        }
    }

    // ------------------------------------------------------------ profil
    /** Mengambil data akun, rumah, dan ringkasan aktivitas untuk halaman Profil. */
    fun ambilProfil(ctx: Context, selesai: (ApiClient.Hasil) -> Unit) =
        panggilDenganToken(ctx, "profil.php", "GET", null, selesai)

    /** Mengubah nama akun. [selesai] menerima null bila berhasil, atau pesan kesalahan. */
    fun ubahNama(ctx: Context, nama: String, selesai: (String?) -> Unit) {
        val app = ctx.applicationContext
        panggilDenganToken(app, "profil.php", "POST", JSONObject().put("nama", nama)) { hasil ->
            when (hasil) {
                is ApiClient.Hasil.Berhasil -> {
                    val baru = hasil.data.optJSONObject("user")?.optString("nama").orEmpty()
                    if (baru.isNotBlank()) p(app).edit().putString(K_NAMA, baru).apply()
                    selesai(null)
                }

                is ApiClient.Hasil.Gagal -> selesai(hasil.pesan)
            }
        }
    }

    /** Mengganti kata sandi. HP lain yang masuk dengan akun ini akan dikeluarkan oleh server. */
    fun gantiSandi(ctx: Context, lama: String, baru: String, selesai: (ApiClient.Hasil) -> Unit) {
        val isi = JSONObject().put("password_lama", lama).put("password_baru", baru)
        panggilDenganToken(ctx, "ganti_sandi.php", "POST", isi, selesai)
    }

    private fun panggilDenganToken(
        ctx: Context, jalur: String, metode: String, isi: JSONObject?,
        selesai: (ApiClient.Hasil) -> Unit
    ) {
        val token = token(ctx)
        if (token == null) {
            selesai(ApiClient.Hasil.Gagal("Belum masuk ke akun", 401))
            return
        }
        ApiClient.panggil(alamatServer(ctx), jalur, metode, isi, token, selesai)
    }

    // ------------------------------------------------------------ riwayat & log perintah
    /** Mencatat peringatan ke tabel riwayat_peringatan. Bila server tak terjangkau, dikirim nanti. */
    fun catatPeringatan(ctx: Context, tipe: String, pesan: String) {
        if (!sudahMasuk(ctx)) return
        tambahKeAntrean(ctx, K_ANTRE_RIWAYAT, itemRiwayat(tipe, pesan, System.currentTimeMillis()))
        kirimAntrean(ctx, K_ANTRE_RIWAYAT)
    }

    /** Mencatat perintah ke tabel log_perintah. Bila server tak terjangkau, dikirim nanti. */
    fun catatPerintah(ctx: Context, perangkat: String, perintah: String, sumber: String) {
        if (!sudahMasuk(ctx)) return
        val item = JSONObject()
            .put("perangkat", perangkat)
            .put("perintah", perintah)
            .put("sumber", sumber)
            .put("waktu", System.currentTimeMillis())
        tambahKeAntrean(ctx, K_ANTRE_PERINTAH, item)
        kirimAntrean(ctx, K_ANTRE_PERINTAH)
    }

    /**
     * Mengirim riwayat yang tertunda, lalu mengganti riwayat di HP dengan isi server.
     * Catatan yang masih menunggu terkirim tetap dipertahankan.
     */
    fun sinkronRiwayat(ctx: Context, selesai: ((Boolean) -> Unit)? = null) {
        val app = ctx.applicationContext
        val token = token(app)
        if (token == null) {
            selesai?.invoke(false)
            return
        }
        val server = alamatServer(app)

        Thread {
            kirimAntreanLangsung(app, K_ANTRE_RIWAYAT, token, server)
            val hasil = ApiClient.kirimLangsung(server, "riwayat.php?batas=200", "GET", null, token)
            val berhasil = hasil is ApiClient.Hasil.Berhasil
            if (hasil is ApiClient.Hasil.Berhasil && token(app) == token) {
                val dariServer = mutableListOf<RiwayatStore.Catatan>()
                val arr = hasil.data.optJSONArray("daftar") ?: JSONArray()
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    dariServer.add(RiwayatStore.Catatan(o.optLong("waktu"), o.optString("tipe"), o.optString("pesan")))
                }
                val tertunda = synchronized(kunciAntre) { bacaAntrean(app, K_ANTRE_RIWAYAT) }
                for (i in 0 until tertunda.length()) {
                    val o = tertunda.optJSONObject(i) ?: continue
                    dariServer.add(RiwayatStore.Catatan(o.optLong("waktu"), o.optString("tipe"), o.optString("pesan")))
                }
                RiwayatStore.gantiSemua(app, dariServer)
            }
            utama.post { selesai?.invoke(berhasil) }
        }.start()
    }

    /** Menghapus semua riwayat milik rumah ini di server. */
    fun hapusRiwayatServer(ctx: Context) {
        val app = ctx.applicationContext
        val token = token(app) ?: return
        synchronized(kunciAntre) { simpanAntrean(app, K_ANTRE_RIWAYAT, JSONArray()) }
        ApiClient.panggil(alamatServer(app), "riwayat.php", "DELETE", null, token) { }
    }

    private fun itemRiwayat(tipe: String, pesan: String, waktu: Long): JSONObject =
        JSONObject().put("tipe", tipe).put("pesan", pesan).put("waktu", waktu)

    private fun jalurAntrean(kunci: String) =
        if (kunci == K_ANTRE_RIWAYAT) "riwayat.php" else "log_perintah.php"

    private fun bacaAntrean(ctx: Context, kunci: String): JSONArray = try {
        JSONArray(p(ctx).getString(kunci, "[]"))
    } catch (e: Exception) {
        JSONArray()
    }

    private fun simpanAntrean(ctx: Context, kunci: String, arr: JSONArray) {
        p(ctx).edit().putString(kunci, arr.toString()).apply()
    }

    private fun tambahKeAntrean(ctx: Context, kunci: String, item: JSONObject) {
        synchronized(kunciAntre) {
            val arr = bacaAntrean(ctx, kunci)
            arr.put(item)
            // Bila server lama tak terjangkau, yang tertua dibuang agar HP tidak penuh
            val mulai = maxOf(0, arr.length() - BATAS_ANTRE)
            val sisa = JSONArray()
            for (i in mulai until arr.length()) sisa.put(arr.get(i))
            simpanAntrean(ctx, kunci, sisa)
        }
    }

    private fun kirimAntrean(ctx: Context, kunci: String) {
        val app = ctx.applicationContext
        val token = token(app) ?: return
        val server = alamatServer(app)
        Thread { kirimAntreanLangsung(app, kunci, token, server) }.start()
    }

    /**
     * Mengirim isi antrean sedikit demi sedikit. Hanya satu pengiriman per antrean
     * yang berjalan sekaligus, supaya catatan tidak terkirim dua kali.
     */
    private fun kirimAntreanLangsung(app: Context, kunci: String, token: String, server: String): Boolean {
        val bendera = sedangKirim.getValue(kunci)
        if (!bendera.compareAndSet(false, true)) return false
        var semuaTerkirim = true
        try {
            while (true) {
                val semua = synchronized(kunciAntre) { bacaAntrean(app, kunci) }
                if (semua.length() == 0) break

                val potong = JSONArray()
                for (i in 0 until minOf(semua.length(), PER_KIRIM)) potong.put(semua.get(i))

                val hasil = ApiClient.kirimLangsung(
                    server, jalurAntrean(kunci), "POST", JSONObject().put("daftar", potong), token
                )
                if (hasil !is ApiClient.Hasil.Berhasil) {
                    semuaTerkirim = false
                    break
                }

                synchronized(kunciAntre) {
                    // Yang baru masuk selama pengiriman tetap disimpan
                    val kini = bacaAntrean(app, kunci)
                    val sisa = JSONArray()
                    for (i in potong.length() until kini.length()) sisa.put(kini.get(i))
                    simpanAntrean(app, kunci, sisa)
                }
            }
        } finally {
            bendera.set(false)
        }
        return semuaTerkirim
    }

    /** Mengubah koordinat menjadi alamat tertulis. Hasilnya null bila tidak tersedia. */
    private fun cariAlamat(ctx: Context, lat: Double, lng: Double): String? {
        if (!Geocoder.isPresent()) return null
        return try {
            @Suppress("DEPRECATION")
            Geocoder(ctx, Locale("id", "ID")).getFromLocation(lat, lng, 1)
                ?.firstOrNull()
                ?.getAddressLine(0)
                ?.take(255)
        } catch (e: Exception) {
            null
        }
    }
}
