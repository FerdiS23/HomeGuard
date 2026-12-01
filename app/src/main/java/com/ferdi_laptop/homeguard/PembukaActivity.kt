package com.ferdi_laptop.homeguard

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.appcompat.app.AppCompatActivity
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

/**
 * Pintu masuk aplikasi sekaligus splash screen.
 *
 * Saat aplikasi dibuka dari ikon:
 *   1. Android menampilkan splash bawaan (logo di atas latar krem).
 *   2. Splash bawaan memudar, lalu logo lengkap di halaman ini muncul perlahan.
 *   3. Setelah sebentar, halaman berikutnya dibuka:
 *        belum pernah pakai -> Panduan
 *        belum masuk akun   -> Login
 *        kunci aktif        -> Kunci Aplikasi
 *        selain itu         -> Beranda
 *
 * Bila dibuka dari dalam aplikasi (setelah login, panduan, atau notifikasi)
 * dengan EXTRA_LANGSUNG, splash dilewati dan langsung ke halaman tujuan.
 */
class PembukaActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_LANGSUNG = "langsung"

        /** Berapa lama logo ditampilkan sebelum pindah halaman. */
        private const val LAMA_TAMPIL_MS = 1600L
    }

    private val penunda = Handler(Looper.getMainLooper())
    private val pindah = Runnable { bukaTujuan(pakaiAnimasi = true) }

    override fun onCreate(savedInstanceState: Bundle?) {
        // Wajib dipanggil sebelum super.onCreate
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        HomeRepo.siapkan(this)

        if (intent.getBooleanExtra(EXTRA_LANGSUNG, false)) {
            bukaTujuan(pakaiAnimasi = false)
            return
        }

        setContentView(R.layout.activity_pembuka)

        // Splash bawaan Android memudar, bukan hilang tiba-tiba
        splash.setOnExitAnimationListener { tampilan ->
            tampilan.view.animate()
                .alpha(0f)
                .setDuration(250L)
                .withEndAction { tampilan.remove() }
                .start()
        }

        animasiMasuk()
        penunda.postDelayed(pindah, LAMA_TAMPIL_MS)
    }

    override fun onDestroy() {
        penunda.removeCallbacks(pindah)
        super.onDestroy()
    }

    /** Logo membesar perlahan sambil muncul, lalu garis muat dan tulisan kaki menyusul. */
    private fun animasiMasuk() {
        val logo = findViewById<View>(R.id.ivLogoPembuka)
        logo.scaleX = 0.88f
        logo.scaleY = 0.88f
        logo.animate()
            .alpha(1f).scaleX(1f).scaleY(1f)
            .setDuration(550L)
            .setInterpolator(DecelerateInterpolator())
            .start()

        findViewById<View>(R.id.progressPembuka).animate()
            .alpha(1f).setStartDelay(350L).setDuration(400L).start()

        findViewById<View>(R.id.tvKakiPembuka).animate()
            .alpha(1f).setStartDelay(450L).setDuration(400L).start()
    }

    private fun tujuan(): Intent = when {
        !Prefs.panduanSelesai(this) -> Intent(this, PanduanActivity::class.java)
        !Akun.sudahMasuk(this) -> Intent(this, LoginActivity::class.java)
        Prefs.kunciAktif(this) -> Intent(this, KunciActivity::class.java).apply {
            putExtra(KunciActivity.EXTRA_MODE, KunciActivity.MODE_BUKA)
        }

        else -> Intent(this, MainActivity::class.java)
    }

    private fun bukaTujuan(pakaiAnimasi: Boolean) {
        if (isFinishing || isDestroyed) return
        startActivity(tujuan())
        if (pakaiAnimasi) {
            // Halaman berikutnya muncul dengan memudar, tidak menggeser.
            // Masih berfungsi di Android terbaru walau ditandai usang.
            @Suppress("DEPRECATION")
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }
        finish()
    }
}
