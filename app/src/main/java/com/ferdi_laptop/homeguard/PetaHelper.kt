package com.ferdi_laptop.homeguard

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.location.Location
import android.net.Uri
import androidx.core.content.ContextCompat
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import java.util.Locale

/**
 * Alat bantu peta yang dipakai Beranda dan halaman Pilih Lokasi Rumah:
 * penanda rumah dan posisi, teks jarak, dan tautan arah ke Google Maps.
 */
object PetaHelper {

    /** Warna titik posisi pengguna, sama seperti titik biru di Google Maps. */
    val BIRU_POSISI: Int = 0xFF1A73E8.toInt()

    private fun dp(ctx: Context, n: Float) = n * ctx.resources.displayMetrics.density

    /** Penanda rumah: lingkaran toska berbingkai putih dengan ikon rumah. */
    fun ikonRumah(ctx: Context): BitmapDescriptor {
        val ukuran = dp(ctx, 44f).toInt()
        val bmp = Bitmap.createBitmap(ukuran, ukuran, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val tengah = ukuran / 2f

        p.color = Color.argb(60, 0, 0, 0)
        c.drawCircle(tengah, tengah + dp(ctx, 1f), tengah - dp(ctx, 1f), p)
        p.color = Color.WHITE
        c.drawCircle(tengah, tengah, tengah - dp(ctx, 1.5f), p)
        p.color = ContextCompat.getColor(ctx, R.color.hg_primary_dark)
        c.drawCircle(tengah, tengah, tengah - dp(ctx, 4.5f), p)

        ContextCompat.getDrawable(ctx, R.drawable.ic_home_location)?.mutate()?.let { ikon ->
            ikon.setTint(Color.WHITE)
            val sisi = dp(ctx, 12f).toInt()
            ikon.setBounds(sisi, sisi, ukuran - sisi, ukuran - sisi)
            ikon.draw(c)
        }
        return BitmapDescriptorFactory.fromBitmap(bmp)
    }

    /** Penanda posisi pengguna: titik biru berbingkai putih. */
    fun ikonSaya(ctx: Context): BitmapDescriptor {
        val ukuran = dp(ctx, 24f).toInt()
        val bmp = Bitmap.createBitmap(ukuran, ukuran, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val tengah = ukuran / 2f

        p.color = Color.argb(50, 0, 0, 0)
        c.drawCircle(tengah, tengah + dp(ctx, 1f), tengah - dp(ctx, 1f), p)
        p.color = Color.WHITE
        c.drawCircle(tengah, tengah, tengah - dp(ctx, 1.5f), p)
        p.color = BIRU_POSISI
        c.drawCircle(tengah, tengah, tengah - dp(ctx, 4.5f), p)
        return BitmapDescriptorFactory.fromBitmap(bmp)
    }

    /** Jarak garis lurus dalam meter. */
    fun jarakMeter(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val hasil = FloatArray(1)
        Location.distanceBetween(lat1, lng1, lat2, lng2, hasil)
        return hasil[0].toDouble()
    }

    /** Contoh: "850 m", "1,4 km", "23 km". */
    fun teksJarak(meter: Double): String {
        val id = Locale("id", "ID")
        return when {
            meter < 1000 -> String.format(id, "%.0f m", meter)
            meter < 10_000 -> String.format(id, "%.1f km", meter / 1000.0)
            else -> String.format(id, "%,.0f km", meter / 1000.0)
        }
    }

    /**
     * Membuka petunjuk arah ke rumah di aplikasi Google Maps.
     * Bila aplikasinya tidak ada, dibuka di peramban.
     */
    fun bukaArah(ctx: Context, lat: Double, lng: Double) {
        val tujuan = String.format(Locale.US, "%.6f,%.6f", lat, lng)
        val keMaps = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$tujuan"))
            .setPackage("com.google.android.apps.maps")
        try {
            ctx.startActivity(keMaps)
        } catch (e: Exception) {
            val web = Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$tujuan")
            try {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, web))
            } catch (e2: Exception) {
                // tidak ada aplikasi yang bisa membuka peta
            }
        }
    }
}
