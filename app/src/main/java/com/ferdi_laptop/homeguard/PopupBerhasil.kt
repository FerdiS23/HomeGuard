package com.ferdi_laptop.homeguard

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.Animatable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pop-up "berhasil" beranimasi, dipakai setelah daftar akun dan masuk.
 *
 * Urutan gerakan:
 *  1. jendela pop-up membesar lembut (res/anim/dialog_masuk.xml)
 *  2. lingkaran hijau memantul masuk, HP bergetar halus
 *  3. tanda centang tergambar sendiri (res/drawable/avd_centang.xml)
 *  4. konfeti warna logo menyembur keluar
 *  5. dua cincin berdenyut terus selama pop-up terbuka
 *  6. judul, pesan, dan tombol naik satu per satu
 *  7. bila lanjut otomatis, garis hijau terisi sampai waktunya habis
 *
 * Bila animasi dimatikan di pengaturan HP, pop-up tetap tampil tanpa gerakan.
 */
object PopupBerhasil {

    /** Warna konfeti: toska, koral, kuning, biru muda, merah muda, hijau (dari logo). */
    private val WARNA_KONFETI = intArrayOf(
        Color.parseColor("#00897B"), Color.parseColor("#EF4B4E"), Color.parseColor("#F8C93E"),
        Color.parseColor("#5DB8E8"), Color.parseColor("#F28CA6"), Color.parseColor("#46BC40")
    )
    private const val JUMLAH_KONFETI = 24

    fun tampilkan(
        activity: Activity,
        judul: String,
        pesan: String,
        teksTombol: String,
        otomatisMs: Long = 0L,
        lanjut: () -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) return

        val isi = activity.layoutInflater.inflate(R.layout.dialog_berhasil, null)
        val area = isi.findViewById<FrameLayout>(R.id.areaIkonBerhasil)
        val wadahIkon = isi.findViewById<View>(R.id.wadahIkonBerhasil)
        val ikon = isi.findViewById<ImageView>(R.id.ivIkonBerhasil)
        val cincin1 = isi.findViewById<View>(R.id.cincinBerhasil1)
        val cincin2 = isi.findViewById<View>(R.id.cincinBerhasil2)
        val tvJudul = isi.findViewById<TextView>(R.id.tvJudulBerhasil)
        val tvPesan = isi.findViewById<TextView>(R.id.tvPesanBerhasil)
        val progress = isi.findViewById<LinearProgressIndicator>(R.id.progressBerhasil)
        val tombol = isi.findViewById<MaterialButton>(R.id.btnBerhasil)

        tvJudul.text = judul
        tvPesan.text = pesan
        tombol.text = teksTombol

        val dialog = MaterialAlertDialogBuilder(activity)
            .setView(isi)
            .setCancelable(false)
            .create()
        dialog.window?.setWindowAnimations(R.style.HgDialogAnimasi)

        // Animasi yang berulang disimpan agar bisa dihentikan saat pop-up ditutup
        val berulang = mutableListOf<Animator>()
        dialog.setOnDismissListener { berulang.forEach { it.cancel() } }

        // lanjut() hanya dijalankan sekali, dari tombol atau dari jeda otomatis
        var sudahLanjut = false
        val jalankan = {
            if (!sudahLanjut && !activity.isFinishing && !activity.isDestroyed) {
                sudahLanjut = true
                if (dialog.isShowing) dialog.dismiss()
                lanjut()
            }
        }
        tombol.setOnClickListener { jalankan() }

        val gerak = animasiAktif()
        val d = activity.resources.displayMetrics.density

        // Keadaan awal sebelum bergerak
        if (gerak) {
            wadahIkon.scaleX = 0.3f
            wadahIkon.scaleY = 0.3f
            wadahIkon.alpha = 0f
            listOf(tvJudul, tvPesan, tombol).forEach {
                it.alpha = 0f
                it.translationY = 18f * d
            }
        }

        dialog.show()

        // 2. Lingkaran memantul masuk
        wadahIkon.animate()
            .scaleX(1f).scaleY(1f).alpha(1f)
            .setStartDelay(140L)
            .setDuration(520L)
            .setInterpolator(OvershootInterpolator(2.4f))
            .withStartAction { getar(isi) }
            .start()

        // 3. Centang tergambar
        (ikon.drawable as? Animatable)?.start()

