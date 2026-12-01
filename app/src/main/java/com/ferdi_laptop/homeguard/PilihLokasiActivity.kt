package com.ferdi_laptop.homeguard

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.SupportMapFragment
import com.google.android.gms.maps.model.Circle
import com.google.android.gms.maps.model.CircleOptions
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.material.button.MaterialButton
import java.util.Locale

/**
 * Halaman Pilih Lokasi Rumah.
 * Penanda selalu di tengah layar; pengguna menggeser peta, mencari alamat,
 * atau melompat ke lokasinya sekarang, lalu menyimpan titik di tengah peta.
 * Hasilnya dikembalikan ke halaman Pengaturan Rumah.
 */
class PilihLokasiActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_LAT = "lat"
        const val EXTRA_LNG = "lng"

        /** Titik awal bila rumah belum diatur dan posisi belum diketahui: Indonesia. */
        private val TITIK_AWAL = LatLng(-2.5, 118.0)
        private const val JEDA_ALAMAT_MS = 500L
    }

    private var peta: GoogleMap? = null
    private var lingkaran: Circle? = null
    private var satelit = false

    private lateinit var tvAlamat: TextView
    private lateinit var tvKoordinat: TextView
    private lateinit var tvRadius: TextView
    private lateinit var etCari: EditText
    private lateinit var btnJenis: MaterialButton

    private val utama = Handler(Looper.getMainLooper())
    private var nomorPermintaanAlamat = 0
    private val cariAlamatTertunda = Runnable { tampilkanAlamatTengah() }

    private val izinLokasi = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { hasil ->
        if (hasil[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            hasil[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            keLokasiSaya()
        } else {
            pesan("Izin lokasi ditolak. Anda tetap bisa menggeser peta atau mencari alamat")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_pilih_lokasi)

        tvAlamat = findViewById(R.id.tvAlamatPilih)
        tvKoordinat = findViewById(R.id.tvKoordinatPilih)
        tvRadius = findViewById(R.id.tvRadiusPilih)
        etCari = findViewById(R.id.etCariAlamat)
        btnJenis = findViewById(R.id.btnJenisPeta)

        tvRadius.text = "Lingkaran menunjukkan area rumah (radius ${Prefs.radiusRumah(this)} m)"

        findViewById<View>(R.id.btnKembali).setOnClickListener { finish() }
        findViewById<View>(R.id.btnCari).setOnClickListener { cariAlamat() }
        etCari.setOnEditorActionListener { _, aksi, _ ->
            if (aksi == EditorInfo.IME_ACTION_SEARCH) {
                cariAlamat()
                true
            } else {
                false
            }
        }
        findViewById<View>(R.id.btnLokasiSaya).setOnClickListener { keLokasiSaya() }
        findViewById<View>(R.id.btnSimpanPilih).setOnClickListener { simpan() }
        btnJenis.setOnClickListener {
            satelit = !satelit
            peta?.mapType = if (satelit) GoogleMap.MAP_TYPE_HYBRID else GoogleMap.MAP_TYPE_NORMAL
            btnJenis.text = if (satelit) "Peta biasa" else "Satelit"
        }

        val fragmen = supportFragmentManager.findFragmentById(R.id.petaPilih) as SupportMapFragment
        // Ditunggu sampai tata letak selesai agar tinggi bilah atas dan kartu bawah sudah diketahui
        findViewById<View>(R.id.akarPilih).post {
            fragmen.getMapAsync { gmap -> siapkanPeta(gmap) }
        }
    }

    override fun onDestroy() {
        utama.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ------------------------------------------------------------ peta
    private fun siapkanPeta(g: GoogleMap) {
        peta = g
        g.uiSettings.isMapToolbarEnabled = false
        g.uiSettings.isRotateGesturesEnabled = false
        g.uiSettings.isTiltGesturesEnabled = false
        g.uiSettings.isZoomControlsEnabled = false
        g.uiSettings.isCompassEnabled = false
        aturRuangPeta(g)

        val rumah = GeofenceHelper.ambilRumah(this)
        val awal = if (rumah != null) LatLng(rumah.first, rumah.second) else TITIK_AWAL
        g.moveCamera(CameraUpdateFactory.newLatLngZoom(awal, if (rumah != null) 18f else 4.5f))

        val toska = ContextCompat.getColor(this, R.color.hg_primary)
        lingkaran = g.addCircle(
            CircleOptions().center(awal).radius(Prefs.radiusRumah(this).toDouble())
                .strokeWidth(2f * resources.displayMetrics.density)
                .strokeColor(toska)
                .fillColor(ColorUtils.setAlphaComponent(toska, 40))
        )

        // Lingkaran ikut bergeser bersama titik tengah
        g.setOnCameraMoveListener {
            lingkaran?.center = g.cameraPosition.target
        }
        g.setOnCameraIdleListener {
            val t = g.cameraPosition.target
            lingkaran?.center = t
            tvKoordinat.text = String.format(Locale.US, "Koordinat: %.6f, %.6f", t.latitude, t.longitude)
            utama.removeCallbacks(cariAlamatTertunda)
            utama.postDelayed(cariAlamatTertunda, JEDA_ALAMAT_MS)
        }

        // Rumah belum diatur: langsung lompat ke posisi pengguna bila izinnya sudah ada
        if (rumah == null && adaIzinLokasi()) keLokasiSaya()
    }

    /**
     * Peta diberi ruang kosong setinggi bilah atas dan kartu bawah, supaya logo Google
     * tidak tertutup dan titik tengah peta berada di tengah area yang terlihat.
     * Penanda tengah digeser ke titik yang sama.
     */
    private fun aturRuangPeta(g: GoogleMap) {
        val akar = findViewById<View>(R.id.akarPilih)
        val bilah = findViewById<View>(R.id.bilahAtas)
        val kartu = findViewById<View>(R.id.kartuPilih)
        val penanda = findViewById<View>(R.id.penandaTengah)
        if (akar.height == 0) return
        val atas = bilah.bottom
        val bawah = (akar.height - kartu.top).coerceAtLeast(0)
        g.setPadding(0, atas, 0, bawah)
        penanda.translationY = (atas - bawah) / 2f
    }

    private fun adaIzinLokasi(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun keLokasiSaya() {
        if (!adaIzinLokasi()) {
            izinLokasi.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
            return
        }
        pesan("Mencari lokasi Anda...")
        LocationServices.getFusedLocationProviderClient(this)
            .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, CancellationTokenSource().token)
            .addOnSuccessListener { lokasi ->
                if (isFinishing || isDestroyed) return@addOnSuccessListener
                if (lokasi == null) {
                    pesan("Lokasi belum tersedia. Nyalakan GPS lalu coba lagi")
                    return@addOnSuccessListener
                }
                peta?.animateCamera(
                    CameraUpdateFactory.newLatLngZoom(LatLng(lokasi.latitude, lokasi.longitude), 18f)
                )
            }
            .addOnFailureListener { pesan("Gagal membaca lokasi: ${it.message}") }
    }

    // ------------------------------------------------------------ alamat
    /** Nama jalan di titik tengah peta. Dicari di latar belakang karena butuh internet. */
    private fun tampilkanAlamatTengah() {
        val g = peta ?: return
        val t = g.cameraPosition.target
        if (g.cameraPosition.zoom < 12f) {
            tvAlamat.text = "Perbesar peta sampai rumah Anda terlihat jelas"
            return
        }
        if (!Geocoder.isPresent()) {
            tvAlamat.text = "Titik dipilih"
            return
        }
        val nomor = ++nomorPermintaanAlamat
        tvAlamat.text = "Mencari nama jalan..."
        Thread {
            val alamat = try {
                @Suppress("DEPRECATION")
                Geocoder(this, Locale("id", "ID")).getFromLocation(t.latitude, t.longitude, 1)
                    ?.firstOrNull()?.getAddressLine(0)
            } catch (e: Exception) {
                null
            }
            utama.post {
                // Abaikan jawaban lama bila peta sudah digeser lagi
                if (nomor != nomorPermintaanAlamat || isFinishing || isDestroyed) return@post
                tvAlamat.text = alamat ?: "Titik dipilih (nama jalan tidak ditemukan)"
            }
        }.start()
    }

    private fun cariAlamat() {
        val kata = etCari.text?.toString()?.trim().orEmpty()
        if (kata.isEmpty()) return
        sembunyikanKeyboard()
        if (!Geocoder.isPresent()) {
            pesan("Pencarian alamat tidak tersedia di HP ini. Geser peta secara manual")
            return
        }
        pesan("Mencari \"$kata\"...")
        Thread {
            val hasil = try {
                @Suppress("DEPRECATION")
                Geocoder(this, Locale("id", "ID")).getFromLocationName(kata, 1)?.firstOrNull()
            } catch (e: Exception) {
                null
            }
            utama.post {
                if (isFinishing || isDestroyed) return@post
                if (hasil == null) {
                    pesan("Alamat tidak ditemukan. Coba tulis lebih lengkap, misalnya nama jalan dan kota")
                } else {
                    peta?.animateCamera(
                        CameraUpdateFactory.newLatLngZoom(LatLng(hasil.latitude, hasil.longitude), 17f)
                    )
                }
            }
        }.start()
    }

    private fun sembunyikanKeyboard() {
        etCari.clearFocus()
        getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(etCari.windowToken, 0)
    }

    // ------------------------------------------------------------ simpan
    private fun simpan() {
        val g = peta ?: return
        if (g.cameraPosition.zoom < 12f) {
            pesan("Perbesar peta dulu agar titik rumah tepat")
            return
        }
        val t = g.cameraPosition.target
        setResult(
            RESULT_OK,
            Intent().putExtra(EXTRA_LAT, t.latitude).putExtra(EXTRA_LNG, t.longitude)
        )
        finish()
    }

    private fun pesan(teks: String) {
        if (isFinishing || isDestroyed) return
        Toast.makeText(this, teks, Toast.LENGTH_SHORT).show()
    }
}
