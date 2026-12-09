package com.ferdi_laptop.homeguard

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Halaman Profil: identitas akun, ringkasan aktivitas, rumah,
 * ubah nama, ganti kata sandi, dan keluar.
 *
 * Data dari HP ditampilkan lebih dulu, lalu diperbarui dengan data server.
 */
class ProfilActivity : AppCompatActivity() {

    private lateinit var progress: LinearProgressIndicator
    private lateinit var tvInisial: TextView
    private lateinit var tvNama: TextView
    private lateinit var tvEmail: TextView
    private lateinit var tvBergabung: TextView
    private lateinit var tvJumlahPeringatan: TextView
    private lateinit var tvJumlahPerintah: TextView
    private lateinit var tvJumlahSesi: TextView
    private lateinit var tvInfo: TextView
    private lateinit var tvRumah: TextView
    private lateinit var tvUbahNamaSub: TextView

    private var sibuk = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_profil)

        progress = findViewById(R.id.progressProfil)
        tvInisial = findViewById(R.id.tvProfilInisial)
        tvNama = findViewById(R.id.tvProfilNama)
        tvEmail = findViewById(R.id.tvProfilEmail)
        tvBergabung = findViewById(R.id.tvProfilBergabung)
        tvJumlahPeringatan = findViewById(R.id.tvJumlahPeringatan)
        tvJumlahPerintah = findViewById(R.id.tvJumlahPerintah)
        tvJumlahSesi = findViewById(R.id.tvJumlahSesi)
        tvInfo = findViewById(R.id.tvProfilInfo)
        tvRumah = findViewById(R.id.tvProfilRumah)
        tvUbahNamaSub = findViewById(R.id.tvUbahNamaSub)

        findViewById<View>(R.id.btnKembali).setOnClickListener { finish() }
        findViewById<View>(R.id.barisProfilRumah).setOnClickListener {
            startActivity(Intent(this, RumahActivity::class.java))
        }
        findViewById<View>(R.id.barisUbahNama).setOnClickListener { dialogUbahNama() }
        findViewById<View>(R.id.barisGantiSandi).setOnClickListener { dialogGantiSandi() }
        // HP keluarga yang bergabung lewat kode pairing tidak memegang sandi akun pemilik
        if (!Akun.pemilik(this)) findViewById<View>(R.id.barisGantiSandi).visibility = View.GONE
        findViewById<View>(R.id.barisKeluarProfil).setOnClickListener { konfirmasiKeluar() }
    }

    override fun onResume() {
        super.onResume()
        tampilkanDataHp()
        muatDariServer()
    }

    // ------------------------------------------------------------ tampilan
    private fun tampilkanNama(nama: String) {
        val tampil = nama.ifBlank { "Akun HomeGuard" }
        tvNama.text = tampil
        tvInisial.text = tampil.trim().take(1).uppercase()
        tvUbahNamaSub.text = tampil
    }

    /** Data yang sudah ada di HP, supaya halaman langsung terisi walau server lambat. */
    private fun tampilkanDataHp() {
        tampilkanNama(Akun.nama(this))
        tvEmail.text = Akun.email(this).ifBlank { "-" }

        val lokasi = GeofenceHelper.ambilRumah(this)
        tvRumah.text = if (lokasi == null) {
            "${Prefs.namaRumah(this)}\nLokasi rumah belum diatur"
        } else {
            String.format(
                Locale.US, "%s\n%.5f, %.5f", Prefs.namaRumah(this), lokasi.first, lokasi.second
            )
        }
    }

    private fun tampilkanDariServer(data: JSONObject) {
        data.optJSONObject("user")?.let { u ->
            tampilkanNama(u.optString("nama"))
            tvEmail.text = u.optString("email")
            val dibuat = u.optLong("dibuat_pada", 0L)
            if (dibuat > 0L) {
                val tanggal = SimpleDateFormat("d MMMM yyyy", Locale("id", "ID")).format(Date(dibuat))
                tvBergabung.text = "Bergabung sejak $tanggal"
            }
        }

        data.optJSONObject("ringkasan")?.let { r ->
            tvJumlahPeringatan.text = r.optInt("peringatan").toString()
            tvJumlahPerintah.text = r.optInt("perintah").toString()
            tvJumlahSesi.text = r.optInt("sesi_aktif").toString()
        }

        data.optJSONObject("rumah")?.let { r ->
            val nama = if (r.isNull("nama_rumah")) Prefs.namaRumah(this) else r.optString("nama_rumah")
            val alamat = if (r.isNull("alamat")) null else r.optString("alamat").takeIf { it.isNotBlank() }
            val adaKoordinat = !r.isNull("latitude") && !r.isNull("longitude")
            tvRumah.text = when {
                alamat != null -> "$nama\n$alamat"
                adaKoordinat -> String.format(
                    Locale.US, "%s\n%.5f, %.5f", nama, r.optDouble("latitude"), r.optDouble("longitude")
                )

                else -> "$nama\nLokasi rumah belum diatur"
            }
        }
    }

    // ------------------------------------------------------------ server
    private fun muatDariServer() {
        progress.visibility = View.VISIBLE
        Akun.ambilProfil(this) { hasil ->
            if (isFinishing || isDestroyed) return@ambilProfil
            progress.visibility = View.INVISIBLE
            when (hasil) {
                is ApiClient.Hasil.Berhasil -> {
                    tvInfo.visibility = View.GONE
                    tampilkanDariServer(hasil.data)
                }

                is ApiClient.Hasil.Gagal -> {
                    if (hasil.kode == 401) {
                        sesiBerakhir()
                        return@ambilProfil
                    }
                    tvBergabung.text = "Data dari HP ini"
                    tvInfo.text = "Belum bisa memuat data terbaru. ${hasil.pesan}"
                    tvInfo.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun sesiBerakhir() {
        Akun.hapusDataLokal(this)
        startActivity(
            Intent(this, LoginActivity::class.java)
                .putExtra(LoginActivity.EXTRA_PESAN, "Sesi sudah berakhir, silakan masuk lagi")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        )
    }

    private fun pesan(teks: String) = Toast.makeText(this, teks, Toast.LENGTH_LONG).show()

    // ------------------------------------------------------------ ubah nama
    private fun dialogUbahNama() {
        if (sibuk) return
        val jarak = (24 * resources.displayMetrics.density).toInt()
        val wadah = FrameLayout(this).apply { setPadding(jarak, jarak / 3, jarak, 0) }
        val til = TextInputLayout(
            this, null, com.google.android.material.R.attr.textInputOutlinedStyle
        ).apply { hint = "Nama lengkap" }
        val kolom = TextInputEditText(til.context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
            setSingleLine()
            setText(Akun.nama(this@ProfilActivity))
            setSelection(text?.length ?: 0)
        }
        til.addView(kolom)
        wadah.addView(til)

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Ubah Nama")
            .setView(wadah)
            .setPositiveButton("Simpan", null)
            .setNegativeButton("Batal", null)
            .create()

        // Tombol Simpan ditangani sendiri supaya dialog tidak tertutup saat isian salah
        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val nama = kolom.text?.toString()?.trim().orEmpty()
                if (nama.isEmpty()) {
                    til.error = "Nama wajib diisi"
                    return@setOnClickListener
                }
                til.error = null
                sibuk = true
                progress.visibility = View.VISIBLE
                Akun.ubahNama(this, nama) { gagal ->
                    sibuk = false
                    if (isFinishing || isDestroyed) return@ubahNama
                    progress.visibility = View.INVISIBLE
                    if (gagal == null) {
                        dialog.dismiss()
                        tampilkanNama(nama)
                        pesan("Nama berhasil diubah")
                    } else {
                        til.error = gagal
                    }
                }
            }
        }
        dialog.show()
    }

    // ------------------------------------------------------------ ganti kata sandi
    private fun dialogGantiSandi() {
        if (sibuk) return
        val isi = LayoutInflater.from(this).inflate(R.layout.dialog_ganti_sandi, null)
        val tilLama = isi.findViewById<TextInputLayout>(R.id.tilSandiLama)
        val tilBaru = isi.findViewById<TextInputLayout>(R.id.tilSandiBaru)
        val tilUlang = isi.findViewById<TextInputLayout>(R.id.tilSandiUlang)
        val etLama = isi.findViewById<TextInputEditText>(R.id.etSandiLama)
        val etBaru = isi.findViewById<TextInputEditText>(R.id.etSandiBaru)
        val etUlang = isi.findViewById<TextInputEditText>(R.id.etSandiUlang)

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Ganti Kata Sandi")
            .setView(isi)
            .setPositiveButton("Simpan", null)
            .setNegativeButton("Batal", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val lama = etLama.text?.toString().orEmpty()
                val baru = etBaru.text?.toString().orEmpty()
                val ulang = etUlang.text?.toString().orEmpty()

                tilLama.error = if (lama.isEmpty()) "Kata sandi lama wajib diisi" else null
                tilBaru.error = when {
                    baru.length < 6 -> "Minimal 6 karakter"
                    baru == lama -> "Harus berbeda dari kata sandi lama"
                    else -> null
                }
                tilUlang.error = if (ulang != baru) "Tidak sama dengan kata sandi baru" else null
                if (tilLama.error != null || tilBaru.error != null || tilUlang.error != null) {
                    return@setOnClickListener
                }

                sibuk = true
                progress.visibility = View.VISIBLE
                Akun.gantiSandi(this, lama, baru) { hasil ->
                    sibuk = false
                    if (isFinishing || isDestroyed) return@gantiSandi
                    progress.visibility = View.INVISIBLE
                    when (hasil) {
                        is ApiClient.Hasil.Berhasil -> {
                            dialog.dismiss()
                            val dikeluarkan = hasil.data.optInt("sesi_lain_dikeluarkan")
                            pesan(
                                if (dikeluarkan > 0) "Kata sandi diganti. $dikeluarkan HP lain telah dikeluarkan"
                                else "Kata sandi berhasil diganti"
                            )
                            muatDariServer()
                        }

                        is ApiClient.Hasil.Gagal -> when (hasil.kode) {
                            403 -> tilLama.error = hasil.pesan
                            422 -> tilBaru.error = hasil.pesan
                            401 -> {
                                dialog.dismiss()
                                sesiBerakhir()
                            }

                            else -> pesan(hasil.pesan)
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    // ------------------------------------------------------------ keluar
    private fun konfirmasiKeluar() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Keluar dari akun?")
            .setMessage(
                "Data rumah, riwayat, dan PIN di HP ini akan dihapus. " +
                        "Data rumah tetap tersimpan di server dan kembali saat Anda masuk lagi."
            )
            .setPositiveButton("Keluar") { _, _ ->
                Akun.keluar(this)
                startActivity(
                    Intent(this, LoginActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                )
            }
            .setNegativeButton("Batal", null)
            .show()
    }
}
