package com.ferdi_laptop.homeguard

import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.util.Patterns
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/**
 * Halaman masuk dan daftar akun.
 * Satu halaman dengan dua mode, supaya pengguna tidak berpindah-pindah layar.
 */
class LoginActivity : AppCompatActivity() {

    companion object {
        /** Pesan yang ditampilkan saat halaman dibuka, misalnya "Sesi berakhir". */
        const val EXTRA_PESAN = "pesan"
    }

    private lateinit var tvJudul: TextView
    private lateinit var tvSubjudul: TextView
    private lateinit var tilNama: TextInputLayout
    private lateinit var tilEmail: TextInputLayout
    private lateinit var tilPassword: TextInputLayout
    private lateinit var etNama: TextInputEditText
    private lateinit var etEmail: TextInputEditText
    private lateinit var etPassword: TextInputEditText
    private lateinit var btnUtama: MaterialButton
    private lateinit var btnGantiMode: MaterialButton
    private lateinit var btnGabungKode: MaterialButton
    private lateinit var tvGantiModeTanya: TextView
    private lateinit var progress: LinearProgressIndicator

    private var modeDaftar = false
    private var sibuk = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        tvJudul = findViewById(R.id.tvLoginJudul)
        tvSubjudul = findViewById(R.id.tvLoginSubjudul)
        tilNama = findViewById(R.id.tilNama)
        tilEmail = findViewById(R.id.tilEmail)
        tilPassword = findViewById(R.id.tilPassword)
        etNama = findViewById(R.id.etNama)
        etEmail = findViewById(R.id.etEmail)
        etPassword = findViewById(R.id.etPassword)
        btnUtama = findViewById(R.id.btnLoginUtama)
        btnGantiMode = findViewById(R.id.btnGantiMode)
        btnGabungKode = findViewById(R.id.btnGabungKode)
        tvGantiModeTanya = findViewById(R.id.tvGantiModeTanya)
        progress = findViewById(R.id.progressLogin)

        btnUtama.setOnClickListener { kirim() }
        btnGantiMode.setOnClickListener { aturMode(!modeDaftar) }
        btnGabungKode.setOnClickListener { dialogGabung() }
        etPassword.setOnEditorActionListener { _, aksi, _ ->
            if (aksi == EditorInfo.IME_ACTION_DONE) {
                kirim()
                true
            } else {
                false
            }
        }

        aturMode(false)

        intent.getStringExtra(EXTRA_PESAN)?.let {
            Toast.makeText(this, it, Toast.LENGTH_LONG).show()
        }

