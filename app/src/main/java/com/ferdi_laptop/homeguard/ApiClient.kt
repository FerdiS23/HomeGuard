package com.ferdi_laptop.homeguard

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/**
 * Penghubung ke API PHP. Memakai HttpURLConnection bawaan Android,
 * jadi tidak perlu pustaka tambahan.
 */
object ApiClient {

    sealed class Hasil {
        data class Berhasil(val data: JSONObject) : Hasil()
        data class Gagal(val pesan: String, val kode: Int = 0) : Hasil()
    }

    private val utama = Handler(Looper.getMainLooper())

    /** Memanggil API di latar belakang, lalu menjalankan [selesai] di thread tampilan. */
    fun panggil(
        dasar: String,
        jalur: String,
        metode: String = "GET",
        isi: JSONObject? = null,
        token: String? = null,
        selesai: (Hasil) -> Unit
    ) {
        Thread {
            val hasil = kirimLangsung(dasar, jalur, metode, isi, token)
            utama.post { selesai(hasil) }
        }.start()
    }

    /** Versi langsung, hanya boleh dipanggil dari thread latar belakang. */
    fun kirimLangsung(
        dasar: String,
        jalur: String,
        metode: String = "GET",
        isi: JSONObject? = null,
        token: String? = null
    ): Hasil {
        var sambungan: HttpURLConnection? = null
        return try {
            val url = URL(dasar.trim().trimEnd('/') + "/" + jalur.trimStart('/'))
            sambungan = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = metode
                connectTimeout = 10_000
                readTimeout = 15_000
                setRequestProperty("Accept", "application/json")
                if (token != null) setRequestProperty("X-Auth-Token", token)
                if (isi != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    outputStream.use { it.write(isi.toString().toByteArray(Charsets.UTF_8)) }
                }
            }

            val kode = sambungan.responseCode
            val aliran = if (kode in 200..299) sambungan.inputStream else sambungan.errorStream
            val teks = aliran?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val json = try {
                JSONObject(teks)
            } catch (e: Exception) {
                null
            }

            when {
                // Server terjangkau tetapi file API-nya tidak ada (misalnya gabung.php belum dipasang)
                json == null && kode == 404 -> Hasil.Gagal(
                    "Fitur ini belum terpasang di server (${jalur.trimStart('/')} tidak ditemukan)", kode
                )
                json == null && kode >= 500 -> Hasil.Gagal("Server sedang bermasalah (kode $kode). Coba lagi nanti", kode)
                json == null -> Hasil.Gagal("Jawaban server tidak dikenali (kode $kode). Periksa alamat server", kode)
                kode in 200..299 && json.optBoolean("ok") -> Hasil.Berhasil(json)
                else -> Hasil.Gagal(
                    json.optString("pesan").takeIf { it.isNotBlank() && it != "null" }
                        ?: "Permintaan gagal (kode $kode)",
                    kode
                )
            }
        } catch (e: MalformedURLException) {
            Hasil.Gagal("Alamat server tidak valid")
        } catch (e: SocketTimeoutException) {
            Hasil.Gagal("Server tidak menjawab. Periksa alamat server dan jaringan")
        } catch (e: UnknownHostException) {
            Hasil.Gagal("Alamat server tidak ditemukan")
        } catch (e: IOException) {
            Hasil.Gagal("Tidak bisa terhubung ke server. Pastikan HP dan server di jaringan yang sama")
        } catch (e: Exception) {
            Hasil.Gagal("Alamat server tidak valid")
        } finally {
            sambungan?.disconnect()
        }
    }
}
