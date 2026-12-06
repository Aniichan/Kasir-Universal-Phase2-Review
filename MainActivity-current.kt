package com.alfian.kasir

import android.app.Activity
import java.util.UUID
import android.content.pm.PackageManager
import android.bluetooth.BluetoothSocket
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.Manifest
import android.app.AlertDialog
import android.os.Bundle
import android.os.Build
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.*
import java.io.FileOutputStream
import java.io.File
import androidx.core.content.FileProvider
import android.net.Uri
import android.graphics.pdf.PdfDocument
import java.util.zip.ZipOutputStream
import java.util.zip.ZipEntry
import android.graphics.Paint
import android.graphics.Canvas
import android.graphics.Bitmap
import android.content.Intent
import java.io.InputStream
import java.security.MessageDigest
import java.text.NumberFormat
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var database: DatabaseHelper
    private lateinit var konten: LinearLayout
    private lateinit var tombolNavigasi: LinearLayout
    private lateinit var daftarProduk: LinearLayout
    private lateinit var teksJumlah: TextView
    private lateinit var inputCariProduk: EditText

    private val rupiah = NumberFormat.getCurrencyInstance(
        Locale("id", "ID")
    ).apply {
        maximumFractionDigits = 0
    }

    private val temaGelap: Boolean
        get() = penyimpanan.getBoolean("tema_gelap", false)

    private val bahasaInggris: Boolean
        get() = penyimpanan.getString("bahasa_aplikasi", "id") == "en"

    private val warnaUtama: Int
        get() = if (temaGelap) Color.rgb(143, 198, 160)
        else Color.rgb(49, 91, 72)

    private val warnaLatar: Int
        get() = if (temaGelap) Color.rgb(20, 35, 28)
        else Color.rgb(246, 244, 237)

    private val warnaPermukaan: Int
        get() = if (temaGelap) Color.rgb(29, 51, 40)
        else Color.rgb(255, 253, 247)

    private val warnaTeks: Int
        get() = if (temaGelap) Color.rgb(240, 245, 239)
        else Color.rgb(43, 57, 48)

    private val warnaSekunder: Int
        get() = if (temaGelap) Color.rgb(180, 201, 185)
        else Color.rgb(112, 124, 113)
    private var halamanAktif = "Kasir"
    private val riwayatNavigasi = mutableListOf<String>()
    private var halamanSubAktif = false
    private val penyimpanan by lazy { getSharedPreferences("pengaturan_toko", MODE_PRIVATE) }
    private val akunLokal by lazy { AkunLokal(this) }
    private var namaToko = ""
    private var fileEksporTertunda: File? = null
    private var fileStrukTertunda: File? = null
    private var fileBackupTertunda: File? = null
    private var hashBackupTertunda: String? = null

    private var periodeLaporanHari = 7
    private var periodeLaporanJenis = "HARI"
    private var hariOperasionalRiwayatId: Long? = null
    private var hariOperasionalLaporanId: Long? = null
    private var gunakanRentangManual = false
    private var tanggalMulaiManual: Long? = null
    private var tanggalAkhirManual: Long? = null

    private fun pilihRentangTanggalManual() {
        val awal = java.util.Calendar.getInstance()
        tanggalMulaiManual?.let { awal.timeInMillis = it }

        android.app.DatePickerDialog(
            this,
            { _, tahun, bulan, hari ->
                val jamReset = penyimpanan.getInt("jam_reset_operasional", 0)
                    .coerceIn(0, 23)
                val menitReset = penyimpanan.getInt("menit_reset_operasional", 0)
                    .coerceIn(0, 59)

                val mulai = java.util.Calendar.getInstance().apply {
                    set(tahun, bulan, hari, jamReset, menitReset, 0)
                    set(java.util.Calendar.MILLISECOND, 0)
                }

                val akhirSebelumnya = java.util.Calendar.getInstance()
                tanggalAkhirManual?.let {
                    akhirSebelumnya.timeInMillis = it
                    akhirSebelumnya.add(java.util.Calendar.DAY_OF_MONTH, -1)
                } ?: run {
                    akhirSebelumnya.timeInMillis = mulai.timeInMillis
                }

                val dialogAkhir = android.app.DatePickerDialog(
                    this,
                    { _, tahunAkhir, bulanAkhir, hariAkhir ->
                        val akhir = java.util.Calendar.getInstance().apply {
                            set(tahunAkhir, bulanAkhir, hariAkhir, jamReset, menitReset, 0)
                            set(java.util.Calendar.MILLISECOND, 0)
                            add(java.util.Calendar.DAY_OF_MONTH, 1)
                            add(java.util.Calendar.MILLISECOND, -1)
                        }

                        tanggalMulaiManual = mulai.timeInMillis
                        tanggalAkhirManual = akhir.timeInMillis
                        hariOperasionalLaporanId = null
                        gunakanRentangManual = true
                        tampilkanLaporan()
                    },
                    akhirSebelumnya.get(java.util.Calendar.YEAR),
                    akhirSebelumnya.get(java.util.Calendar.MONTH),
                    akhirSebelumnya.get(java.util.Calendar.DAY_OF_MONTH)
                )
                dialogAkhir.datePicker.minDate = mulai.timeInMillis
                dialogAkhir.datePicker.maxDate = System.currentTimeMillis()
                dialogAkhir.setTitle(terjemahUi("Pilih tanggal akhir"))
                dialogAkhir.show()
            },
            awal.get(java.util.Calendar.YEAR),
            awal.get(java.util.Calendar.MONTH),
            awal.get(java.util.Calendar.DAY_OF_MONTH)
        ).apply {
            datePicker.maxDate = System.currentTimeMillis()
            setTitle("Pilih tanggal awal")
        }.show()
    }

    private fun awalHariOperasional(waktu: Long = System.currentTimeMillis()): Long {
        val jamReset = penyimpanan.getInt("jam_reset_operasional", 0)
        val menitReset = penyimpanan.getInt("menit_reset_operasional", 0)
        return KasirCalculations.awalHariOperasional(waktu, jamReset, menitReset)
    }

    private fun akhirHariOperasional(waktu: Long = System.currentTimeMillis()): Long {
        val jamReset = penyimpanan.getInt("jam_reset_operasional", 0)
        val menitReset = penyimpanan.getInt("menit_reset_operasional", 0)
        return KasirCalculations.akhirHariOperasional(waktu, jamReset, menitReset)
    }

    private fun ambilTransaksiPeriode(): List<TransaksiDatabase> {
        val arsipTerpilih = hariOperasionalLaporanId
        if (arsipTerpilih != null) {
            return database.ambilSemuaTransaksi()
                .filter { it.hariOperasionalId == arsipTerpilih }
                .sortedBy { it.tanggal }
        }

        val sekarang = System.currentTimeMillis()

        if (gunakanRentangManual) {
            val mulai = tanggalMulaiManual
            val akhir = tanggalAkhirManual
            if (mulai != null && akhir != null) {
                return database.ambilSemuaTransaksi()
                    .filter { it.tanggal >= mulai && it.tanggal <= akhir }
                    .sortedBy { it.tanggal }
            }
        }

        val jamReset = penyimpanan.getInt("jam_reset_operasional", 0)
            .coerceIn(0, 23)
        val menitReset = penyimpanan.getInt("menit_reset_operasional", 0)
            .coerceIn(0, 59)

        val kalender = java.util.Calendar.getInstance()
        kalender.set(java.util.Calendar.HOUR_OF_DAY, jamReset)
        kalender.set(java.util.Calendar.MINUTE, menitReset)
        kalender.set(java.util.Calendar.SECOND, 0)
        kalender.set(java.util.Calendar.MILLISECOND, 0)

        if (sekarang < kalender.timeInMillis) {
            kalender.add(java.util.Calendar.DAY_OF_MONTH, -1)
        }

        when (periodeLaporanJenis) {
            "MINGGU" -> {
                val selisihSenin =
                    (kalender.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7
                kalender.add(java.util.Calendar.DAY_OF_MONTH, -selisihSenin)
            }
            "BULAN" -> {
                kalender.set(java.util.Calendar.DAY_OF_MONTH, 1)
            }
            else -> {
                kalender.add(
                    java.util.Calendar.DAY_OF_MONTH,
                    -(periodeLaporanHari - 1)
                )
            }
        }

        val awalPeriode = kalender.timeInMillis

        return database.ambilSemuaTransaksi()
            .filter { it.tanggal >= awalPeriode && it.tanggal <= sekarang }
            .sortedBy { it.tanggal }
    }

    // Keranjang belanja: ID satuan produk -> jumlah
    private val keranjang = linkedMapOf<Int, Int>()
    private var halamanProdukKasir = 0


    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private fun latarGradasi(radius: Int = 18): android.graphics.drawable.GradientDrawable {
        val warna = if (temaGelap) {
            intArrayOf(Color.rgb(41, 69, 54), Color.rgb(29, 51, 40))
        } else {
            intArrayOf(Color.rgb(255, 254, 249), Color.rgb(237, 239, 226))
        }
        return android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
            warna
        ).apply {
            cornerRadius = dp(radius).toFloat()
            setStroke(
                dp(1),
                if (temaGelap) Color.rgb(66, 85, 72)
                else Color.rgb(224, 224, 207)
            )
        }
    }

    private fun terjemahUi(teks: String): String {
        if (!bahasaInggris) return teks

        val terjemahan = mapOf(
            "Kasir" to "Cashier",
            "Riwayat" to "History",
            "Produk" to "Products",
            "Manajemen" to "Finance",
            "Pengaturan" to "Settings",
            "PENGATURAN" to "SETTINGS",
            "DASHBOARD" to "DASHBOARD",
            "LAPORAN PENJUALAN" to "SALES REPORT",
            "Pilih modul yang ingin dibuka" to "Choose a module to open",
            "Transaksi, riwayat, dan retur" to "Sales, history, and returns",
            "Produk, satuan, dan persediaan" to "Products, units, and inventory",
            "Keuangan dan laporan usaha" to "Finance and business reports",
            "Akun, toko, printer, dan backup" to "Account, store, printer, and backup",
            "Atur operasional Kasir Universal" to "Manage Kasir Universal",
            "Ringkasan berdasarkan periode operasional" to "Summary by operating period",
            "Pilih produk untuk mulai berjualan" to "Choose products to start selling",
            "SCAN BARCODE" to "SCAN BARCODE",
            "Daftar Produk" to "Product List",
            "Belum ada produk. Tambahkan produk melalui menu Produk." to "No products yet. Add products from the Products menu.",
            "Belum ada satuan" to "No units available",
            "KERANJANG BELANJA" to "SHOPPING CART",
            "Keranjang masih kosong" to "Your cart is empty",
            "SUBTOTAL:" to "SUBTOTAL:",
            "LANJUT KE PEMBAYARAN" to "PROCEED TO PAYMENT",
            "Diskon nominal (Rp)" to "Discount amount (IDR)",
            "Uang diterima (Rp)" to "Amount received (IDR)",
            "Konfirmasi Pembayaran" to "Payment Confirmation",
            "Subtotal belanja:" to "Shopping subtotal:",
            "Transaksi Berhasil!" to "Transaction Successful!",
            "Manajemen Produk" to "Product Management",
            "Kelola barang dan persediaan" to "Manage products and inventory",
            "+ Tambah Produk" to "+ Add Product",
            "Scan Barcode untuk Tambah Stok" to "Scan Barcode to Add Stock",
            "Riwayat Mutasi Stok" to "Stock Movement History",
            "Catatan seluruh perubahan persediaan" to "Record of all inventory changes",
            "Belum ada riwayat mutasi stok." to "No stock movement history yet.",
            "RIWAYAT TRANSAKSI" to "TRANSACTION HISTORY",
            "ARSIP" to "ARCHIVE",
            "Riwayat penjualan berdasarkan hari operasional" to "Sales history by operating day",
            "← HARI AKTIF" to "← ACTIVE DAY",
            "Hari operasional belum tersedia." to "No operating days available.",
            "Tidak ada transaksi pada hari operasional ini." to "No transactions on this operating day.",
            "Lihat Detail Nota" to "View Receipt Details",
            "Detail Nota" to "Receipt Details",
            "Retur Barang" to "Product Return",
            "Layak jual — stok dikembalikan" to "Resellable — stock will be returned",
            "Rusak — tidak masuk stok" to "Damaged — not added to stock",
            "PENGATURAN" to "SETTINGS",
            "← KEMBALI KE DASHBOARD" to "← BACK TO DASHBOARD",
            "TAMPILAN APLIKASI" to "APP APPEARANCE",
            "GUNAKAN LIGHT MODE" to "USE LIGHT MODE",
            "GUNAKAN FOREST MODE" to "USE FOREST MODE",
            "BAHASA: INDONESIA" to "LANGUAGE: INDONESIAN",
            "AKUN PEMILIK" to "OWNER ACCOUNT",
            "GANTI USERNAME" to "CHANGE USERNAME",
            "GANTI PASSWORD" to "CHANGE PASSWORD",
            "GANTI NAMA TOKO" to "CHANGE STORE NAME",
            "GANTI NOMOR TELEPON TOKO" to "CHANGE STORE PHONE",
            "NONAKTIFKAN LOGIN" to "DISABLE LOGIN",
            "AKTIFKAN LOGIN" to "ENABLE LOGIN",
            "LOGOUT" to "LOG OUT",
            "DATA DAN CADANGAN" to "DATA AND BACKUP",
            "BACKUP DATABASE SEKARANG" to "BACK UP DATABASE NOW",
            "PULIHKAN DATABASE" to "RESTORE DATABASE",
            "JAM PERGANTIAN HARI OPERASIONAL" to "OPERATING DAY RESET TIME",
            "ATUR JAM RESET" to "SET RESET TIME",
            "PILIH PERIODE LAPORAN" to "SELECT REPORT PERIOD",
            "EKSPOR / CETAK LAPORAN" to "EXPORT / PRINT REPORT",
            "CETAK LAPORAN VIA BLUETOOTH" to "PRINT REPORT VIA BLUETOOTH",
            "Belum ada transaksi pada periode ini." to "No transactions in this period.",
            "KELOLA SATUAN" to "MANAGE UNITS",
            "EDIT SATUAN" to "EDIT UNIT",
            "UBAH STOK" to "ADJUST STOCK",
            "HAPUS SATUAN" to "DELETE UNIT",
            "JADIKAN SATUAN DEFAULT" to "SET AS DEFAULT UNIT",
            "← KEMBALI KE DAFTAR PRODUK" to "← BACK TO PRODUCT LIST",
            "+ TAMBAH SATUAN" to "+ ADD UNIT",
            "Tambah Stok" to "Add Stock",
            "Produk tidak ditemukan" to "Product Not Found",
            "Pilih satuan" to "Select Unit",
            "Hapus Produk?" to "Delete Product?",
            "Hapus satuan?" to "Delete Unit?",
            "Edit Produk" to "Edit Product",
            "Hapus Produk" to "Delete Product",
            "Tambah Produk" to "Add Product",
            "Edit Satuan" to "Edit Unit",
            "Tambah Satuan" to "Add Unit",
            "Ubah Stok Satuan" to "Adjust Unit Stock",
            "PILIH FORMAT LAPORAN" to "SELECT REPORT FORMAT",
            "BELUM ADA PRINTER" to "NO PRINTER FOUND",
            "PILIH PRINTER BLUETOOTH" to "SELECT BLUETOOTH PRINTER",
            "PILIH PRINTER UNTUK STRUK" to "SELECT RECEIPT PRINTER"
        )

        terjemahan[teks]?.let { return it }

        return when {
            teks.startsWith("Kategori: ") -> "Category: " + teks.removePrefix("Kategori: ")
            teks.startsWith("Modal: ") -> "Cost: " + teks.removePrefix("Modal: ")
            teks.startsWith("Harga jual: ") -> "Selling price: " + teks.removePrefix("Harga jual: ")
            teks.startsWith("Stok: ") -> "Stock: " + teks.removePrefix("Stok: ")
            teks.startsWith("Total transaksi: ") -> "Total transactions: " + teks.removePrefix("Total transaksi: ")
            teks.startsWith("Diskon: ") -> "Discount: " + teks.removePrefix("Diskon: ")
            teks.startsWith("Diretur: ") -> "Returned: " + teks.removePrefix("Diretur: ")
            teks.startsWith("Refund: ") -> "Refund: " + teks.removePrefix("Refund: ")
            teks.startsWith("Halaman ") -> teks.replace("Halaman ", "Page ").replace(" dari ", " of ")
            teks.startsWith("Daftar satuan (") -> teks.replace("Daftar satuan", "Unit List")
            teks.startsWith("Username saat ini: ") -> "Current username: " + teks.removePrefix("Username saat ini: ")
            teks.startsWith("Jam reset saat ini: ") -> "Current reset time: " + teks.removePrefix("Jam reset saat ini: ")
            else -> teks
        }
    }

    private fun warnaAksenMenu(nama: String): Int {
        return when (nama) {
            "Dashboard" -> if (temaGelap) Color.rgb(132, 180, 139) else Color.rgb(68, 132, 83)
            "Kasir" -> if (temaGelap) Color.rgb(105, 190, 174) else Color.rgb(40, 132, 116)
            "Produk" -> if (temaGelap) Color.rgb(220, 170, 105) else Color.rgb(184, 117, 53)
            "Riwayat" -> if (temaGelap) Color.rgb(165, 157, 218) else Color.rgb(105, 99, 165)
            "Manajemen", "Laporan" -> if (temaGelap) Color.rgb(126, 177, 218) else Color.rgb(57, 118, 170)
            "Pengaturan" -> if (temaGelap) Color.rgb(211, 151, 177) else Color.rgb(164, 93, 121)
            else -> warnaUtama
        }
    }

    private var pesanErrorFolder = ""

    private fun folderPenyimpananAplikasi(): File {
        val basis = getExternalFilesDir(null) ?: filesDir
        return File(basis, "Kasir Universal")
    }

    private fun jalankanDiUiJikaAktif(aksi: () -> Unit) {
        runOnUiThread {
            if (!isFinishing && !isDestroyed) {
                aksi()
            }
        }
    }

    private fun adapterBluetooth(): BluetoothAdapter? {
        val manager = getSystemService(BluetoothManager::class.java)
        return manager?.adapter
    }

    private fun sha256Stream(input: InputStream): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        while (true) {
            val terbaca = input.read(buffer)
            if (terbaca < 0) break
            if (terbaca > 0) digest.update(buffer, 0, terbaca)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256File(file: File): String =
        file.inputStream().use { sha256Stream(it) }

    private fun tampilkanDialogProses(pesan: String): Pair<AlertDialog, TextView> {
        val teks = TextView(this).apply {
            text = pesan
            textSize = 15f
            setPadding(dp(8), dp(12), dp(8), dp(4))
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(ProgressBar(this@MainActivity))
            addView(teks)
        }
        val dialog = AlertDialog.Builder(this)
            .setView(layout)
            .setCancelable(false)
            .create()
        dialog.show()
        return dialog to teks
    }

    private fun perbaruiDialogProses(proses: Pair<AlertDialog, TextView>, pesan: String) {
        jalankanDiUiJikaAktif {
            proses.second.text = pesan
        }
    }

    private fun tutupDialogProses(proses: Pair<AlertDialog, TextView>) {
        jalankanDiUiJikaAktif {
            if (proses.first.isShowing) proses.first.dismiss()
        }
    }

    private fun buatInputPasswordBackup(hint: String): EditText {
        return EditText(this).apply {
            this.hint = hint
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine(true)
        }
    }

    private fun salinStreamKeFile(input: InputStream, tujuan: File, batasBytes: Long) {
        var total = 0L
        val buffer = ByteArray(8192)
        tujuan.outputStream().use { output ->
            while (true) {
                val terbaca = input.read(buffer)
                if (terbaca < 0) break
                if (terbaca == 0) continue
                total += terbaca.toLong()
                if (total > batasBytes) {
                    throw BackupCryptoException("File backup melebihi batas 1 GiB.")
                }
                output.write(buffer, 0, terbaca)
            }
            output.flush()
        }
        if (total == 0L) throw BackupCryptoException("File backup kosong.")
    }

    private fun buatFolderPenyimpananAplikasi(): Boolean {
        pesanErrorFolder = ""

        return try {
            val utama = folderPenyimpananAplikasi()

            val daftarFolder = listOf(
                utama,
                File(utama, "Database"),
                File(utama, "Backup"),
                File(utama, "Laporan"),
                File(utama, "Dokumen"),
                File(utama, "Log"),
                File(utama, "APK")
            )

            for (folder in daftarFolder) {
                if (!folder.exists() && !folder.mkdirs()) {
                    pesanErrorFolder = "Gagal membuat: ${folder.absolutePath}"
                    return false
                }
                if (!folder.isDirectory) {
                    pesanErrorFolder = "Lokasi bukan folder: ${folder.absolutePath}"
                    return false
                }
            }

            true
        } catch (e: Exception) {
            pesanErrorFolder =
                e.javaClass.simpleName + ": " + (e.message ?: "Tidak ada detail error")
            false
        }
    }

    private fun arsipkanFileEkspor(sumber: File, subfolder: String): File {
        if (!sumber.exists() || !sumber.isFile || sumber.length() == 0L) {
            throw IllegalStateException("File ekspor tidak ditemukan atau kosong")
        }

        if (!buatFolderPenyimpananAplikasi()) {
            throw IllegalStateException(pesanErrorFolder)
        }

        val akar = folderPenyimpananAplikasi()
        val folderTujuan = File(akar, subfolder)

        if (!folderTujuan.exists() && !folderTujuan.mkdirs()) {
            throw IllegalStateException("Gagal membuat folder ${folderTujuan.absolutePath}")
        }

        val namaAsli = sumber.name
        val titik = namaAsli.lastIndexOf('.')
        val dasar = if (titik > 0) namaAsli.substring(0, titik) else namaAsli
        val ekstensi = if (titik > 0) namaAsli.substring(titik) else ""

        var namaTujuan = namaAsli
        var nomor = 1

        while (File(folderTujuan, namaTujuan).exists()) {
            namaTujuan = "$dasar-$nomor$ekstensi"
            nomor++
        }

        return salinSnapshotKe(sumber, folderTujuan, namaTujuan)
    }

    private fun mintaIzinFolderJikaPerlu() {
        // SAF dan folder khusus aplikasi tidak memerlukan izin all-files access.
        buatFolderPenyimpananAplikasi()
    }

    private fun prosesFolderSetelahIzin() {
        if (!buatFolderPenyimpananAplikasi()) {
            Toast.makeText(
                this,
                "Folder aplikasi gagal dibuat: $pesanErrorFolder",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT,
                OnBackInvokedCallback {
                    tanganiKembali()
                }
            )
        }

        mintaIzinFolderJikaPerlu()
        pulihkanDatabaseJikaTerputus()

        database = DatabaseHelper(this)
        siapkanHariOperasionalAktif()
        namaToko = penyimpanan.getString("nama_toko", "") ?: ""
        buatKerangka()

        if (!penyimpanan.getBoolean("bahasa_dipilih_pertama_kali", false)) {
            tampilkanPilihanBahasaAwal()
        } else {
            lanjutkanAlurAwal()
        }
    }

    private fun tampilkanPilihanBahasaAwal() {
        val pilihan = arrayOf("Bahasa Indonesia", "English")

        AlertDialog.Builder(this)
            .setTitle("Pilih Bahasa / Select Language")
            .setItems(pilihan) { _, posisi ->
                penyimpanan.edit()
                    .putString("bahasa_aplikasi", if (posisi == 1) "en" else "id")
                    .putBoolean("bahasa_dipilih_pertama_kali", true)
                    .apply()

                buatKerangka()
                lanjutkanAlurAwal()
            }
            .setCancelable(false)
            .show()
    }

    private fun simpanSesiLogin(aktif: Boolean) {
        penyimpanan.edit()
            .putBoolean("sesi_login_aktif", aktif)
            .apply()
    }

    private fun lanjutkanAlurAwal() {
        if (akunLokal.sudahTerdaftar()) {
            val loginAktif = penyimpanan.getBoolean("login_aktif", true)
            val sesiLoginAktif = penyimpanan.getBoolean("sesi_login_aktif", false)

            if (!loginAktif || sesiLoginAktif) {
                masukKeKasir()
            } else {
                tampilkanLogin()
            }
        } else {
            tampilkanPilihanAkun()
        }
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        window.decorView.requestLayout()
    }

    override fun onResume() {
        super.onResume()
        prosesFolderSetelahIzin()
    }

    private fun tanganiKembali() {
        if (halamanSubAktif) {
            halamanSubAktif = false
            bukaHalaman("Produk", false)
            return
        }

        if (riwayatNavigasi.isNotEmpty()) {
            val halamanSebelumnya = riwayatNavigasi.removeAt(
                riwayatNavigasi.lastIndex
            )
            bukaHalaman(halamanSebelumnya, false)
            return
        }

        finish()
    }

    @Deprecated("Deprecated in Android API 33")
    override fun onBackPressed() {
        tanganiKembali()
    }

    private fun siapkanLayarAkun(judulTeks: String, pesan: String) {
        konten.removeAllViews()
        tombolNavigasi.visibility = View.GONE
        judul(judulTeks, pesan)
    }

    private fun tampilkanPilihanAkun() {
        siapkanLayarAkun("SELAMAT DATANG", "Kasir Universal membantu mengelola usaha Anda.")

        konten.addView(Button(this).apply {
            text = "DAFTAR AKUN BARU"
            textSize = 16f
            setOnClickListener { tampilkanFormDaftar() }
        })

        konten.addView(Button(this).apply {
            text = "MASUK"
            textSize = 16f
            setOnClickListener { tampilkanLogin() }
        })
    }

    private fun tampilkanFormDaftar() {
        val username = EditText(this).apply {
            hint = "Buat username"
            isSingleLine = true
        }
        val password = EditText(this).apply {
            hint = "Buat password"
            inputType = 129
        }
        val konfirmasi = EditText(this).apply {
            hint = "Ulangi password"
            inputType = 129
        }

        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(username)
            addView(password)
            addView(konfirmasi)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(terjemahUi("DAFTAR AKUN"))
            .setMessage(terjemahUi("Buat akun pemilik Kasir Universal."))
            .setView(form)
            .setNegativeButton("BATAL", null)
            .setPositiveButton("DAFTAR", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val user = username.text.toString().trim()
                val pass = password.text.toString()
                val ulang = konfirmasi.text.toString()

                when {
                    user.length < 3 -> username.error = "Minimal 3 karakter"
                    pass.length < 6 -> password.error = "Minimal 6 karakter"
                    pass != ulang -> konfirmasi.error = "Password tidak sama"
                    else -> {
                        if (akunLokal.daftar(user, pass)) {
                            dialog.dismiss()
                            val tersimpan = simpanCatatanAkun(user)
                            tampilkanHasilPendaftaran(user, tersimpan)
                        } else {
                            Toast.makeText(this, "Pendaftaran gagal.", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    private fun simpanCatatanAkun(username: String): Boolean {
        val isi = """
            INFORMASI AKUN KASIR UNIVERSAL
            ==============================
            Username: $username

            Password tidak disimpan dalam file ini.
            Simpan password di password manager atau catatan aman pribadi.
            Jangan bagikan password kepada orang lain.
        """.trimIndent()

        return try {
            val folder = File(folderPenyimpananAplikasi(), "Akun")
            if (!folder.exists() && !folder.mkdirs()) return false
            File(folder, "Info-Akun-Kasir-Universal.txt").writeText(isi, Charsets.UTF_8)
            true
        } catch (_: Exception) {
            false
        }
    }


    private fun perbaruiCatatanAkun(
        username: String
    ): Boolean {
        val isi = """
            INFORMASI AKUN KASIR UNIVERSAL
            ==============================
            Username: $username

            Password tidak disimpan dalam file ini.
            Simpan password di password manager atau catatan aman pribadi.
            Jangan bagikan password kepada orang lain.
        """.trimIndent()

        return try {
            val folder = File(folderPenyimpananAplikasi(), "Akun")
            if (!folder.exists() && !folder.mkdirs()) return false
            File(folder, "Info-Akun-Kasir-Universal.txt")
                .writeText(isi, Charsets.UTF_8)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun tampilkanHasilPendaftaran(
        username: String,
        fileTersimpan: Boolean
    ) {
        val pesan = if (fileTersimpan) {
            "Akun berhasil dibuat. Catatan username disimpan di folder aplikasi. Password tidak disimpan oleh aplikasi; simpan password di password manager atau catatan aman pribadi."
        } else {
            "Akun berhasil dibuat, tetapi file catatan username gagal disimpan. Simpan password di password manager atau catatan aman pribadi; aplikasi tidak menyimpan password dalam file."
        }

        AlertDialog.Builder(this)
            .setTitle(terjemahUi("AKUN BERHASIL DIBUAT"))
            .setMessage(pesan)
            .setCancelable(false)
            .setPositiveButton("LANJUT") { _, _ ->
                simpanSesiLogin(true)
                namaToko = penyimpanan.getString("nama_toko", "") ?: ""
                if (namaToko.isBlank()) tampilkanSambutan()
                else masukKeKasir()
            }
            .show()
    }

    private fun tampilkanLogin() {
        siapkanLayarAkun("MASUK KASIR UNIVERSAL", "Silakan login untuk melanjutkan.")

        val username = EditText(this).apply {
            hint = "Username"
            isSingleLine = true
            setText(akunLokal.ambilUsername())
        }
        val password = EditText(this).apply {
            hint = "Password"
            inputType = 129
        }

        konten.addView(username)
        konten.addView(password)
        konten.addView(Button(this).apply {
            text = "MASUK"
            textSize = 16f
            setOnClickListener {
                if (akunLokal.verifikasi(
                        username.text.toString().trim(),
                        password.text.toString()
                    )
                ) {
                    password.text.clear()
                    simpanSesiLogin(true)
                    masukKeKasir()
                } else {
                    password.error = "Username atau password salah"
                }
            }
        })
        konten.addView(Button(this).apply {
            text = "LUPA PASSWORD? RESET AKUN"
            textSize = 16f
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(terjemahUi("Reset Akun?"))
                    .setMessage(
                        terjemahUi(
                            "Username dan password lama akan dihapus agar kamu bisa daftar ulang. " +
                            "Data produk, stok, transaksi, dan pengaturan toko tetap tersimpan."
                        )
                    )
                    .setNegativeButton("BATAL", null)
                    .setPositiveButton("RESET AKUN") { _, _ ->
                        akunLokal.resetAkun()
                        simpanSesiLogin(false)
                        tampilkanPilihanAkun()
                    }
                    .show()
            }
        })
    }

    private fun masukKeKasir() {
        riwayatNavigasi.clear()
        halamanSubAktif = false
        namaToko = penyimpanan.getString("nama_toko", "") ?: ""
        tombolNavigasi.visibility = View.VISIBLE
        halamanAktif = "Dashboard"
        buatNavigasi()

        if (namaToko.isBlank()) {
            tampilkanSambutan()
        } else {
            bukaHalaman("Dashboard")
            Toast.makeText(this, "Selamat datang di Kasir Universal!", Toast.LENGTH_SHORT).show()
        }
    }

    private fun siapkanHariOperasionalAktif(): Long {
        val jamReset = penyimpanan.getInt("jam_reset_operasional", 0)
            .coerceIn(0, 23)
        val menitReset = penyimpanan.getInt("menit_reset_operasional", 0)
            .coerceIn(0, 59)

        return database.siapkanHariOperasional(jamReset, menitReset)
    }

    private fun tampilkanSambutan() {
        val inputNama = EditText(this).apply {
            hint = "Contoh: Toko Berkah Jaya"
            textSize = 16f
            isSingleLine = true
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(terjemahUi("Selamat Datang!"))
            .setMessage(terjemahUi("Terima kasih telah menggunakan Kasir Universal. Silakan masukkan nama toko Anda."))
            .setView(inputNama)
            .setCancelable(false)
            .setPositiveButton("Mulai Menggunakan", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val nama = inputNama.text.toString().trim()

                if (nama.isEmpty()) {
                    inputNama.error = "Nama toko wajib diisi"
                    inputNama.requestFocus()
                } else {
                    namaToko = nama
                    penyimpanan.edit()
                        .putString("nama_toko", namaToko)
                        .apply()

                    dialog.dismiss()
                    tombolNavigasi.visibility = View.VISIBLE
                    buatNavigasi()
                    bukaHalaman("Dashboard")
                    Toast.makeText(
                        this@MainActivity,
                        "Selamat datang di Kasir Universal!",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

        dialog.show()
    }

    private fun buatKerangka() {
        val utama = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                if (temaGelap) intArrayOf(
                    Color.rgb(24, 32, 28), Color.rgb(35, 43, 37)
                ) else intArrayOf(
                    Color.rgb(249, 247, 240), Color.rgb(237, 239, 229)
                )
            )
        }

        konten = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
        }

        val scroll = ScrollView(this)
        scroll.addView(konten)

        utama.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        tombolNavigasi = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = latarGradasi(0)
            elevation = dp(8).toFloat()
        }

        utama.addView(
            tombolNavigasi,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(64)
            )
        )

        setContentView(utama)
        buatNavigasi()
    }

    private fun buatNavigasi() {
        tombolNavigasi.removeAllViews()

        val menu = when (halamanAktif) {
            "Kasir", "Riwayat" -> listOf(
                "Dashboard" to "🏠",
                "Kasir" to "🛒",
                "Riwayat" to "🧾"
            )
            "Produk" -> listOf(
                "Dashboard" to "🏠",
                "Produk" to "📦"
            )
            "Laporan", "Manajemen" -> listOf(
                "Dashboard" to "🏠",
                "Manajemen" to "💰"
            )
            else -> emptyList()
        }

        if (menu.isEmpty()) {
            tombolNavigasi.visibility = View.GONE
            return
        }

        tombolNavigasi.visibility = View.VISIBLE

        menu.forEach { (nama, ikon) ->
            val tujuan = if (nama == "Manajemen") "Manajemen" else nama

            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(0, dp(5), 0, dp(5))
                setOnClickListener {
                    bukaHalaman(tujuan)
                }
            }

            item.addView(TextView(this).apply {
                text = ikon
                textSize = 20f
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(warnaUtama)
                    cornerRadius = dp(12).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                    bottomMargin = dp(3)
                }
            })

            item.addView(TextView(this).apply {
                text = terjemahUi(nama)
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(
                    if (halamanAktif == nama ||
                        (nama == "Manajemen" && halamanAktif == "Laporan")
                    ) warnaUtama else warnaSekunder
                )
                setTypeface(
                    null,
                    if (halamanAktif == nama ||
                        (nama == "Manajemen" && halamanAktif == "Laporan")
                    ) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL
                )
            })

            tombolNavigasi.addView(
                item,
                LinearLayout.LayoutParams(0, -1, 1f)
            )
        }
    }

    private fun latarBaris(bergantian: Boolean): android.graphics.drawable.GradientDrawable {
        val warna = if (temaGelap) {
            if (bergantian) Color.rgb(42, 53, 47) else Color.rgb(36, 47, 41)
        } else {
            if (bergantian) Color.rgb(249, 247, 239) else Color.rgb(255, 253, 247)
        }

        return android.graphics.drawable.GradientDrawable().apply {
            setColor(warna)
            cornerRadius = dp(10).toFloat()
            setStroke(
                dp(1),
                if (temaGelap) Color.rgb(69, 107, 82)
                else Color.rgb(230, 228, 215)
            )
        }
    }

    private fun terapkanTemaGlobal(view: View, kedalaman: Int = 0) {
        val aksen = warnaUtama

        when (view) {
            is Button -> {
                view.text = terjemahUi(view.text.toString())

                val dasar = warnaPermukaan
                val warnaLembut = Color.rgb(
                    (Color.red(dasar) * 0.95f + Color.red(aksen) * 0.05f).toInt(),
                    (Color.green(dasar) * 0.95f + Color.green(aksen) * 0.05f).toInt(),
                    (Color.blue(dasar) * 0.95f + Color.blue(aksen) * 0.05f).toInt()
                )

                val bentuk = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    cornerRadius = dp(13).toFloat()
                    setColor(warnaLembut)
                    setStroke(
                        dp(1),
                        Color.argb(45, Color.red(aksen), Color.green(aksen), Color.blue(aksen))
                    )
                }

                val mask = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    cornerRadius = dp(13).toFloat()
                    setColor(Color.WHITE)
                }

                val ripple = Color.argb(
                    55, Color.red(aksen), Color.green(aksen), Color.blue(aksen)
                )

                view.background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(ripple),
                    bentuk,
                    mask
                )
                view.setTextColor(warnaTeks)
                
                view.minHeight = dp(42)
                view.elevation = dp(1).toFloat()
                view.setPadding(dp(11), dp(6), dp(11), dp(6))
                view.alpha = if (view.isEnabled) 1f else 0.48f
                view.isAllCaps = false
            }

            is EditText -> {
                view.setTextColor(warnaTeks)
                view.setHintTextColor(warnaSekunder)
            }

            is TextView -> {
                view.text = terjemahUi(view.text.toString())
                view.setTextColor(warnaTeks)
                
            }
        }

        // Ripple membulat untuk kartu atau layout lain yang bisa disentuh.
        if (view !is Button && view.isClickable && view.background !is android.graphics.drawable.RippleDrawable) {
            val isi = view.background ?: android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(15).toFloat()
                setColor(warnaPermukaan)
            }

            val mask = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                cornerRadius = dp(15).toFloat()
                setColor(Color.WHITE)
            }

            val ripple = Color.argb(
                48, Color.red(aksen), Color.green(aksen), Color.blue(aksen)
            )

            view.background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(ripple),
                isi,
                mask
            )
            view.isFocusable = true
        }

        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) {
                terapkanTemaGlobal(view.getChildAt(i), kedalaman + 1)
            }
        }
    }

    private fun segarkanTemaHalaman() {
        konten.setBackgroundColor(Color.TRANSPARENT)
        terapkanTemaGlobal(konten)
    }

    private fun bukaHalaman(nama: String, simpanRiwayat: Boolean = true) {
        if (nama != halamanAktif) {
            if (simpanRiwayat) {
                riwayatNavigasi.add(halamanAktif)
            }
            halamanAktif = nama
        }
        halamanSubAktif = false
        buatNavigasi()
        konten.removeAllViews()

        when (nama) {
            "Dashboard" -> tampilkanDashboard()
            "Kasir" -> tampilkanHalamanKasir()
            "Produk" -> buatTampilanProduk()
            "Riwayat" -> tampilkanRiwayat()
            "Laporan", "Manajemen" -> tampilkanLaporan()
            "Pengaturan" -> tampilkanPengaturan()
        }

        segarkanTemaHalaman()
    }

    private fun judul(teks: String, subjudul: String) {
        konten.addView(TextView(this).apply {
            text = terjemahUi(teks)
            textSize = 24f
            setTextColor(warnaTeks)
            setTypeface(null, android.graphics.Typeface.BOLD)
        })

        konten.addView(TextView(this).apply {
            text = terjemahUi(subjudul)
            textSize = 14f
            setTextColor(warnaSekunder)
            setPadding(0, dp(4), 0, dp(16))
        })
    }

    private fun mulaiScanBarcode() {
        val options = com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                com.google.mlkit.vision.barcode.common.Barcode.FORMAT_CODE_128
            )
            .build()

        val scanner = com.google.mlkit.vision.codescanner.GmsBarcodeScanning
            .getClient(this, options)

        scanner.startScan()
            .addOnSuccessListener { barcode ->
                val kode = barcode.rawValue?.trim()

                if (kode.isNullOrBlank()) {
                    Toast.makeText(this, "Barcode tidak terbaca", Toast.LENGTH_SHORT).show()
                    return@addOnSuccessListener
                }

                val item = database.ambilSemuaProduk()
                    .firstOrNull { it.kode.equals(kode, ignoreCase = true) }

                if (item == null) {
                    Toast.makeText(this, "Produk dengan kode $kode tidak ditemukan", Toast.LENGTH_LONG).show()
                } else {
                    val satuanDefault = database.ambilSemuaSatuanProduk(item.id)
                        .firstOrNull { it.isDefault }

                    if (satuanDefault == null) {
                        Toast.makeText(this, "Satuan default ${item.nama} tidak ditemukan", Toast.LENGTH_LONG).show()
                    } else {
                        val jumlah = keranjang[satuanDefault.id] ?: 0

                        if (jumlah >= satuanDefault.stok) {
                            Toast.makeText(this, "Stok ${item.nama} tidak mencukupi", Toast.LENGTH_LONG).show()
                        } else {
                            keranjang[satuanDefault.id] = jumlah + 1
                            tampilkanHalamanKasir()
                            Toast.makeText(this, "${item.nama} (${satuanDefault.namaSatuan}) masuk keranjang", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .addOnFailureListener { e ->
                Toast.makeText(this, "Gagal memindai: ${e.message}", Toast.LENGTH_LONG).show()
            }
    }

    private fun mulaiScanBarcodeTambahStok() {
        val options = com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(
                com.google.mlkit.vision.barcode.common.Barcode.FORMAT_ALL_FORMATS
            )
            .build()

        val scanner = com.google.mlkit.vision.codescanner.GmsBarcodeScanning
            .getClient(this, options)

        scanner.startScan()
            .addOnSuccessListener { barcode ->
                val kode = barcode.rawValue?.trim()

                if (kode.isNullOrBlank()) {
                    Toast.makeText(this, "Barcode tidak terbaca", Toast.LENGTH_SHORT).show()
                    return@addOnSuccessListener
                }

                val item = database.ambilSemuaProduk()
                    .firstOrNull { it.kode.equals(kode, ignoreCase = true) }

                if (item == null) {
                    AlertDialog.Builder(this)
                        .setTitle(terjemahUi("Produk tidak ditemukan"))
                        .setMessage(terjemahUi("Barcode $kode belum terdaftar. Tambahkan produk melalui menu Tambah Produk terlebih dahulu."))
                        .setPositiveButton("Mengerti", null)
                        .show()
                    return@addOnSuccessListener
                }

                val daftarSatuan = database.ambilSemuaSatuanProduk(item.id)

                if (daftarSatuan.isEmpty()) {
                    Toast.makeText(
                        this,
                        "Satuan produk ${item.nama} tidak ditemukan",
                        Toast.LENGTH_LONG
                    ).show()
                    return@addOnSuccessListener
                }

                if (daftarSatuan.size == 1) {
                    val satuan = daftarSatuan.first()
                    tampilkanFormTambahStok(
                        item.nama,
                        satuan.id,
                        satuan.namaSatuan,
                        satuan.stok
                    )
                } else {
                    AlertDialog.Builder(this)
                        .setTitle(terjemahUi("Pilih satuan ${item.nama}"))
                        .setItems(
                            daftarSatuan.map {
                                "${it.namaSatuan} — stok: ${it.stok}"
                            }.toTypedArray()
                        ) { _, posisi ->
                            val satuan = daftarSatuan[posisi]
                            tampilkanFormTambahStok(
                                item.nama,
                                satuan.id,
                                satuan.namaSatuan,
                                satuan.stok
                            )
                        }
                        .setNegativeButton("Batal", null)
                        .show()
                }
            }
            .addOnFailureListener { e ->
                Toast.makeText(
                    this,
                    "Gagal memindai: ${e.message}",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    private fun tampilkanFormTambahStok(
        namaProduk: String,
        satuanId: Int,
        namaSatuan: String,
        stokSaatIni: Int
    ) {
        val input = EditText(this).apply {
            hint = "Jumlah stok yang ditambahkan"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            isSingleLine = true
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }

        val isi = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = latarGradasi(18)

            addView(TextView(this@MainActivity).apply {
                text = "$namaProduk\nSatuan: $namaSatuan\nStok saat ini: $stokSaatIni"
                textSize = 15f
                setTextColor(warnaTeks)
                setPadding(dp(8), dp(8), dp(8), dp(14))
            })

            addView(TextView(this@MainActivity).apply {
                text = "JUMLAH STOK YANG DITAMBAHKAN"
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(warnaUtama)
                setPadding(dp(8), dp(4), dp(8), dp(5))
            })

            addView(input)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(terjemahUi("Tambah Stok"))
            .setView(isi)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(
                AlertDialog.BUTTON_POSITIVE
            ).setOnClickListener {
                val jumlah = input.text.toString().trim().toIntOrNull()

                if (jumlah == null || jumlah <= 0) {
                    input.error = "Masukkan jumlah lebih dari 0"
                    return@setOnClickListener
                }

                try {
                    val hasil = database.tambahStokSatuanProduk(satuanId, jumlah)

                    if (hasil > 0) {
                        Toast.makeText(
                            this,
                            "Stok $namaProduk berhasil ditambah $jumlah $namaSatuan",
                            Toast.LENGTH_LONG
                        ).show()
                        muatProduk()
                        dialog.dismiss()
                    } else {
                        input.error = "Satuan produk tidak ditemukan"
                    }
                } catch (e: Exception) {
                    input.error = e.message ?: "Gagal menambahkan stok"
                }
            }
        }

        dialog.show()
        dialog.window?.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(warnaPermukaan)
        )
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(warnaUtama)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(warnaSekunder)
    }

    private fun tampilkanHalamanKasir() {
        konten.removeAllViews()
        judul(namaToko, "Pilih produk untuk mulai berjualan")

        konten.addView(Button(this).apply {
            text = "SCAN BARCODE"
            textSize = 16f
            setOnClickListener { mulaiScanBarcode() }
        })

        val produk = database.ambilSemuaProduk()
        val ukuranHalaman = 12
        val jumlahHalaman = ((produk.size + ukuranHalaman - 1) / ukuranHalaman).coerceAtLeast(1)
        halamanProdukKasir = halamanProdukKasir.coerceIn(0, jumlahHalaman - 1)
        val produkHalaman = produk.drop(halamanProdukKasir * ukuranHalaman).take(ukuranHalaman)

        konten.addView(TextView(this).apply {
            text = "Daftar Produk (${produk.size})"
            textSize = 19f
            setTextColor(warnaTeks)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, 0, 0, dp(12))
        })

        if (produk.isEmpty()) {
            konten.addView(TextView(this).apply {
                text = "Belum ada produk. Tambahkan produk melalui menu Produk."
                textSize = 14f
                setTextColor(warnaSekunder)
                setPadding(dp(12), dp(18), dp(12), dp(18))
            })
        }

        produkHalaman.chunked(2).forEachIndexed { indeksBaris, pasangan ->
            val baris = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
            }

            pasangan.forEach { item ->
                val kartu = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.TOP
                    setPadding(dp(8), dp(7), dp(8), dp(7))
                    background = latarGradasi(16)
                    layoutParams = LinearLayout.LayoutParams(
                        0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                    ).apply {
                        setMargins(dp(4), dp(4), dp(4), dp(7))
                    }
                }

                kartu.addView(TextView(this).apply {
                    text = item.nama
                    textSize = 15f
                    setTextColor(warnaTeks)
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    maxLines = 2
                    minHeight = dp(30)
                })

                val daftarSatuan = database.ambilSemuaSatuanProduk(item.id)
                if (daftarSatuan.isEmpty()) {
                    kartu.addView(TextView(this).apply {
                        text = "Belum ada satuan"
                        textSize = 12f
                        setTextColor(warnaSekunder)
                    })
                }

                daftarSatuan.forEach { satuan ->
                    kartu.addView(Button(this).apply {
                        text = "HARGA  ${rupiah.format(satuan.hargaJual)}\nStok ${satuan.stok}"
                        textSize = 12f
                        isAllCaps = false
                        isEnabled = satuan.stok > 0
                        minHeight = dp(42)
                        elevation = dp(2).toFloat()
                        setPadding(dp(8), dp(7), dp(8), dp(7))
                        setOnClickListener {
                            val jumlah = keranjang[satuan.id] ?: 0
                            if (jumlah >= satuan.stok) {
                                Toast.makeText(
                                    this@MainActivity,
                                    "Stok ${item.nama} (${satuan.namaSatuan}) tidak mencukupi",
                                    Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                keranjang[satuan.id] = jumlah + 1
                                tampilkanHalamanKasir()
                            }
                        }
                    })
                }

                baris.addView(kartu)
            }

            if (pasangan.size == 1) {
                baris.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                })
            }
            konten.addView(baris)
        }

        if (jumlahHalaman > 1) {
            val navigasiHalaman = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, dp(12))
            }

            navigasiHalaman.addView(Button(this).apply {
                text = "‹"
                isEnabled = halamanProdukKasir > 0
                setOnClickListener {
                    halamanProdukKasir--
                    tampilkanHalamanKasir()
                }
            })

            val mulaiNomor = (halamanProdukKasir - 2).coerceAtLeast(0)
            val akhirNomor = (mulaiNomor + 5).coerceAtMost(jumlahHalaman)
            val awalNomor = (akhirNomor - 5).coerceAtLeast(0)

            for (nomor in awalNomor until akhirNomor) {
                navigasiHalaman.addView(Button(this).apply {
                    text = (nomor + 1).toString()
                    isEnabled = nomor != halamanProdukKasir
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    setOnClickListener {
                        halamanProdukKasir = nomor
                        tampilkanHalamanKasir()
                    }
                })
            }

            navigasiHalaman.addView(Button(this).apply {
                text = "›"
                isEnabled = halamanProdukKasir < jumlahHalaman - 1
                setOnClickListener {
                    halamanProdukKasir++
                    tampilkanHalamanKasir()
                }
            })

            konten.addView(navigasiHalaman)
            konten.addView(TextView(this).apply {
                text = "Halaman ${halamanProdukKasir + 1} dari $jumlahHalaman"
                textSize = 12f
                gravity = Gravity.CENTER
                setTextColor(warnaSekunder)
                setPadding(0, 0, 0, dp(8))
            })
        }

        konten.addView(TextView(this).apply {
            text = "KERANJANG BELANJA"
            textSize = 19f
            setTextColor(warnaTeks)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, dp(18), 0, dp(10))
        })

        val semuaProduk = database.ambilSemuaProduk().associateBy { it.id }
        val semuaSatuan = semuaProduk.values
            .flatMap { database.ambilSemuaSatuanProduk(it.id) }
            .associateBy { it.id }

        var total = 0L

        if (keranjang.isEmpty()) {
            konten.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(22), dp(16), dp(22))
                background = latarGradasi(16)
                addView(TextView(this@MainActivity).apply {
                    text = "🛒"
                    textSize = 28f
                    gravity = Gravity.CENTER
                })
                addView(TextView(this@MainActivity).apply {
                    text = "Keranjang masih kosong"
                    textSize = 14f
                    setTextColor(warnaSekunder)
                    gravity = Gravity.CENTER
                })
            })
        } else {
            keranjang.toMap().forEach { (satuanId, jumlah) ->
                val satuan = semuaSatuan[satuanId] ?: return@forEach
                val item = semuaProduk[satuan.produkId] ?: return@forEach
                val subtotal = satuan.hargaJual * jumlah
                total += subtotal

                val kartuItem = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(9), dp(7), dp(8), dp(7))
                    background = latarGradasi(10)
                    layoutParams = LinearLayout.LayoutParams(-1, -2).apply {
                        setMargins(0, dp(3), 0, dp(4))
                    }
                }

                val identitas = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                }
                identitas.addView(TextView(this).apply {
                    text = item.nama
                    textSize = 13f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTextColor(warnaTeks)
                    setTypeface(null, android.graphics.Typeface.BOLD)
                })
                identitas.addView(TextView(this).apply {
                    text = "${satuan.namaSatuan} · ${rupiah.format(satuan.hargaJual)}"
                    textSize = 11f
                    setTextColor(warnaSekunder)
                })
                identitas.addView(TextView(this).apply {
                    text = rupiah.format(subtotal)
                    textSize = 12f
                    setTextColor(warnaUtama)
                    setTypeface(null, android.graphics.Typeface.BOLD)
                })
                kartuItem.addView(identitas)

                val kontrol = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    )
                }

                kontrol.addView(Button(this@MainActivity).apply {
                    text = "−"
                    textSize = 14f
                    isAllCaps = false
                    minWidth = 0
                    minHeight = dp(34)
                    layoutParams = LinearLayout.LayoutParams(dp(40), dp(34))
                    setPadding(0, 0, 0, 0)
                    setOnClickListener {
                        if (jumlah <= 1) keranjang.remove(satuanId)
                        else keranjang[satuanId] = jumlah - 1
                        tampilkanHalamanKasir()
                    }
                })

                kontrol.addView(TextView(this).apply {
                    text = jumlah.toString()
                    textSize = 13f
                    setTextColor(warnaTeks)
                    gravity = Gravity.CENTER
                    minWidth = dp(24)
                })

                kontrol.addView(Button(this@MainActivity).apply {
                    text = "+"
                    textSize = 14f
                    isAllCaps = false
                    minWidth = 0
                    minHeight = dp(34)
                    layoutParams = LinearLayout.LayoutParams(dp(40), dp(34))
                    setPadding(0, 0, 0, 0)
                    setOnClickListener {
                        if (jumlah < satuan.stok) {
                            keranjang[satuanId] = jumlah + 1
                        } else {
                            Toast.makeText(
                                this@MainActivity,
                                "Stok ${item.nama} (${satuan.namaSatuan}) tidak mencukupi",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        tampilkanHalamanKasir()
                    }
                })

                kontrol.addView(Button(this@MainActivity).apply {
                    text = "×"
                    textSize = 16f
                    isAllCaps = false
                    minWidth = 0
                    minHeight = dp(34)
                    layoutParams = LinearLayout.LayoutParams(dp(40), dp(34))
                    setPadding(0, 0, 0, 0)
                    setOnClickListener {
                        keranjang.remove(satuanId)
                        tampilkanHalamanKasir()
                    }
                })

                kartuItem.addView(kontrol)
                konten.addView(kartuItem)
            }
        }

        konten.addView(TextView(this).apply {
            text = "SUBTOTAL: ${rupiah.format(total)}"
            textSize = 23f
            setTextColor(warnaUtama)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, dp(16), 0, dp(12))
        })

        konten.addView(Button(this).apply {
            text = "LANJUT KE PEMBAYARAN"
            isEnabled = keranjang.isNotEmpty()
            setOnClickListener {
                val inputDiskon = EditText(this@MainActivity).apply {
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    hint = "Kosongkan jika tanpa diskon"
                    setPadding(dp(9), dp(7), dp(9), dp(7))
                }

                val inputBayar = EditText(this@MainActivity).apply {
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    hint = "Kosongkan untuk pembayaran pas"
                    setPadding(dp(12), dp(10), dp(12), dp(10))
                }

                val formPembayaran = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(20), dp(8), dp(20), dp(8))

                    addView(TextView(this@MainActivity).apply {
                        text = "Diskon nominal (Rp)"
                        textSize = 14f
                    })
                    addView(inputDiskon)

                    addView(TextView(this@MainActivity).apply {
                        text = "Uang diterima (Rp)"
                        textSize = 14f
                        setPadding(0, dp(12), 0, 0)
                    })
                    addView(inputBayar)
                }

                val dialogBayar = AlertDialog.Builder(this@MainActivity)
                    .setTitle(terjemahUi("Konfirmasi Pembayaran"))
                    .setMessage(terjemahUi("Subtotal belanja: ${rupiah.format(total)}"))
                    .setView(formPembayaran)
                    .setNegativeButton("BATAL", null)
                    .setPositiveButton("KONFIRMASI", null)
                    .create()

                dialogBayar.setOnShowListener {
                    dialogBayar.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener checkoutClick@ {
                        val teksDiskon = inputDiskon.text.toString().trim()
                        val diskon = if (teksDiskon.isEmpty()) {
                            0L
                        } else {
                            teksDiskon.toLongOrNull()
                        }

                        val totalAkhir = if (diskon != null && diskon >= 0L && diskon <= total) {
                            total - diskon
                        } else {
                            -1L
                        }

                        val teksBayar = inputBayar.text.toString().trim()
                        val bayar = if (teksBayar.isEmpty()) {
                            totalAkhir
                        } else {
                            teksBayar.toLongOrNull()
                        }

                        if (diskon == null || diskon < 0L || diskon > total) {
                            Toast.makeText(
                                this@MainActivity,
                                "Nominal diskon tidak valid atau melebihi subtotal",
                                Toast.LENGTH_SHORT
                            ).show()
                        } else if (bayar == null || (teksBayar.isNotEmpty() && bayar < totalAkhir)) {
                            Toast.makeText(
                                this@MainActivity,
                                "Nominal pembayaran tidak valid atau masih kurang",
                                Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            val items = keranjang.mapNotNull { (satuanId, jumlah) ->
                                val satuan = semuaSatuan[satuanId]
                                if (satuan == null) {
                                    null
                                } else {
                                    ItemKeranjang(
                                        produkId = satuan.produkId,
                                        jumlah = jumlah,
                                        satuanId = satuan.id
                                    )
                                }
                            }

                            if (items.size != keranjang.size) {
                                Toast.makeText(
                                    this@MainActivity,
                                    "Ada satuan produk yang tidak ditemukan. Periksa keranjang.",
                                    Toast.LENGTH_LONG
                                ).show()
                                return@checkoutClick
                            }

                            val hariOperasionalId = siapkanHariOperasionalAktif()
                            val hasil = database.prosesTransaksi(
                                items,
                                bayar,
                                hariOperasionalId,
                                diskon
                            )

                            if (hasil.berhasil) {
                                keranjang.clear()
                                dialogBayar.dismiss()
                                tampilkanHalamanKasir()

                                val transaksi = database.ambilSemuaTransaksi()
                                    .firstOrNull { it.id == hasil.transaksiId.toInt() }

                                if (transaksi == null) {
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Transaksi tersimpan, tetapi data struk tidak ditemukan",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    tampilkanHalamanKasir()
                                } else {
                                    AlertDialog.Builder(this@MainActivity)
                                        .setTitle(terjemahUi("Transaksi Berhasil!"))
                                        .setMessage(
                                            "Subtotal: ${rupiah.format(hasil.total + diskon)}\n" +
                            (if (diskon > 0) "Diskon: ${rupiah.format(diskon)}\n" else "") +
                            "Total: ${rupiah.format(hasil.total)}\n" +
                                            "Uang diterima: ${rupiah.format(bayar)}\n" +
                                            (if (bayar == 0L && hasil.total > 0L) {
                                                "Status: PEMBAYARAN TIDAK DIINPUT\n"
                                            } else {
                                                "Status: LUNAS\n"
                                            }) +
                                            "Kembalian: ${rupiah.format(hasil.kembalian)}"
                                        )
                                        .setPositiveButton("CETAK STRUK") { _, _ ->
                                            pilihPrinterBluetoothStruk(transaksi)
                                        }
                                        .setNegativeButton("TIDAK") { _, _ ->
                                            tampilkanHalamanKasir()
                                        }
                                        .setOnCancelListener {
                                            tampilkanHalamanKasir()
                                        }
                                        .show()
                                }
                            } else {
                                Toast.makeText(
                                    this@MainActivity,
                                    hasil.pesan,
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                    }
                }

                dialogBayar.show()
            }
        })
        segarkanTemaHalaman()
    }

    private fun buatTampilanProduk() {
        judul("Manajemen Produk", "Kelola barang dan persediaan")

        val tombolTambah = Button(this).apply {
            text = "+ Tambah Produk"
            setOnClickListener { tampilkanFormProduk() }
        }
        konten.addView(tombolTambah)

        konten.addView(Button(this).apply {
            text = "Scan Barcode untuk Tambah Stok"
            setOnClickListener { mulaiScanBarcodeTambahStok() }
        })

        konten.addView(Button(this).apply {
            text = "Riwayat Mutasi Stok"
            setOnClickListener { tampilkanRiwayatMutasiStok() }
        })

        inputCariProduk = EditText(this).apply {
            hint = "Cari nama produk..."
            textSize = 15f
            isSingleLine = true
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        konten.addView(inputCariProduk)

        inputCariProduk.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                muatProduk()
            }
            override fun afterTextChanged(s: android.text.Editable?) {}
        })

        teksJumlah = TextView(this).apply {
            textSize = 16f
            setTextColor(if (temaGelap) warnaTeks else Color.BLACK)
            setPadding(0, dp(16), 0, dp(8))
        }
        konten.addView(teksJumlah)

        daftarProduk = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        konten.addView(daftarProduk)

        muatProduk()
    }

    private fun tampilkanRiwayatMutasiStok() {
        konten.removeAllViews()
        halamanSubAktif = true
        judul("Riwayat Mutasi Stok", "Catatan seluruh perubahan persediaan")

        val formatTanggal = java.text.SimpleDateFormat(
            "dd MMM yyyy, HH:mm", java.util.Locale("id", "ID")
        )

        val daftar = database.ambilSemuaMutasiStok()

        if (daftar.isEmpty()) {
            konten.addView(TextView(this).apply {
                text = "Belum ada riwayat mutasi stok."
                textSize = 15f
                setTextColor(warnaSekunder)
                setPadding(0, dp(20), 0, dp(20))
            })
            return
        }

        daftar.forEach { mutasi ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = latarGradasi(14)
            }

            item.addView(TextView(this).apply {
                text = mutasi.namaProduk
                textSize = 16f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(warnaTeks)
            })

            val masuk = mutasi.jenis.equals("MASUK", ignoreCase = true)
            item.addView(TextView(this).apply {
                text = "${if (masuk) "+" else "-"}${mutasi.jumlah} ${mutasi.namaSatuan} • ${mutasi.jenis}"
                textSize = 15f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(if (masuk) Color.rgb(46, 125, 50) else Color.rgb(198, 40, 40))
            })

            item.addView(TextView(this).apply {
                text = formatTanggal.format(java.util.Date(mutasi.tanggal))
                textSize = 12f
                setTextColor(warnaSekunder)
            })

            if (!mutasi.keterangan.isNullOrBlank()) {
                item.addView(TextView(this).apply {
                    text = mutasi.keterangan
                    textSize = 13f
                    setTextColor(warnaSekunder)
                })
            }

            konten.addView(item, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            })
        }
    }

    private fun tampilkanRiwayat() {
        konten.removeAllViews()

        val daftar = database.ambilSemuaTransaksi()
            .sortedByDescending { it.tanggal }
        val arsip = database.ambilSemuaHariOperasional()

        val hariAktif = arsip.firstOrNull { it.status == "AKTIF" }
        var hariDipilih = if (hariOperasionalRiwayatId == null) {
            hariAktif
        } else {
            arsip.firstOrNull {
                it.id == hariOperasionalRiwayatId && it.status == "ARSIP"
            }
        }

        if (hariDipilih == null) {
            hariOperasionalRiwayatId = null
            hariDipilih = hariAktif
        }

        val formatTanggal = java.text.SimpleDateFormat(
            "dd MMMM yyyy", java.util.Locale("id", "ID")
        )
        val formatWaktu = java.text.SimpleDateFormat(
            "dd-MM-yyyy HH:mm", java.util.Locale("id", "ID")
        )

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        header.addView(TextView(this).apply {
            text = "RIWAYAT TRANSAKSI"
            textSize = 20f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(if (temaGelap) warnaTeks else Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            )
        })

        header.addView(Button(this).apply {
            text = "ARSIP"
            setOnClickListener {
                tampilkanKalenderArsipRiwayat(arsip)
            }
        })

        konten.addView(header)

        konten.addView(TextView(this).apply {
            text = "Riwayat penjualan berdasarkan hari operasional"
            textSize = 13f
            setTextColor(if (temaGelap) warnaSekunder else Color.GRAY)
            setPadding(0, dp(4), 0, dp(12))
        })

        if (hariOperasionalRiwayatId != null) {
            konten.addView(Button(this).apply {
                text = "← HARI AKTIF"
                isAllCaps = false
                setOnClickListener {
                    hariOperasionalRiwayatId = null
                    tampilkanRiwayat()
                }
            })
        }

        if (hariDipilih == null) {
            konten.addView(TextView(this).apply {
                text = "Hari operasional belum tersedia."
                textSize = 14f
                setTextColor(if (temaGelap) warnaSekunder else Color.GRAY)
                setPadding(0, dp(20), 0, dp(12))
            })
            return
        }

        val transaksiHari = daftar.filter {
            it.hariOperasionalId == hariDipilih.id
        }

        konten.addView(TextView(this).apply {
            text = if (hariDipilih.status == "AKTIF") {
                "HARI AKTIF"
            } else {
                "ARSIP HARI OPERASIONAL"
            }
            textSize = 13f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(warnaUtama)
            setPadding(0, dp(12), 0, dp(4))
        })

        konten.addView(TextView(this).apply {
            text = formatTanggal.format(
                java.util.Date(hariDipilih.tanggalMulai)
            )
            textSize = 19f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(if (temaGelap) warnaTeks else Color.BLACK)
        })

        konten.addView(TextView(this).apply {
            text = "Total transaksi: ${transaksiHari.size}"
            textSize = 14f
            setTextColor(if (temaGelap) warnaSekunder else Color.DKGRAY)
            setPadding(0, dp(8), 0, dp(12))
        })

        if (transaksiHari.isEmpty()) {
            konten.addView(TextView(this).apply {
                text = "Tidak ada transaksi pada hari operasional ini."
                textSize = 14f
                setTextColor(if (temaGelap) warnaSekunder else Color.GRAY)
                setPadding(dp(8), dp(16), dp(8), dp(16))
            })
        }

        transaksiHari.forEach { transaksi ->
            val kartu = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                setBackgroundColor(warnaPermukaan)
            }

            kartu.addView(TextView(this).apply {
                text = transaksi.nomor
                textSize = 16f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(if (temaGelap) warnaTeks else Color.BLACK)
            })

            kartu.addView(TextView(this).apply {
                text = formatWaktu.format(
                    java.util.Date(transaksi.tanggal)
                )
                textSize = 13f
                setTextColor(if (temaGelap) warnaSekunder else Color.DKGRAY)
            })

            kartu.addView(TextView(this).apply {
                text = "Total: ${rupiah.format(transaksi.total)}"
                textSize = 16f
                setTextColor(if (temaGelap) warnaTeks else Color.BLACK)
                setPadding(0, dp(6), 0, dp(6))
            })

            if (transaksi.diskon > 0) {
                kartu.addView(TextView(this).apply {
                    text = "Diskon: ${rupiah.format(transaksi.diskon)}"
                    textSize = 13f
                    setTextColor(if (temaGelap) warnaSekunder else Color.GRAY)
                })
            }

            kartu.addView(Button(this).apply {
                text = "Lihat Detail Nota"
                setOnClickListener {
                    tampilkanDetailTransaksi(transaksi)
                }
            })

            konten.addView(kartu)
            konten.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(10)
                )
            })
        }
    }

    private fun tampilkanKalenderArsipRiwayat(
        semuaHari: List<HariOperasionalDatabase>,
        untukLaporan: Boolean = false
    ) {
        val arsip = semuaHari.filter { it.status == "ARSIP" }

        if (arsip.isEmpty()) {
            Toast.makeText(
                this, "Belum ada arsip hari operasional.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val formatKunci = java.text.SimpleDateFormat(
            "yyyyMMdd", java.util.Locale.US
        )
        val formatBulan = java.text.SimpleDateFormat(
            "MMMM yyyy", java.util.Locale("id", "ID")
        )

        val berdasarkanTanggal = arsip.associateBy {
            formatKunci.format(java.util.Date(it.tanggalMulai))
        }

        val kalender = java.util.Calendar.getInstance()
        kalender.timeInMillis = arsip.maxOf { it.tanggalMulai }

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        val navigasiBulan = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val tombolSebelumnya = Button(this).apply {
            text = "‹"
        }
        val labelBulan = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 17f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(if (temaGelap) warnaTeks else Color.BLACK)
            layoutParams = LinearLayout.LayoutParams(
                0, dp(48), 1f
            )
        }
        val tombolBerikutnya = Button(this).apply {
            text = "›"
        }

        navigasiBulan.addView(tombolSebelumnya)
        navigasiBulan.addView(labelBulan)
        navigasiBulan.addView(tombolBerikutnya)
        panel.addView(navigasiBulan)

        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        panel.addView(grid)

        val dialog = AlertDialog.Builder(this)
            .setTitle(terjemahUi("Pilih Arsip"))
            .setView(panel)
            .setNegativeButton("TUTUP", null)
            .create()

        fun gambarKalender() {
            labelBulan.text = formatBulan.format(kalender.time)
            grid.removeAllViews()

            val namaHari = listOf(
                "Sen", "Sel", "Rab", "Kam", "Jum", "Sab", "Min"
            )

            val barisNama = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            namaHari.forEach { nama ->
                barisNama.addView(TextView(this).apply {
                    text = nama
                    textSize = 11f
                    gravity = Gravity.CENTER
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(if (temaGelap) warnaSekunder else Color.DKGRAY)
                    layoutParams = LinearLayout.LayoutParams(
                        0, dp(34), 1f
                    )
                })
            }
            grid.addView(barisNama)

            val bulan = kalender.clone() as java.util.Calendar
            bulan.set(java.util.Calendar.DAY_OF_MONTH, 1)

            val offset = (
                bulan.get(java.util.Calendar.DAY_OF_WEEK) -
                    java.util.Calendar.MONDAY + 7
                ) % 7

            val jumlahHari = bulan.getActualMaximum(
                java.util.Calendar.DAY_OF_MONTH
            )

            var angka = 1
            repeat(6) { minggu ->
                val baris = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                }

                repeat(7) { kolom ->
                    val posisi = minggu * 7 + kolom

                    if (posisi < offset || angka > jumlahHari) {
                        baris.addView(View(this).apply {
                            layoutParams = LinearLayout.LayoutParams(
                                0, dp(46), 1f
                            )
                        })
                    } else {
                        val hariIni = angka
                        val tanggal = bulan.clone() as java.util.Calendar
                        tanggal.set(java.util.Calendar.DAY_OF_MONTH, hariIni)
                        val kunci = formatKunci.format(tanggal.time)
                        val dataArsip = berdasarkanTanggal[kunci]

                        baris.addView(TextView(this).apply {
                            text = if (dataArsip != null) {
                                "$hariIni\n●"
                            } else {
                                hariIni.toString()
                            }
                            textSize = 12f
                            gravity = Gravity.CENTER
                            setTextColor(
                                if (dataArsip != null) Color.WHITE
                                else Color.GRAY
                            )
                            setBackgroundColor(
                                if (dataArsip != null) warnaUtama
                                else Color.TRANSPARENT
                            )
                            isClickable = dataArsip != null
                            layoutParams = LinearLayout.LayoutParams(
                                0, dp(46), 1f
                            ).apply {
                                setMargins(dp(1), dp(1), dp(1), dp(1))
                            }
                            setOnClickListener {
                                dataArsip?.let {
                                    if (untukLaporan) {
                                    hariOperasionalLaporanId = it.id
                                    gunakanRentangManual = false
                                } else {
                                    hariOperasionalRiwayatId = it.id
                                }
                                dialog.dismiss()
                                if (untukLaporan) {
                                    tampilkanLaporan()
                                } else {
                                    tampilkanRiwayat()
                                }
                                }
                            }
                        })
                        angka++
                    }
                }

                grid.addView(baris)
                if (angka > jumlahHari) return@repeat
            }

            tombolSebelumnya.isEnabled = true
            tombolBerikutnya.isEnabled =
                kalender.get(java.util.Calendar.YEAR) <
                    java.util.Calendar.getInstance().get(
                        java.util.Calendar.YEAR
                    ) ||
                (kalender.get(java.util.Calendar.YEAR) ==
                    java.util.Calendar.getInstance().get(
                        java.util.Calendar.YEAR
                    ) &&
                kalender.get(java.util.Calendar.MONTH) <
                    java.util.Calendar.getInstance().get(
                        java.util.Calendar.MONTH
                    ))
        }

        tombolSebelumnya.setOnClickListener {
            kalender.add(java.util.Calendar.MONTH, -1)
            gambarKalender()
        }

        tombolBerikutnya.setOnClickListener {
            val sekarang = java.util.Calendar.getInstance()
            val batas = kalender.clone() as java.util.Calendar
            batas.set(
                sekarang.get(java.util.Calendar.YEAR),
                sekarang.get(java.util.Calendar.MONTH), 1
            )
            if (kalender.before(batas)) {
                kalender.add(java.util.Calendar.MONTH, 1)
                gambarKalender()
            }
        }

        gambarKalender()
        dialog.show()
    }

    private fun tampilkanDetailTransaksi(transaksi: TransaksiDatabase) {
        val detail = database.ambilDetailTransaksi(transaksi.id)

        val area = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setBackgroundColor(warnaPermukaan)
        }

        val tanggal = java.text.SimpleDateFormat(
            "dd-MM-yyyy HH:mm",
            java.util.Locale("id", "ID")
        ).format(java.util.Date(transaksi.tanggal))

        area.addView(TextView(this).apply {
            text = "${transaksi.nomor}\n$tanggal"
            textSize = 14f
            setTextColor(warnaSekunder)
        })

        detail.forEach { item ->
            area.addView(TextView(this).apply {
                text = "${item.namaProduk}\n" +
                    "${item.jumlah} x ${rupiah.format(item.hargaJual)}" +
                    " = ${rupiah.format(item.subtotal)}"
                textSize = 14f
                setTextColor(warnaTeks)
                setPadding(0, dp(12), 0, dp(4))
            })

            if (item.jumlahRetur > 0) {
                area.addView(TextView(this).apply {
                    text = "Diretur: ${item.jumlahRetur}"
                    textSize = 12f
                    setTextColor(Color.RED)
                })
            }
        }

        area.addView(View(this).apply {
            setBackgroundColor(if (temaGelap) Color.rgb(75, 88, 78) else Color.rgb(218, 220, 207))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(1)
            )
        })

        area.addView(TextView(this).apply {
            text = "SUBTOTAL: ${rupiah.format(transaksi.total + transaksi.diskon)}\n" +
                (if (transaksi.diskon > 0) "DISKON: ${rupiah.format(transaksi.diskon)}\n" else "") +
                "TOTAL: ${rupiah.format(transaksi.total)}\n" +
                (if (transaksi.bayar == 0L) {
                    "PEMBAYARAN: TIDAK DIINPUT"
                } else {
                    "BAYAR: ${rupiah.format(transaksi.bayar)}\n" +
                    "KEMBALIAN: ${rupiah.format(transaksi.kembalian)}"
                })
            textSize = 15f
            setTextColor(warnaTeks)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, dp(12), 0, dp(4))
        })

        val scroll = ScrollView(this).apply {
            setBackgroundColor(warnaPermukaan)
            addView(area)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(terjemahUi("Detail Nota"))
            .setView(scroll)
            .setNeutralButton("CETAK ULANG STRUK") { _, _ ->
                pilihPrinterBluetoothStruk(transaksi)
            }
            .setNegativeButton("RETUR BARANG") { _, _ ->
                val itemYangBisaDiretur = detail.filter {
                    it.jumlah - it.jumlahRetur > 0
                }

                if (itemYangBisaDiretur.isEmpty()) {
                    Toast.makeText(
                        this,
                        "Tidak ada barang yang masih dapat diretur.",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    val namaItem = itemYangBisaDiretur.map {
                        "${it.namaProduk} — sisa ${it.jumlah - it.jumlahRetur}"
                    }.toTypedArray()

                    AlertDialog.Builder(this)
                        .setTitle(terjemahUi("Pilih Barang untuk Diretur"))
                        .setItems(namaItem) { _, posisi ->
                            tampilkanFormReturTransaksi(
                                transaksi,
                                itemYangBisaDiretur[posisi]
                            )
                        }
                        .setNegativeButton("Batal", null)
                        .show()
                }
            }
            .setPositiveButton("TUTUP", null)
            .create()

        dialog.show()
        dialog.window?.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(warnaPermukaan)
        )
        dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            .setTextColor(warnaUtama)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            .setTextColor(warnaSekunder)
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
            .setTextColor(warnaUtama)
    }

    private fun tampilkanFormReturTransaksi(
        transaksi: TransaksiDatabase,
        item: DetailTransaksiDatabase
    ) {
        val sisaRetur = item.jumlah - item.jumlahRetur
        if (sisaRetur <= 0) {
            Toast.makeText(
                this,
                "Barang ini sudah diretur seluruhnya.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val inputJumlah = EditText(this).apply {
            hint = "Jumlah retur (maks. $sisaRetur)"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            isSingleLine = true
        }

        val pilihanKondisi = RadioGroup(this).apply {
            orientation = RadioGroup.VERTICAL
            addView(RadioButton(this@MainActivity).apply {
                text = "Layak jual — stok dikembalikan"
                id = View.generateViewId()
                isChecked = true
            })
            addView(RadioButton(this@MainActivity).apply {
                text = "Rusak — tidak masuk stok"
                id = View.generateViewId()
            })
        }

        val inputAlasan = EditText(this).apply {
            hint = "Alasan retur (opsional)"
            isSingleLine = false
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }

        val konten = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), 0)

            addView(TextView(this@MainActivity).apply {
                text = "${item.namaProduk}\n" +
                    "Harga jual historis: ${rupiah.format(item.hargaJual)}\n" +
                    "Sudah diretur: ${item.jumlahRetur}\n" +
                    "Sisa dapat diretur: $sisaRetur"
                textSize = 14f
                setPadding(0, dp(8), 0, dp(12))
            })

            addView(inputJumlah)
            addView(pilihanKondisi)
            addView(inputAlasan)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(terjemahUi("Retur Barang"))
            .setView(konten)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Proses Retur", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val jumlah = inputJumlah.text.toString().trim().toIntOrNull()

                if (jumlah == null || jumlah <= 0) {
                    inputJumlah.error = "Masukkan jumlah retur"
                    return@setOnClickListener
                }

                if (jumlah > sisaRetur) {
                    inputJumlah.error = "Maksimal retur: $sisaRetur"
                    return@setOnClickListener
                }

                val radioDipilih = pilihanKondisi.checkedRadioButtonId
                val radio = pilihanKondisi.findViewById<RadioButton>(radioDipilih)
                val kondisi = if (
                    radio?.text?.toString()?.startsWith("Layak jual") == true
                ) {
                    "LAYAK_JUAL"
                } else {
                    "RUSAK"
                }

                try {
                    val refund = database.prosesReturTransaksi(
                        transaksiId = transaksi.id,
                        detailId = item.id,
                        jumlah = jumlah,
                        kondisiBarang = kondisi,
                        alasan = inputAlasan.text.toString(),
                        refundDibayar = true
                    )

                    Toast.makeText(
                        this,
                        "Retur berhasil. Refund ${rupiah.format(refund)}",
                        Toast.LENGTH_LONG
                    ).show()

                    dialog.dismiss()
                    tampilkanDetailTransaksi(
                        database.ambilSemuaTransaksi()
                            .first { it.id == transaksi.id }
                    )
                } catch (e: Exception) {
                    Toast.makeText(
                        this,
                        "Retur gagal: ${e.message ?: "Kesalahan tidak diketahui"}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        dialog.show()
    }

    private fun salinSnapshotKe(
        snapshot: File,
        folder: File,
        namaFile: String
    ): File {
        if (!folder.exists() && !folder.mkdirs()) {
            throw Exception("Gagal membuat folder ${folder.absolutePath}")
        }

        val tujuan = File(folder, namaFile)
        if (tujuan.exists()) {
            throw Exception("File sudah ada: ${tujuan.name}")
        }

        val sementara = File(folder, ".$namaFile.tmp")

        try {
            snapshot.inputStream().use { input ->
                sementara.outputStream().use { output ->
                    input.copyTo(output)
                    output.flush()
                }
            }

            if (!sementara.renameTo(tujuan)) {
                throw Exception("Gagal menyelesaikan ${tujuan.name}")
            }
        } catch (e: Exception) {
            sementara.delete()
            throw e
        }

        return tujuan
    }

    private fun buatBackupDatabase() {
        val inputPassword = buatInputPasswordBackup("Password backup")
        val inputKonfirmasi = buatInputPasswordBackup("Ulangi password backup")
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(TextView(this@MainActivity).apply {
                text = "Backup akan dienkripsi. Password ini terpisah dari password login. " +
                    "Jika password backup lupa, backup tidak bisa dipulihkan."
                setPadding(0, 0, 0, dp(8))
            })
            addView(inputPassword)
            addView(inputKonfirmasi)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(terjemahUi("Backup Terenkripsi"))
            .setView(layout)
            .setPositiveButton("BUAT BACKUP", null)
            .setNegativeButton("BATAL", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val passwordBytes = BackupCrypto.passwordBytesForBackup(
                        inputPassword.text,
                        inputKonfirmasi.text
                    )
                    dialog.dismiss()
                    buatBackupTerenkripsi(passwordBytes)
                } catch (e: Exception) {
                    Toast.makeText(
                        this,
                        e.message ?: "Password backup tidak valid.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
        dialog.show()
    }

    private fun buatBackupTerenkripsi(passwordBytes: ByteArray) {
        val proses = tampilkanDialogProses("Menyiapkan backup terenkripsi...")

        Thread {
            val sumber = getDatabasePath("kasir.db")
            val waktu = System.currentTimeMillis()
            val snapshot = File(cacheDir, "backup-snapshot-$waktu.db")
            val terenkripsi = File(cacheDir, "backup-terenkripsi-$waktu.kasirbak")
            val verifikasi = File(cacheDir, "backup-verifikasi-$waktu.db")

            try {
                if (!sumber.exists() || sumber.length() == 0L) {
                    throw Exception("Database aktif tidak ditemukan atau kosong.")
                }

                perbaruiDialogProses(proses, "Membuat snapshot database...")
                val pathAman = snapshot.absolutePath.replace("'", "''")
                database.writableDatabase.execSQL("VACUUM INTO '$pathAman'")

                if (!snapshot.exists() || snapshot.length() == 0L) {
                    throw Exception("Snapshot database gagal dibuat.")
                }

                perbaruiDialogProses(proses, "Memvalidasi snapshot database...")
                validasiDatabasePulihan(snapshot, harusVersiTerbaru = true)

                perbaruiDialogProses(proses, "Mengenkripsi backup...")
                snapshot.inputStream().use { input ->
                    terenkripsi.outputStream().use { output ->
                        BackupCrypto.encrypt(input, snapshot.length(), output, passwordBytes)
                    }
                }

                perbaruiDialogProses(proses, "Memverifikasi backup terenkripsi...")
                terenkripsi.inputStream().use { input ->
                    verifikasi.outputStream().use { output ->
                        BackupCrypto.decrypt(input, output, passwordBytes, terenkripsi.length())
                    }
                }
                validasiDatabasePulihan(verifikasi, harusVersiTerbaru = true)
                if (sha256File(snapshot) != sha256File(verifikasi)) {
                    throw Exception("Verifikasi backup terenkripsi tidak cocok.")
                }

                val hash = sha256File(terenkripsi)
                val waktuFile = java.text.SimpleDateFormat(
                    "yyyyMMdd-HHmmss-SSS",
                    Locale.US
                ).format(java.util.Date())
                val namaFile = "kasir-$waktuFile.kasirbak"

                snapshot.delete()
                verifikasi.delete()

                jalankanDiUiJikaAktif {
                    tutupDialogProses(proses)
                    try {
                        fileBackupTertunda = terenkripsi
                        hashBackupTertunda = hash
                        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "application/octet-stream"
                            putExtra(Intent.EXTRA_TITLE, namaFile)
                        }
                        startActivityForResult(intent, 904)
                    } catch (e: Exception) {
                        fileBackupTertunda = null
                        hashBackupTertunda = null
                        terenkripsi.delete()
                        Toast.makeText(
                            this,
                            "Gagal membuka penyimpanan backup: ${e.message}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            } catch (e: Exception) {
                snapshot.delete()
                terenkripsi.delete()
                verifikasi.delete()
                jalankanDiUiJikaAktif {
                    tutupDialogProses(proses)
                    Toast.makeText(
                        this,
                        "Backup gagal: ${e.javaClass.simpleName}: ${e.message ?: "Tidak ada detail error"}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } finally {
                passwordBytes.fill(0)
            }
        }.start()
    }

    private fun pilihFileDatabase() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivityForResult(intent, 903)
        } catch (e: Exception) {
            Toast.makeText(
                this,
                "Gagal membuka pemilih file: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun siapkanPemulihanDariUri(uri: Uri) {
        val proses = tampilkanDialogProses("Membaca file backup...")
        Thread {
            val fileInput = File(cacheDir, "restore-input-${System.currentTimeMillis()}.bin")
            try {
                contentResolver.openInputStream(uri)?.use { input ->
                    salinStreamKeFile(input, fileInput, BackupCrypto.MAX_ENCRYPTED_BYTES)
                } ?: throw Exception("File tidak dapat dibaca.")

                val prefix = ByteArray(16)
                var terbaca = 0
                fileInput.inputStream().use { input ->
                    while (terbaca < prefix.size) {
                        val hasil = input.read(prefix, terbaca, prefix.size - terbaca)
                        if (hasil < 0) break
                        terbaca += hasil
                    }
                }

                when (BackupCrypto.detectType(prefix.copyOf(terbaca))) {
                    BackupCrypto.BackupType.ENCRYPTED -> {
                        fileInput.inputStream().use { input ->
                            BackupCrypto.readAndValidateHeader(input, fileInput.length())
                        }
                        jalankanDiUiJikaAktif {
                            tutupDialogProses(proses)
                            tampilkanDialogPasswordRestore(fileInput)
                        }
                    }
                    BackupCrypto.BackupType.LEGACY_SQLITE -> {
                        jalankanDiUiJikaAktif {
                            tutupDialogProses(proses)
                            tampilkanPeringatanBackupLegacy(fileInput)
                        }
                    }
                }
            } catch (e: Exception) {
                fileInput.delete()
                jalankanDiUiJikaAktif {
                    tutupDialogProses(proses)
                    Toast.makeText(
                        this,
                        "Pemulihan gagal: ${e.message ?: e.javaClass.simpleName}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    private fun tampilkanDialogPasswordRestore(fileInput: File) {
        val inputPassword = buatInputPasswordBackup("Password backup")
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            addView(TextView(this@MainActivity).apply {
                text = "Masukkan password backup terenkripsi. Password login tidak dipakai otomatis."
                setPadding(0, 0, 0, dp(8))
            })
            addView(inputPassword)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(terjemahUi("Pulihkan Backup Terenkripsi"))
            .setView(layout)
            .setPositiveButton("PULIHKAN", null)
            .setNegativeButton("BATAL") { _, _ -> fileInput.delete() }
            .setOnCancelListener { fileInput.delete() }
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val passwordBytes = BackupCrypto.passwordBytesForRestore(inputPassword.text)
                    dialog.dismiss()
                    val proses = tampilkanDialogProses("Memulihkan database...")
                    Thread {
                        try {
                            pulihkanDatabaseDariFile(fileInput, true, passwordBytes, proses)
                        } finally {
                            tutupDialogProses(proses)
                        }
                    }.start()
                } catch (e: Exception) {
                    Toast.makeText(
                        this,
                        e.message ?: "Password backup tidak valid.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
        dialog.show()
    }

    private fun tampilkanPeringatanBackupLegacy(fileInput: File) {
        AlertDialog.Builder(this)
            .setTitle(terjemahUi("Backup Lama Tidak Terenkripsi"))
            .setMessage(
                "File ini adalah backup SQLite lama yang tidak terenkripsi. " +
                    "Siapa pun yang memiliki file ini dapat membaca data kasir. " +
                    "Lanjutkan pemulihan?"
            )
            .setPositiveButton("LANJUTKAN") { _, _ ->
                val proses = tampilkanDialogProses("Memulihkan database...")
                Thread {
                    try {
                        pulihkanDatabaseDariFile(fileInput, false, null, proses)
                    } finally {
                        tutupDialogProses(proses)
                    }
                }.start()
            }
            .setNegativeButton("BATAL") { _, _ -> fileInput.delete() }
            .setOnCancelListener { fileInput.delete() }
            .show()
    }

    private fun validasiDatabasePulihan(
        file: File,
        harusVersiTerbaru: Boolean = false
    ) {
        if (!file.isFile || file.length() <= 0L) {
            throw Exception("File database tidak ditemukan atau kosong.")
        }

        val db = android.database.sqlite.SQLiteDatabase.openDatabase(
            file.absolutePath,
            null,
            android.database.sqlite.SQLiteDatabase.OPEN_READONLY
        )

        try {
            db.rawQuery("PRAGMA integrity_check", null).use { cursor ->
                if (!cursor.moveToFirst() || cursor.getString(0) != "ok") {
                    throw Exception("Integritas database tidak valid.")
                }
            }

            val versiBackup = db.rawQuery("PRAGMA user_version", null).use { cursor ->
                if (!cursor.moveToFirst()) {
                    throw Exception("Versi database tidak dapat dibaca.")
                }
                cursor.getInt(0)
            }

            if (
                versiBackup < 6 ||
                versiBackup > DatabaseHelper.DATABASE_VERSION ||
                (harusVersiTerbaru &&
                    versiBackup != DatabaseHelper.DATABASE_VERSION)
            ) {
                throw Exception(
                    "Versi backup tidak didukung. " +
                    "Versi aplikasi: ${DatabaseHelper.DATABASE_VERSION}, " +
                    "versi backup: $versiBackup."
                )
            }

            val kolomWajib = mutableMapOf(
                "produk" to setOf(
                    "id", "kode", "nama", "kategori",
                    "harga_modal", "harga_jual", "stok"
                ),
                "satuan_produk" to setOf(
                    "id", "produk_id", "nama_satuan",
                    "konversi_ke_dasar", "harga_jual", "is_default"
                ),
                "transaksi" to setOf(
                    "id", "nomor", "tanggal", "total",
                    "bayar", "kembalian", "status"
                ),
                "detail_transaksi" to setOf(
                    "id", "transaksi_id", "produk_id", "nama_produk",
                    "harga_modal", "harga_jual", "jumlah", "subtotal",
                    "keuntungan", "jumlah_retur"
                ),
                "mutasi_stok" to setOf(
                    "id", "produk_id", "tanggal", "jenis",
                    "jumlah", "keterangan", "transaksi_id"
                ),
                "retur_transaksi" to setOf(
                    "id", "transaksi_id", "detail_id", "tanggal",
                    "jumlah", "alasan", "total_refund"
                ),
                "hari_operasional" to setOf(
                    "id", "tanggal_mulai", "tanggal_selesai", "status"
                )
            )

            // Kolom yang ditambahkan melalui migrasi versi 4.
            kolomWajib["satuan_produk"] =
                kolomWajib.getValue("satuan_produk") + setOf("stok")

            // Kolom snapshot satuan tersedia sejak versi 3.
            kolomWajib["detail_transaksi"] =
                kolomWajib.getValue("detail_transaksi") + setOf(
                    "nama_satuan", "faktor_konversi", "jumlah_dasar"
                )

            // Relasi satuan transaksi dan mutasi tersedia sejak versi 5.
            kolomWajib["detail_transaksi"] =
                kolomWajib.getValue("detail_transaksi") + setOf("satuan_id")
            kolomWajib["mutasi_stok"] =
                kolomWajib.getValue("mutasi_stok") + setOf("satuan_id")

            // Kolom operasional tersedia sejak versi 6.
            kolomWajib["transaksi"] =
                kolomWajib.getValue("transaksi") + setOf("hari_operasional_id")

            if (versiBackup >= 7) {
                kolomWajib["transaksi"] =
                    kolomWajib.getValue("transaksi") + setOf("diskon")
            }

            if (versiBackup >= 8) {
                kolomWajib["mutasi_stok"] =
                    kolomWajib.getValue("mutasi_stok") + setOf(
                        "nama_produk", "nama_satuan"
                    )
                kolomWajib["retur_transaksi"] =
                    kolomWajib.getValue("retur_transaksi") + setOf(
                        "kondisi_barang", "refund_dibayar"
                    )
            }

            val ditemukan = mutableSetOf<String>()
            db.rawQuery(
                "SELECT name FROM sqlite_master WHERE type='table'",
                null
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    ditemukan.add(cursor.getString(0))
                }
            }

            val tabelKurang = kolomWajib.keys - ditemukan
            if (tabelKurang.isNotEmpty()) {
                throw Exception(
                    "Tabel database tidak lengkap: ${tabelKurang.joinToString()}"
                )
            }

            for ((tabel, kolomDiharapkan) in kolomWajib) {
                val kolomDitemukan = mutableSetOf<String>()

                db.rawQuery("PRAGMA table_info($tabel)", null).use { cursor ->
                    while (cursor.moveToNext()) {
                        kolomDitemukan.add(cursor.getString(1))
                    }
                }

                val kolomKurang = kolomDiharapkan - kolomDitemukan
                if (kolomKurang.isNotEmpty()) {
                    throw Exception(
                        "Kolom tabel $tabel tidak lengkap: " +
                        kolomKurang.joinToString()
                    )
                }
            }

            if (harusVersiTerbaru) {
                var indeksUnik = false
                var indeksPartial = false

                db.rawQuery(
                    "PRAGMA index_list(satuan_produk)",
                    null
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        if (cursor.getString(1) == "idx_satuan_satu_default") {
                            indeksUnik = cursor.getInt(2) == 1
                            indeksPartial = cursor.columnCount > 4 &&
                                cursor.getInt(4) == 1
                            break
                        }
                    }
                }

                if (!indeksUnik || !indeksPartial) {
                    throw Exception(
                        "Indeks satuan default tidak valid atau tidak unik."
                    )
                }

                val kolomIndeks = mutableListOf<String>()
                db.rawQuery(
                    "PRAGMA index_info(idx_satuan_satu_default)",
                    null
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        kolomIndeks.add(cursor.getString(2))
                    }
                }

                if (kolomIndeks != listOf("produk_id")) {
                    throw Exception(
                        "Kolom indeks satuan default tidak sesuai."
                    )
                }

                val sqlIndeks = db.rawQuery(
                    """
                    SELECT sql FROM sqlite_master
                    WHERE type = 'index'
                    AND name = 'idx_satuan_satu_default'
                    """.trimIndent(),
                    null
                ).use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }

                val kondisiIndeks = sqlIndeks
                    ?.substringAfter("WHERE", "")
                    ?.filterNot { it.isWhitespace() || it == '(' || it == ')' }
                    ?.lowercase()

                if (kondisiIndeks != "is_default=1") {
                    throw Exception(
                        "Kondisi indeks satuan default tidak sesuai."
                    )
                }
            }
        } finally {
            db.close()
        }
    }

    private fun hapusFileSampinganDatabase(file: File) {
        File(file.absolutePath + "-wal").delete()
        File(file.absolutePath + "-shm").delete()
        File(file.absolutePath + "-journal").delete()
    }

    private fun tulisJurnalPemulihan(fileLama: File, fileBaru: File) {
        val folderDatabase = getDatabasePath("kasir.db").parentFile
            ?: throw IllegalStateException("Folder database tidak ditemukan.")

        if (fileLama.parentFile?.canonicalFile != folderDatabase.canonicalFile ||
            fileBaru.parentFile?.canonicalFile != folderDatabase.canonicalFile
        ) {
            throw Exception("Lokasi file recovery tidak valid.")
        }

        val jurnal = File(folderDatabase, "kasir-restore-recovery.txt")
        val sementara = File(folderDatabase, "kasir-restore-recovery.tmp")

        if (jurnal.exists()) {
            throw Exception("Jurnal recovery sebelumnya masih ada.")
        }

        if (sementara.exists() && !sementara.delete()) {
            throw Exception("File sementara jurnal recovery gagal dibersihkan.")
        }

        val properti = java.util.Properties().apply {
            setProperty("file_lama", fileLama.name)
            setProperty("file_baru", fileBaru.name)
        }

        try {
            java.io.FileOutputStream(sementara).use { output ->
                properti.store(output, "Kasir Universal restore recovery")
                output.flush()
                output.fd.sync()
            }

            if (!sementara.renameTo(jurnal)) {
                throw Exception("Jurnal recovery gagal dipasang.")
            }
        } catch (e: Exception) {
            sementara.delete()
            throw e
        }
    }

    private fun pulihkanDatabaseJikaTerputus() {
        val folderDatabase = getDatabasePath("kasir.db").parentFile
            ?: throw IllegalStateException("Folder database tidak ditemukan.")

        val jurnal = File(folderDatabase, "kasir-restore-recovery.txt")
        if (!jurnal.exists()) return

        val properti = java.util.Properties()
        jurnal.inputStream().use { properti.load(it) }

        val namaLama = properti.getProperty("file_lama")
            ?: throw Exception("Jurnal recovery tidak memiliki file database lama.")

        val namaBaru = properti.getProperty("file_baru")
            ?: throw Exception("Jurnal recovery tidak memiliki file database baru.")

        fun fileAman(nama: String): File {
            if (
                nama.isBlank() ||
                nama.contains("/") ||
                nama.contains("\\") ||
                nama == "." ||
                nama == ".."
            ) {
                throw Exception("Nama file dalam jurnal recovery tidak aman.")
            }
            return File(folderDatabase, nama)
        }

        val databaseAktif = getDatabasePath("kasir.db")
        val fileLama = fileAman(namaLama)
        val fileBaru = fileAman(namaBaru)

        val databaseAktifValid = try {
            validasiDatabasePulihan(databaseAktif, harusVersiTerbaru = true)
            true
        } catch (_: Exception) {
            false
        }

        if (databaseAktifValid) {
            jurnal.delete()
            fileBaru.delete()
            return
        }

        if (!fileLama.exists()) {
            throw Exception(
                "Database aktif tidak valid dan cadangan pemulihan tidak ditemukan. " +
                "Jurnal recovery dipertahankan agar data tidak tertimpa."
            )
        }

        validasiDatabasePulihan(fileLama, harusVersiTerbaru = true)

        databaseAktif.delete()
        hapusFileSampinganDatabase(databaseAktif)

        if (!fileLama.renameTo(databaseAktif)) {
            throw Exception(
                "Database lama valid, tetapi gagal dikembalikan. Jurnal recovery dipertahankan."
            )
        }

        validasiDatabasePulihan(databaseAktif, harusVersiTerbaru = true)
        jurnal.delete()
        fileBaru.delete()
    }

    private fun pulihkanDatabaseDariFile(
        fileSumber: File,
        terenkripsi: Boolean,
        passwordBytes: ByteArray?,
        proses: Pair<AlertDialog, TextView>
    ) {
        val waktu = java.text.SimpleDateFormat(
            "yyyyMMdd-HHmmss-SSS",
            Locale.US
        ).format(java.util.Date())

        val databaseAktif = getDatabasePath("kasir.db")
        val folderDatabase = databaseAktif.parentFile
            ?: throw IllegalStateException("Folder database tidak ditemukan.")

        val fileBaru = File(folderDatabase, "kasir.db.restore-new-$waktu")
        val fileLama = File(folderDatabase, "kasir.db.restore-old-$waktu")
        val snapshot = File(cacheDir, "restore-snapshot-$waktu.db")
        val jurnal = File(folderDatabase, "kasir-restore-recovery.txt")

        var helperDitutup = false
        var helperBaru: DatabaseHelper? = null
        var databaseBaruTervalidasi = false

        try {
            if (terenkripsi) {
                perbaruiDialogProses(proses, "Mendekripsi backup...")
                val bytes = passwordBytes ?: throw BackupCryptoException("Password backup tidak tersedia.")
                fileSumber.inputStream().use { input ->
                    fileBaru.outputStream().use { output ->
                        BackupCrypto.decrypt(input, output, bytes, fileSumber.length())
                    }
                }
            } else {
                perbaruiDialogProses(proses, "Menyiapkan backup lama...")
                fileSumber.inputStream().use { input ->
                    salinStreamKeFile(input, fileBaru, BackupCrypto.MAX_PLAINTEXT_BYTES)
                }
            }

            if (!fileBaru.exists() || fileBaru.length() == 0L) {
                throw Exception("File backup kosong.")
            }

            perbaruiDialogProses(proses, "Memvalidasi database pulihan...")
            validasiDatabasePulihan(fileBaru)

            perbaruiDialogProses(proses, "Membuat cadangan pengaman database aktif...")
            database.close()
            helperDitutup = true

            val dbLama = android.database.sqlite.SQLiteDatabase.openDatabase(
                databaseAktif.absolutePath,
                null,
                android.database.sqlite.SQLiteDatabase.OPEN_READWRITE
            )

            try {
                val pathAman = snapshot.absolutePath.replace("'", "''")
                dbLama.execSQL("VACUUM INTO '$pathAman'")
            } finally {
                dbLama.close()
            }

            if (!snapshot.exists() || snapshot.length() == 0L) {
                throw Exception("Backup pengaman database gagal dibuat.")
            }

            val akar = folderPenyimpananAplikasi()

            salinSnapshotKe(
                snapshot,
                File(akar, "Backup"),
                "kasir-sebelum-pulihkan-$waktu.db"
            )

            perbaruiDialogProses(proses, "Mengganti database aktif...")
            tulisJurnalPemulihan(fileLama, fileBaru)

            if (!databaseAktif.renameTo(fileLama)) {
                throw Exception("Database lama gagal diamankan.")
            }

            hapusFileSampinganDatabase(databaseAktif)

            if (!fileBaru.renameTo(databaseAktif)) {
                throw Exception("Database baru gagal dipasang.")
            }

            val helper = DatabaseHelper(this)
            helperBaru = helper
            helper.writableDatabase
            database = helper

            perbaruiDialogProses(proses, "Memvalidasi database hasil pulihan...")
            validasiDatabasePulihan(
                databaseAktif,
                harusVersiTerbaru = true
            )

            databaseBaruTervalidasi = true
            jurnal.delete()

            // File database lama dipertahankan sebagai pengaman rollback.
            jalankanDiUiJikaAktif {
                Toast.makeText(
                    this,
                    "Database berhasil dipulihkan. Akun lokal tetap aman.",
                    Toast.LENGTH_LONG
                ).show()

                tampilkanPengaturan()
            }

        } catch (e: Exception) {
            var pesanRollback: String? = null

            if (helperDitutup && !databaseBaruTervalidasi) {
                try {
                    helperBaru?.close()

                    if (fileLama.exists()) {
                        if (databaseAktif.exists() && !databaseAktif.delete()) {
                            throw Exception("Database pengganti gagal dibersihkan.")
                        }

                        hapusFileSampinganDatabase(databaseAktif)

                        if (!fileLama.renameTo(databaseAktif)) {
                            throw Exception("Database lama gagal dikembalikan.")
                        }
                    }

                    validasiDatabasePulihan(
                        databaseAktif,
                        harusVersiTerbaru = true
                    )

                    val helperPulih = DatabaseHelper(this)
                    helperPulih.writableDatabase
                    database = helperPulih

                    // Jurnal hanya dihapus setelah database lama valid dan terbuka.
                    jurnal.delete()

                } catch (rollback: Exception) {
                    pesanRollback =
                        rollback.message ?: rollback.javaClass.simpleName
                }
            }

            val pesan = when {
                databaseBaruTervalidasi ->
                    "Database berhasil dipulihkan, tetapi tampilan gagal diperbarui: " +
                    (e.message ?: e.javaClass.simpleName)

                pesanRollback != null ->
                    "PEMULIHAN GAGAL DAN ROLLBACK BERMASALAH: $pesanRollback"

                else ->
                    "Pemulihan gagal: ${e.message ?: e.javaClass.simpleName}"
            }

            jalankanDiUiJikaAktif {
                Toast.makeText(this, pesan, Toast.LENGTH_LONG).show()
            }

        } finally {
            fileBaru.delete()
            snapshot.delete()
            fileSumber.delete()
            passwordBytes?.fill(0)
        }
    }

    private fun tampilkanPengaturan() {
        konten.removeAllViews()
        judul("PENGATURAN", "Atur operasional Kasir Universal")

        konten.addView(Button(this).apply {
            text = "← KEMBALI KE DASHBOARD"
            isAllCaps = false
            setOnClickListener {
                bukaHalaman("Dashboard")
            }
        })

        konten.addView(TextView(this).apply {
            text = "TAMPILAN APLIKASI"
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(warnaTeks)
            setPadding(0, dp(18), 0, dp(8))
        })

        konten.addView(Button(this).apply {
            text = if (temaGelap) "GUNAKAN LIGHT MODE" else "GUNAKAN FOREST MODE"
            isAllCaps = false
            setOnClickListener {
                penyimpanan.edit().putBoolean("tema_gelap", !temaGelap).apply()
                buatKerangka()
                bukaHalaman("Pengaturan", false)
            }
        })

        konten.addView(Button(this).apply {
            text = if (bahasaInggris) "LANGUAGE: ENGLISH" else "BAHASA: INDONESIA"
            isAllCaps = false
            setOnClickListener {
                val pilihan = arrayOf("Bahasa Indonesia", "English")
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(terjemahUi("Bahasa / Language"))
                    .setSingleChoiceItems(pilihan, if (bahasaInggris) 1 else 0) { dialog, posisi ->
                        penyimpanan.edit()
                            .putString("bahasa_aplikasi", if (posisi == 1) "en" else "id")
                            .apply()
                        dialog.dismiss()
                        buatKerangka()
                        bukaHalaman("Pengaturan", false)
                    }
                    .setNegativeButton("BATAL", null)
                    .show()
            }
        })

        konten.addView(TextView(this).apply {
            text = "PRINTER STRUK"
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(warnaTeks)
            setPadding(0, dp(20), 0, dp(8))
        })

        val alamatPrinterStruk = penyimpanan.getString("printer_bluetooth_struk", null)
        val namaPrinterStruk = if (alamatPrinterStruk.isNullOrBlank()) {
            "Belum ada printer yang dipilih"
        } else {
            try {
                val adapter = adapterBluetooth()
                val perangkat = if (android.os.Build.VERSION.SDK_INT < 31 ||
                    checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                ) adapter?.bondedDevices?.firstOrNull { it.address == alamatPrinterStruk } else null
                perangkat?.let { "${it.name ?: "Printer Bluetooth"} (${it.address})" }
                    ?: "Printer tersimpan: $alamatPrinterStruk (periksa pairing Bluetooth)"
            } catch (_: Exception) {
                "Printer tersimpan: $alamatPrinterStruk"
            }
        }

        konten.addView(TextView(this).apply {
            text = namaPrinterStruk
            textSize = 14f
            setTextColor(warnaSekunder)
            setPadding(0, dp(4), 0, dp(8))
        })

        konten.addView(Button(this).apply {
            text = "PILIH / GANTI PRINTER STRUK"
            isAllCaps = false
            setOnClickListener { pilihPrinterStrukUntukPengaturan() }
        })

        konten.addView(Button(this).apply {
            text = "HAPUS PRINTER TERSIMPAN"
            isAllCaps = false
            isEnabled = !alamatPrinterStruk.isNullOrBlank()
            setOnClickListener {
                penyimpanan.edit().remove("printer_bluetooth_struk").apply()
                Toast.makeText(this@MainActivity, "Pilihan printer struk dihapus", Toast.LENGTH_SHORT).show()
                tampilkanPengaturan()
            }
        })

        konten.addView(TextView(this).apply {
            text = "Pastikan printer sudah dipasangkan melalui Pengaturan Bluetooth Android."
            textSize = 13f
            setTextColor(warnaSekunder)
            setPadding(0, dp(4), 0, dp(8))
        })

        konten.addView(TextView(this).apply {
            text = "AKUN PEMILIK"
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(if (temaGelap) warnaTeks else Color.BLACK)
            setPadding(0, dp(18), 0, dp(8))
        })

        konten.addView(TextView(this).apply {
            text = "Username saat ini: ${akunLokal.ambilUsername()}"
            textSize = 14f
            setTextColor(if (temaGelap) warnaSekunder else Color.DKGRAY)
            setPadding(0, dp(4), 0, dp(8))
        })

        konten.addView(Button(this).apply {
            text = "GANTI USERNAME"
            setOnClickListener { dialogGantiUsername() }
        })

        konten.addView(Button(this).apply {
            text = "GANTI PASSWORD"
            setOnClickListener { dialogGantiPassword() }
        })

        konten.addView(Button(this).apply {
            text = "GANTI NAMA TOKO"
            setOnClickListener { dialogGantiNamaToko() }
        })

        konten.addView(Button(this).apply {
            text = "GANTI NOMOR TELEPON TOKO"
            setOnClickListener { dialogGantiNomorTeleponToko() }
        })

        val loginAktif = penyimpanan.getBoolean("login_aktif", true)

        konten.addView(Button(this).apply {
            text = if (loginAktif) "NONAKTIFKAN LOGIN" else "AKTIFKAN LOGIN"
            setOnClickListener {
                val judulDialog = if (loginAktif) {
                    "Nonaktifkan Login?"
                } else {
                    "Aktifkan Login?"
                }

                val pesanDialog = if (loginAktif) {
                    "Aplikasi akan langsung masuk ke Kasir saat dibuka. " +
                    "Username dan password tetap tersimpan."
                } else {
                    "Aplikasi akan meminta login setelah logout. " +
                    "Setelah login berhasil, sesi tetap aktif saat aplikasi dibuka lagi."
                }

                AlertDialog.Builder(this@MainActivity)
                    .setTitle(judulDialog)
                    .setMessage(pesanDialog)
                    .setPositiveButton("YA, LANJUTKAN") { _, _ ->
                        penyimpanan.edit()
                            .putBoolean("login_aktif", !loginAktif)
                            .putBoolean("sesi_login_aktif", loginAktif)
                            .apply()

                        Toast.makeText(
                            this@MainActivity,
                            if (loginAktif) "Login berhasil dinonaktifkan"
                            else "Login berhasil diaktifkan",
                            Toast.LENGTH_SHORT
                        ).show()

                        tampilkanPengaturan()
                    }
                    .setNegativeButton("BATAL", null)
                    .show()
            }
        })

        if (loginAktif) {
            konten.addView(Button(this).apply {
                text = "LOGOUT"
                setOnClickListener { konfirmasiLogout() }
            })
        }


        konten.addView(TextView(this).apply {
            text = "DATA DAN CADANGAN"
            textSize = 16f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(if (temaGelap) warnaTeks else Color.BLACK)
            setPadding(0, dp(20), 0, dp(8))
        })

        konten.addView(Button(this).apply {
            text = "BACKUP DATABASE SEKARANG"
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(terjemahUi("Backup Database"))
                    .setMessage(
                        "Buat backup database terenkripsi (.kasirbak). " +
                            "Password backup terpisah dari password login dan tidak bisa dipulihkan jika lupa."
                    )
                    .setPositiveButton("BACKUP SEKARANG") { _, _ ->
                        buatBackupDatabase()
                    }
                    .setNegativeButton("BATAL", null)
                    .show()
            }
        })

        konten.addView(Button(this).apply {
            text = "PULIHKAN DATABASE"
            setOnClickListener {
                AlertDialog.Builder(this@MainActivity)
                    .setTitle(terjemahUi("Pulihkan Database"))
                    .setMessage(
                        "Pilih file backup terenkripsi (.kasirbak) atau backup lama (.db). " +
                        "Database aktif akan dicadangkan terlebih dahulu."
                    )
                    .setPositiveButton("PILIH FILE") { _, _ ->
                        pilihFileDatabase()
                    }
                    .setNegativeButton("BATAL", null)
                    .show()
            }
        })


        val jam = penyimpanan.getInt("jam_reset_operasional", 0)
        val menit = penyimpanan.getInt("menit_reset_operasional", 0)

        val formatJam = String.format(
            Locale("id", "ID"), "%02d:%02d", jam, menit
        )

        konten.addView(TextView(this).apply {
            text = "JAM PERGANTIAN HARI OPERASIONAL"
            textSize = 15f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(if (temaGelap) warnaTeks else Color.BLACK)
            setPadding(0, dp(20), 0, dp(8))
        })

        val teksJam = TextView(this).apply {
            text = "Jam reset saat ini: $formatJam"
            textSize = 20f
            setTextColor(warnaUtama)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(12))
        }
        konten.addView(teksJam)

        konten.addView(Button(this).apply {
            text = "ATUR JAM RESET"
            setOnClickListener {
                android.app.TimePickerDialog(
                    this@MainActivity,
                    { _, jamBaru, menitBaru ->
                        penyimpanan.edit()
                            .putInt("jam_reset_operasional", jamBaru)
                            .putInt("menit_reset_operasional", menitBaru)
                            .apply()

                        Toast.makeText(
                            this@MainActivity,
                            "Jam operasional disimpan: " +
                                String.format(
                                    Locale("id", "ID"),
                                    "%02d:%02d",
                                    jamBaru,
                                    menitBaru
                                ),
                            Toast.LENGTH_LONG
                        ).show()

                        tampilkanPengaturan()
                    },
                    jam,
                    menit,
                    true
                ).show()
            }
        })

        konten.addView(TextView(this).apply {
            text = "Contoh: jika diatur pukul 04.30, transaksi pukul 03.59 masih masuk hari operasional sebelumnya. Mulai pukul 04.30 dihitung sebagai hari baru."
            textSize = 14f
            setTextColor(if (temaGelap) warnaSekunder else Color.DKGRAY)
            setPadding(0, dp(12), 0, dp(12))
        })

        konten.addView(TextView(this).apply {
            text = "PENTING: Pergantian hari hanya mengubah pengelompokan transaksi. Riwayat dan data transaksi lama tidak dihapus."
            textSize = 14f
            setTextColor(Color.rgb(25, 118, 80))
            setPadding(0, dp(8), 0, dp(16))
        })
        segarkanTemaHalaman()

    }


    private fun dialogGantiNamaToko() {
        val inputNama = EditText(this).apply {
            hint = "Nama toko baru"
            isSingleLine = true
            setText(namaToko)
            setSelection(text.length)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(terjemahUi("GANTI NAMA TOKO"))
            .setMessage(terjemahUi("Masukkan nama toko yang baru."))
            .setView(inputNama)
            .setNegativeButton("BATAL", null)
            .setPositiveButton("SIMPAN", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val namaBaru = inputNama.text.toString().trim()

                if (namaBaru.isBlank()) {
                    inputNama.error = "Nama toko wajib diisi"
                } else {
                    namaToko = namaBaru
                    penyimpanan.edit()
                        .putString("nama_toko", namaToko)
                        .apply()

                    dialog.dismiss()
                    Toast.makeText(
                        this,
                        "Nama toko berhasil diperbarui.",
                        Toast.LENGTH_LONG
                    ).show()
                    tampilkanPengaturan()
                }
            }
        }
        dialog.show()
    }

    private fun dialogGantiNomorTeleponToko() {
        val nomorSaatIni = penyimpanan.getString("nomor_telepon_toko", "") ?: ""

        val inputNomor = EditText(this).apply {
            hint = "Nomor telepon toko (opsional)"
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            isSingleLine = true
            setText(nomorSaatIni)
            setSelection(text.length)
        }

        AlertDialog.Builder(this)
            .setTitle(terjemahUi("NOMOR TELEPON TOKO"))
            .setMessage(terjemahUi("Nomor ini akan dicantumkan pada struk jika diisi. Kosongkan jika tidak ingin menampilkannya."))
            .setView(inputNomor)
            .setNegativeButton("BATAL", null)
            .setPositiveButton("SIMPAN") { _, _ ->
                val nomor = inputNomor.text.toString().trim()
                penyimpanan.edit()
                    .putString("nomor_telepon_toko", nomor)
                    .apply()

                Toast.makeText(
                    this,
                    if (nomor.isEmpty()) "Nomor telepon toko dikosongkan"
                    else "Nomor telepon toko berhasil disimpan",
                    Toast.LENGTH_SHORT
                ).show()

                tampilkanPengaturan()
            }
            .show()
    }

    private fun dialogGantiUsername() {
        val usernameBaru = EditText(this).apply {
            hint = "Username baru"
            isSingleLine = true
        }
        val passwordLama = EditText(this).apply {
            hint = "Password saat ini"
            inputType = 129
        }

        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(usernameBaru)
            addView(passwordLama)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(terjemahUi("GANTI USERNAME"))
            .setView(form)
            .setNegativeButton("BATAL", null)
            .setPositiveButton("SIMPAN", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val user = usernameBaru.text.toString().trim()
                val pass = passwordLama.text.toString()

                when {
                    user.length < 3 ->
                        usernameBaru.error = "Minimal 3 karakter"
                    user == akunLokal.ambilUsername() ->
                        usernameBaru.error = "Gunakan username yang berbeda"
                    !akunLokal.gantiUsername(user, pass) ->
                        passwordLama.error = "Password saat ini salah"
                    else -> {
                        val catatanTerbarui = perbaruiCatatanAkun(user)
                        dialog.dismiss()
                        Toast.makeText(
                            this,
                            if (catatanTerbarui) {
                                "Username berhasil diganti. Catatan akun diperbarui."
                            } else {
                                "Username berhasil diganti, tetapi catatan TXT gagal diperbarui. Periksa folder aplikasi."
                            },
                            Toast.LENGTH_LONG
                        ).show()
                        tampilkanPengaturan()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun dialogGantiPassword() {
        val passwordLama = EditText(this).apply {
            hint = "Password lama"
            inputType = 129
        }
        val passwordBaru = EditText(this).apply {
            hint = "Password baru (minimal 6 karakter)"
            inputType = 129
        }
        val konfirmasi = EditText(this).apply {
            hint = "Ulangi password baru"
            inputType = 129
        }

        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
            addView(passwordLama)
            addView(passwordBaru)
            addView(konfirmasi)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(terjemahUi("GANTI PASSWORD"))
            .setView(form)
            .setNegativeButton("BATAL", null)
            .setPositiveButton("SIMPAN", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val lama = passwordLama.text.toString()
                val baru = passwordBaru.text.toString()
                val ulang = konfirmasi.text.toString()

                when {
                    baru.length < 6 ->
                        passwordBaru.error = "Minimal 6 karakter"
                    baru != ulang ->
                        konfirmasi.error = "Password tidak sama"
                    !akunLokal.gantiPassword(lama, baru) ->
                        passwordLama.error = "Password lama salah"
                    else -> {
                        val catatanTerbarui = perbaruiCatatanAkun(
                            akunLokal.ambilUsername()
                        )
                        dialog.dismiss()
                        Toast.makeText(
                            this,
                            if (catatanTerbarui) {
                                "Password berhasil diganti. Catatan akun diperbarui."
                            } else {
                                "Password berhasil diganti, tetapi catatan TXT gagal diperbarui. Periksa folder aplikasi."
                            },
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun konfirmasiLogout() {
        AlertDialog.Builder(this)
            .setTitle(terjemahUi("LOGOUT"))
            .setMessage(terjemahUi("Keluar dari akun Kasir Universal?"))
            .setNegativeButton("BATAL", null)
            .setPositiveButton("LOGOUT") { _, _ ->
                simpanSesiLogin(false)
                riwayatNavigasi.clear()
                halamanSubAktif = false
                halamanAktif = "Kasir"
                tampilkanLogin()
            }
            .show()
    }

    private data class RingkasanKeuangan(
        val omzetKotor: Long,
        val returKotor: Long,
        val diskonTotal: Long,
        val penjualanBersih: Long,
        val hppBersih: Long,
        val labaBersih: Long,
        val totalRefund: Long,
        val uangMasuk: Long,
        val pembayaranBelumDiinput: Int,
        val barangTerjualBersih: Int
    )

    private fun hitungRingkasanKeuangan(
        transaksi: List<TransaksiDatabase>
    ): RingkasanKeuangan {
        var omzetKotor = 0L
        var returKotor = 0L
        var diskonTotal = 0L
        var penjualanBersih = 0L
        var hppBersih = 0L
        var labaBersih = 0L
        var totalRefund = 0L
        var uangMasuk = 0L
        var pembayaranBelumDiinput = 0
        var barangTerjualBersih = 0

        transaksi.forEach { item ->
            val detail = database.ambilDetailTransaksi(item.id)
            val retur = database.ambilReturTransaksi(item.id)

            omzetKotor += detail.sumOf { it.subtotal }
            diskonTotal += item.diskon +
                retur.sumOf { it.diskonDialokasikan }
            penjualanBersih += item.total
            totalRefund += retur.sumOf { it.totalRefund }

            if (item.bayar > 0) {
                uangMasuk += item.total
            } else {
                pembayaranBelumDiinput++
            }

            detail.forEach { barang ->
                val returBarang = retur.filter { it.detailId == barang.id }
                val jumlahLayakJual = returBarang
                    .filter { it.kondisiBarang == "LAYAK_JUAL" }
                    .sumOf { it.jumlah }

                returBarang.forEach { dataRetur ->
                    returKotor += dataRetur.totalRefund + dataRetur.diskonDialokasikan
                }

                val jumlahMasihTerjual =
                    (barang.jumlah - barang.jumlahRetur).coerceAtLeast(0)
                barangTerjualBersih += jumlahMasihTerjual

                val jumlahMasihMenjadiHpp =
                    (barang.jumlah - jumlahLayakJual).coerceAtLeast(0)
                hppBersih += barang.hargaModal * jumlahMasihMenjadiHpp.toLong()
                labaBersih += barang.keuntungan
            }

            labaBersih -= item.diskon
        }

        return RingkasanKeuangan(
            omzetKotor = omzetKotor,
            returKotor = returKotor,
            diskonTotal = diskonTotal,
            penjualanBersih = penjualanBersih,
            hppBersih = hppBersih,
            labaBersih = labaBersih,
            totalRefund = totalRefund,
            uangMasuk = uangMasuk,
            pembayaranBelumDiinput = pembayaranBelumDiinput,
            barangTerjualBersih = barangTerjualBersih
        )
    }

    private fun tampilkanLaporan() {
        konten.removeAllViews()
        judul("LAPORAN PENJUALAN", "Ringkasan berdasarkan periode operasional")

        val pilihanHari = listOf(1, 2, 3, 7, 30)
        val labelHari = arrayOf(
            "1 Hari", "2 Hari", "3 Hari", "7 Hari", "30 Hari",
            "Mingguan", "Bulanan", "Pilih tanggal manual"
        )

        konten.addView(TextView(this).apply {
            text = "PILIH PERIODE LAPORAN"
            textSize = 14f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(warnaSekunder)
            setPadding(0, dp(12), 0, dp(4))
        })

        val pilihan = Spinner(this)
        pilihan.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            labelHari
        )

        val posisiAwal = when {
            gunakanRentangManual -> 7
            periodeLaporanJenis == "MINGGU" -> 5
            periodeLaporanJenis == "BULAN" -> 6
            else -> pilihanHari.indexOf(periodeLaporanHari)
                .takeIf { it >= 0 } ?: 3
        }
        pilihan.setSelection(posisiAwal)
        konten.addView(pilihan)

        val daftarArsipLaporan = database.ambilSemuaHariOperasional()
        val formatTanggalArsip = java.text.SimpleDateFormat(
            "dd-MM-yyyy",
            java.util.Locale("id", "ID")
        )

        konten.addView(Button(this).apply {
            text = hariOperasionalLaporanId?.let { id ->
                val hari = daftarArsipLaporan.firstOrNull {
                    it.id == id && it.status == "ARSIP"
                }
                if (hari != null) {
                    "ARSIP DIPILIH: " +
                        formatTanggalArsip.format(java.util.Date(hari.tanggalMulai))
                } else {
                    "PILIH ARSIP HARI OPERASIONAL"
                }
            } ?: "PILIH ARSIP HARI OPERASIONAL"

            setOnClickListener {
                tampilkanKalenderArsipRiwayat(
                    daftarArsipLaporan,
                    untukLaporan = true
                )
            }
        })

        if (hariOperasionalLaporanId != null) {
            konten.addView(Button(this).apply {
                text = "KEMBALI KE HARI AKTIF"
                setOnClickListener {
                    hariOperasionalLaporanId = null
                    gunakanRentangManual = false
                    tampilkanLaporan()
                }
            })
        }

        var abaikanCallbackAwalPeriode = true

        pilihan.onItemSelectedListener =
            object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}

                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?,
                    view: View?,
                    position: Int,
                    id: Long
                ) {
                    if (abaikanCallbackAwalPeriode) {
                        abaikanCallbackAwalPeriode = false
                        return
                    }

                    if (position == 7) {
                        if (!gunakanRentangManual) {
                            hariOperasionalLaporanId = null
                            pilihRentangTanggalManual()
                        }
                    } else {
                        val jenisBaru = when (position) {
                            5 -> "MINGGU"
                            6 -> "BULAN"
                            else -> "HARI"
                        }
                        val hariBaru = if (position <= 4) pilihanHari[position]
                            else periodeLaporanHari

                        if (gunakanRentangManual ||
                            jenisBaru != periodeLaporanJenis ||
                            (jenisBaru == "HARI" && hariBaru != periodeLaporanHari) ||
                            hariOperasionalLaporanId != null
                        ) {
                            hariOperasionalLaporanId = null
                            gunakanRentangManual = false
                            periodeLaporanJenis = jenisBaru
                            if (jenisBaru == "HARI") periodeLaporanHari = hariBaru
                            tampilkanLaporan()
                        }
                    }
                }
            }

        val transaksi = ambilTransaksiPeriode()

        val ringkasanKeuangan = hitungRingkasanKeuangan(transaksi)

        val ringkasan = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = latarGradasi(18)
        }

        fun tambahRingkasan(label: String, nilai: String, besar: Boolean = false) {
            ringkasan.addView(TextView(this).apply {
                text = label
                textSize = 13f
                setTextColor(warnaSekunder)
            })
            ringkasan.addView(TextView(this).apply {
                text = nilai
                textSize = if (besar) 24f else 20f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(warnaTeks)
                setPadding(0, dp(2), 0, dp(10))
            })
        }

        tambahRingkasan("JUMLAH TRANSAKSI", transaksi.size.toString(), true)
        tambahRingkasan("OMZET KOTOR", rupiah.format(ringkasanKeuangan.omzetKotor))
        tambahRingkasan("RETUR BARANG (KOTOR)", rupiah.format(ringkasanKeuangan.returKotor))
        tambahRingkasan("DISKON TOTAL", rupiah.format(ringkasanKeuangan.diskonTotal))
        tambahRingkasan("PENJUALAN BERSIH", rupiah.format(ringkasanKeuangan.penjualanBersih), true)
        tambahRingkasan("TOTAL REFUND", rupiah.format(ringkasanKeuangan.totalRefund))
        tambahRingkasan("HPP BERSIH", rupiah.format(ringkasanKeuangan.hppBersih))
        tambahRingkasan("LABA BERSIH", rupiah.format(ringkasanKeuangan.labaBersih), true)
        tambahRingkasan("UANG MASUK TERCATAT", rupiah.format(ringkasanKeuangan.uangMasuk))
        tambahRingkasan(
            "PEMBAYARAN BELUM DIINPUT",
            ringkasanKeuangan.pembayaranBelumDiinput.toString()
        )
        tambahRingkasan(
            "BARANG TERJUAL BERSIH",
            ringkasanKeuangan.barangTerjualBersih.toString()
        )

        konten.addView(ringkasan)

        konten.addView(Button(this).apply {
            text = "EKSPOR / CETAK LAPORAN"
            textSize = 15f
            setOnClickListener { pilihFormatEkspor() }
        })

        konten.addView(Button(this).apply {
            text = "CETAK LAPORAN VIA BLUETOOTH"
            textSize = 15f
            setOnClickListener { pilihPrinterBluetooth() }
        })

        konten.addView(TextView(this).apply {
            text = if (hariOperasionalLaporanId != null) {
                val hari = daftarArsipLaporan.firstOrNull {
                    it.id == hariOperasionalLaporanId
                }
                if (hari != null) {
                    "LAPORAN ARSIP HARI OPERASIONAL " +
                        formatTanggalArsip.format(java.util.Date(hari.tanggalMulai))
                } else {
                    "LAPORAN ARSIP HARI OPERASIONAL"
                }
            } else if (gunakanRentangManual && tanggalMulaiManual != null && tanggalAkhirManual != null) {
                val formatTanggal = java.text.SimpleDateFormat("dd-MM-yyyy", java.util.Locale("id", "ID"))
                val tanggalAkhirTampilan = java.util.Calendar.getInstance().apply {
                    timeInMillis = tanggalAkhirManual!!
                    add(java.util.Calendar.DAY_OF_MONTH, -1)
                }.time
                "TRANSAKSI ${formatTanggal.format(java.util.Date(tanggalMulaiManual!!))} s.d. ${formatTanggal.format(tanggalAkhirTampilan)}"
            } else {
                "TRANSAKSI " + when (periodeLaporanJenis) {
                    "MINGGU" -> "MINGGU BERJALAN"
                    "BULAN" -> "BULAN BERJALAN"
                    else -> "${periodeLaporanHari} HARI TERAKHIR"
                }
            }
            textSize = 17f
            setTypeface(null, android.graphics.Typeface.BOLD)
            setTextColor(warnaTeks)
            setPadding(0, dp(20), 0, dp(10))
        })

        if (transaksi.isEmpty()) {
            konten.addView(TextView(this).apply {
                text = "Belum ada transaksi pada periode ini."
                textSize = 14f
                setTextColor(if (temaGelap) warnaSekunder else Color.GRAY)
                setPadding(dp(12), dp(16), dp(12), dp(16))
            })
            return
        }

        transaksi.forEach { item ->
            val tanggal = java.text.SimpleDateFormat(
                "dd-MM-yyyy HH:mm",
                java.util.Locale("id", "ID")
            ).format(java.util.Date(item.tanggal))

            val retur = database.ambilReturTransaksi(item.id)
            val jumlahRetur = retur.sumOf { it.jumlah }
            val totalRefund = retur.sumOf { it.totalRefund }

            konten.addView(TextView(this).apply {
                text = "${item.nomor}\n$tanggal\n" +
                    (if (item.diskon > 0) "Diskon: ${rupiah.format(item.diskon)}\n" else "") +
                    "Total: ${rupiah.format(item.total)}\n" +
                    (if (jumlahRetur > 0) {
                        "RETUR: $jumlahRetur unit\n" +
                        "Refund: ${rupiah.format(totalRefund)}\n"
                    } else "") +
                    (if (item.bayar == 0L) {
                        "PEMBAYARAN: TIDAK DIINPUT"
                    } else {
                        "Bayar: ${rupiah.format(item.bayar)}\n" +
                        "Kembalian: ${rupiah.format(item.kembalian)}"
                    })
                textSize = 14f
                setTextColor(warnaTeks)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                background = latarGradasi(16)
                isClickable = true
                setOnClickListener { tampilkanDetailTransaksi(item) }
            })
        }
    }

    private fun tampilkanPlaceholder(
        ikon: String,
        judulHalaman: String,
        deskripsi: String
    ) {
        judul(judulHalaman, "Segera hadir")

        val area = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(60), dp(12), dp(60))
        }

        area.addView(TextView(this).apply {
            text = ikon
            textSize = 48f
            gravity = Gravity.CENTER
        })

        area.addView(TextView(this).apply {
            text = judulHalaman
            textSize = 20f
            setTextColor(if (temaGelap) warnaTeks else Color.BLACK)
            setTypeface(null, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
        })

        area.addView(TextView(this).apply {
            text = deskripsi
            textSize = 14f
            setTextColor(if (temaGelap) warnaSekunder else Color.GRAY)
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        })

        konten.addView(area)
    }

    private fun tampilkanDashboard() {
        konten.removeAllViews()
        judul("KASIR UNIVERSAL", "MENU UTAMA")

        val menu = listOf(
            Triple("🛒", "KASIR", "Transaksi, riwayat, dan retur") to "Kasir",
            Triple("📦", "DATABASE", "Produk, satuan, dan persediaan") to "Produk",
            Triple("💰", "MANAJEMEN", "Keuangan dan laporan usaha") to "Manajemen",
            Triple("⚙️", "PENGATURAN", "Akun, toko, printer, dan backup") to "Pengaturan"
        )

        menu.chunked(2).forEach { pasangan ->
            val baris = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
            }

            pasangan.forEach { (info, tujuan) ->
                val aksen = warnaAksenMenu(tujuan)
                val kartu = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(12), dp(8), dp(12))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(if (temaGelap) Color.rgb(38, 49, 42) else Color.rgb(250, 248, 240))
                        cornerRadius = dp(16).toFloat()
                        setStroke(dp(1), if (temaGelap) Color.rgb(65, 82, 69) else Color.rgb(225, 224, 210))
                    }
                    setOnClickListener { bukaHalaman(tujuan) }
                }

                kartu.addView(TextView(this).apply {
                    text = info.first
                    textSize = 21f
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(aksen)
                        cornerRadius = dp(12).toFloat()
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(42), dp(42)).apply {
                        marginEnd = dp(9)
                    }
                })

                kartu.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(TextView(this@MainActivity).apply {
                        text = terjemahUi(info.second)
                        textSize = 13f
                        setTypeface(null, android.graphics.Typeface.BOLD)
                        setTextColor(aksen)
                    })
                    addView(TextView(this@MainActivity).apply {
                        text = terjemahUi(info.third)
                        textSize = 10f
                        setTextColor(warnaSekunder)
                    })
                }, LinearLayout.LayoutParams(0, -2, 1f))

                baris.addView(kartu, LinearLayout.LayoutParams(0, dp(82), 1f).apply {
                    marginEnd = dp(5)
                    marginStart = dp(5)
                    bottomMargin = dp(10)
                })
            }

            if (pasangan.size == 1) {
                baris.addView(View(this), LinearLayout.LayoutParams(0, dp(82), 1f))
            }

            konten.addView(baris)
        }
    }

    private fun muatProduk() {
        daftarProduk.removeAllViews()

        val semuaProduk = database.ambilSemuaProduk()
        val kataKunci = inputCariProduk.text.toString().trim()
        val produk = semuaProduk.filter {
            it.nama.contains(kataKunci, ignoreCase = true)
        }

        teksJumlah.text = if (kataKunci.isBlank()) {
            "Jumlah produk: ${semuaProduk.size}"
        } else {
            "Hasil pencarian: ${produk.size} dari ${semuaProduk.size} produk"
        }

        if (produk.isEmpty()) {
            daftarProduk.addView(TextView(this).apply {
                text = "Belum ada produk.\nTekan Tambah Produk untuk memulai."
                textSize = 14f
                setTextColor(warnaSekunder)
                setPadding(dp(8), dp(20), dp(8), dp(20))
            })
            segarkanTemaHalaman()
            return
        }

        produk.chunked(2).forEach { pasangan ->
            val baris = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.TOP
            }

            pasangan.forEach { item ->
                val aksen = warnaUtama

                val kartu = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(8), dp(7), dp(8), dp(7))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                        cornerRadius = dp(16).toFloat()
                        setColor(warnaPermukaan)
                        setStroke(dp(1), if (temaGelap) {
                            Color.rgb(76, 91, 79)
                        } else {
                            Color.rgb(220, 224, 211)
                        })
                    }
                    elevation = dp(2).toFloat()
                    isClickable = true
                    isFocusable = true
                }

                kartu.addView(TextView(this).apply {
                    text = item.nama
                    textSize = 14f
                    maxLines = 2
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(warnaTeks)
                    setPadding(0, dp(7), 0, dp(2))
                })

                kartu.addView(TextView(this).apply {
                    text = item.kategori.ifBlank { "Tanpa kategori" }
                    textSize = 11f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    setTextColor(warnaSekunder)
                })

                kartu.addView(TextView(this).apply {
                    text = "Stok: ${item.stok}"
                    textSize = 13f
                    setTypeface(null, android.graphics.Typeface.BOLD)
                    setTextColor(aksen)
                    setPadding(0, dp(6), 0, dp(2))
                })

                kartu.addView(TextView(this).apply {
                    text = rupiah.format(item.hargaJual)
                    textSize = 12f
                    maxLines = 1
                    setTextColor(warnaTeks)
                })

                kartu.setOnClickListener {
                    tampilkanKelolaSatuan(item)
                }

                kartu.setOnLongClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(item.nama)
                        .setItems(arrayOf(
                            "Edit Produk",
                            "Hapus Produk"
                        )) { _, pilihan ->
                            when (pilihan) {
                                0 -> tampilkanFormProduk(item)
                                1 -> {
                                    AlertDialog.Builder(this@MainActivity)
                                        .setTitle(terjemahUi("Hapus Produk?"))
                                        .setMessage(
                                            terjemahUi("Yakin ingin menghapus ${item.nama} dari katalog?")
                                        )
                                        .setNegativeButton("Batal", null)
                                        .setPositiveButton("Hapus") { _, _ ->
                                            val hasilHapus = database.hapusProduk(item.id)
                                            if (hasilHapus > 0) {
                                                muatProduk()
                                                Toast.makeText(
                                                    this@MainActivity,
                                                    "Produk berhasil dihapus",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            } else {
                                                Toast.makeText(
                                                    this@MainActivity,
                                                    "Produk tidak bisa dihapus karena sudah memiliki riwayat transaksi atau mutasi stok.",
                                                    Toast.LENGTH_LONG
                                                ).show()
                                            }
                                        }
                                        .show()
                                }
                            }
                        }
                        .show()
                    true
                }

                baris.addView(
                    kartu,
                    LinearLayout.LayoutParams(0, dp(112), 1f).apply {
                        marginStart = dp(4)
                        marginEnd = dp(4)
                        bottomMargin = dp(9)
                    }
                )
            }

            if (pasangan.size == 1) {
                baris.addView(
                    View(this),
                    LinearLayout.LayoutParams(0, dp(112), 1f)
                )
            }

            daftarProduk.addView(baris)
        }
        segarkanTemaHalaman()
    }

    private fun tampilkanKelolaSatuan(item: ProdukDatabase) {
        halamanSubAktif = true
        konten.removeAllViews()
        judul("KELOLA SATUAN", "Produk: ${item.nama}")

        konten.addView(Button(this).apply {
            text = "← KEMBALI KE DAFTAR PRODUK"
            isAllCaps = false
            setOnClickListener {
                halamanSubAktif = false
                konten.removeAllViews()
                buatTampilanProduk()
            }
        })

        konten.addView(Button(this).apply {
            text = "+ TAMBAH SATUAN"
            isAllCaps = false
            setOnClickListener {
                tampilkanFormSatuan(item)
            }
        })

        val daftarSatuan = database.ambilSemuaSatuanProduk(item.id)

        konten.addView(TextView(this).apply {
            text = "Daftar satuan (${daftarSatuan.size})"
            textSize = 17f
            setTextColor(warnaTeks)
            setTypeface(null, android.graphics.Typeface.BOLD)
            setPadding(0, dp(16), 0, dp(8))
        })

        if (daftarSatuan.isEmpty()) {
            konten.addView(TextView(this).apply {
                text = "Belum ada satuan untuk produk ini."
                textSize = 14f
                setTextColor(warnaSekunder)
            })
            segarkanTemaHalaman()
            return
        }

        daftarSatuan.forEach { satuan ->
            val kartu = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), dp(12), dp(12), dp(12))
                background = android.graphics.drawable.GradientDrawable().apply {
                    shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                    cornerRadius = dp(16).toFloat()
                    setColor(warnaPermukaan)
                    setStroke(dp(1), if (temaGelap) Color.rgb(76, 91, 79) else Color.rgb(220, 224, 211))
                }
                elevation = dp(2).toFloat()
            }

            kartu.addView(TextView(this).apply {
                text = if (satuan.isDefault) {
                    "${satuan.namaSatuan}  ★ SATUAN DEFAULT"
                } else {
                    satuan.namaSatuan
                }
                textSize = 17f
                setTextColor(warnaTeks)
                setTypeface(null, android.graphics.Typeface.BOLD)
            })

            kartu.addView(TextView(this).apply {
                text = "Konversi: ${satuan.konversiKeDasar} unit dasar"
                textSize = 14f
                setTextColor(warnaSekunder)
            })

            kartu.addView(TextView(this).apply {
                text = "Harga jual: ${rupiah.format(satuan.hargaJual)}"
                textSize = 14f
                setTextColor(warnaTeks)
            })

            kartu.addView(TextView(this).apply {
                text = "Stok: ${satuan.stok}"
                textSize = 14f
                setTextColor(warnaTeks)
            })

            if (!satuan.isDefault) {
                kartu.addView(Button(this).apply {
                    text = "JADIKAN SATUAN DEFAULT"
                    isAllCaps = false
                    setOnClickListener {
                        try {
                            val hasil = database.jadikanSatuanDefault(satuan.id)
                            if (hasil > 0) {
                                Toast.makeText(
                                    this@MainActivity,
                                    "Satuan default berhasil diubah",
                                    Toast.LENGTH_SHORT
                                ).show()
                                tampilkanKelolaSatuan(item)
                            } else {
                                Toast.makeText(
                                    this@MainActivity,
                                    "Satuan tidak ditemukan",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        } catch (e: Exception) {
                            Toast.makeText(
                                this@MainActivity,
                                "Gagal mengubah satuan default: ${e.message}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                })
            }

            kartu.addView(Button(this).apply {
                text = "EDIT SATUAN"
                isAllCaps = false
                setOnClickListener {
                    tampilkanFormSatuan(item, satuan)
                }
            })

            kartu.addView(Button(this).apply {
                text = "UBAH STOK"
                isAllCaps = false
                setOnClickListener {
                    tampilkanFormStokSatuan(item, satuan)
                }
            })

            kartu.addView(Button(this).apply {
                text = "HAPUS SATUAN"
                isAllCaps = false
                setOnClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(terjemahUi("Hapus satuan?"))
                        .setMessage(terjemahUi("Yakin ingin menghapus satuan ${satuan.namaSatuan}?"))
                        .setNegativeButton("Batal", null)
                        .setPositiveButton("Hapus") { _, _ ->
                            try {
                                val hasil = database.hapusSatuanProduk(satuan.id)
                                if (hasil > 0) {
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Satuan berhasil dihapus",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                    tampilkanKelolaSatuan(item)
                                } else {
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Satuan default atau satuan yang memiliki riwayat tidak dapat dihapus.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            } catch (e: Exception) {
                                Toast.makeText(
                                    this@MainActivity,
                                    "Gagal menghapus satuan: ${e.message}",
                                    Toast.LENGTH_LONG
                                ).show()
                            }
                        }
                        .show()
                }
            })

            konten.addView(kartu)

            konten.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(10)
                )
            })
        }
        segarkanTemaHalaman()
    }

    private fun tampilkanFormSatuan(
        produk: ProdukDatabase,
        satuan: SatuanProdukDatabase? = null
    ) {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }

        fun tambahInput(judul: String, hint: String): EditText {
            form.addView(TextView(this).apply {
                text = judul
                textSize = 14f
                setTextColor(if (temaGelap) warnaTeks else Color.BLACK)
            })

            val input = EditText(this).apply {
                this.hint = hint
                textSize = 16f
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                setSingleLine(true)
            }

            form.addView(input)
            return input
        }

        val nama = tambahInput("Nama satuan", "Contoh: PCS, BOX, DUS")
        val konversi = tambahInput(
            "Konversi ke unit dasar",
            "Contoh: 1 atau 12"
        )
        val harga = tambahInput("Harga jual (Rp)", "Contoh: 10000")

        val stok = if (satuan == null) {
            tambahInput("Stok awal", "Contoh: 50")
        } else {
            null
        }

        val pilihanDefault = android.widget.CheckBox(this).apply {
            text = "Jadikan satuan default produk"
            textSize = 14f
            isChecked = satuan?.isDefault ?: false
            if (satuan?.isDefault == true) {
                isEnabled = false
            }
        }
        form.addView(pilihanDefault)

        satuan?.let {
            nama.setText(it.namaSatuan)
            konversi.setText(it.konversiKeDasar.toString())
            harga.setText(it.hargaJual.toString())
        }

        val scroll = ScrollView(this).apply {
            addView(form)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (satuan == null) "Tambah Satuan" else "Edit Satuan")
            .setView(scroll)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    val namaBaru = nama.text.toString().trim()
                    val jumlahKonversi = konversi.text.toString().toIntOrNull()
                    val hargaJual = harga.text.toString().toLongOrNull()
                    val stokAwal = stok?.text?.toString()?.toIntOrNull() ?: 0

                    if (namaBaru.isBlank()) {
                        nama.error = "Nama satuan wajib diisi"
                        return@setOnClickListener
                    }

                    if (jumlahKonversi == null || jumlahKonversi <= 0) {
                        konversi.error = "Konversi harus lebih dari 0"
                        return@setOnClickListener
                    }

                    if (hargaJual == null || hargaJual < 0) {
                        harga.error = "Masukkan harga jual yang valid"
                        return@setOnClickListener
                    }

                    if (stok != null && (stokAwal < 0 ||
                        stok.text.toString().toIntOrNull() == null)
                    ) {
                        stok.error = "Masukkan stok awal yang valid"
                        return@setOnClickListener
                    }

                    try {
                        if (satuan == null) {
                            database.tambahSatuanProduk(
                                produk.id,
                                namaBaru,
                                jumlahKonversi,
                                hargaJual,
                                pilihanDefault.isChecked,
                                stokAwal
                            )
                        } else {
                            val hasil = database.ubahSatuanProduk(
                                satuan.id,
                                namaBaru,
                                jumlahKonversi,
                                hargaJual
                            )

                            if (hasil <= 0) {
                                Toast.makeText(
                                    this@MainActivity,
                                    "Satuan gagal diperbarui.",
                                    Toast.LENGTH_LONG
                                ).show()
                                return@setOnClickListener
                            }

                            if (pilihanDefault.isChecked && !satuan.isDefault) {
                                val hasilDefault =
                                    database.jadikanSatuanDefault(satuan.id)

                                if (hasilDefault <= 0) {
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Data tersimpan, tetapi gagal mengubah satuan default.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                    dialog.dismiss()
                                    tampilkanKelolaSatuan(produk)
                                    return@setOnClickListener
                                }
                            }
                        }

                        Toast.makeText(
                            this@MainActivity,
                            if (satuan == null) {
                                "Satuan berhasil ditambahkan"
                            } else {
                                "Satuan berhasil diperbarui"
                            },
                            Toast.LENGTH_SHORT
                        ).show()

                        dialog.dismiss()
                        tampilkanKelolaSatuan(produk)
                    } catch (e: Exception) {
                        Toast.makeText(
                            this@MainActivity,
                            "Gagal menyimpan satuan: ${e.message}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
        }

        dialog.show()
    }

    private fun tampilkanFormStokSatuan(
        produk: ProdukDatabase,
        satuan: SatuanProdukDatabase
    ) {
        val input = EditText(this).apply {
            hint = "Masukkan jumlah stok"
            textSize = 16f
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setSingleLine(true)
            setText(satuan.stok.toString())
            setSelection(text.length)
        }

        val isi = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(14))
            background = latarGradasi(18)

            addView(TextView(this@MainActivity).apply {
                text = "PRODUK: ${produk.nama}\nSATUAN: ${satuan.namaSatuan}\nSTOK SAAT INI: ${satuan.stok}\n\nMasukkan jumlah stok terbaru:"
                textSize = 15f
                setTextColor(warnaTeks)
                setPadding(dp(8), dp(8), dp(8), dp(14))
            })

            addView(TextView(this@MainActivity).apply {
                text = "JUMLAH STOK TERBARU"
                textSize = 12f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(warnaUtama)
                setPadding(dp(8), dp(4), dp(8), dp(5))
            })

            addView(input)
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(terjemahUi("Ubah Stok Satuan"))
            .setView(isi)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    val stokBaru = input.text.toString().toIntOrNull()

                    if (stokBaru == null || stokBaru < 0) {
                        input.error = "Masukkan stok berupa angka 0 atau lebih"
                        return@setOnClickListener
                    }

                    try {
                        val hasil = database.ubahStokSatuanProduk(
                            satuan.id,
                            stokBaru
                        )

                        if (hasil > 0) {
                            Toast.makeText(
                                this@MainActivity,
                                "Stok berhasil diperbarui",
                                Toast.LENGTH_SHORT
                            ).show()

                            dialog.dismiss()
                            tampilkanKelolaSatuan(produk)
                        } else {
                            Toast.makeText(
                                this@MainActivity,
                                "Stok gagal diperbarui atau satuan tidak ditemukan.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    } catch (e: Exception) {
                        Toast.makeText(
                            this@MainActivity,
                            "Gagal mengubah stok: ${e.message}",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
        }

        dialog.show()
        dialog.window?.setBackgroundDrawable(
            android.graphics.drawable.ColorDrawable(warnaPermukaan)
        )
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(warnaUtama)
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(warnaSekunder)
    }

    private fun tampilkanFormProduk(item: ProdukDatabase? = null) {
        val form = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
        }

        fun tambahInput(
            judul: String,
            hint: String,
            angka: Boolean = false
        ): EditText {
            form.addView(TextView(this).apply {
                text = judul
                textSize = 14f
                setTextColor(if (temaGelap) warnaTeks else Color.BLACK)
            })

            val input = EditText(this).apply {
                this.hint = hint
                textSize = 16f
                if (angka) {
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER
                }
                setSingleLine(true)
            }

            form.addView(input)
            return input
        }

        val kode = tambahInput("Kode produk / Barcode", "Otomatis jika dikosongkan")
        if (item == null) {
            var kodeBaru: String
            do {
                kodeBaru = "KS" + UUID.randomUUID().toString()
                    .replace("-", "").take(10).uppercase()
            } while (database.ambilSemuaProduk().any { it.kode == kodeBaru })
            kode.setText(kodeBaru)
        }
        val nama = tambahInput("Nama produk", "Nama barang")
        val kategori = tambahInput("Kategori", "Contoh: Minuman")
        val modal = tambahInput("Harga modal (Rp)", "Contoh: 5000", true)
        val jual = tambahInput("Harga jual (Rp)", "Contoh: 8000", true)
        val stok = tambahInput("Stok awal", "Contoh: 50", true)

        // Isi otomatis jika sedang mengedit produk
        item?.let {
            kode.setText(it.kode)
            nama.setText(it.nama)
            kategori.setText(it.kategori)
            modal.setText(it.hargaModal.toString())
            jual.setText(it.hargaJual.toString())
            stok.setText(it.stok.toString())
        }

        val scroll = ScrollView(this)
        scroll.addView(form)

        val dialog = AlertDialog.Builder(this)
            .setTitle(if (item == null) "Tambah Produk" else "Edit Produk")
            .setView(scroll)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener {
                    val namaProduk = nama.text.toString().trim()
                    val hargaModal = modal.text.toString().toLongOrNull()
                    val hargaJual = jual.text.toString().toLongOrNull()
                    val jumlahStok = stok.text.toString().toIntOrNull()

                    if (namaProduk.isBlank()) {
                        nama.error = "Nama produk wajib diisi"
                        return@setOnClickListener
                    }

                    if (hargaModal == null || hargaModal < 0) {
                        modal.error = "Masukkan harga modal yang valid"
                        return@setOnClickListener
                    }

                    if (hargaJual == null || hargaJual < 0) {
                        jual.error = "Masukkan harga jual yang valid"
                        return@setOnClickListener
                    }

                    if (jumlahStok == null || jumlahStok < 0) {
                        stok.error = "Masukkan stok yang valid"
                        return@setOnClickListener
                    }

                    val kodeProduk = kode.text.toString().trim()
                    val kategoriProduk = kategori.text.toString().trim()

                    val berhasil = if (item == null) {
                        database.tambahProduk(
                            kodeProduk, namaProduk, kategoriProduk,
                            hargaModal, hargaJual, jumlahStok
                        ) != -1L
                    } else {
                        database.ubahProduk(
                            item.id, kodeProduk, namaProduk, kategoriProduk,
                            hargaModal, hargaJual, jumlahStok
                        ) > 0
                    }

                    if (!berhasil) {
                        Toast.makeText(
                            this,
                            "Gagal menyimpan. Periksa kode produk.",
                            Toast.LENGTH_LONG
                        ).show()
                        return@setOnClickListener
                    }

                    Toast.makeText(
                        this,
                        if (item == null) "Produk berhasil ditambahkan!" else "Produk berhasil diperbarui!",
                        Toast.LENGTH_SHORT
                    ).show()

                    dialog.dismiss()
                    muatProduk()
                }
        }

        dialog.show()
    }

    private fun labelPeriodeLaporan(): String {
        val arsipId = hariOperasionalLaporanId
        if (arsipId != null) {
            val hari = database.ambilSemuaHariOperasional()
                .firstOrNull { it.id == arsipId }
            if (hari != null) {
                val format = java.text.SimpleDateFormat("dd-MM-yyyy", Locale("id", "ID"))
                return "ARSIP " + format.format(java.util.Date(hari.tanggalMulai))
            }
        }

        if (gunakanRentangManual && tanggalMulaiManual != null && tanggalAkhirManual != null) {
            val format = java.text.SimpleDateFormat("dd-MM-yyyy", Locale("id", "ID"))
            val tanggalAkhirTampilan = java.util.Calendar.getInstance().apply {
                timeInMillis = tanggalAkhirManual!!
                add(java.util.Calendar.DAY_OF_MONTH, -1)
            }.time
            return "${format.format(java.util.Date(tanggalMulaiManual!!))} s.d. ${format.format(tanggalAkhirTampilan)}"
        }

        return when (periodeLaporanJenis) {
            "MINGGU" -> "MINGGU BERJALAN"
            "BULAN" -> "BULAN BERJALAN"
            else -> "${periodeLaporanHari} HARI TERAKHIR"
        }
    }

    private fun buatPdfLaporan(): File {
        val transaksi = ambilTransaksiPeriode()

        val ringkasan = hitungRingkasanKeuangan(transaksi)

        val baris = mutableListOf<String>()

        fun tambah(teks: String) {
            teks.chunked(85).forEach { baris.add(it) }
        }

        tambah("PERIODE: " + labelPeriodeLaporan())
        tambah("Tanggal cetak: " + java.text.SimpleDateFormat(
            "dd-MM-yyyy HH:mm",
            java.util.Locale("id", "ID")
        ).format(java.util.Date()))
        tambah("")
        tambah("RINGKASAN PENJUALAN")
        tambah("Jumlah transaksi: ${transaksi.size}")
        tambah("Omzet kotor: ${rupiah.format(ringkasan.omzetKotor)}")
        tambah("Retur barang (kotor): ${rupiah.format(ringkasan.returKotor)}")
        tambah("Diskon total: ${rupiah.format(ringkasan.diskonTotal)}")
        tambah("Penjualan bersih: ${rupiah.format(ringkasan.penjualanBersih)}")
        tambah("Total refund: ${rupiah.format(ringkasan.totalRefund)}")
        tambah("HPP bersih: ${rupiah.format(ringkasan.hppBersih)}")
        tambah("Laba bersih: ${rupiah.format(ringkasan.labaBersih)}")
        tambah("Uang masuk tercatat: ${rupiah.format(ringkasan.uangMasuk)}")
        tambah("Pembayaran belum diinput: ${ringkasan.pembayaranBelumDiinput}")
        tambah("Barang terjual bersih: ${ringkasan.barangTerjualBersih}")
        tambah("")
        tambah("RINCIAN TRANSAKSI")
        tambah("========================================")

        transaksi.forEach { item ->
            val tanggal = java.text.SimpleDateFormat(
                "dd-MM-yyyy HH:mm",
                java.util.Locale("id", "ID")
            ).format(java.util.Date(item.tanggal))

            tambah("")
            tambah("Nota: ${item.nomor}")
            tambah("Tanggal: $tanggal")
            tambah("Status: ${item.status}")

            val detail = database.ambilDetailTransaksi(item.id)
            val retur = database.ambilReturTransaksi(item.id)
            val returKotorNota = retur.sumOf { it.totalRefund + it.diskonDialokasikan }
            val diskonAwalNota = item.diskon + retur.sumOf { it.diskonDialokasikan }

            detail.forEach { barang ->
                tambah("  ${barang.namaProduk}")
                tambah("  ${barang.jumlah} x ${rupiah.format(barang.hargaJual)}")
                tambah("  Subtotal awal: ${rupiah.format(barang.subtotal)}")
                retur.filter { it.detailId == barang.id }.forEach { dataRetur ->
                    tambah("  RETUR: ${dataRetur.jumlah} unit (${dataRetur.kondisiBarang})")
                    tambah("  Refund: ${rupiah.format(dataRetur.totalRefund)}")
                }
            }

            tambah("Omzet kotor nota: ${rupiah.format(detail.sumOf { it.subtotal })}")
            tambah("Retur kotor: ${rupiah.format(returKotorNota)}")
            tambah("Diskon awal: ${rupiah.format(diskonAwalNota)}")
            tambah("Total bersih: ${rupiah.format(item.total)}")
            if (item.diskon > 0) tambah("Sisa diskon: ${rupiah.format(item.diskon)}")

            if (item.bayar == 0L) {
                tambah("Pembayaran: TIDAK DIINPUT")
            } else {
                tambah("Bayar: ${rupiah.format(item.bayar)}")
                tambah("Kembalian: ${rupiah.format(item.kembalian)}")
            }
            tambah("----------------------------------------")
        }

        val dokumen = PdfDocument()
        val lebar = 595
        val tinggi = 842
        val perHalaman = 45
        val jumlahHalaman = maxOf(1, (baris.size + perHalaman - 1) / perHalaman)

        val judulPaint = android.graphics.Paint().apply {
            textSize = 14f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            color = Color.BLACK
            isAntiAlias = true
        }

        val isiPaint = android.graphics.Paint().apply {
            textSize = 10f
            color = Color.BLACK
            isAntiAlias = true
        }

        for (nomorHalaman in 0 until jumlahHalaman) {
            val info = PdfDocument.PageInfo.Builder(
                lebar, tinggi, nomorHalaman + 1
            ).create()

            val halaman = dokumen.startPage(info)
            val kanvas = halaman.canvas

            kanvas.drawText(
                "KASIR UNIVERSAL - LAPORAN PENJUALAN",
                40f, 35f, judulPaint
            )

            val awal = nomorHalaman * perHalaman
            val akhir = minOf(awal + perHalaman, baris.size)

            var y = 65f
            for (i in awal until akhir) {
                kanvas.drawText(baris[i], 40f, y, isiPaint)
                y += 16f
            }

            kanvas.drawText(
                "Halaman ${nomorHalaman + 1} dari $jumlahHalaman",
                40f, 810f, isiPaint
            )

            dokumen.finishPage(halaman)
        }

        val folder = File(cacheDir, "exports")
        if (!folder.exists()) folder.mkdirs()

        val file = File(
            folder,
            "Laporan-Kasir-${System.currentTimeMillis()}.pdf"
        )

        FileOutputStream(file).use {
            dokumen.writeTo(it)
        }

        dokumen.close()
        return file
    }



    private fun buatBarisEkspor(): List<String> {
        val transaksi = ambilTransaksiPeriode()
        val ringkasan = hitungRingkasanKeuangan(transaksi)
        val baris = mutableListOf<String>()

        baris.add("TOKO: $namaToko")
        baris.add("LAPORAN PENJUALAN")
        baris.add("PERIODE: " + labelPeriodeLaporan())
        baris.add("Tanggal cetak: " + java.text.SimpleDateFormat(
            "dd-MM-yyyy HH:mm", Locale("id", "ID")
        ).format(java.util.Date()))
        baris.add("")
        baris.add("RINGKASAN PENJUALAN")
        baris.add("Jumlah transaksi: ${transaksi.size}")
        baris.add("Omzet kotor: ${rupiah.format(ringkasan.omzetKotor)}")
        baris.add("Retur barang (kotor): ${rupiah.format(ringkasan.returKotor)}")
        baris.add("Diskon total: ${rupiah.format(ringkasan.diskonTotal)}")
        baris.add("Penjualan bersih: ${rupiah.format(ringkasan.penjualanBersih)}")
        baris.add("Total refund: ${rupiah.format(ringkasan.totalRefund)}")
        baris.add("HPP bersih: ${rupiah.format(ringkasan.hppBersih)}")
        baris.add("Laba bersih: ${rupiah.format(ringkasan.labaBersih)}")
        baris.add("Uang masuk tercatat: ${rupiah.format(ringkasan.uangMasuk)}")
        baris.add("Pembayaran belum diinput: ${ringkasan.pembayaranBelumDiinput}")
        baris.add("Barang terjual bersih: ${ringkasan.barangTerjualBersih}")
        baris.add("")
        baris.add("RINCIAN TRANSAKSI")
        baris.add("========================================")

        baris.add("========================================")

        transaksi.forEach { item ->
            val tanggal = java.text.SimpleDateFormat(
                "dd-MM-yyyy HH:mm", Locale("id", "ID")
            ).format(java.util.Date(item.tanggal))

            baris.add("")
            baris.add("Nota: ${item.nomor}")
            baris.add("Tanggal: $tanggal")
            baris.add("Status: ${item.status}")

            val detail = database.ambilDetailTransaksi(item.id)
            val retur = database.ambilReturTransaksi(item.id)
            val returKotorNota = retur.sumOf { it.totalRefund + it.diskonDialokasikan }
            val diskonAwalNota = item.diskon + retur.sumOf { it.diskonDialokasikan }

            detail.forEach { barang ->
                baris.add("  ${barang.namaProduk}")
                baris.add("  ${barang.jumlah} x ${rupiah.format(barang.hargaJual)}")
                baris.add("  Subtotal awal: ${rupiah.format(barang.subtotal)}")
                retur.filter { it.detailId == barang.id }.forEach { dataRetur ->
                    baris.add("  RETUR: ${dataRetur.jumlah} unit (${dataRetur.kondisiBarang})")
                    baris.add("  Refund: ${rupiah.format(dataRetur.totalRefund)}")
                }
            }

            baris.add("Omzet kotor nota: ${rupiah.format(detail.sumOf { it.subtotal })}")
            baris.add("Retur kotor: ${rupiah.format(returKotorNota)}")
            baris.add("Diskon awal: ${rupiah.format(diskonAwalNota)}")
            baris.add("Total bersih: ${rupiah.format(item.total)}")
            if (item.diskon > 0) baris.add("Sisa diskon: ${rupiah.format(item.diskon)}")

            if (item.bayar == 0L) {
                baris.add("Pembayaran: TIDAK DIINPUT")
            } else {
                baris.add("Bayar: ${rupiah.format(item.bayar)}")
                baris.add("Kembalian: ${rupiah.format(item.kembalian)}")
            }
            baris.add("----------------------------------------")
        }
        return baris
    }

    private fun folderEkspor(): File {
        return File(cacheDir, "exports").apply { mkdirs() }
    }

    private fun buatDocxLaporan(): File {
        val baris = buatBarisEkspor()
        val file = File(
            folderEkspor(),
            "Laporan-Kasir-${System.currentTimeMillis()}.docx"
        )

        fun xml(teks: String): String = teks
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&apos;")

        val paragraf = baris.joinToString("") {
            "<w:p><w:r><w:t xml:space=\"preserve\">${xml(it)}</w:t></w:r></w:p>"
        }

        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
<w:body>$paragraf
<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1000" w:right="1000" w:bottom="1000" w:left="1000"/></w:sectPr>
</w:body></w:document>"""

        val contentTypes = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""

        val rels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        ZipOutputStream(FileOutputStream(file)).use { zip ->
            fun tambahFile(nama: String, isi: String) {
                zip.putNextEntry(ZipEntry(nama))
                zip.write(isi.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            tambahFile("[Content_Types].xml", contentTypes)
            tambahFile("_rels/.rels", rels)
            tambahFile("word/document.xml", documentXml)
        }
        return file
    }

    private fun buatPngLaporan(): File {
        val baris = buatBarisEkspor()
        val lebar = 1000
        val jarakBaris = 26
        val tinggi = (baris.size * jarakBaris + 120).coerceAtMost(16000)
        val bitmap = Bitmap.createBitmap(lebar, tinggi, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 22f
            typeface = android.graphics.Typeface.MONOSPACE
        }
        val judulPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(25, 118, 210)
            textSize = 30f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }

        canvas.drawText("KASIR UNIVERSAL", 40f, 48f, judulPaint)
        var y = 95f
        for (teks in baris) {
            if (y > tinggi - 20) break
            canvas.drawText(teks.take(85), 40f, y, paint)
            y += jarakBaris
        }

        val file = File(
            folderEkspor(),
            "Laporan-Kasir-${System.currentTimeMillis()}.png"
        )
        FileOutputStream(file).use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
        return file
    }

    private fun pilihFormatEkspor() {
        val pilihan = arrayOf("PDF", "DOCX", "PNG")
        AlertDialog.Builder(this)
            .setTitle(terjemahUi("PILIH FORMAT LAPORAN"))
            .setItems(pilihan) { _, posisi ->
                val format = pilihan[posisi]
                Toast.makeText(
                    this,
                    "Menyiapkan laporan $format...",
                    Toast.LENGTH_SHORT
                ).show()

                Thread {
                    try {
                        val file = when (format) {
                            "PDF" -> buatPdfLaporan()
                            "DOCX" -> buatDocxLaporan()
                            else -> buatPngLaporan()
                        }

                        val folderArsip = if (format == "DOCX") "Dokumen" else "Laporan"
                        val pesanArsip = try {
                            val arsip = arsipkanFileEkspor(file, folderArsip)
                            "Arsip $format tersimpan: ${arsip.name}"
                        } catch (e: Exception) {
                            "Arsip otomatis gagal: ${e.message}. File sementara tetap tersedia."
                        }

                        jalankanDiUiJikaAktif {
                            Toast.makeText(
                                this,
                                pesanArsip,
                                Toast.LENGTH_LONG
                            ).show()
                            pilihAksiEkspor(file, format)
                        }
                    } catch (e: Exception) {
                        jalankanDiUiJikaAktif {
                            Toast.makeText(
                                this, "Gagal membuat $format: ${e.message}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }.start()
            }
            .setNegativeButton("BATAL", null)
            .show()
    }

    private fun pilihAksiEkspor(file: File, format: String) {
        val mime = when (format) {
            "PDF" -> "application/pdf"
            "DOCX" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
            else -> "image/png"
        }

        val aksi = if (format == "PDF") {
            arrayOf("Simpan ke perangkat", "Bagikan file", "Cetak / buka PDF")
        } else {
            arrayOf("Simpan ke perangkat", "Bagikan file")
        }

        AlertDialog.Builder(this)
            .setTitle(terjemahUi("LAPORAN $format SIAP"))
            .setItems(aksi) { _, posisi ->
                when (aksi[posisi]) {
                    "Simpan ke perangkat" -> simpanEkspor(file, mime)
                    "Bagikan file" -> bagikanEkspor(file, mime)
                    "Cetak / buka PDF" -> bukaUntukCetak(file)
                }
            }
            .setNegativeButton("BATAL", null)
            .show()
    }

    private fun simpanEkspor(file: File, mime: String) {
        try {
            fileEksporTertunda = file
            val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = mime
                putExtra(Intent.EXTRA_TITLE, file.name)
            }
            startActivityForResult(intent, 901)
        } catch (e: Exception) {
            fileEksporTertunda = null
            Toast.makeText(this, "Gagal menyimpan: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun bagikanEkspor(file: File, mime: String) {
        try {
            val uri = FileProvider.getUriForFile(
                this, "$packageName.fileprovider", file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = android.content.ClipData.newUri(contentResolver, file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Bagikan laporan"))
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal membagikan: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun bukaUntukCetak(file: File) {
        try {
            val uri = FileProvider.getUriForFile(
                this, "$packageName.fileprovider", file
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            startActivity(Intent.createChooser(intent, "Buka atau cetak laporan"))
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal membuka PDF: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }


    private fun buatFileStruk(transaksi: TransaksiDatabase): File {
        val detail = database.ambilDetailTransaksi(transaksi.id)
        val lebar = 576
        val ukuranTeks = 22f
        val jarak = 34f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = ukuranTeks
            typeface = android.graphics.Typeface.create(
                android.graphics.Typeface.MONOSPACE,
                android.graphics.Typeface.NORMAL
            )
        }

        val baris = mutableListOf<Triple<String, Boolean, Boolean>>()
        fun tambah(teks: String, tengah: Boolean = false, tebal: Boolean = false) {
            baris.add(Triple(teks, tengah, tebal))
        }

        tambah(namaToko, true, true)
        tambah("STRUK PEMBELIAN", true, true)
        tambah("No: ${transaksi.nomor}")
        tambah(
            java.text.SimpleDateFormat(
                "dd-MM-yyyy HH:mm",
                Locale("id", "ID")
            ).format(java.util.Date(transaksi.tanggal))
        )
        tambah("--------------------------------")
        detail.forEach {
            tambah(it.namaProduk)
            tambah("${it.jumlah} x ${rupiah.format(it.hargaJual)}")
            tambah("Subtotal: ${rupiah.format(it.subtotal)}")
        }
        tambah("--------------------------------")
        tambah("SUBTOTAL    : ${rupiah.format(transaksi.total + transaksi.diskon)}")
        if (transaksi.diskon > 0) {
            tambah("DISKON      : ${rupiah.format(transaksi.diskon)}")
        }
        tambah("TOTAL       : ${rupiah.format(transaksi.total)}", false, true)
        if (transaksi.bayar == 0L) {
            tambah("PEMBAYARAN: TIDAK DIINPUT")
        } else {
            tambah("BAYAR       : ${rupiah.format(transaksi.bayar)}")
            tambah("KEMBALIAN   : ${rupiah.format(transaksi.kembalian)}")
        }
        tambah("--------------------------------")
        tambah("TERIMA KASIH", true, true)

        val tinggi = (baris.size * jarak + 50f).toInt()
        val bitmap = Bitmap.createBitmap(lebar, tinggi, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)

        var y = 35f
        baris.forEach { (teks, tengah, tebal) ->
            paint.typeface = android.graphics.Typeface.create(
                android.graphics.Typeface.MONOSPACE,
                if (tebal) android.graphics.Typeface.BOLD
                else android.graphics.Typeface.NORMAL
            )
            val x = if (tengah) {
                (lebar - paint.measureText(teks)) / 2f
            } else {
                12f
            }
            canvas.drawText(teks, x, y, paint)
            y += jarak
        }

        val file = File(folderEkspor(), "Struk-${transaksi.nomor}.png")
        FileOutputStream(file).use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
        }
        bitmap.recycle()
        return file
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)

        if (requestCode == 904) {
            val sumber = fileBackupTertunda
            val hashDiharapkan = hashBackupTertunda
            fileBackupTertunda = null
            hashBackupTertunda = null

            if (resultCode == Activity.RESULT_OK && data?.data != null && sumber != null) {
                val tujuan = data.data!!
                val proses = tampilkanDialogProses("Menyimpan backup terenkripsi...")
                Thread {
                    try {
                        contentResolver.openOutputStream(tujuan)?.use { output ->
                            sumber.inputStream().use { input -> input.copyTo(output) }
                            output.flush()
                        } ?: throw IllegalStateException("Lokasi penyimpanan tidak tersedia")

                        perbaruiDialogProses(proses, "Memverifikasi hasil backup...")
                        val hashHasil = contentResolver.openInputStream(tujuan)?.use {
                            sha256Stream(it)
                        } ?: throw IllegalStateException("Backup hasil tidak dapat diverifikasi")

                        if (hashDiharapkan == null || hashHasil != hashDiharapkan) {
                            throw IllegalStateException("Checksum backup tidak cocok")
                        }

                        jalankanDiUiJikaAktif {
                            tutupDialogProses(proses)
                            Toast.makeText(
                                this,
                                "Backup terenkripsi berhasil disimpan dan terverifikasi.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    } catch (e: Exception) {
                        jalankanDiUiJikaAktif {
                            tutupDialogProses(proses)
                            Toast.makeText(
                                this,
                                "Gagal menyimpan backup: ${e.message}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    } finally {
                        sumber.delete()
                    }
                }.start()
            } else {
                sumber?.delete()
                if (resultCode != Activity.RESULT_OK) {
                    Toast.makeText(
                        this,
                        "Backup dibatalkan.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }

        if (requestCode == 903) {
            if (resultCode == Activity.RESULT_OK && data?.data != null) {
                siapkanPemulihanDariUri(data.data!!)
            }
        }

        if (requestCode == 902) {
            val sumber = fileStrukTertunda
            fileStrukTertunda = null
            if (resultCode == Activity.RESULT_OK && data?.data != null && sumber != null) {
                val tujuan = data.data!!
                Thread {
                    try {
                        contentResolver.openOutputStream(tujuan)?.use { output ->
                            sumber.inputStream().use { input -> input.copyTo(output) }
                        } ?: throw IllegalStateException("Lokasi penyimpanan tidak tersedia")
                        jalankanDiUiJikaAktif {
                            Toast.makeText(this, "Struk PNG berhasil disimpan", Toast.LENGTH_LONG).show()
                        }
                    } catch (e: Exception) {
                        jalankanDiUiJikaAktif {
                            Toast.makeText(this, "Gagal menyimpan struk: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }.start()
            }
        }
        if (requestCode == 901) {
            val sumber = fileEksporTertunda
            fileEksporTertunda = null
            if (resultCode == Activity.RESULT_OK && data?.data != null && sumber != null) {
                val tujuan = data.data!!
                Thread {
                    try {
                        contentResolver.openOutputStream(tujuan)?.use { output ->
                            sumber.inputStream().use { input -> input.copyTo(output) }
                        } ?: throw IllegalStateException("Lokasi penyimpanan tidak tersedia")
                        jalankanDiUiJikaAktif {
                            Toast.makeText(this, "Laporan berhasil disimpan", Toast.LENGTH_LONG).show()
                        }
                    } catch (e: Exception) {
                        jalankanDiUiJikaAktif {
                            Toast.makeText(this, "Gagal menyimpan: ${e.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }.start()
            }
        }
    }


    private var transaksiStrukMenunggu: TransaksiDatabase? = null
    private var pilihPrinterPengaturanMenunggu = false

    private val izinBluetoothRequest = 702

    private fun pilihPrinterStrukUntukPengaturan() {
        if (android.os.Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            pilihPrinterPengaturanMenunggu = true
            requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), izinBluetoothRequest)
            return
        }

        try {
            val adapter = adapterBluetooth()
            if (adapter == null) {
                Toast.makeText(this, "Perangkat tidak mendukung Bluetooth", Toast.LENGTH_LONG).show()
                return
            }
            if (!adapter.isEnabled) {
                Toast.makeText(this, "Aktifkan Bluetooth terlebih dahulu", Toast.LENGTH_LONG).show()
                return
            }
            val perangkat = adapter.bondedDevices.toList()
            if (perangkat.isEmpty()) {
                AlertDialog.Builder(this)
                    .setTitle(terjemahUi("BELUM ADA PRINTER"))
                    .setMessage(terjemahUi("Pairing printer Bluetooth melalui Pengaturan Android terlebih dahulu, lalu coba lagi."))
                    .setPositiveButton("MENGERTI", null)
                    .show()
                return
            }
            val nama = perangkat.map { "${it.name ?: "Perangkat Bluetooth"}\\n${it.address}" }.toTypedArray()
            AlertDialog.Builder(this)
                .setTitle(terjemahUi("PILIH PRINTER UNTUK STRUK"))
                .setItems(nama) { _, posisi ->
                    penyimpanan.edit().putString("printer_bluetooth_struk", perangkat[posisi].address).apply()
                    Toast.makeText(this, "Printer struk berhasil disimpan", Toast.LENGTH_SHORT).show()
                    tampilkanPengaturan()
                }
                .setNegativeButton("BATAL", null)
                .show()
        } catch (e: SecurityException) {
            Toast.makeText(this, "Izin Bluetooth belum diberikan", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Bluetooth gagal: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun pilihPrinterBluetooth() {
        if (android.os.Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.BLUETOOTH_CONNECT),
                izinBluetoothRequest
            )
            return
        }

        try {
            val adapter = adapterBluetooth()
            if (adapter == null) {
                Toast.makeText(this, "Perangkat tidak mendukung Bluetooth", Toast.LENGTH_LONG).show()
                return
            }

            if (!adapter.isEnabled) {
                Toast.makeText(this, "Aktifkan Bluetooth terlebih dahulu", Toast.LENGTH_LONG).show()
                return
            }

            val perangkat = adapter.bondedDevices.toList()
            if (perangkat.isEmpty()) {
                AlertDialog.Builder(this)
                    .setTitle(terjemahUi("BELUM ADA PRINTER"))
                    .setMessage(terjemahUi("Pairing printer Bluetooth melalui Pengaturan Android terlebih dahulu, lalu coba lagi."))
                    .setPositiveButton("MENGERTI", null)
                    .show()
                return
            }

            val nama = perangkat.map {
                "${it.name ?: "Perangkat Bluetooth"}\n${it.address}"
            }.toTypedArray()

            AlertDialog.Builder(this)
                .setTitle(terjemahUi("PILIH PRINTER BLUETOOTH"))
                .setItems(nama) { _, posisi ->
                    penyimpanan.edit()
                        .putString("printer_bluetooth", perangkat[posisi].address)
                        .apply()
                    pilihLebarKertas(perangkat[posisi])
                }
                .setNegativeButton("BATAL", null)
                .show()
        } catch (e: SecurityException) {
            Toast.makeText(this, "Izin Bluetooth belum diberikan", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Bluetooth gagal: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == izinBluetoothRequest) {
            if (grantResults.isNotEmpty() &&
                grantResults[0] == PackageManager.PERMISSION_GRANTED
            ) {
                val transaksi = transaksiStrukMenunggu
                if (transaksi != null) {
                    transaksiStrukMenunggu = null
                    pilihPrinterBluetoothStruk(transaksi)
                } else if (pilihPrinterPengaturanMenunggu) {
                    pilihPrinterPengaturanMenunggu = false
                    pilihPrinterStrukUntukPengaturan()
                } else {
                    pilihPrinterBluetooth()
                }
            } else {
                transaksiStrukMenunggu = null
                pilihPrinterPengaturanMenunggu = false
                Toast.makeText(this, "Izin Bluetooth diperlukan untuk mencetak", Toast.LENGTH_LONG).show()
            }
        }
    }


    private fun pilihPrinterBluetoothStruk(transaksi: TransaksiDatabase) {
        if (android.os.Build.VERSION.SDK_INT >= 31 &&
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) {
            transaksiStrukMenunggu = transaksi
            requestPermissions(
                arrayOf(Manifest.permission.BLUETOOTH_CONNECT),
                izinBluetoothRequest
            )
            return
        }

        try {
            val adapter = adapterBluetooth()
            if (adapter == null) {
                Toast.makeText(this, "Perangkat tidak mendukung Bluetooth", Toast.LENGTH_LONG).show()
                return
            }
            if (!adapter.isEnabled) {
                Toast.makeText(this, "Aktifkan Bluetooth terlebih dahulu", Toast.LENGTH_LONG).show()
                return
            }

            val alamatTersimpan = penyimpanan.getString("printer_bluetooth_struk", null)
            val printerTersimpan = adapter.bondedDevices.firstOrNull {
                it.address == alamatTersimpan
            }

            if (printerTersimpan != null) {
                cetakStrukBluetooth(printerTersimpan, 32, transaksi, true)
            } else {
                tampilkanDaftarPrinterStruk(transaksi)
            }
        } catch (e: SecurityException) {
            Toast.makeText(this, "Izin Bluetooth belum diberikan", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Bluetooth gagal: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun tampilkanDaftarPrinterStruk(transaksi: TransaksiDatabase) {
        try {
            val adapter = adapterBluetooth()
            if (adapter == null) {
                Toast.makeText(this, "Perangkat tidak mendukung Bluetooth", Toast.LENGTH_LONG).show()
                return
            }
            if (!adapter.isEnabled) {
                Toast.makeText(this, "Aktifkan Bluetooth terlebih dahulu", Toast.LENGTH_LONG).show()
                return
            }

            val perangkat = adapter.bondedDevices.toList()
            if (perangkat.isEmpty()) {
                AlertDialog.Builder(this)
                    .setTitle(terjemahUi("BELUM ADA PRINTER"))
                    .setMessage(terjemahUi("Pairing printer Bluetooth melalui Pengaturan Android terlebih dahulu."))
                    .setPositiveButton("MENGERTI", null)
                    .show()
                return
            }

            val nama = perangkat.map {
                "${it.name ?: "Perangkat Bluetooth"}\n${it.address}"
            }.toTypedArray()

            AlertDialog.Builder(this)
                .setTitle(terjemahUi("PILIH PRINTER UNTUK STRUK"))
                .setItems(nama) { _, posisi ->
                    penyimpanan.edit()
                        .putString("printer_bluetooth_struk", perangkat[posisi].address)
                        .apply()
                    cetakStrukBluetooth(perangkat[posisi], 32, transaksi)
                }
                .setNegativeButton("BATAL", null)
                .show()
        } catch (e: SecurityException) {
            Toast.makeText(this, "Izin Bluetooth belum diberikan", Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Bluetooth gagal: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun izinBluetoothConnectDiberikan(): Boolean {
        return Build.VERSION.SDK_INT < 31 ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun labelPrinter(printer: BluetoothDevice): String {
        val nama = if (izinBluetoothConnectDiberikan()) {
            try {
                printer.name
            } catch (_: SecurityException) {
                null
            }
        } else {
            null
        }
        return nama ?: printer.address
    }

    private fun cetakStrukBluetooth(
        printer: BluetoothDevice,
        lebar: Int,
        transaksi: TransaksiDatabase,
        tampilkanPemilihJikaGagal: Boolean = false
    ) {
        val halamanAsal = halamanAktif

        val detail = try {
            database.ambilDetailTransaksi(transaksi.id)
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal menyiapkan struk: ${e.message}", Toast.LENGTH_LONG).show()
            return
        }

        val baris = mutableListOf<String>()
        baris.add("No: ${transaksi.nomor}")
        baris.add(
            java.text.SimpleDateFormat("dd-MM-yyyy HH:mm", Locale("id", "ID"))
                .format(java.util.Date(transaksi.tanggal))
        )
        baris.add("=".repeat(lebar))

        detail.forEach {
            baris.add(it.namaProduk)
            baris.add("${it.jumlah} x ${rupiah.format(it.hargaJual)}")
            baris.add("Subtotal: ${rupiah.format(it.subtotal)}")
        }

        baris.add("=".repeat(lebar))
        baris.add("SUBTOTAL  : ${rupiah.format(transaksi.total + transaksi.diskon)}")
        if (transaksi.diskon > 0) {
            baris.add("DISKON    : ${rupiah.format(transaksi.diskon)}")
        }
        baris.add("TOTAL     : ${rupiah.format(transaksi.total)}")
        if (transaksi.bayar == 0L && transaksi.total > 0L) {
            baris.add("PEMBAYARAN: TIDAK DIINPUT")
        } else {
            baris.add("BAYAR     : ${rupiah.format(transaksi.bayar)}")
            baris.add("KEMBALIAN : ${rupiah.format(transaksi.kembalian)}")
        }
        baris.add("=".repeat(lebar))

        Toast.makeText(this, "Menghubungkan ke printer...", Toast.LENGTH_SHORT).show()

        Thread {
            var socket: BluetoothSocket? = null
            try {
                if (Build.VERSION.SDK_INT >= 31 &&
                    checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    throw SecurityException("Izin Bluetooth belum diberikan")
                }
                val uuid = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
                socket = printer.createRfcommSocketToServiceRecord(uuid)
                socket.connect()

                val output = socket.outputStream

                fun kirim(vararg data: Int) {
                    output.write(data.map { it.toByte() }.toByteArray())
                }

                fun teks(nilai: String) {
                    output.write(nilai.toByteArray(Charsets.US_ASCII))
                    output.write(byteArrayOf(0x0A))
                }

                kirim(0x1B, 0x40)
                kirim(0x1B, 0x61, 1)
                kirim(0x1B, 0x45, 1)
                teks(namaToko.take(lebar))
                teks("STRUK PEMBELIAN")

                val nomorTeleponToko = penyimpanan
                    .getString("nomor_telepon_toko", "")
                    ?.trim()
                    .orEmpty()

                if (nomorTeleponToko.isNotEmpty()) {
                    teks("Telp: $nomorTeleponToko".take(lebar))
                }

                kirim(0x1B, 0x45, 0)

                kirim(0x1B, 0x61, 0)
                baris.forEach { barisTeks ->
                    if (barisTeks.isEmpty()) {
                        teks("")
                    } else {
                        barisTeks.chunked(lebar).forEach { teks(it) }
                    }
                }

                kirim(0x1B, 0x61, 1)
                kirim(0x1B, 0x45, 1)
                teks("TERIMA KASIH")
                kirim(0x1B, 0x45, 0)
                teks("")
                teks("")
                teks("")
                output.flush()

                jalankanDiUiJikaAktif {
                    Toast.makeText(this, "Struk berhasil dikirim ke printer", Toast.LENGTH_LONG).show()
                    bukaHalaman(halamanAsal)
                }
            } catch (e: Exception) {
                jalankanDiUiJikaAktif {
                    if (tampilkanPemilihJikaGagal) {
                        AlertDialog.Builder(this)
                            .setTitle(terjemahUi("PRINTER TIDAK TERHUBUNG"))
                            .setMessage(terjemahUi("Gagal mencetak ke ${labelPrinter(printer)}. Pilih printer lain?"))
                            .setPositiveButton("PILIH PRINTER LAIN") { _, _ ->
                                tampilkanDaftarPrinterStruk(transaksi)
                            }
                            .setNegativeButton("NANTI", null)
                            .show()
                    } else {
                        Toast.makeText(this, "Gagal mencetak struk: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }
            } finally {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
            }
        }.start()
    }

    private fun pilihLebarKertas(printer: BluetoothDevice) {
        val ukuran = arrayOf("Thermal 58 mm", "Thermal 80 mm")
        AlertDialog.Builder(this)
            .setTitle(terjemahUi("UKURAN KERTAS PRINTER"))
            .setItems(ukuran) { _, posisi ->
                cetakLaporanBluetooth(printer, if (posisi == 0) 32 else 48)
            }
            .setNegativeButton("BATAL", null)
            .show()
    }

    private fun cetakLaporanBluetooth(printer: BluetoothDevice, lebar: Int) {
        val baris = try {
            buatBarisEkspor()
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal menyiapkan laporan: ${e.message}", Toast.LENGTH_LONG).show()
            return
        }

        Toast.makeText(this, "Menghubungkan ke printer...", Toast.LENGTH_SHORT).show()

        Thread {
            var socket: BluetoothSocket? = null
            try {
                if (Build.VERSION.SDK_INT >= 31 &&
                    checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    throw SecurityException("Izin Bluetooth belum diberikan")
                }
                val uuid = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
                socket = printer.createRfcommSocketToServiceRecord(uuid)
                socket.connect()

                val output = socket.outputStream

                fun kirim(vararg data: Int) {
                    output.write(data.map { it.toByte() }.toByteArray())
                }

                fun teks(teks: String) {
                    output.write(teks.toByteArray(Charsets.US_ASCII))
                    output.write(byteArrayOf(0x0A))
                }

                kirim(0x1B, 0x40) // Inisialisasi printer
                kirim(0x1B, 0x61, 1) // Rata tengah
                kirim(0x1B, 0x45, 1)
                teks("LAPORAN PENJUALAN")
                kirim(0x1B, 0x45, 0)
                teks(namaToko.take(lebar))
                teks("=".repeat(lebar))

                kirim(0x1B, 0x61, 0) // Rata kiri
                baris.forEach { barisTeks ->
                    if (barisTeks.isEmpty()) {
                        teks("")
                    } else {
                        barisTeks.chunked(lebar).forEach { teks(it) }
                    }
                }

                teks("=".repeat(lebar))
                kirim(0x1B, 0x61, 1)
                teks("TERIMA KASIH")
                teks("")
                teks("")
                teks("")
                output.flush()

                jalankanDiUiJikaAktif {
                    Toast.makeText(
                        this,
                        "Laporan berhasil dikirim ke printer",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } catch (e: Exception) {
                jalankanDiUiJikaAktif {
                    Toast.makeText(
                        this,
                        "Gagal mencetak: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } finally {
                try {
                    socket?.close()
                } catch (_: Exception) {
                }
            }
        }.start()
    }

    private fun cetakLaporan() {
        Toast.makeText(
            this,
            "Menyiapkan PDF laporan...",
            Toast.LENGTH_SHORT
        ).show()

        Thread {
            try {
                val file = buatPdfLaporan()

                val pesanArsip = try {
                    val arsip = arsipkanFileEkspor(file, "Laporan")
                    "PDF laporan tersimpan: ${arsip.name}"
                } catch (e: Exception) {
                    "Arsip PDF gagal: ${e.message}. PDF sementara tetap tersedia."
                }

                jalankanDiUiJikaAktif {
                    Toast.makeText(
                        this,
                        pesanArsip,
                        Toast.LENGTH_SHORT
                    ).show()

                    val uri = FileProvider.getUriForFile(
                        this,
                        "$packageName.fileprovider",
                        file
                    )

                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/pdf")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }

                    startActivity(Intent.createChooser(intent, "Buka atau cetak laporan"))
                }
            } catch (e: Exception) {
                jalankanDiUiJikaAktif {
                    Toast.makeText(
                        this,
                        "Gagal membuka laporan: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    override fun onDestroy() {
        database.close()
        super.onDestroy()
    }
}
