package com.ferdi_laptop.homeguard

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.view.HapticFeedbackConstants
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.location.Location
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.graphics.ColorUtils
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.Circle
import com.google.android.gms.maps.model.CircleOptions
import com.google.android.gms.maps.model.Dash
import com.google.android.gms.maps.model.Gap
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.Polyline
import com.google.android.gms.maps.model.PolylineOptions

/**
 * Halaman 1: Beranda.
 * Menampilkan kondisi rumah, skenario cepat, dan kontrol perangkat.
 */
class BerandaFragment : Fragment(), HomeRepo.Pendengar {

    private enum class Level { OK, WARN, DANGER, INFO, NEUTRAL }

    private class KontrolUi(
        val card: MaterialCardView,
        val wrap: View,
        val icon: ImageView,
        val status: TextView,
        val saklar: SwitchCompat,
        val teksOn: String,
        val teksOff: String,
        val warnaAktif: Int,
        val warnaLatarAktif: Int
    )

    // Header
    private lateinit var tvSapaan: TextView
    private lateinit var tvNamaRumah: TextView
    private lateinit var tvInisialBeranda: TextView
    private lateinit var tvKoneksi: TextView
    private lateinit var dotKoneksi: View
    private lateinit var tvState: TextView
    private lateinit var tvStateDesc: TextView
    private lateinit var tvRingkas: TextView
    private lateinit var dotRingkas: View

    // Peringatan
    private lateinit var cardAlert: MaterialCardView
    private lateinit var ivAlertIcon: ImageView
    private lateinit var tvAlertTitle: TextView
    private lateinit var tvAlert: TextView
    private lateinit var tvAlertWaktu: TextView

    // Sensor
    private lateinit var tvUpdate: TextView
    private lateinit var tvSuhu: TextView
    private lateinit var tvLembap: TextView
    private lateinit var tvGas: TextView
    private lateinit var tvGasNilai: TextView
    private lateinit var cardGasSensor: MaterialCardView
    private lateinit var ivGas: ImageView
    private lateinit var cardGerak: MaterialCardView
    private lateinit var ivGerak: ImageView
    private lateinit var tvGerak: TextView
    private lateinit var tvGerakInfo: TextView
    private lateinit var tvPintu: TextView
    private lateinit var tvPintuKunci: TextView
    private lateinit var cardPintu: MaterialCardView
    private lateinit var ivPintu: ImageView
    private lateinit var tvDaya: TextView
    private lateinit var tvKwh: TextView

    // Kontrol
    private lateinit var switchLampu: SwitchCompat
    private lateinit var switchSoket: SwitchCompat
    private lateinit var switchLampuDapur: SwitchCompat
    private lateinit var switchLampuToilet: SwitchCompat
    private lateinit var switchAc: SwitchCompat
    private lateinit var switchKatup: SwitchCompat
    private val daftarKontrol = mutableListOf<KontrolUi>()

    private var aksiTerakhir = 0L

    // Pengatur suhu AC
    private lateinit var tvAcTarget: TextView
    private lateinit var tvAcSatuan: TextView
    private lateinit var tvAcRuang: TextView
    private lateinit var tvAcKeterangan: TextView
    private lateinit var btnAcMinus: ImageButton
    private lateinit var btnAcPlus: ImageButton
    private lateinit var progressAcSuhu: LinearProgressIndicator
    private lateinit var stripAcRuang: View
    private var acTarget = Prefs.AC_SUHU_BAWAAN
    private var adaSuhuTertunda = false
    private val penundaAc = Handler(Looper.getMainLooper())
    private val kirimSuhuAc = Runnable { kirimTargetAc() }

    // Peta lokasi langsung
    private lateinit var petaView: MapView
    private lateinit var tvPetaStatus: TextView
    private lateinit var tvPetaJarak: TextView
    private lateinit var tvPetaJarakBesar: TextView
    private lateinit var tvPetaJarakKet: TextView
    private lateinit var tvPetaLangsung: TextView
    private lateinit var dotPetaLangsung: View
    private lateinit var wrapPeta: View
    private lateinit var ivPeta: ImageView
    private lateinit var btnPetaAksi: MaterialButton
    private var peta: GoogleMap? = null
    private var posisiSaya: Location? = null
    private var waktuPosisi = 0L
    private var sedangMemantau = false
    private val penundaPeta = Handler(Looper.getMainLooper())

    // Penanda di peta disimpan agar cukup dipindahkan, tidak digambar ulang
    private var penandaRumah: Marker? = null
    private var penandaSaya: Marker? = null
    private var lingkaranAkurasi: Circle? = null
    private var garisKeRumah: Polyline? = null
    private var rumahTergambar: Pair<Double, Double>? = null
    private var radiusTergambar = Pair(0, 0)