        if (gerak) {
            // 4. Konfeti, menunggu area selesai diukur
            area.post { semburKonfeti(area, d) }

            // 5. Cincin berdenyut bergantian
            berulang += denyut(cincin1, 500L)
            berulang += denyut(cincin2, 1200L)

            // 6. Teks dan tombol naik bertahap
            naik(tvJudul, 320L)
            naik(tvPesan, 400L)
            naik(tombol, 480L)
        }

        // 7. Lanjut otomatis dengan garis penanda waktu
        if (otomatisMs > 0L) {
            progress.visibility = View.VISIBLE
            val isiGaris = ValueAnimator.ofInt(0, progress.max).apply {
                duration = otomatisMs
                startDelay = 0L
                addUpdateListener { progress.setProgressCompat(it.animatedValue as Int, false) }
                start()
            }
            berulang += isiGaris
            isi.postDelayed({ jalankan() }, otomatisMs + 300L)
        }
    }

    // ------------------------------------------------------------ gerakan
    private fun naik(v: View, jeda: Long) {
        v.animate()
            .alpha(1f).translationY(0f)
            .setStartDelay(jeda)
            .setDuration(380L)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .start()
    }

    private fun denyut(cincin: View, jeda: Long): Animator =
        ObjectAnimator.ofPropertyValuesHolder(
            cincin,
            PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.7f),
            PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.7f),
            PropertyValuesHolder.ofFloat(View.ALPHA, 0.7f, 0f)
        ).apply {
            duration = 1400L
            startDelay = jeda
            repeatCount = ValueAnimator.INFINITE
            interpolator = DecelerateInterpolator()
            start()
        }

    /** Potongan kertas kecil berwarna menyembur dari tengah ikon lalu jatuh dan memudar. */
    private fun semburKonfeti(area: FrameLayout, d: Float) {
        if (!area.isAttachedToWindow) return
        repeat(JUMLAH_KONFETI) { i ->
            val lebar = ((5 + Random.nextInt(5)) * d).toInt()
            val bentuk = i % 3   // 0 bulat, 1 pita panjang, 2 kotak
            val tinggi = if (bentuk == 1) (lebar * 2.2f).toInt() else lebar

            val kepingan = View(area.context).apply {
                background = GradientDrawable().apply {
                    shape = if (bentuk == 0) GradientDrawable.OVAL else GradientDrawable.RECTANGLE
                    cornerRadius = 1.5f * d
                    setColor(WARNA_KONFETI[i % WARNA_KONFETI.size])
                }
                alpha = 0f
            }
            area.addView(kepingan, FrameLayout.LayoutParams(lebar, tinggi, Gravity.CENTER))

            val sudut = 2 * PI * i / JUMLAH_KONFETI + Random.nextDouble(-0.25, 0.25)
            val jarak = (58 + Random.nextInt(52)) * d
            val dx = (cos(sudut) * jarak).toFloat()
            val dy = (sin(sudut) * jarak).toFloat()

            val terbang = ObjectAnimator.ofPropertyValuesHolder(
                kepingan,
                PropertyValuesHolder.ofFloat(View.TRANSLATION_X, 0f, dx),
                PropertyValuesHolder.ofFloat(View.TRANSLATION_Y, 0f, dy, dy + 26f * d),
                PropertyValuesHolder.ofFloat(View.ROTATION, 0f, Random.nextInt(-300, 300).toFloat()),
                PropertyValuesHolder.ofFloat(View.SCALE_X, 0.4f, 1f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.4f, 1f)
            ).apply {
                duration = 1100L
                interpolator = DecelerateInterpolator(1.4f)
            }
            val pudar = ObjectAnimator.ofFloat(kepingan, View.ALPHA, 1f, 1f, 0f).apply {
                duration = 1100L
                interpolator = AccelerateInterpolator(1.2f)
            }
            AnimatorSet().apply {
                playTogether(terbang, pudar)
                startDelay = 260L + Random.nextLong(0L, 90L)
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) {
                        (kepingan.parent as? ViewGroup)?.removeView(kepingan)
                    }
                })
                start()
            }
        }
    }

    private fun getar(v: View) {
        val jenis = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            HapticFeedbackConstants.CONFIRM
        } else {
            HapticFeedbackConstants.VIRTUAL_KEY
        }
        v.performHapticFeedback(jenis)
    }

    /** False bila pengguna mematikan animasi di Opsi Pengembang atau Aksesibilitas. */
    private fun animasiAktif(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ValueAnimator.areAnimatorsEnabled() else true
}