        // Halaman ini tidak boleh dilewati dengan tombol kembali
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = finishAffinity()
        })
    }

    private fun aturMode(daftar: Boolean) {
        modeDaftar = daftar
        tilNama.visibility = if (daftar) View.VISIBLE else View.GONE
        tvJudul.text = if (daftar) "Buat Akun" else "Masuk"
        tvSubjudul.text = if (daftar) "Daftar untuk mulai memantau rumah Anda"
        else "Masuk untuk memantau rumah Anda"
        btnUtama.text = if (daftar) "Daftar" else "Masuk"
        tvGantiModeTanya.text = if (daftar) "Sudah punya akun?" else "Belum punya akun?"
        btnGantiMode.text = if (daftar) "Masuk" else "Daftar"
        tilPassword.helperText = if (daftar) "Minimal 6 karakter" else null

        tilNama.error = null
        tilEmail.error = null
        tilPassword.error = null
    }

    private fun kirim() {
        if (sibuk) return

        val nama = etNama.text?.toString()?.trim().orEmpty()
        val email = etEmail.text?.toString()?.trim().orEmpty()
        val password = etPassword.text?.toString().orEmpty()

        // Pemeriksaan di HP dulu, supaya kesalahan ketik tidak perlu menunggu server
        var valid = true
        tilNama.error = if (modeDaftar && nama.isEmpty()) {
            valid = false; "Nama wajib diisi"
        } else null
        tilEmail.error = if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            valid = false; "Format email tidak valid"
        } else null
        tilPassword.error = when {
            password.isEmpty() -> {
                valid = false; "Kata sandi wajib diisi"
            }

            modeDaftar && password.length < 6 -> {
                valid = false; "Kata sandi minimal 6 karakter"
            }

            else -> null
        }
        if (!valid) return

        aturSibuk(true)
        val selesai: (String?) -> Unit = { gagal ->
            aturSibuk(false)
            if (gagal == null && modeDaftar) {
                // Akun dibuat: pengguna diarahkan ke formulir Masuk dengan email yang sudah terisi
                PopupBerhasil.tampilkan(
                    this,
                    "Akun berhasil dibuat",
                    "Akun untuk $email sudah siap. Silakan masuk dengan email dan kata sandi yang baru saja Anda buat.",
                    "Masuk sekarang"
                ) {
                    aturMode(false)
                    etEmail.setText(email)
                    etPassword.setText("")
                    etPassword.requestFocus()
                }
            } else if (gagal == null) {
                val namaAkun = Akun.nama(this).ifBlank { "Pengguna" }
                PopupBerhasil.tampilkan(
                    this,
                    "Berhasil masuk",
                    "Selamat datang, $namaAkun. Rumah Anda siap dipantau.",
                    "Lanjut",
                    otomatisMs = 2_500L
                ) { bukaAplikasi() }
            } else {
                MaterialAlertDialogBuilder(this)
                    .setTitle(if (modeDaftar) "Gagal mendaftar" else "Gagal masuk")
                    .setMessage(gagal)
                    .setPositiveButton("OK", null)
                    .show()
            }
        }

        if (modeDaftar) Akun.daftar(this, nama, email, password, selesai)
        else Akun.masuk(this, email, password, selesai)
    }

    /**
     * HP keluarga bergabung ke rumah pemilik dengan kode pairing 6 angka,
     * tanpa perlu tahu email dan kata sandi pemilik.
     */
    private fun dialogGabung() {
        if (sibuk) return
        val til = TextInputLayout(this, null, com.google.android.material.R.attr.textInputOutlinedStyle).apply {
            hint = "Kode pairing 6 angka"
            helperText = "Minta kode ke pemilik rumah: Pengaturan, lalu HP Keluarga"
        }
        val et = TextInputEditText(til.context).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf<InputFilter>(InputFilter.LengthFilter(6))
            textSize = 22f
            letterSpacing = 0.2f
        }
        til.addView(et)
        val bingkai = android.widget.FrameLayout(this).apply {
            val jarak = (20 * resources.displayMetrics.density).toInt()
            setPadding(jarak, jarak / 2, jarak, 0)
            addView(til)
        }

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Gabung ke rumah keluarga")
            .setView(bingkai)
            .setPositiveButton("Gabung", null)
            .setNegativeButton("Batal", null)
            .create()

        dialog.setOnShowListener {
            et.requestFocus()
            dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).setOnClickListener {
                val kode = et.text?.toString()?.trim().orEmpty()
                if (!kode.matches(Regex("[0-9]{6}"))) {
                    til.error = "Kode berisi 6 angka"
                    return@setOnClickListener
                }
                til.error = null
                dialog.dismiss()
                gabung(kode)
            }
        }
        dialog.show()
    }

    private fun gabung(kode: String) {
        aturSibuk(true)
        Akun.gabung(this, kode) { gagal ->
            aturSibuk(false)
            if (gagal == null) {
                val namaAkun = Akun.nama(this).ifBlank { "keluarga" }
                PopupBerhasil.tampilkan(
                    this,
                    "Berhasil bergabung",
                    "HP ini sekarang terhubung ke rumah milik $namaAkun.",
                    "Lanjut",
                    otomatisMs = 2_500L
                ) { bukaAplikasi() }
            } else {
                MaterialAlertDialogBuilder(this)
                    .setTitle("Gagal bergabung")
                    .setMessage(gagal)
                    .setPositiveButton("OK", null)
                    .show()
            }
        }
    }

    /** PembukaActivity yang memutuskan lanjut ke kunci aplikasi atau Beranda. */
    private fun bukaAplikasi() {
        startActivity(
            Intent(this, PembukaActivity::class.java)
                .putExtra(PembukaActivity.EXTRA_LANGSUNG, true)
        )
        finish()
    }

    private fun aturSibuk(ya: Boolean) {
        sibuk = ya
        progress.visibility = if (ya) View.VISIBLE else View.INVISIBLE
        btnUtama.isEnabled = !ya
        btnGantiMode.isEnabled = !ya
        btnGabungKode.isEnabled = !ya
    }
}