    private val mintaIzinLokasi = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { hasil ->
        val diberi = hasil[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                hasil[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (diberi) mulaiPantauLokasi() else gambarPeta()
    }

    /** Hasil pengenal suara Google: daftar kemungkinan kalimat, yang paling yakin di depan. */
    private val dengarSuara = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { hasil ->
        val kalimat = hasil.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
        if (!kalimat.isNullOrEmpty()) jalankanPerintahSuara(kalimat)
    }

    // ------------------------------------------------------------ siklus
    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, saved: Bundle?
    ): View = inflater.inflate(R.layout.fragment_beranda, container, false)

    override fun onViewCreated(view: View, saved: Bundle?) {
        super.onViewCreated(view, saved)
        ikatTampilan(view)
        aturKolomGrid(view)
        aturKontrol(view)
        perbaruiKontrol()
        tvSapaan.text = sapaan()
        siapkanPeta(view, saved)
    }

    override fun onResume() {
        super.onResume()
        tvNamaRumah.text = Prefs.namaRumah(requireContext())
        tvInisialBeranda.text = Akun.nama(requireContext()).trim().take(1).uppercase().ifEmpty { "H" }
        HomeRepo.daftar(this)
        onDataBerubah()
        petaView.onResume()
        mulaiPantauLokasi()
    }

    override fun onPause() {
        // Suhu AC yang belum sempat terkirim dikirim sekarang, jangan sampai hilang
        if (adaSuhuTertunda) {
            penundaAc.removeCallbacks(kirimSuhuAc)
            kirimTargetAc()
        }
        berhentiPantauLokasi()
        petaView.onPause()
        HomeRepo.lepas(this)
        super.onPause()
    }

    override fun onStart() {
        super.onStart()
        petaView.onStart()
    }

    override fun onStop() {
        petaView.onStop()
        super.onStop()
    }

    override fun onDestroyView() {
        penundaAc.removeCallbacks(kirimSuhuAc)
        penundaPeta.removeCallbacksAndMessages(null)
        petaView.onDestroy()
        peta = null
        penandaRumah = null
        penandaSaya = null
        lingkaranAkurasi = null
        garisKeRumah = null
        rumahTergambar = null
        super.onDestroyView()
    }

    override fun onLowMemory() {
        super.onLowMemory()
        petaView.onLowMemory()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        petaView.onSaveInstanceState(outState)
    }

    // ------------------------------------------------------------ pengikatan
    private fun ikatTampilan(v: View) {
        tvSapaan = v.findViewById(R.id.tvSapaan)
        tvNamaRumah = v.findViewById(R.id.tvNamaRumah)
        tvInisialBeranda = v.findViewById(R.id.tvInisialBeranda)
        tvKoneksi = v.findViewById(R.id.tvKoneksi)
        dotKoneksi = v.findViewById(R.id.dotKoneksi)
        tvState = v.findViewById(R.id.tvState)
        tvStateDesc = v.findViewById(R.id.tvStateDesc)
        tvRingkas = v.findViewById(R.id.tvRingkas)
        dotRingkas = v.findViewById(R.id.dotRingkas)

        cardAlert = v.findViewById(R.id.cardAlert)
        ivAlertIcon = v.findViewById(R.id.ivAlertIcon)
        tvAlertTitle = v.findViewById(R.id.tvAlertTitle)
        tvAlert = v.findViewById(R.id.tvAlert)
        tvAlertWaktu = v.findViewById(R.id.tvAlertWaktu)

        tvUpdate = v.findViewById(R.id.tvUpdate)
        tvSuhu = v.findViewById(R.id.tvSuhu)
        tvLembap = v.findViewById(R.id.tvLembap)
        tvGas = v.findViewById(R.id.tvGas)
        tvGasNilai = v.findViewById(R.id.tvGasNilai)
        cardGasSensor = v.findViewById(R.id.cardGasSensor)
        ivGas = v.findViewById(R.id.ivGas)
        cardGerak = v.findViewById(R.id.cardGerak)
        ivGerak = v.findViewById(R.id.ivGerak)
        tvGerak = v.findViewById(R.id.tvGerak)
        tvGerakInfo = v.findViewById(R.id.tvGerakInfo)
        tvPintu = v.findViewById(R.id.tvPintu)
        tvPintuKunci = v.findViewById(R.id.tvPintuKunci)
        cardPintu = v.findViewById(R.id.cardPintu)
        ivPintu = v.findViewById(R.id.ivPintu)
        tvDaya = v.findViewById(R.id.tvDaya)
        tvKwh = v.findViewById(R.id.tvKwh)

        switchLampu = ikatKontrol(
            v, R.id.cardLampu, R.id.wrapLampu, R.id.ivLampu, R.id.tvLampuStatus,
            R.id.switchLampu, "Menyala", "Mati", R.color.hg_yellow, R.color.hg_yellow_bg
        )
        switchSoket = ikatKontrol(
            v, R.id.cardSoket, R.id.wrapSoket, R.id.ivSoket, R.id.tvSoketStatus,
            R.id.switchSoket, "Menyala", "Mati", R.color.hg_violet, R.color.hg_violet_bg
        )
        switchLampuDapur = ikatKontrol(
            v, R.id.cardLampuDapur, R.id.wrapLampuDapur, R.id.ivLampuDapur, R.id.tvLampuDapurStatus,
            R.id.switchLampuDapur, "Menyala", "Mati", R.color.hg_orange, R.color.hg_orange_bg
        )
        switchLampuToilet = ikatKontrol(
            v, R.id.cardLampuToilet, R.id.wrapLampuToilet, R.id.ivLampuToilet, R.id.tvLampuToiletStatus,
            R.id.switchLampuToilet, "Menyala", "Mati", R.color.hg_rose, R.color.hg_rose_bg
        )
        switchAc = ikatKontrol(
            v, R.id.cardAc, R.id.wrapAc, R.id.ivAc, R.id.tvAcStatus,
            R.id.switchAc, "Menyala", "Mati", R.color.hg_sky, R.color.hg_sky_bg,
            areaKetukId = R.id.barisAc   // kartu AC berisi tombol, jadi hanya baris judul yang menyalakan
        )

        tvAcTarget = v.findViewById(R.id.tvAcTarget)
        tvAcSatuan = v.findViewById(R.id.tvAcSatuan)
        tvAcRuang = v.findViewById(R.id.tvAcRuang)
        tvAcKeterangan = v.findViewById(R.id.tvAcKeterangan)
        btnAcMinus = v.findViewById(R.id.btnAcMinus)
        btnAcPlus = v.findViewById(R.id.btnAcPlus)
        progressAcSuhu = v.findViewById(R.id.progressAcSuhu)
        stripAcRuang = v.findViewById(R.id.stripAcRuang)
        switchKatup = ikatKontrol(
            v, R.id.cardKatup, R.id.wrapKatup, R.id.ivKatup, R.id.tvKatupStatus,
            R.id.switchKatup, "Terbuka", "Tertutup", R.color.hg_teal, R.color.hg_teal_bg
        )

        // Kartu peringatan membuka halaman Riwayat
        cardAlert.setOnClickListener {
            (activity as? MainActivity)?.pindahTab(MainActivity.TAB_RIWAYAT)
        }
        // Status koneksi membuka pengaturan server
        v.findViewById<View>(R.id.chipKoneksi).setOnClickListener {
            startActivity(Intent(requireContext(), ServerActivity::class.java))
        }
        // Lingkaran inisial membuka halaman Profil
        v.findViewById<View>(R.id.btnProfil).setOnClickListener {
            startActivity(Intent(requireContext(), ProfilActivity::class.java))
        }
    }

    private fun ikatKontrol(
        v: View, cardId: Int, wrapId: Int, iconId: Int, statusId: Int, saklarId: Int,
        teksOn: String, teksOff: String, warnaAktif: Int, warnaLatarAktif: Int,
        areaKetukId: Int = cardId
    ): SwitchCompat {
        val saklar = v.findViewById<SwitchCompat>(saklarId)
        val card = v.findViewById<MaterialCardView>(cardId)
        v.findViewById<View>(areaKetukId).setOnClickListener { saklar.performClick() }
        daftarKontrol.add(
            KontrolUi(
                card, v.findViewById(wrapId), v.findViewById(iconId), v.findViewById(statusId),
                saklar, teksOn, teksOff, warnaAktif, warnaLatarAktif
            )
        )
        return saklar
    }

    /** Dua kolom di HP, tiga kolom di layar lebar. */
    private fun aturKolomGrid(v: View) {
        val kolom = if (resources.configuration.screenWidthDp >= 600) 3 else 2
        v.findViewById<GridLayout>(R.id.gridSensor).columnCount = kolom
        v.findViewById<GridLayout>(R.id.gridKontrol).columnCount = kolom
    }

    // ------------------------------------------------------------ kontrol
    private fun aturKontrol(v: View) {
        pasangSaklar(switchLampu, "ruangtamu/lampu", "nyala", "mati")
        pasangSaklar(switchSoket, "ruangtamu/soket", "nyala", "mati")
        // Lampu 1 (dapur + ruang depan, relay pin 14) dan lampu 2 (toilet, relay pin 18)
        pasangSaklar(switchLampuDapur, HomeRepo.TOPIK_LAMPU_DAPUR, "nyala", "mati")
        pasangSaklar(switchLampuToilet, HomeRepo.TOPIK_LAMPU_TOILET, "nyala", "mati")

        // AC: saat dinyalakan, suhu yang diatur ikut dikirim agar AC dan aplikasi selaras
        switchAc.setOnClickListener {
            if (switchAc.isChecked) {
                kirim(HomeRepo.TOPIK_AC, "nyala")
                kirim(HomeRepo.TOPIK_AC_SUHU, acTarget.toString())
            } else {
                kirim(HomeRepo.TOPIK_AC, "mati")
            }
            perbaruiKontrol()
        }
        aturPengaturAc()

        // Katup gas selalu minta konfirmasi sebelum dibuka
        switchKatup.setOnClickListener {
            if (switchKatup.isChecked) {
                switchKatup.isChecked = false
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("Buka katup gas?")
                    .setMessage(
                        "Pastikan tidak ada kebocoran dan tidak ada kompor yang tertinggal menyala."
                    )
                    .setPositiveButton("Buka") { _, _ ->
                        switchKatup.isChecked = true
                        kirim("cmd/gas", "open")
                        perbaruiKontrol()
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            } else {
                kirim("cmd/gas", "close")
                perbaruiKontrol()
            }
        }

        v.findViewById<MaterialButton>(R.id.btnSuara).setOnClickListener { mulaiDengar() }

        v.findViewById<MaterialButton>(R.id.btnSemuaMati).setOnClickListener {
            jalankanSkenario("Semua Mati", lampu = false, soket = false, ac = false)
        }
        v.findViewById<MaterialButton>(R.id.btnModeTidur).setOnClickListener {
            jalankanSkenario("Mode Tidur", lampu = false, soket = false, ac = true)
        }
        v.findViewById<MaterialButton>(R.id.btnModePergi).setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Aktifkan Mode Pergi?")
                .setMessage("Lampu, stop kontak, dan AC akan dimatikan, lalu rumah diberi tahu bahwa Anda pergi.")
                .setPositiveButton("Aktifkan") { _, _ ->
                    jalankanSkenario("Mode Pergi", lampu = false, soket = false, ac = false)
                    StatusHp.kirim(requireContext(), StatusHp.AWAY)
                }
                .setNegativeButton("Batal", null)
                .show()
        }
    }

    private fun pasangSaklar(saklar: SwitchCompat, subTopic: String, nilaiOn: String, nilaiOff: String) {
        saklar.setOnClickListener {
            kirim(subTopic, if (saklar.isChecked) nilaiOn else nilaiOff)
            perbaruiKontrol()
        }
    }

    private fun jalankanSkenario(nama: String, lampu: Boolean, soket: Boolean, ac: Boolean) {
        kirim("ruangtamu/lampu", if (lampu) "nyala" else "mati", SUMBER_SKENARIO)
        kirim("ruangtamu/soket", if (soket) "nyala" else "mati", SUMBER_SKENARIO)
        // Lampu dapur dan lampu toilet mengikuti lampu ruang tamu di setiap skenario
        kirim(HomeRepo.TOPIK_LAMPU_DAPUR, if (lampu) "nyala" else "mati", SUMBER_SKENARIO)
        kirim(HomeRepo.TOPIK_LAMPU_TOILET, if (lampu) "nyala" else "mati", SUMBER_SKENARIO)
        kirim(HomeRepo.TOPIK_AC, if (ac) "nyala" else "mati", SUMBER_SKENARIO)
        if (ac) kirim(HomeRepo.TOPIK_AC_SUHU, acTarget.toString(), SUMBER_SKENARIO)

        switchLampu.isChecked = lampu
        switchSoket.isChecked = soket
        switchLampuDapur.isChecked = lampu
        switchLampuToilet.isChecked = lampu
        switchAc.isChecked = ac
        perbaruiKontrol()

        Toast.makeText(requireContext(), "$nama dijalankan", Toast.LENGTH_SHORT).show()
    }

    // ------------------------------------------------------------ perintah suara
    private fun mulaiDengar() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Contoh: matikan lampu dapur")
        try {
            dengarSuara.launch(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(
                requireContext(),
                "Pengenal suara tidak tersedia. Pasang atau aktifkan aplikasi Google.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    /**
     * Lampu biasa, lampu dapur, dan lampu toilet dibedakan dari nama ruangan yang diucapkan.
     * Lihat PerintahSuara untuk contoh kalimat.
     */
    private fun jalankanPerintahSuara(kalimat: List<String>) {
        val hasil = kalimat.firstNotNullOfOrNull { PerintahSuara.pahami(it) }
        if (hasil == null) {
            Toast.makeText(
                requireContext(),
                "Perintah \"${kalimat.first()}\" tidak dikenali. Contoh: matikan lampu toilet",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val pesan = if (hasil.nyala) "nyala" else "mati"
        hasil.lampu.forEach { lampu ->
            kirim(lampu.topik, pesan)
            saklarLampu(lampu).isChecked = hasil.nyala
        }
        perbaruiKontrol()
        Toast.makeText(requireContext(), PerintahSuara.keterangan(hasil), Toast.LENGTH_SHORT).show()
    }

    private fun saklarLampu(lampu: PerintahSuara.Lampu): SwitchCompat = when (lampu) {
        PerintahSuara.Lampu.BIASA -> switchLampu
        PerintahSuara.Lampu.DAPUR -> switchLampuDapur
        PerintahSuara.Lampu.TOILET -> switchLampuToilet
    }

    private fun kirim(subTopic: String, pesan: String, sumber: String = "aplikasi") {
        aksiTerakhir = SystemClock.elapsedRealtime()
        HomeRepo.kirim(subTopic, pesan, sumber)
    }

    /** Kartu kontrol berwarna saat menyala, putih polos saat mati. */
    private fun perbaruiKontrol() {
        daftarKontrol.forEach { k ->
            val aktif = k.saklar.isChecked
            k.status.text = if (aktif) k.teksOn else k.teksOff
            if (aktif) {
                k.card.setCardBackgroundColor(warna(k.warnaLatarAktif))
                k.card.strokeColor = warna(k.warnaAktif)
                k.card.strokeWidth = dp(2)
                k.wrap.setBackgroundResource(R.drawable.bg_icon_solid)
                k.wrap.backgroundTintList = ColorStateList.valueOf(warna(k.warnaAktif))
                k.icon.imageTintList = ColorStateList.valueOf(warna(R.color.hg_surface))
                k.status.setTextColor(warna(k.warnaAktif))
            } else {
                k.card.setCardBackgroundColor(warna(R.color.hg_surface))
                k.card.strokeColor = warna(R.color.hg_stroke)
                k.card.strokeWidth = dp(1)
                k.wrap.setBackgroundResource(R.drawable.bg_icon_neutral)
                k.wrap.backgroundTintList = null
                k.icon.imageTintList = ColorStateList.valueOf(warna(R.color.hg_text_muted))
                k.status.setTextColor(warna(R.color.hg_text_muted))
            }
        }
        perbaruiAc()
    }

    // ------------------------------------------------------------ suhu AC
    private fun aturPengaturAc() {
        acTarget = Prefs.acSuhu(requireContext())
        progressAcSuhu.max = Prefs.AC_SUHU_MAKS - Prefs.AC_SUHU_MIN
        btnAcMinus.setOnClickListener { ubahSuhuAc(-1, it) }
        btnAcPlus.setOnClickListener { ubahSuhuAc(1, it) }
    }

    private fun ubahSuhuAc(langkah: Int, tombol: View) {
        val baru = (acTarget + langkah).coerceIn(Prefs.AC_SUHU_MIN, Prefs.AC_SUHU_MAKS)
        if (baru == acTarget) return

        acTarget = baru
        aksiTerakhir = SystemClock.elapsedRealtime()   // tahan data sensor agar tidak menimpa angka ini
        tombol.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        perbaruiAc()

        // Dikirim setelah jari berhenti menekan, supaya ketukan beruntun tidak membanjiri ESP32
        adaSuhuTertunda = true
        penundaAc.removeCallbacks(kirimSuhuAc)
        penundaAc.postDelayed(kirimSuhuAc, JEDA_KIRIM_SUHU_MS)
    }

    private fun kirimTargetAc() {
        adaSuhuTertunda = false
        context?.let { Prefs.setAcSuhu(it, acTarget) }
        kirim(HomeRepo.TOPIK_AC_SUHU, acTarget.toString())
    }

    /** Menyelaraskan angka, tombol, garis rentang, dan suhu ruangan pada kartu AC. */
    private fun perbaruiAc() {
        val nyala = switchAc.isChecked
        val suhuRuang = HomeRepo.sensor?.suhu ?: Double.NaN

        tvAcTarget.text = acTarget.toString()
        progressAcSuhu.setProgressCompat(acTarget - Prefs.AC_SUHU_MIN, true)

        val warnaAngka = warna(if (nyala) R.color.hg_sky else R.color.hg_text_muted)
        tvAcTarget.setTextColor(warnaAngka)
        tvAcSatuan.setTextColor(warnaAngka)
        progressAcSuhu.setIndicatorColor(warnaAngka)

        // Tombol hanya aktif saat AC menyala dan belum menyentuh batas
        aturTombolAc(btnAcMinus, nyala && acTarget > Prefs.AC_SUHU_MIN)
        aturTombolAc(btnAcPlus, nyala && acTarget < Prefs.AC_SUHU_MAKS)

        stripAcRuang.backgroundTintList =
            if (nyala) ColorStateList.valueOf(warna(R.color.hg_surface)) else null

        tvAcRuang.text = angka(suhuRuang, "%.1f °C")
        tvAcKeterangan.text = when {
            suhuRuang.isNaN() -> "Menunggu data suhu ruangan"
            HomeRepo.rumahOffline -> "Data terhenti, angka mungkin sudah lama"
            !nyala -> "AC mati"
            suhuRuang > acTarget + 0.5 -> "Mendinginkan menuju $acTarget °C"
            else -> "Suhu yang diatur sudah tercapai"
        }
    }

    private fun aturTombolAc(tombol: ImageButton, aktif: Boolean) {
        tombol.isEnabled = aktif
        tombol.alpha = if (aktif) 1f else 0.35f
    }

    // ------------------------------------------------------------ warna
    private fun warna(id: Int) = ContextCompat.getColor(requireContext(), id)

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()

    private fun warnaIsi(l: Level): Int = when (l) {
        Level.OK -> R.color.hg_ok
        Level.WARN -> R.color.hg_warn
        Level.DANGER -> R.color.hg_danger
        Level.INFO -> R.color.hg_info
        Level.NEUTRAL -> R.color.hg_text_muted
    }

    private fun warnaLatar(l: Level): Int = when (l) {
        Level.OK -> R.color.hg_ok_bg
        Level.WARN -> R.color.hg_warn_bg
        Level.DANGER -> R.color.hg_danger_bg
        Level.INFO -> R.color.hg_info_bg
        Level.NEUTRAL -> R.color.hg_neutral_bg
    }

    private fun terapkanKartu(card: MaterialCardView, icon: ImageView, l: Level) {
        card.setCardBackgroundColor(warna(warnaLatar(l)))
        icon.imageTintList = ColorStateList.valueOf(warna(warnaIsi(l)))
    }

    // ------------------------------------------------------------ data masuk
    override fun onDataBerubah() {
        if (!isAdded) return
        tampilkanKoneksi()
        tampilkanState()
        tampilkanPeringatan()
        tampilkanSensor()
        tampilkanGerak()
        tampilkanRingkasan()
    }

    /**
     * Kartu Deteksi Gerakan.
     * Gerakan saat Mode Pergi (rumah kosong) ditandai merah, saat ada penghuni biru,
     * tidak ada gerakan hijau, dan abu-abu bila ESP32 belum mengirim data gerak.
     */
    private fun tampilkanGerak() {
        val g = HomeRepo.gerak
        val terakhir = HomeRepo.gerakTerakhir
        val rumahKosong = HomeRepo.stateRumah == "AWAY"

        if (g == HomeRepo.GERAK_TIDAK_ADA_DATA) {
            tvGerak.text = "--"
            tvGerak.setTextColor(warna(R.color.hg_text_muted))
            tvGerakInfo.text = if (HomeRepo.sensor == null) "Menunggu data sensor gerak"
            else "Sensor gerak belum mengirim data"
            terapkanKartu(cardGerak, ivGerak, Level.NEUTRAL)
            return
        }

        val level = when {
            g == 1 && rumahKosong -> Level.DANGER
            g == 1 -> Level.INFO
            else -> Level.OK
        }
        tvGerak.text = if (g == 1) "Ada gerakan" else "Tidak ada"
        tvGerak.setTextColor(warna(warnaIsi(level)))
        tvGerakInfo.text = when {
            g == 1 && rumahKosong -> "Saat Mode Pergi, ${jam(HomeRepo.gerakDiperbarui)}"
            g == 1 -> "Terdeteksi ${jam(HomeRepo.gerakDiperbarui)}"
            terakhir > 0 -> "Terakhir terdeteksi ${jam(terakhir)}"
            else -> "Belum ada gerakan sejak aplikasi dibuka"
        }
        terapkanKartu(cardGerak, ivGerak, level)
    }

    private fun tampilkanKoneksi() {
        val tersambung = HomeRepo.terhubungBroker
        tvKoneksi.text = if (tersambung) "Terhubung" else "Terputus"
        dotKoneksi.backgroundTintList = ColorStateList.valueOf(
            warna(if (tersambung) R.color.hg_dot_ok else R.color.hg_dot_off)
        )
    }

    private fun tampilkanState() {
        tvState.text = when (HomeRepo.stateRumah) {
            "HOME" -> "Anda di Rumah"
            "PENDING_AWAY" -> "Bersiap Pergi"
            "AWAY" -> "Mode Pergi"
            else -> "Menunggu data"
        }
        tvStateDesc.text = when (HomeRepo.stateRumah) {
            "HOME" -> "Penghuni berada di rumah"
            "PENDING_AWAY" -> "Memeriksa kondisi rumah sebelum Mode Pergi..."
            "AWAY" -> "Rumah kosong, listrik yang tidak penting dimatikan"
            else -> "Status dari rumah Anda"
        }
    }

    private fun tampilkanRingkasan() {
        val (teks, titik) = HomeRepo.ringkasan(requireContext())
        tvRingkas.text = teks
        dotRingkas.backgroundTintList = ColorStateList.valueOf(warna(titik))
    }

    private fun levelPeringatan(tipe: String): Level = when (tipe) {
        "GAS", "KOMPOR", "SECURITY" -> Level.DANGER
        "ANOMALI", "OFFLINE" -> Level.WARN
        "PRE_ARRIVAL" -> Level.INFO
        else -> Level.OK
    }

    private fun tampilkanPeringatan() {
        val p = HomeRepo.peringatanTerakhir ?: return
        val level = levelPeringatan(p.tipe)

        tvAlertTitle.text = TeksPeringatan.judul(p.tipe)
        tvAlert.text = p.pesan
        tvAlertWaktu.text = "Pukul ${jam(p.waktu)}"
        tvAlertWaktu.visibility = View.VISIBLE

        cardAlert.setCardBackgroundColor(warna(warnaLatar(level)))
        ivAlertIcon.setImageResource(TeksPeringatan.ikon(p.tipe))
        ivAlertIcon.imageTintList = ColorStateList.valueOf(warna(warnaIsi(level)))
    }

    private fun tampilkanSensor() {
        val s = HomeRepo.sensor ?: return

        tvSuhu.text = angka(s.suhu, "%.1f °C")
        tvLembap.text = angka(s.lembap, "%.0f %%")
        tvDaya.text = angka(s.daya, "%.0f W")
        tvKwh.text = angka(s.kwh, "%.3f kWh")
        tvUpdate.text = if (HomeRepo.rumahOffline) "Data terhenti ${jam(s.waktu)}"
        else "Diperbarui ${jam(s.waktu)}"

        // Gas: status yang mudah dipahami, angka sensor sebagai keterangan
        val bahaya = s.gas > Prefs.ambangGas(requireContext())
        tvGas.text = if (bahaya) "Bahaya" else "Aman"
        tvGas.setTextColor(warna(if (bahaya) R.color.hg_danger else R.color.hg_ok))
        tvGasNilai.text = "Nilai sensor: ${s.gas}"
        terapkanKartu(cardGasSensor, ivGas, if (bahaya) Level.DANGER else Level.OK)

        // Pintu: aman bila tertutup dan terkunci
        val aman = s.pintuTutup && s.terkunci
        tvPintu.text = if (s.pintuTutup) "Tertutup" else "Terbuka"
        tvPintuKunci.text = if (s.terkunci) "Terkunci" else "Tidak terkunci"
        tvPintuKunci.setTextColor(warna(if (aman) R.color.hg_ok else R.color.hg_warn))
        terapkanKartu(cardPintu, ivPintu, if (aman) Level.OK else Level.WARN)

        // Jangan menimpa saklar yang baru saja disentuh pengguna
        if (SystemClock.elapsedRealtime() - aksiTerakhir > 6000) {
            switchLampu.isChecked = s.lampu
            switchSoket.isChecked = s.soket
            // Hanya diikuti bila ESP32 mengirim statusnya, supaya saklar tidak kembali ke Mati sendiri
            s.lampuDapur?.let { switchLampuDapur.isChecked = it }
            s.lampuToilet?.let { switchLampuToilet.isChecked = it }
            switchAc.isChecked = s.ac
            switchKatup.isChecked = s.katup
            // Suhu yang dilaporkan ESP32 dipakai bila ada, supaya aplikasi mengikuti keadaan AC sebenarnya
            if (s.acSuhu in Prefs.AC_SUHU_MIN..Prefs.AC_SUHU_MAKS) acTarget = s.acSuhu
            perbaruiKontrol()
        } else {
            perbaruiAc()   // suhu ruangan tetap diperbarui tiap data masuk
        }
    }

    // ------------------------------------------------------------ peta langsung
    private fun siapkanPeta(v: View, saved: Bundle?) {
        petaView = v.findViewById(R.id.petaRumah)
        tvPetaStatus = v.findViewById(R.id.tvPetaStatus)
        tvPetaJarak = v.findViewById(R.id.tvPetaJarak)
        tvPetaJarakBesar = v.findViewById(R.id.tvPetaJarakBesar)
        tvPetaJarakKet = v.findViewById(R.id.tvPetaJarakKet)
        tvPetaLangsung = v.findViewById(R.id.tvPetaLangsung)
        dotPetaLangsung = v.findViewById(R.id.dotPetaLangsung)
        wrapPeta = v.findViewById(R.id.wrapPeta)
        ivPeta = v.findViewById(R.id.ivPeta)
        btnPetaAksi = v.findViewById(R.id.btnPetaAksi)

        petaView.onCreate(saved)
        petaView.getMapAsync { gmap ->
            peta = gmap
            gmap.uiSettings.isMapToolbarEnabled = false
            gmap.uiSettings.setAllGesturesEnabled(false)
            // Ruang di atas untuk label jarak agar tidak menutupi penanda
            gmap.setPadding(0, dp(64), 0, 0)
            rumahTergambar = null
            gambarPeta()
        }

        // Tombol utama berubah sesuai keadaan: atur rumah, izinkan lokasi, atau arah ke rumah
        btnPetaAksi.setOnClickListener {
            val ctx = requireContext()
            val rumah = GeofenceHelper.ambilRumah(ctx)
            when {
                rumah == null -> startActivity(Intent(ctx, RumahActivity::class.java))
                !adaIzinLokasi() -> mintaIzinLokasi.launch(
                    arrayOf(
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION
                    )
                )
                else -> PetaHelper.bukaArah(ctx, rumah.first, rumah.second)
            }
        }
        v.findViewById<View>(R.id.btnPetaAtur).setOnClickListener {
            startActivity(Intent(requireContext(), RumahActivity::class.java))
        }
    }

    private fun adaIzinLokasi(): Boolean {
        val ctx = context ?: return false
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
    }

    /** Posisi baru dari GPS, dikirim setiap beberapa detik selama Beranda terbuka. */
    private val penerimaLokasi = object : LocationCallback() {
        override fun onLocationResult(hasil: LocationResult) {
            val lokasi = hasil.lastLocation ?: return
            if (!isAdded || view == null) return
            posisiSaya = lokasi
            waktuPosisi = System.currentTimeMillis()
            gambarPeta(animasi = true)
        }
    }

    /** Memeriksa tiap 5 detik apakah posisi masih mengalir, untuk penanda "Langsung". */
    private val pemeriksaLangsung = object : Runnable {
        override fun run() {
            if (view == null) return
            perbaruiPenandaLangsung()
            penundaPeta.postDelayed(this, 5_000L)
        }
    }

    @SuppressLint("MissingPermission")
    private fun mulaiPantauLokasi() {
        penundaPeta.removeCallbacks(pemeriksaLangsung)
        penundaPeta.post(pemeriksaLangsung)
        if (!adaIzinLokasi() || sedangMemantau) {
            gambarPeta()
            return
        }
        val klien = LocationServices.getFusedLocationProviderClient(requireActivity())

        // Posisi terakhir yang diketahui dipakai dulu supaya peta langsung terisi
        klien.lastLocation.addOnSuccessListener { lokasi ->
            if (!isAdded || view == null || lokasi == null || posisiSaya != null) return@addOnSuccessListener
            posisiSaya = lokasi
            waktuPosisi = lokasi.time
            gambarPeta()
        }

        val permintaan = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, INTERVAL_LOKASI_MS)
            .setMinUpdateIntervalMillis(INTERVAL_LOKASI_MS / 2)
            .build()
        try {
            klien.requestLocationUpdates(permintaan, penerimaLokasi, Looper.getMainLooper())
            sedangMemantau = true
        } catch (e: Exception) {
            sedangMemantau = false
        }
        gambarPeta()
    }

    /** Dihentikan saat Beranda tidak terlihat agar baterai hemat. */
    private fun berhentiPantauLokasi() {
        penundaPeta.removeCallbacks(pemeriksaLangsung)
        if (!sedangMemantau) return
        try {
            LocationServices.getFusedLocationProviderClient(requireActivity())
                .removeLocationUpdates(penerimaLokasi)
        } catch (e: Exception) {
            // sudah berhenti
        }
        sedangMemantau = false
    }

    /**
     * Menggambar rumah, dua lingkaran radius, posisi pengguna, dan garis di antaranya.
     * Penanda tidak dihapus tiap pembaruan, cukup dipindahkan, supaya peta tidak berkedip.
     */
    private fun gambarPeta(animasi: Boolean = false) {
        val g = peta
        val ctx = context ?: return
        if (g == null) {
            perbaruiTeksPeta()
            return
        }

        val rumah = GeofenceHelper.ambilRumah(ctx)
        val radius = Pair(Prefs.radiusRumah(ctx), Prefs.radiusDekat(ctx))

        // Rumah atau radius berubah (atau peta baru dibuat): gambar ulang semuanya
        if (rumah != rumahTergambar || radius != radiusTergambar || penandaRumah == null && rumah != null) {
            g.clear()
            penandaRumah = null
            penandaSaya = null
            lingkaranAkurasi = null
            garisKeRumah = null
            rumahTergambar = rumah
            radiusTergambar = radius

            if (rumah != null) {
                val titikRumah = LatLng(rumah.first, rumah.second)
                val toska = warna(R.color.hg_primary)
                g.addCircle(
                    CircleOptions().center(titikRumah).radius(radius.second.toDouble())
                        .strokeWidth(dp(1).toFloat())
                        .strokeColor(ColorUtils.setAlphaComponent(toska, 120))
                        .fillColor(ColorUtils.setAlphaComponent(toska, 22))
                )
                g.addCircle(
                    CircleOptions().center(titikRumah).radius(radius.first.toDouble())
                        .strokeWidth(dp(2).toFloat())
                        .strokeColor(toska)
                        .fillColor(ColorUtils.setAlphaComponent(toska, 50))
                )
                penandaRumah = g.addMarker(
                    MarkerOptions().position(titikRumah).title(Prefs.namaRumah(ctx))
                        .icon(PetaHelper.ikonRumah(ctx)).anchor(0.5f, 0.5f).zIndex(2f)
                )
            }
        }

        val saya = posisiSaya
        if (saya != null) {
            val titikSaya = LatLng(saya.latitude, saya.longitude)
            val akurasi = saya.accuracy.toDouble().coerceAtLeast(1.0)

            val penanda = penandaSaya
            if (penanda == null) {
                penandaSaya = g.addMarker(
                    MarkerOptions().position(titikSaya).title("Posisi Anda")
                        .icon(PetaHelper.ikonSaya(ctx)).anchor(0.5f, 0.5f).zIndex(3f)
                )
            } else {
                penanda.position = titikSaya
            }

            val lingkaran = lingkaranAkurasi
            if (lingkaran == null) {
                lingkaranAkurasi = g.addCircle(
                    CircleOptions().center(titikSaya).radius(akurasi).strokeWidth(0f)
                        .fillColor(ColorUtils.setAlphaComponent(PetaHelper.BIRU_POSISI, 36))
                )
            } else {
                lingkaran.center = titikSaya
                lingkaran.radius = akurasi
            }

            if (rumah != null) {
                val titik = listOf(titikSaya, LatLng(rumah.first, rumah.second))
                val garis = garisKeRumah
                if (garis == null) {
                    garisKeRumah = g.addPolyline(
                        PolylineOptions().addAll(titik).width(dp(3).toFloat())
                            .color(warna(R.color.hg_primary_dark))
                            .pattern(listOf(Dash(dp(10).toFloat()), Gap(dp(6).toFloat())))
                            .geodesic(true).zIndex(1f)
                    )
                } else {
                    garis.points = titik
                }
            }
        }

        aturKamera(g, rumah, saya, animasi)
        perbaruiTeksPeta()
    }

    /** Kamera diatur agar rumah dan posisi Anda sama-sama terlihat. */
    private fun aturKamera(g: GoogleMap, rumah: Pair<Double, Double>?, saya: Location?, animasi: Boolean) {
        val ctx = context ?: return
        val rDekat = Prefs.radiusDekat(ctx).toDouble()

        val update = when {
            rumah != null && saya != null -> {
                val jarak = PetaHelper.jarakMeter(saya.latitude, saya.longitude, rumah.first, rumah.second)
                val titikRumah = LatLng(rumah.first, rumah.second)
                if (jarak <= rDekat) {
                    CameraUpdateFactory.newLatLngZoom(titikRumah, zoomUntuk(rDekat))
                } else {
                    val batas = LatLngBounds.builder()
                        .include(titikRumah)
                        .include(LatLng(saya.latitude, saya.longitude))
                        .build()
                    CameraUpdateFactory.newLatLngBounds(batas, dp(48))
                }
            }
            rumah != null -> CameraUpdateFactory.newLatLngZoom(LatLng(rumah.first, rumah.second), zoomUntuk(rDekat))
            saya != null -> CameraUpdateFactory.newLatLngZoom(LatLng(saya.latitude, saya.longitude), 16f)
            else -> CameraUpdateFactory.newLatLngZoom(LatLng(-2.5, 118.0), 4f)   // seluruh Indonesia
        }

        petaView.post {
            if (peta == null) return@post
            try {
                if (animasi) g.animateCamera(update, 700, null) else g.moveCamera(update)
            } catch (e: Exception) {
                // peta belum siap diukur, dicoba lagi pada pembaruan berikutnya
            }
        }
    }

    /** Teks jarak, status, warna, dan tombol di bawah peta. */
    private fun perbaruiTeksPeta() {
        val ctx = context ?: return
        val rumah = GeofenceHelper.ambilRumah(ctx)
        val saya = posisiSaya
        perbaruiPenandaLangsung()

        when {
            rumah == null -> {
                aturStatusPeta("Lokasi rumah belum diatur", "Pilih titik rumah lewat peta atau GPS", Level.NEUTRAL)
                tvPetaJarakBesar.text = "--"
                tvPetaJarakKet.text = "rumah belum diatur"
                btnPetaAksi.text = "Atur rumah"
            }

            !adaIzinLokasi() -> {
                aturStatusPeta("Izinkan akses lokasi", "Agar jarak ke rumah bisa dihitung", Level.NEUTRAL)
                tvPetaJarakBesar.text = "--"
                tvPetaJarakKet.text = "lokasi tidak aktif"
                btnPetaAksi.text = "Izinkan lokasi"
            }

            saya == null -> {
                aturStatusPeta("Mencari posisi Anda", "Pastikan GPS menyala", Level.NEUTRAL)
                tvPetaJarakBesar.text = "--"
                tvPetaJarakKet.text = "dari rumah"
                btnPetaAksi.text = "Arah ke rumah"
            }

            else -> {
                val jarak = PetaHelper.jarakMeter(saya.latitude, saya.longitude, rumah.first, rumah.second)
                val (judul, level) = when {
                    jarak <= Prefs.radiusRumah(ctx) -> "Anda berada di rumah" to Level.OK
                    jarak <= Prefs.radiusDekat(ctx) -> "Anda dekat dengan rumah" to Level.WARN
                    else -> "Anda jauh dari rumah" to Level.INFO
                }
                val akurasi = String.format(Locale.US, "%.0f", saya.accuracy)
                val waktu = if (waktuPosisi > 0) jam(waktuPosisi) else "--"
                aturStatusPeta(judul, "Diperbarui $waktu · akurasi ±$akurasi m", level)
                tvPetaJarakBesar.text = PetaHelper.teksJarak(jarak)
                tvPetaJarakKet.text = "garis lurus dari rumah"
                btnPetaAksi.text = "Arah ke rumah"
            }
        }
    }

    private fun aturStatusPeta(judul: String, keterangan: String, level: Level) {
        tvPetaStatus.text = judul
        tvPetaJarak.text = keterangan
        val isi = if (level == Level.NEUTRAL) R.color.hg_text else warnaIsi(level)
        tvPetaStatus.setTextColor(warna(isi))
        ivPeta.imageTintList = ColorStateList.valueOf(warna(warnaIsi(level)))
        wrapPeta.backgroundTintList = ColorStateList.valueOf(warna(warnaLatar(level)))
    }

    private fun perbaruiPenandaLangsung() {
        if (view == null) return
        val segar = sedangMemantau && waktuPosisi > 0 &&
                System.currentTimeMillis() - waktuPosisi < BATAS_SEGAR_MS
        val (teks, warnaTitik) = when {
            !adaIzinLokasi() -> "Lokasi mati" to R.color.hg_outline
            segar -> "Langsung" to R.color.hg_ok
            else -> "Menunggu GPS" to R.color.hg_warn
        }
        tvPetaLangsung.text = teks
        dotPetaLangsung.backgroundTintList = ColorStateList.valueOf(warna(warnaTitik))
    }

    private fun zoomUntuk(radiusMeter: Double): Float {
        val r = radiusMeter.coerceAtLeast(50.0)
        return (16.0 - kotlin.math.ln(r / 150.0) / kotlin.math.ln(2.0)).toFloat().coerceIn(10f, 17f)
    }

    // ------------------------------------------------------------ bantu
    private companion object {
        /** Jeda sebelum suhu AC dikirim, dihitung dari ketukan terakhir. */
        const val JEDA_KIRIM_SUHU_MS = 600L

        /** Penanda di log_perintah bahwa perintah berasal dari tombol skenario. */
        const val SUMBER_SKENARIO = "skenario"

        /** Selang pembaruan posisi GPS saat Beranda terbuka. */
        const val INTERVAL_LOKASI_MS = 3_000L

        /** Posisi dianggap masih "langsung" bila umurnya di bawah ini. */
        const val BATAS_SEGAR_MS = 20_000L
    }

    private fun angka(nilai: Double, format: String): String =
        if (nilai.isNaN()) "--" else String.format(Locale.US, format, nilai)

    private fun jam(waktu: Long): String =
        SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(waktu))

    private fun sapaan(): String {
        val jam = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when {
            jam < 11 -> "Selamat pagi"
            jam < 15 -> "Selamat siang"
            jam < 18 -> "Selamat sore"
            else -> "Selamat malam"
        }
    }
}