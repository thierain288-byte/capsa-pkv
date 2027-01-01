package com.capsa.pkvreader

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Activity
import android.app.Dialog
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.Base64
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class MainActivity : AppCompatActivity() {

    private lateinit var etRoomCode: EditText
    private lateinit var etServerUrl: EditText
    private lateinit var rgRole: RadioGroup
    private lateinit var rbP1: RadioButton
    private lateinit var rbP2: RadioButton
    private lateinit var rbP3: RadioButton
    private lateinit var rbInduk: RadioButton
    private lateinit var rgEngine: RadioGroup
    private lateinit var rbLocal: RadioButton
    private lateinit var rbServerAi: RadioButton
    private lateinit var rgTrigger: RadioGroup
    private lateinit var rbTriggerDisplay: RadioButton
    private lateinit var rbTriggerAuto: RadioButton
    private lateinit var rgTableMode: RadioGroup
    private lateinit var rbModeLawan: RadioButton
    private lateinit var rbModeSeri: RadioButton
    private lateinit var cbAutoArrange: CheckBox
    private lateinit var cbAutoEnemyDetect: CheckBox
    private lateinit var tvAuthBadge: TextView
    private lateinit var tvStatus: TextView
    private lateinit var btnStart: Button
    private lateinit var btnStop: Button

    @Volatile
    private var activeEngineMode: String = "local"
    private var overlayPrompted: Boolean = false
    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null

    private val statusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val msg = intent?.getStringExtra(ScreenScanService.EXTRA_STATUS_MSG) ?: return
            tvStatus.text = msg
        }
    }

    private val notifPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        ensureOverlayThenCapture()
    }

    private val overlayPermLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        requestScreenCapture()
    }

    private val cameraPermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        openIndukDialog()
    }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        pendingFileCallback?.onReceiveValue(uris)
        pendingFileCallback = null
    }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && result.data != null) {
            val room = currentRoomCode()
            val serverUrl = currentServerUrl()
            val slot = selectedRole()
            val engine = selectedEngine()
            val triggerMode = selectedTriggerMode()
            val tableMode = selectedTableMode()
            val autoArrange = cbAutoArrange.isChecked
            val autoEnemyDetect = cbAutoEnemyDetect.isChecked

            savePrefs(room, slot, serverUrl, engine, triggerMode, tableMode, autoArrange, autoEnemyDetect)

            val svcIntent = Intent(this, ScreenScanService::class.java).apply {
                action = ScreenScanService.ACTION_START
                putExtra(ScreenScanService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenScanService.EXTRA_RESULT_DATA, result.data)
                putExtra(ScreenScanService.EXTRA_ROOM_CODE, room)
                putExtra(ScreenScanService.EXTRA_SLOT, slot)
                putExtra(ScreenScanService.EXTRA_SERVER_URL, serverUrl)
                putExtra(ScreenScanService.EXTRA_SCAN_ENGINE, engine)
                putExtra(ScreenScanService.EXTRA_TRIGGER_MODE, triggerMode)
                putExtra(ScreenScanService.EXTRA_TABLE_MODE, tableMode)
                putExtra(ScreenScanService.EXTRA_AUTO_ARRANGE, autoArrange)
                putExtra(ScreenScanService.EXTRA_AUTO_ENEMY_DETECT, autoEnemyDetect)
            }
            ContextCompat.startForegroundService(this, svcIntent)
            val engineLabel = if (engine == "local") "Lokal Cepat" else "AI Server"
            val modeLabel = if (tableMode == "seri") "MODE SERI" else "LAWAN"
            val autoLabel = if (autoArrange) "Susun Otomatis ON" else "Manual"
            val enemyLabel = if (autoEnemyDetect) "Musuh Auto ON" else "Musuh Manual"
            tvStatus.text = "Aktif PKV v2.11 ($slot · $room · $modeLabel · $autoLabel · $enemyLabel · $engineLabel). Buka aplikasi PKV Games!"
        } else {
            Toast.makeText(this, "Izin tangkap layar dibatalkan", Toast.LENGTH_SHORT).show()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun currentRoomCode(): String =
        etRoomCode.text.toString().trim().uppercase()
            .replace(Regex("[^A-Z0-9]"), "").ifEmpty { "5396" }

    private fun currentServerUrl(): String =
        ScreenScanService.normalizeBaseUrl(etServerUrl.text.toString())

    private fun selectedRole(): String = when (rgRole.checkedRadioButtonId) {
        rbP2.id -> "p2"
        rbP3.id -> "p3"
        rbInduk.id -> "induk"
        else -> "p1"
    }

    private fun selectedEngine(): String =
        if (rgEngine.checkedRadioButtonId == rbServerAi.id) "server" else "local"

    private fun selectedTriggerMode(): String =
        if (rgTrigger.checkedRadioButtonId == rbTriggerDisplay.id) "display" else "auto"

    private fun selectedTableMode(): String =
        if (rgTableMode.checkedRadioButtonId == rbModeSeri.id) "seri" else "lawan"

    private fun savePrefs(
        room: String,
        role: String,
        serverUrl: String,
        engine: String,
        triggerMode: String,
        tableMode: String,
        autoArrange: Boolean,
        autoEnemyDetect: Boolean
    ) {
        getSharedPreferences("capsa_pkv_prefs", MODE_PRIVATE).edit()
            .putString("room", room)
            .putString("slot", role)
            .putString("serverUrl", serverUrl)
            .putString("engine", engine)
            .putString("triggerMode", triggerMode)
            .putString("tableMode", tableMode)
            .putBoolean("autoArrange", autoArrange)
            .putBoolean("autoEnemyDetect", autoEnemyDetect)
            .apply()
    }

    private fun refreshRoleButtons() {
        val isInduk = rgRole.checkedRadioButtonId == rbInduk.id
        if (isInduk) {
            btnStart.text = "2. BUKA DISPLAY INDUK (PKV 4HP)"
            btnStop.visibility = View.GONE
        } else {
            btnStart.text = "2. MULAI SIAGA SCAN PKV GAMES"
            btnStop.visibility = View.VISIBLE
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#0B1310"))
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(28))
        }
        scroll.addView(root)

        fun label(text: String, topMarginDp: Int = 14): TextView = TextView(this).apply {
            this.text = text
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            val lp = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            lp.topMargin = dp(topMarginDp)
            layoutParams = lp
        }

        root.addView(TextView(this).apply {
            text = "PKV Capsa 4 HP · v2.11 (Auto Deteksi Musuh + Keliling / SERI 0-0-0)"
            setTextColor(Color.WHITE)
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Kalibrasi 52 kartu PKV + Deteksi Musuh Otomatis (Landscape & Portrait) · Auto-URL"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
        })

        root.addView(label("Kode Kamar (sama di semua 4 HP):", 16))
        etRoomCode = EditText(this).apply {
            setText("5396")
            hint = "Contoh: 5396"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#64748B"))
            setBackgroundColor(Color.parseColor("#131F1B"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
            filters = arrayOf(InputFilter.LengthFilter(8))
        }
        root.addView(etRoomCode)

        root.addView(label("Pilih Peran HP ini:"))
        rbP1 = RadioButton(this).apply { id = View.generateViewId(); text = "P1"; setTextColor(Color.WHITE) }
        rbP2 = RadioButton(this).apply { id = View.generateViewId(); text = "P2"; setTextColor(Color.WHITE) }
        rbP3 = RadioButton(this).apply { id = View.generateViewId(); text = "P3"; setTextColor(Color.WHITE) }
        rbInduk = RadioButton(this).apply { id = View.generateViewId(); text = "INDUK"; setTextColor(Color.parseColor("#34D399")); setTypeface(null, Typeface.BOLD) }
        rgRole = RadioGroup(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(rbP1, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(rbP2, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(rbP3, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(rbInduk, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f))
        }
        root.addView(rgRole)

        root.addView(label("Mesin Pembaca Kartu PKV:"))
        rbLocal = RadioButton(this).apply { id = View.generateViewId(); text = "Lokal HP PKV (Kalibrasi 52 Kartu · Tanpa Limit)"; setTextColor(Color.parseColor("#34D399")); setTypeface(null, Typeface.BOLD) }
        rbServerAi = RadioButton(this).apply { id = View.generateViewId(); text = "AI Server (Cadangan)"; setTextColor(Color.WHITE) }
        rgEngine = RadioGroup(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(rbLocal)
            addView(rbServerAi)
        }
        root.addView(rgEngine)

        root.addView(label("Cara Tangkap 13 Kartu Meja PKV:"))
        rbTriggerAuto = RadioButton(this).apply { id = View.generateViewId(); text = "Otomatis Kilat Saat 13 Kartu Tampil"; setTextColor(Color.parseColor("#34D399")); setTypeface(null, Typeface.BOLD) }
        rbTriggerDisplay = RadioButton(this).apply { id = View.generateViewId(); text = "Hanya Saat Tekan DISPLAY Induk"; setTextColor(Color.WHITE) }
        rgTrigger = RadioGroup(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(rbTriggerAuto)
            addView(rbTriggerDisplay)
        }
        root.addView(rgTrigger)

        root.addView(label("Mode Meja Tim (Sinkron 1 Ketuk Semua HP):"))
        rbModeLawan = RadioButton(this).apply {
            id = View.generateViewId()
            text = "LAWAN (Normal · Pakai Susunan Induk / Terbaik)"
            setTextColor(Color.WHITE)
        }
        rbModeSeri = RadioButton(this).apply {
            id = View.generateViewId()
            text = "SERI (Tim Tanpa Lawan · Target 0-0-0 + Jeda OK)"
            setTextColor(Color.parseColor("#C4B5FD"))
            setTypeface(null, Typeface.BOLD)
        }
        rgTableMode = RadioGroup(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(rbModeLawan)
            addView(rbModeSeri)
        }
        root.addView(rgTableMode)

        cbAutoArrange = CheckBox(this).apply {
            text = "Susun Otomatis 13 Kartu & Tap OK (Jeda Alami P1→P2→P3)"
            setTextColor(Color.parseColor("#34D399"))
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            isChecked = true
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(8)
            layoutParams = lp
        }
        root.addView(cbAutoArrange)

        cbAutoEnemyDetect = CheckBox(this).apply {
            text = "Deteksi Musuh Otomatis (Ada=Raja Keliling · Kosong=SERI 0-0-0)"
            setTextColor(Color.parseColor("#FBBF24"))
            textSize = 12.5f
            setTypeface(null, Typeface.BOLD)
            isChecked = true
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(4)
            layoutParams = lp
        }
        root.addView(cbAutoEnemyDetect)

        val btnAccessibility = Button(this).apply {
            text = "AKTIFKAN IZIN AKSESIBILITAS (SUSUN OTOMATIS)"
            setBackgroundColor(Color.parseColor("#4F46E5"))
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            textSize = 12f
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46))
            lp.topMargin = dp(8)
            layoutParams = lp
            setOnClickListener {
                try {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    Toast.makeText(
                        this@MainActivity,
                        "Pilih 'PKV Capsa 4HP' lalu aktifkan Sakelar Aksesibilitas",
                        Toast.LENGTH_LONG
                    ).show()
                } catch (_: Exception) {
                    Toast.makeText(this@MainActivity, "Buka Pengaturan > Aksesibilitas secara manual", Toast.LENGTH_LONG).show()
                }
            }
        }
        root.addView(btnAccessibility)

        root.addView(label("URL Server Sinkron:"))
        etServerUrl = EditText(this).apply {
            setText(ScreenScanService.DEFAULT_BASE_URL)
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 12f
            setBackgroundColor(Color.parseColor("#131F1B"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        root.addView(etServerUrl)
        val tvServerWarn = TextView(this).apply {
            text = "Otomatis terkunci ke https://capsa-susun-scanner.ai.studio (tidak perlu copy-paste URL lagi) agar 3 HP sinkron lancar!"
            setTextColor(Color.parseColor("#6EE7B7"))
            textSize = 11f
            setBackgroundColor(Color.parseColor("#0F241D"))
            setPadding(dp(10), dp(8), dp(10), dp(8))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(6)
            layoutParams = lp
            visibility = View.VISIBLE
        }
        root.addView(tvServerWarn)

        tvAuthBadge = TextView(this).apply {
            text = "Sesi Server: Cek..."
            setTextColor(Color.parseColor("#FBBF24"))
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(10)
            layoutParams = lp
        }
        root.addView(tvAuthBadge)

        val btnLogin = Button(this).apply {
            text = "1. LOGIN SERVER (WAJIB SEKALI)"
            setBackgroundColor(Color.parseColor("#F59E0B"))
            setTextColor(Color.parseColor("#0F172A"))
            setTypeface(null, Typeface.BOLD)
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
            lp.topMargin = dp(10)
            layoutParams = lp
        }
        root.addView(btnLogin)

        btnStart = Button(this).apply {
            text = "2. MULAI SIAGA SCAN PKV GAMES"
            setBackgroundColor(Color.parseColor("#10B981"))
            setTextColor(Color.parseColor("#052E16"))
            setTypeface(null, Typeface.BOLD)
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52))
            lp.topMargin = dp(10)
            layoutParams = lp
        }
        root.addView(btnStart)

        btnStop = Button(this).apply {
            text = "BERHENTI"
            setBackgroundColor(Color.parseColor("#EF4444"))
            setTextColor(Color.WHITE)
            setTypeface(null, Typeface.BOLD)
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
            lp.topMargin = dp(10)
            layoutParams = lp
        }
        root.addView(btnStop)

        tvStatus = TextView(this).apply {
            text = "Status: Siap pakai (Khusus PKV Games). Pilih P1/P2/P3 atau INDUK lalu tekan tombol hijau."
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 13f
            setBackgroundColor(Color.parseColor("#131F1B"))
            setPadding(dp(14), dp(14), dp(14), dp(14))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(16)
            layoutParams = lp
        }
        root.addView(tvStatus)

        setContentView(scroll)

        val prefs = getSharedPreferences("capsa_pkv_prefs", MODE_PRIVATE)
        prefs.getString("room", null)?.let { etRoomCode.setText(it) }
        val savedRawUrl = prefs.getString("serverUrl", null).orEmpty()
        val normalizedUrl = ScreenScanService.normalizeBaseUrl(savedRawUrl)
        etServerUrl.setText(normalizedUrl)
        if (savedRawUrl.trim().trimEnd('/') != normalizedUrl) {
            prefs.edit().putString("serverUrl", normalizedUrl).apply()
        }
        tvServerWarn.visibility = View.VISIBLE
        when (prefs.getString("slot", "p1")) {
            "p2" -> rgRole.check(rbP2.id)
            "p3" -> rgRole.check(rbP3.id)
            "induk" -> rgRole.check(rbInduk.id)
            else -> rgRole.check(rbP1.id)
        }
        when (prefs.getString("engine", "local")) {
            "server" -> rgEngine.check(rbServerAi.id)
            else -> rgEngine.check(rbLocal.id)
        }
        when (prefs.getString("triggerMode", "auto")) {
            "display" -> rgTrigger.check(rbTriggerDisplay.id)
            else -> rgTrigger.check(rbTriggerAuto.id)
        }
        when (prefs.getString("tableMode", "lawan")) {
            "seri" -> rgTableMode.check(rbModeSeri.id)
            else -> rgTableMode.check(rbModeLawan.id)
        }
        cbAutoArrange.isChecked = prefs.getBoolean("autoArrange", true)
        cbAutoEnemyDetect.isChecked = prefs.getBoolean("autoEnemyDetect", true)
        activeEngineMode = selectedEngine()

        rgEngine.setOnCheckedChangeListener { _, _ ->
            activeEngineMode = selectedEngine()
        }
        rgRole.setOnCheckedChangeListener { _, _ -> refreshRoleButtons() }
        refreshRoleButtons()

        btnLogin.setOnClickListener {
            openLoginDialog()
        }

        btnStart.setOnClickListener {
            val room = currentRoomCode()
            val role = selectedRole()
            val serverUrl = currentServerUrl()
            val engine = selectedEngine()
            val triggerMode = selectedTriggerMode()
            val tableMode = selectedTableMode()
            val autoArrange = cbAutoArrange.isChecked
            val autoEnemyDetect = cbAutoEnemyDetect.isChecked
            savePrefs(room, role, serverUrl, engine, triggerMode, tableMode, autoArrange, autoEnemyDetect)
            if (autoArrange && role != "induk" && !PkvAutoTapService.isReady()) {
                Toast.makeText(
                    this,
                    "Tips: Aktifkan Izin Aksesibilitas agar Susun Otomatis bisa tap 13 kartu & OK!",
                    Toast.LENGTH_LONG
                ).show()
            }

            if (role == "induk") {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                    != PackageManager.PERMISSION_GRANTED
                ) {
                    cameraPermLauncher.launch(Manifest.permission.CAMERA)
                } else {
                    openIndukDialog()
                }
                return@setOnClickListener
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                ensureOverlayThenCapture()
            }
        }

        btnStop.setOnClickListener {
            val stopIntent = Intent(this, ScreenScanService::class.java).apply {
                action = ScreenScanService.ACTION_STOP
            }
            startService(stopIntent)
            tvStatus.text = "Status: Dihentikan."
        }

        updateLoginBadge()
    }

    private fun updateLoginBadge() {
        val serverUrl = currentServerUrl()
        val cookie = CookieManager.getInstance().getCookie(serverUrl).orEmpty()
        val loggedIn = getSharedPreferences("capsa_pkv_prefs", MODE_PRIVATE)
            .getBoolean("serverLoggedIn", false)
        if (cookie.isNotBlank() && loggedIn) {
            tvAuthBadge.text = "Sesi Server: Tersimpan (Siap dipakai)"
            tvAuthBadge.setTextColor(Color.parseColor("#34D399"))
        } else {
            tvAuthBadge.text = "Sesi Server: Belum login — tekan tombol 1 dulu"
            tvAuthBadge.setTextColor(Color.parseColor("#FBBF24"))
        }
    }

    private fun openLoginDialog() {
        val serverUrl = currentServerUrl()
        val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B1310"))
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#131F1B"))
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        val tvTitle = TextView(this).apply {
            text = "Login Google lalu tunggu halaman Capsa muncul..."
            setTextColor(Color.WHITE)
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnClose = Button(this).apply {
            text = "Tutup"
            setBackgroundColor(Color.parseColor("#10B981"))
            setTextColor(Color.parseColor("#052E16"))
            setTypeface(null, Typeface.BOLD)
            setOnClickListener {
                CookieManager.getInstance().flush()
                updateLoginBadge()
                dialog.dismiss()
            }
        }
        topBar.addView(tvTitle)
        topBar.addView(btnClose)
        box.addView(topBar)

        val webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.userAgentString = settings.userAgentString.replace("; wv", "")
        }

        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(webView, true)

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean = false

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url != null &&
                    url.startsWith(serverUrl) &&
                    !url.contains("__cookie_check") &&
                    !url.contains("applet-auth")
                ) {
                    cm.flush()
                    getSharedPreferences("capsa_pkv_prefs", MODE_PRIVATE)
                        .edit()
                        .putBoolean("serverLoggedIn", true)
                        .apply()
                    tvTitle.text = "Login berhasil! Tekan Tutup lalu tekan 2. MULAI."
                    updateLoginBadge()
                }
            }
        }

        box.addView(webView)
        dialog.setContentView(box)
        dialog.setOnDismissListener {
            webView.destroy()
            updateLoginBadge()
        }
        dialog.show()
        webView.loadUrl(serverUrl)
    }

    inner class AndroidScannerBridge {
        @JavascriptInterface
        fun isAvailable(): Boolean = true

        @JavascriptInterface
        fun getEngineMode(): String = activeEngineMode

        @JavascriptInterface
        fun getGamePlatform(): String = "pkv"

        @JavascriptInterface
        fun scanBase64(base64: String, platform: String, maxCards: Int): String {
            return try {
                val clean = base64.substringAfter(",")
                val bytes = Base64.decode(clean, Base64.DEFAULT)
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                    ?: return JSONObject().put("error", "Gagal membaca gambar").toString()
                val cards = try {
                    LocalCardReader.recognizeCards(
                        bmp,
                        "pkv",
                        maxCards.coerceIn(1, 39),
                        allowRotated = true
                    )
                } finally {
                    bmp.recycle()
                }
                val arr = JSONArray()
                cards.forEach { arr.put(it) }
                JSONObject().put("cards", arr).toString()
            } catch (e: Exception) {
                JSONObject().put("error", e.message ?: "Gagal scan lokal PKV").toString()
            }
        }
    }

    private fun openIndukDialog() {
        val serverUrl = currentServerUrl()
        val room = currentRoomCode()
        val engine = selectedEngine()
        val indukUrl = "$serverUrl/induk?room=$room&apk=1&engine=$engine&game=pkv"

        val dialog = Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B1310"))
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#131F1B"))
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        val tvTitle = TextView(this).apply {
            text = "HP Induk PKV · Kamar $room · Tanpa Limit"
            setTextColor(Color.parseColor("#34D399"))
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val btnMenu = Button(this).apply {
            text = "Pengaturan"
            setBackgroundColor(Color.parseColor("#1E293B"))
            setTextColor(Color.WHITE)
            textSize = 12f
            setOnClickListener {
                dialog.dismiss()
            }
        }
        topBar.addView(tvTitle)
        topBar.addView(btnMenu)
        box.addView(topBar)

        val webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.userAgentString = settings.userAgentString.replace("; wv", "")
        }

        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(webView, true)

        webView.addJavascriptInterface(AndroidScannerBridge(), "AndroidScanner")

        webView.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest?) {
                runOnUiThread {
                    request?.grant(request.resources)
                }
            }

            override fun onShowFileChooser(
                view: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                pendingFileCallback?.onReceiveValue(null)
                pendingFileCallback = filePathCallback
                return try {
                    val intent = fileChooserParams?.createIntent()
                        ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                            addCategory(Intent.CATEGORY_OPENABLE)
                            type = "image/*"
                        }
                    fileChooserLauncher.launch(intent)
                    true
                } catch (_: Exception) {
                    pendingFileCallback = null
                    false
                }
            }
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean = false

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (url != null &&
                    url.startsWith(serverUrl) &&
                    !url.contains("__cookie_check") &&
                    !url.contains("applet-auth")
                ) {
                    cm.flush()
                    getSharedPreferences("capsa_pkv_prefs", MODE_PRIVATE)
                        .edit()
                        .putBoolean("serverLoggedIn", true)
                        .apply()
                    updateLoginBadge()

                    val indukPatchJs = """
                    (function() {
                      if (window.__capsaIndukPatchInstalled) return;
                      window.__capsaIndukPatchInstalled = true;

                      var styleEl = document.createElement('style');
                      styleEl.textContent =
                        '.capsa-flip-col { display: flex !important; flex-direction: column !important; gap: 1.25rem !important; }' +
                        '.capsa-flip-col > * { margin-top: 0 !important; }' +
                        '.capsa-flip-builder { display: flex !important; flex-direction: column !important; gap: 0.75rem !important; }' +
                        '.capsa-flip-builder > * { margin-top: 0 !important; }';
                      document.head.appendChild(styleEl);

                      function findButtonExactOrSub(substr, exactOnly) {
                        var btns = document.querySelectorAll('button');
                        for (var i = 0; i < btns.length; i++) {
                          var txt = (btns[i].innerText || btns[i].textContent || '').trim();
                          if (exactOnly ? (txt === substr) : (txt.indexOf(substr) !== -1)) {
                            return btns[i];
                          }
                        }
                        return null;
                      }

                      function replaceButtonText(btn, fromStr, toStr) {
                        if (!btn) return;
                        var walker = document.createTreeWalker(btn, NodeFilter.SHOW_TEXT, null, false);
                        var node;
                        while ((node = walker.nextNode())) {
                          if (node.nodeValue && node.nodeValue.indexOf(fromStr) !== -1) {
                            node.nodeValue = node.nodeValue.split(fromStr).join(toStr);
                          }
                        }
                      }

                      var isApplying = false;
                      function applyUiPatches() {
                        if (isApplying) return;
                        isApplying = true;
                        try {
                          var btns = document.querySelectorAll('button');
                          for (var i = 0; i < btns.length; i++) {
                            var t = (btns[i].innerText || btns[i].textContent || '').trim();
                            if (t.indexOf('REFRESH DISPLAY') !== -1) {
                              replaceButtonText(btns[i], 'REFRESH DISPLAY', 'DISPLAY');
                              if (btns[i].getAttribute('data-capsa-display') !== '1') {
                                btns[i].setAttribute('data-capsa-display', '1');
                              }
                            } else if (t === 'DISPLAY') {
                              if (btns[i].getAttribute('data-capsa-display') !== '1') {
                                btns[i].setAttribute('data-capsa-display', '1');
                              }
                            }
                          }

                          var ps = document.querySelectorAll('p');
                          for (var p = 0; p < ps.length; p++) {
                            var pt = ps[p].textContent || '';
                            if (pt.indexOf('tetap tampil sampai tekan Reset Meja') !== -1) {
                              ps[p].textContent = '13 kartu sisa & susunan siap — saat ronde baru mulai, cukup tekan DISPLAY 1x untuk ganti kartu baru.';
                            } else if (pt.indexOf('Bawah 5 · Tengah 5 · Atas 3') !== -1) {
                              ps[p].textContent = pt.replace('Bawah 5 · Tengah 5 · Atas 3', 'Atas 3 · Tengah 5 · Bawah 5');
                            }
                          }

                          var s13 = document.getElementById('sisa-13');
                          if (s13) {
                            var h2 = s13.querySelector('h2');
                            if (h2 && h2.textContent && h2.textContent.indexOf('Sisa Kartu Terkunci (Reset Meja untuk ulang)') !== -1) {
                              h2.textContent = h2.textContent.replace('Sisa Kartu Terkunci (Reset Meja untuk ulang)', 'Sisa Kartu Ronde Ini (Tekan DISPLAY di ronde baru)');
                            }
                          }

                          var susunan = document.getElementById('susunan');
                          if (susunan) {
                            var sub = susunan.querySelector('p');
                            if (sub && sub.textContent && sub.textContent.indexOf('Bawah paling kuat') === 0) {
                              sub.textContent = 'Atas ringan · Tengah menengah · Bawah paling kuat · Pair tidak dipecah';
                            }
                            var listBox = susunan.querySelector('div.pt-4');
                            if (listBox) {
                              if (!listBox.classList.contains('capsa-flip-col')) {
                                listBox.classList.add('capsa-flip-col');
                              }
                              var ch = listBox.children;
                              var dividerCount = 0;
                              for (var j = 0; j < ch.length; j++) {
                                var el = ch[j];
                                var text = el.innerText || el.textContent || '';
                                var targetOrder = '';
                                if (el.getAttribute('role') === 'tablist') {
                                  targetOrder = '2';
                                } else if (text.indexOf('Terdeteksi Susunan Spesial') !== -1) {
                                  targetOrder = '1';
                                } else if (el.tagName === 'P') {
                                  targetOrder = '3';
                                } else if (text.indexOf('Atas (3 Kartu)') !== -1) {
                                  targetOrder = '4';
                                } else if (el.className && el.className.indexOf('border-t') !== -1) {
                                  dividerCount += 1;
                                  targetOrder = dividerCount === 1 ? '5' : '7';
                                } else if (text.indexOf('Tengah (5 Kartu)') !== -1) {
                                  targetOrder = '6';
                                } else if (text.indexOf('Bawah (5 Kartu)') !== -1) {
                                  targetOrder = '8';
                                }
                                if (targetOrder && el.style.order !== targetOrder) {
                                  el.style.order = targetOrder;
                                }
                              }
                            }
                          }

                          var builder = document.getElementById('susun-induk-raja');
                          if (builder) {
                            var divs = builder.querySelectorAll('div');
                            for (var d = 0; d < divs.length; d++) {
                              var dc = divs[d].children;
                              if (dc.length === 3 &&
                                  (dc[0].textContent || '').indexOf('BAWAH (') !== -1 &&
                                  (dc[1].textContent || '').indexOf('TENGAH (') !== -1 &&
                                  (dc[2].textContent || '').indexOf('ATAS (') !== -1) {
                                if (!divs[d].classList.contains('capsa-flip-builder')) {
                                  divs[d].classList.add('capsa-flip-builder');
                                }
                                if (dc[2].style.order !== '1') dc[2].style.order = '1';
                                if (dc[1].style.order !== '2') dc[1].style.order = '2';
                                if (dc[0].style.order !== '3') dc[0].style.order = '3';
                                break;
                              }
                            }
                          }
                        } finally {
                          isApplying = false;
                        }
                      }

                      var bypassClick = false;
                      var resettingNow = false;
                      document.addEventListener('click', function(e) {
                        if (bypassClick) return;
                        var btn = e.target && e.target.closest ? e.target.closest('button') : null;
                        if (!btn) return;
                        var label = (btn.innerText || btn.textContent || '').trim();
                        if (btn.getAttribute('data-capsa-display') !== '1' && label !== 'DISPLAY' && label !== 'REFRESH DISPLAY') {
                          return;
                        }
                        if (resettingNow) {
                          e.preventDefault();
                          e.stopImmediatePropagation();
                          return;
                        }

                        var bodyTxt = document.body ? (document.body.innerText || '') : '';
                        var hasFullRound =
                          bodyTxt.indexOf('P1: 13/13 | P2: 13/13 | P3: 13/13') !== -1 ||
                          bodyTxt.indexOf('Masuk 39/39') !== -1 ||
                          bodyTxt.indexOf('Sisa Kartu Terkunci') !== -1 ||
                          bodyTxt.indexOf('Sisa Kartu Ronde Ini') !== -1;

                        if (!hasFullRound) return;

                        var resetBtn = findButtonExactOrSub('Reset Meja', false);
                        if (!resetBtn) return;

                        e.preventDefault();
                        e.stopImmediatePropagation();
                        resettingNow = true;

                        resetBtn.click();

                        var tries = 0;
                        var timer = setInterval(function() {
                          tries += 1;
                          var txtNow = document.body ? (document.body.innerText || '') : '';
                          var cleared =
                            txtNow.indexOf('Masuk 0/39') !== -1 &&
                            txtNow.indexOf('Sisa Kartu Terkunci') === -1 &&
                            txtNow.indexOf('Sisa Kartu Ronde Ini') === -1;
                          if ((cleared && tries >= 2) || tries >= 10) {
                            clearInterval(timer);
                            setTimeout(function() {
                              resettingNow = false;
                              var targetBtn =
                                document.querySelector('button[data-capsa-display="1"]') ||
                                findButtonExactOrSub('DISPLAY', true) ||
                                findButtonExactOrSub('REFRESH DISPLAY', false);
                              if (targetBtn) {
                                bypassClick = true;
                                targetBtn.click();
                                setTimeout(function() { bypassClick = false; }, 120);
                              }
                            }, 240);
                          }
                        }, 50);
                      }, true);

                      applyUiPatches();
                      var obs = new MutationObserver(function() {
                        applyUiPatches();
                      });
                      if (document.body) {
                        obs.observe(document.body, { childList: true, subtree: true, characterData: true });
                      }
                    })();
                    """.trimIndent()
                    view?.evaluateJavascript(indukPatchJs, null)
                }
            }
        }

        box.addView(webView)
        dialog.setContentView(box)
        dialog.setOnDismissListener {
            pendingFileCallback?.onReceiveValue(null)
            pendingFileCallback = null
            webView.destroy()
            updateLoginBadge()
        }
        dialog.show()
        webView.loadUrl(indukUrl)
        tvStatus.text = "Mode Induk PKV aktif (Kamar $room · Tanpa Limit)."
    }

    override fun onStart() {
        super.onStart()
        updateLoginBadge()
        val filter = IntentFilter(ScreenScanService.ACTION_STATUS_BROADCAST)
        ContextCompat.registerReceiver(
            this,
            statusReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStop() {
        super.onStop()
        try {
            unregisterReceiver(statusReceiver)
        } catch (_: Exception) {
        }
    }

    private fun ensureOverlayThenCapture() {
        if (!Settings.canDrawOverlays(this) && !overlayPrompted) {
            overlayPrompted = true
            Toast.makeText(
                this,
                "Aktifkan 'Tampil di atas aplikasi lain' agar Koin Mengambang PKV muncul!",
                Toast.LENGTH_LONG
            ).show()
            try {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                overlayPermLauncher.launch(intent)
                return
            } catch (_: Exception) {
            }
        }
        requestScreenCapture()
    }

    private fun requestScreenCapture() {
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(mpm.createScreenCaptureIntent())
    }
}

class PkvAutoTapService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: PkvAutoTapService? = null
            private set

        @Volatile
        var lastError: String = ""
            private set

        fun isReady(): Boolean = instance != null

        fun tap(x: Float, y: Float, durationMs: Long = 105L): Boolean {
            val svc = instance ?: run {
                lastError = "Aksesibilitas belum aktif"
                return false
            }
            return svc.performTap(x, y, durationMs)
        }
    }

    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        lastError = ""
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    }

    override fun onInterrupt() {
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    private fun performTap(x: Float, y: Float, durationMs: Long = 105L): Boolean {
        val sx = x.coerceAtLeast(4f)
        val sy = y.coerceAtLeast(4f)
        val path = Path().apply { moveTo(sx, sy) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(65L, 220L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val latch = CountDownLatch(1)
        var ok = false
        val dispatchBlock = Runnable {
            try {
                val started = dispatchGesture(gesture, object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        ok = true
                        lastError = ""
                        latch.countDown()
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        ok = false
                        lastError = "onCancelled"
                        latch.countDown()
                    }
                }, mainHandler)
                if (!started) {
                    lastError = "dispatchGesture=false"
                    latch.countDown()
                }
            } catch (e: Exception) {
                lastError = e.message ?: "dispatchException"
                latch.countDown()
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            dispatchBlock.run()
        } else {
            mainHandler.post(dispatchBlock)
        }
        try {
            if (!latch.await(1400L, TimeUnit.MILLISECONDS)) {
                lastError = "timeout"
            }
        } catch (_: InterruptedException) {
        }
        return ok
    }
}

object LocalCardReader {

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    private data class Candidate(
        val code: String,
        val score: Float,
        val cx: Int,
        val cy: Int
    )

    private data class CardRankScore(
        val rank: String,
        val score: Float
    )

    private data class PkvCardSlot(
        val index: Int,
        val box: Rect,
        val rankBox: Rect,
        val topRank: String,
        val topScore: Float,
        val secondRank: String,
        val secondScore: Float,
        val suit: String,
        val suitConf: Float
    )

    // Calibrated directly from PKV Games 52-card deck (live portrait hand + showdown)
    private val pkvRankTemplates: Map<String, List<IntArray>> = mapOf(
        "2" to listOf(
            intArrayOf(248, 510, 511, 1023, 903, 391, 14, 124, 252, 248, 480, 451, 1023, 1023)
        ),
        "3" to listOf(
            intArrayOf(1023, 1023, 1023, 958, 124, 254, 254, 79, 3, 3, 903, 975, 1022, 252),
            intArrayOf(1023, 1023, 1022, 828, 124, 254, 255, 7, 7, 263, 903, 1022, 252, 248)
        ),
        "4" to listOf(
            intArrayOf(14, 30, 62, 62, 126, 126, 254, 494, 462, 1023, 1023, 14, 30, 63),
            intArrayOf(3, 7, 15, 31, 63, 127, 119, 231, 487, 1023, 1023, 511, 15, 15),
            intArrayOf(2, 15, 31, 31, 63, 127, 255, 503, 1023, 1023, 1023, 15, 31, 31)
        ),
        "5" to listOf(
            intArrayOf(508, 510, 508, 504, 510, 510, 399, 7, 3, 3, 775, 903, 1022, 508),
            intArrayOf(508, 510, 510, 496, 508, 510, 511, 7, 7, 3, 391, 911, 1023, 510)
        ),
        "6" to listOf(
            intArrayOf(120, 252, 510, 902, 1020, 1022, 1022, 903, 771, 771, 903, 455, 510, 252)
        ),
        "7" to listOf(
            intArrayOf(510, 1023, 1023, 911, 270, 30, 28, 56, 56, 56, 120, 112, 112, 96)
        ),
        "8" to listOf(
            intArrayOf(120, 254, 511, 455, 455, 511, 510, 511, 1023, 899, 899, 967, 511, 254)
        ),
        "9" to listOf(
            intArrayOf(124, 254, 463, 455, 387, 899, 451, 455, 255, 127, 63, 3, 462, 254),
            intArrayOf(56, 252, 510, 974, 903, 903, 903, 1023, 255, 255, 135, 510, 508, 120),
            intArrayOf(252, 254, 510, 903, 903, 903, 967, 511, 511, 127, 135, 510, 510, 252)
        ),
        "10" to listOf(
            intArrayOf(284, 1022, 1023, 1023, 1011, 1011, 1011, 1011, 1011, 1011, 1011, 1011, 1023, 1023),
            intArrayOf(28, 1022, 1023, 1015, 995, 995, 999, 995, 995, 999, 999, 999, 1023, 958)
        ),
        "J" to listOf(
            intArrayOf(31, 31, 31, 14, 14, 14, 14, 14, 14, 270, 910, 398, 508, 252)
        ),
        "Q" to listOf(
            intArrayOf(124, 254, 511, 455, 455, 455, 455, 999, 1023, 1023, 511, 511, 255, 62)
        ),
        "K" to listOf(
            intArrayOf(511, 1023, 478, 476, 476, 504, 504, 504, 508, 476, 476, 462, 511, 1023)
        ),
        "A" to listOf(
            intArrayOf(28, 62, 62, 62, 127, 127, 127, 127, 119, 127, 255, 255, 503, 1015)
        )
    )

    private val belowSuitRanks = setOf("A", "2", "3", "J", "Q", "K")

    fun warmUp() {
        try {
            val dummy = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            runOcrSync(dummy)
            dummy.recycle()
        } catch (_: Exception) {
        }
    }

    // Focus on 39%..83% height of 32x18 thumb (hand card rows) and skip marquee/nav bar
    fun hasWhiteCardAreaInThumb(thumbPixels: IntArray): Boolean {
        var whiteSamples = 0
        val startIdx = 32 * 7
        val endIdx = min(thumbPixels.size, 32 * 15)
        for (i in startIdx until endIdx) {
            if (isCardFaceWhite(thumbPixels[i], relaxed = true)) {
                whiteSamples += 1
                if (whiteSamples >= 5) return true
            }
        }
        return false
    }

    // Detects a brand-new dealt PKV round (supports BOTH portrait and landscape):
    // top 3-5-5 grid is empty blue while bottom hand holds white cards
    fun isNewRoundTableOpen(bmp: Bitmap): Boolean {
        val w = bmp.width
        val h = bmp.height
        if (min(w, h) < 120) return false
        val isLandscape = w > h

        // Top 3-5-5 grid region
        val gx0 = (w * (if (isLandscape) 0.30f else 0.18f)).toInt().coerceIn(0, w - 1)
        val gx1 = (w * (if (isLandscape) 0.70f else 0.78f)).toInt().coerceIn(gx0, w - 1)
        val gy0 = (h * (if (isLandscape) 0.18f else 0.28f)).toInt().coerceIn(0, h - 1)
        val gy1 = (h * (if (isLandscape) 0.60f else 0.54f)).toInt().coerceIn(gy0, h - 1)
        var gridTotal = 0
        var gridBlue = 0
        var gridWhite = 0
        val gStepX = max(1, (gx1 - gx0) / 28)
        val gStepY = max(1, (gy1 - gy0) / 20)
        var y = gy0
        while (y <= gy1) {
            var x = gx0
            while (x <= gx1) {
                val p = bmp.getPixel(x, y)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                gridTotal += 1
                if (r > 175 && g > 175 && b > 175 && abs(r - g) < 35 && abs(g - b) < 35) {
                    gridWhite += 1
                } else if (b > 85 && b > r + 25) {
                    gridBlue += 1
                }
                x += gStepX
            }
            y += gStepY
        }
        if (gridTotal == 0) return false
        val gridBlueFrac = gridBlue.toFloat() / gridTotal.toFloat()
        val gridWhiteFrac = gridWhite.toFloat() / gridTotal.toFloat()
        val minBlue = if (isLandscape) 0.68f else 0.58f
        if (gridBlueFrac < minBlue || gridWhiteFrac > 0.12f) return false

        // Bottom hand region (landscape: 1 row at y=0.63..0.76; portrait: 2 rows at y=0.60..0.75)
        val hx0 = (w * (if (isLandscape) 0.10f else 0.08f)).toInt().coerceIn(0, w - 1)
        val hx1 = (w * (if (isLandscape) 0.92f else 0.92f)).toInt().coerceIn(hx0, w - 1)
        val hy0 = (h * (if (isLandscape) 0.62f else 0.60f)).toInt().coerceIn(0, h - 1)
        val hy1 = (h * (if (isLandscape) 0.77f else 0.75f)).toInt().coerceIn(hy0, h - 1)
        var handTotal = 0
        var handWhite = 0
        val hStepX = max(1, (hx1 - hx0) / 36)
        val hStepY = max(1, (hy1 - hy0) / 14)
        y = hy0
        while (y <= hy1) {
            var x = hx0
            while (x <= hx1) {
                val p = bmp.getPixel(x, y)
                if (isCardFaceWhite(p, relaxed = true)) {
                    handWhite += 1
                }
                handTotal += 1
                x += hStepX
            }
            y += hStepY
        }
        if (handTotal == 0) return false
        val handWhiteFrac = handWhite.toFloat() / handTotal.toFloat()
        return handWhiteFrac >= (if (isLandscape) 0.25f else 0.22f)
    }

    // Result of checking PKV table opponent seats (LEFT / TOP / RIGHT).
    // isTableValid=false means non-PKV screen / popup / lobby dialog -> ignore.
    // occupiedCount: 0..3 (2 = 3 players / NO enemy -> SERI 0-0-0; 3 = 4 players / ENEMY PRESENT -> LAWAN + RAJA KELILING).
    data class EnemyDetectResult(
        val isTableValid: Boolean,
        val occupiedCount: Int,
        val detail: String
    ) {
        val enemyPresent: Boolean?
            get() = when {
                !isTableValid || occupiedCount < 2 -> null
                occupiedCount >= 3 -> true
                else -> false
            }
    }

    private data class LandSeat(val tag: String, val av: FloatArray, val card: FloatArray)
    private data class PortSeat(val tag: String, val box: FloatArray)

    private fun boxColorMetrics(
        bmp: Bitmap,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float
    ): Triple<Float, Float, Float> {
        val w = bmp.width
        val h = bmp.height
        val ix0 = (w * x0).toInt().coerceIn(0, w - 1)
        val ix1 = (w * x1).toInt().coerceIn(ix0 + 1, w)
        val iy0 = (h * y0).toInt().coerceIn(0, h - 1)
        val iy1 = (h * y1).toInt().coerceIn(iy0 + 1, h)
        val stepX = max(1, (ix1 - ix0) / 20)
        val stepY = max(1, (iy1 - iy0) / 16)
        var total = 0
        var red = 0
        var bright = 0
        var blue = 0
        var y = iy0
        while (y < iy1) {
            var x = ix0
            while (x < ix1) {
                val p = bmp.getPixel(x, y)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                total += 1
                if (r > 150 && (r - g) > 55 && (r - b) > 45) red += 1
                if (r > 180 && g > 180 && b > 180) bright += 1
                if (b > 75 && b > r + 25) blue += 1
                x += stepX
            }
            y += stepY
        }
        if (total == 0) return Triple(0f, 0f, 0f)
        val tf = total.toFloat()
        return Triple(red / tf, bright / tf, blue / tf)
    }

    // Calibrated directly from live PKV Games Landscape (1280x576) & Portrait (576x1280) screenshots:
    // - Empty seats show pure dark blue felt (+ dark gray SIT circle in lobby).
    // - Occupied seats show bright avatar box (0.27..0.63) and/or red fanned card-backs (0.46..0.63).
    fun detectEnemyPresence(bmp: Bitmap): EnemyDetectResult {
        val w = bmp.width
        val h = bmp.height
        if (min(w, h) < 160) return EnemyDetectResult(false, 0, "small")
        val isLandscape = w > h

        val feltBoxes = if (isLandscape) {
            listOf(
                floatArrayOf(0.24f, 0.56f, 0.34f, 0.68f),
                floatArrayOf(0.66f, 0.56f, 0.76f, 0.68f)
            )
        } else {
            listOf(
                floatArrayOf(0.22f, 0.68f, 0.42f, 0.76f),
                floatArrayOf(0.58f, 0.68f, 0.78f, 0.76f)
            )
        }
        var feltOk = 0
        for (fb in feltBoxes) {
            val (_, _, blueFrac) = boxColorMetrics(bmp, fb[0], fb[1], fb[2], fb[3])
            if (blueFrac >= 0.45f) feltOk += 1
        }
        if (feltOk == 0) return EnemyDetectResult(false, 0, "non-table")

        return if (isLandscape) {
            val seats = listOf(
                LandSeat("L", floatArrayOf(0.105f, 0.40f, 0.165f, 0.51f), floatArrayOf(0.100f, 0.27f, 0.230f, 0.39f)),
                LandSeat("T", floatArrayOf(0.455f, 0.055f, 0.518f, 0.158f), floatArrayOf(0.530f, 0.055f, 0.670f, 0.180f)),
                LandSeat("R", floatArrayOf(0.830f, 0.40f, 0.892f, 0.51f), floatArrayOf(0.765f, 0.27f, 0.895f, 0.39f))
            )
            var occ = 0
            val parts = ArrayList<String>(3)
            for (s in seats) {
                val (_, avBright, _) = boxColorMetrics(bmp, s.av[0], s.av[1], s.av[2], s.av[3])
                val (cardRed, _, _) = boxColorMetrics(bmp, s.card[0], s.card[1], s.card[2], s.card[3])
                val filled = (avBright >= 0.16f) || (cardRed >= 0.20f)
                if (filled) occ += 1
                parts.add("${s.tag}:${if (filled) "1" else "0"}")
            }
            EnemyDetectResult(true, occ, "L ${parts.joinToString(",")}")
        } else {
            val seats = listOf(
                PortSeat("L", floatArrayOf(0.025f, 0.495f, 0.155f, 0.560f)),
                PortSeat("T", floatArrayOf(0.435f, 0.145f, 0.565f, 0.215f)),
                PortSeat("R", floatArrayOf(0.845f, 0.495f, 0.975f, 0.560f))
            )
            var occ = 0
            val parts = ArrayList<String>(3)
            for (s in seats) {
                val (redFrac, brightFrac, _) = boxColorMetrics(bmp, s.box[0], s.box[1], s.box[2], s.box[3])
                val filled = (redFrac >= 0.18f) || (brightFrac >= 0.14f)
                if (filled) occ += 1
                parts.add("${s.tag}:${if (filled) "1" else "0"}")
            }
            EnemyDetectResult(true, occ, "P ${parts.joinToString(",")}")
        }
    }

    fun recognizeCardsWithRotationHint(
        src: Bitmap,
        platform: String,
        maxCards: Int,
        preferredDeg: Int,
        allowFallbackRotations: Boolean = true,
        stripOnly: Boolean = true
    ): Pair<List<String>, Int> {
        val firstBmp = rotateBitmap(src, preferredDeg)
        val firstRes = try {
            scanSingleOrientation(firstBmp, maxCards, stripOnly = stripOnly)
        } finally {
            if (firstBmp !== src) firstBmp.recycle()
        }
        if (firstRes.size >= 9 || !allowFallbackRotations) {
            return firstRes to preferredDeg
        }
        // Live PKV tables (portrait OR landscape) are already upright at 0 deg; skip wasted 90/270 rotations
        val candidateDegs = if (stripOnly) {
            intArrayOf(0)
        } else {
            intArrayOf(0, 90, 270)
        }
        var bestList = firstRes
        var bestDeg = preferredDeg
        for (deg in candidateDegs) {
            if (deg == preferredDeg) continue
            val rotated = rotateBitmap(src, deg)
            val res = try {
                scanSingleOrientation(rotated, maxCards, stripOnly = stripOnly)
            } finally {
                if (rotated !== src) rotated.recycle()
            }
            if (res.size > bestList.size) {
                bestList = res
                bestDeg = deg
            }
            if (bestList.size >= 9) break
        }
        return bestList to bestDeg
    }

    fun recognizeCards(
        src: Bitmap,
        platform: String,
        maxCards: Int,
        allowRotated: Boolean = true
    ): List<String> {
        val best = scanSingleOrientation(src, maxCards, stripOnly = false)
        if (best.size >= 9 || !allowRotated) {
            return best
        }
        var topList = best
        for (deg in intArrayOf(90, 270)) {
            val rotated = rotateBitmap(src, deg)
            val res = try {
                scanSingleOrientation(rotated, maxCards, stripOnly = false)
            } finally {
                if (rotated !== src) rotated.recycle()
            }
            if (res.size > topList.size) topList = res
            if (topList.size >= 9) break
        }
        return topList
    }

    private fun scanSingleOrientation(bmp: Bitmap, maxCards: Int, stripOnly: Boolean = false): List<String> {
        // Primary: exact PKV portrait 2-row 13-card live table detector
        val pkvHand = scanPkvPortraitHand(bmp, maxCards, relaxedWhite = false)
        if (pkvHand.size >= 9) return pkvHand

        // Secondary live fallback: relaxed white threshold for Night Light / Eye Comfort / dimmed phone screens
        val relaxedHand = scanPkvPortraitHand(bmp, maxCards, relaxedWhite = true)
        if (relaxedHand.size >= 9) return relaxedHand

        // Live screen capture must never fall back to noisy full-frame ML Kit OCR (prevents 3/13 & 7/13 spam)
        if (stripOnly) {
            return emptyList()
        }

        // Gallery / camera upload fallback for showdown or cropped screenshots
        val bestHand = if (relaxedHand.size > pkvHand.size) relaxedHand else pkvHand
        val direct = scanBitmapDirect(bmp, maxCards)
        return if (direct.size > bestHand.size) direct else bestHand
    }

    private fun rotateBitmap(src: Bitmap, deg: Int): Bitmap {
        if (deg == 0) return src
        val m = Matrix().apply { postRotate(deg.toFloat()) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    private fun runOcrSync(bmp: Bitmap): Text? {
        val latch = CountDownLatch(1)
        var textResult: Text? = null
        recognizer.process(InputImage.fromBitmap(bmp, 0))
            .addOnSuccessListener {
                textResult = it
                latch.countDown()
            }
            .addOnFailureListener {
                latch.countDown()
            }
        latch.await(2500, TimeUnit.MILLISECONDS)
        return textResult
    }

    private fun isPureCardFaceWhite(p: Int): Boolean {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        return r >= 195 && g >= 190 && b >= 180 && (maxC - minC) <= 48
    }

    private fun isCardFaceWhite(p: Int, relaxed: Boolean): Boolean {
        if (!relaxed) return isPureCardFaceWhite(p)
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val lum = (30 * r + 59 * g + 11 * b) / 100
        return lum >= 145 &&
            r >= 148 &&
            g >= 132 &&
            b >= 105 &&
            (maxC - minC) <= 78 &&
            (r - max(g, b)) < 36 &&
            (b - r) < 28 &&
            (g - r) < 24
    }

    // 0=bg, 1=red, 2=black/dark, 3=blue, 4=green
    private fun classifyPkvInk(p: Int, bgLum: Int = 240): Int {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val lum = (30 * r + 59 * g + 11 * b) / 100
        if (bgLum >= 205) {
            if (r >= 170 && g >= 165 && b >= 160 && (maxC - minC) <= 45) return 0
            if (r >= 120 && r - max(g, b) >= 42) return 1
            if (b >= r + 28 && b >= g + 14 && lum < 178) return 3
            if (g >= r + 20 && g >= b + 12 && lum < 178) return 4
            if (lum < 135) return 2
            if (lum < 175 && (maxC - minC) <= 35) return 2
            return 0
        }
        val bgCut = max(132, (bgLum * 0.80f).toInt())
        if (lum >= bgCut && (maxC - minC) <= 68 && (r - max(g, b)) < 32) return 0
        if (r >= 95 && r - max(g, b) >= 34) return 1
        val colorLumCut = min(178, (bgLum * 0.82f).toInt().coerceAtLeast(125))
        if (b >= r + 24 && b >= g + 12 && lum < colorLumCut) return 3
        if (g >= r + 18 && g >= b + 10 && lum < colorLumCut) return 4
        val darkCut = min(135, (bgLum * 0.68f).toInt().coerceAtLeast(86))
        if (lum < darkCut) return 2
        val softDarkCut = min(168, (bgLum * 0.75f).toInt().coerceAtLeast(102))
        if (lum < softDarkCut && (maxC - minC) <= 38) return 2
        return 0
    }

    private fun isCoreBlackInk(p: Int, bgLum: Int = 240): Boolean {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val lum = (30 * r + 59 * g + 11 * b) / 100
        val cut = if (bgLum >= 205) 140 else min(140, (bgLum * 0.70f).toInt().coerceAtLeast(88))
        return lum < cut && (maxC - minC) <= 45
    }

    private fun isStrongPkvInk(p: Int, bgLum: Int = 240): Boolean {
        val k = classifyPkvInk(p, bgLum)
        if (k == 0) return false
        if (k == 1 || k == 3 || k == 4) return true
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val lum = (30 * r + 59 * g + 11 * b) / 100
        val cut = if (bgLum >= 205) 125 else min(125, (bgLum * 0.64f).toInt().coerceAtLeast(82))
        return lum < cut
    }

    private fun detectPkvHandBoxes(pixels: IntArray, w: Int, h: Int, relaxedWhite: Boolean = false): List<Rect> {
        if (w < 240 || h < 360) return emptyList()
        val y0 = (h * 0.44f).toInt().coerceIn(0, h - 1)
        val y1 = (h * 0.86f).toInt().coerceIn(y0, h - 1)
        val x0 = (w * 0.01f).toInt().coerceIn(0, w - 1)
        val x1 = (w * 0.99f).toInt().coerceIn(x0, w - 1)

        val minBandWhite = max(48, (w * 0.24f).toInt()) / 2
        val minBandH = max(14, (h * 0.035f).toInt())

        val rowWhiteCounts = IntArray(h)
        val rawBands = mutableListOf<Pair<Int, Int>>()
        var inBand = false
        var bandStart = 0

        for (y in y0..y1) {
            val rowOff = y * w
            var c = 0
            var x = x0
            while (x <= x1) {
                if (isCardFaceWhite(pixels[rowOff + x], relaxedWhite)) c += 1
                x += 2
            }
            rowWhiteCounts[y] = c
            if (c >= minBandWhite && !inBand) {
                inBand = true
                bandStart = y
            } else if (c < minBandWhite && inBand) {
                inBand = false
                if (y - bandStart >= minBandH) {
                    rawBands.add(bandStart to (y - 1))
                }
            }
        }
        if (inBand && (y1 - bandStart + 1) >= minBandH) {
            rawBands.add(bandStart to y1)
        }
        if (rawBands.isEmpty()) return emptyList()

        // Split any vertically merged 2-row band along its darkest horizontal valley near the vertical middle
        val bands = mutableListOf<Pair<Int, Int>>()
        val maxSingleRowH = (h * 0.105f).toInt()
        for ((by0, by1) in rawBands) {
            val ch = by1 - by0 + 1
            if (ch > maxSingleRowH) {
                val mid0 = by0 + (ch / 3)
                val mid1 = by0 + ((ch * 2) / 3)
                var bestSplitY = -1
                var bestVal = Int.MAX_VALUE
                for (sy in mid0..mid1) {
                    if (rowWhiteCounts[sy] < bestVal) {
                        bestVal = rowWhiteCounts[sy]
                        bestSplitY = sy
                    }
                }
                if (bestSplitY != -1 && (bestSplitY - by0) >= minBandH && (by1 - bestSplitY) >= minBandH) {
                    bands.add(by0 to (bestSplitY - 1))
                    bands.add((bestSplitY + 1) to by1)
                    continue
                }
            }
            bands.add(by0 to by1)
        }

        val minCardW = max(14, (w * 0.06f).toInt())
        val maxCardW = (w * 0.23f).toInt()
        val estCardW = max(minCardW + 4, (w * 0.128f).toInt())
        val boxes = mutableListOf<Rect>()

        for ((by0, by1) in bands) {
            val ch = by1 - by0 + 1
            val minColWhite = max(4, (ch * 0.14f).toInt())
            val colWhites = IntArray(w)
            var inCard = false
            var cardStart = x0
            val bandRuns = mutableListOf<IntRange>()
            for (x in x0..x1) {
                var c = 0
                for (y in by0..by1) {
                    if (isCardFaceWhite(pixels[y * w + x], relaxedWhite)) c += 1
                }
                colWhites[x] = c
                if (c >= minColWhite && !inCard) {
                    inCard = true
                    cardStart = x
                } else if (c < minColWhite && inCard) {
                    inCard = false
                    if (x - cardStart >= minCardW) {
                        bandRuns.add(cardStart..(x - 1))
                    }
                }
            }
            if (inCard && (x1 - cardStart + 1) >= minCardW) {
                bandRuns.add(cardStart..x1)
            }

            for (run in bandRuns) {
                val cw = run.last - run.first + 1
                if (cw <= maxCardW) {
                    boxes.add(Rect(run.first, by0, run.last, by1))
                } else {
                    // Split wide horizontally touching cards cleanly at column-white valleys
                    val estCount = ((cw.toFloat() / estCardW) + 0.35f).toInt().coerceIn(2, 7)
                    val stepF = cw.toFloat() / estCount
                    var prevEdge = run.first
                    for (i in 1 until estCount) {
                        val ideal = (run.first + i * stepF).toInt()
                        val searchR = max(4, (stepF * 0.22f).toInt())
                        var bestX = ideal
                        var bestW = Int.MAX_VALUE
                        val lo = (ideal - searchR).coerceAtLeast(prevEdge + minCardW)
                        val hi = (ideal + searchR).coerceAtMost(run.last - minCardW)
                        for (sx in lo..hi) {
                            if (colWhites[sx] < bestW) {
                                bestW = colWhites[sx]
                                bestX = sx
                            }
                        }
                        if (bestX - prevEdge + 1 >= minCardW) {
                            boxes.add(Rect(prevEdge, by0, bestX, by1))
                        }
                        prevEdge = bestX + 1
                    }
                    if (run.last - prevEdge + 1 >= minCardW) {
                        boxes.add(Rect(prevEdge, by0, run.last, by1))
                    }
                }
            }
        }
        return boxes
    }

    private fun extractPkvRankBox(pixels: IntArray, w: Int, h: Int, card: Rect, bgLum: Int = 240): Rect? {
        val cw = card.width() + 1
        val ch = card.height() + 1
        val ux0 = (card.left + max(2, (cw * 0.03f).toInt())).coerceIn(0, w - 1)
        val ux1 = (card.left + max(12, (cw * 0.34f).toInt())).coerceIn(ux0, w - 1)
        val uy0 = (card.top + max(2, (ch * 0.025f).toInt())).coerceIn(0, h - 1)
        val uyMax = (card.top + max(14, (ch * 0.285f).toInt())).coerceIn(uy0, h - 1)
        val maxRh = max(12, (ch * 0.225f).toInt())
        val shortActiveCut = max(10, (ch * 0.13f).toInt())
        val minActiveCut = max(4, (ch * 0.08f).toInt())

        var iy0 = -1
        var iy1 = -1
        var empty = 0
        var active = 0
        for (y in uy0..uyMax) {
            val rowOff = y * w
            var rc = 0
            for (x in ux0..ux1) {
                if (classifyPkvInk(pixels[rowOff + x], bgLum) != 0) rc += 1
            }
            if (rc >= 1) {
                if (iy0 == -1) iy0 = y
                iy1 = y
                active += 1
                empty = 0
                if (iy1 - iy0 + 1 >= maxRh) break
            } else if (iy0 != -1) {
                empty += 1
                if (active >= shortActiveCut && empty >= 1) break
                if (empty >= 2) {
                    if (active >= minActiveCut) break
                    iy0 = -1
                    iy1 = -1
                    empty = 0
                    active = 0
                }
            }
        }
        if (iy0 == -1 || iy1 - iy0 < 4) return null

        val hy1 = min(iy1, iy0 + max(5, (ch * 0.12f).toInt()))
        var firstX = -1
        var lastX = -1
        var gap = 0
        val maxGap = max(1, (cw * 0.025f).toInt())

        for (x in ux0..ux1) {
            var rc = 0
            for (y in iy0..hy1) {
                if (classifyPkvInk(pixels[y * w + x], bgLum) != 0) {
                    rc += 1
                    break
                }
            }
            if (firstX == -1) {
                if (rc > 0) {
                    firstX = x
                    lastX = x
                }
            } else {
                if (rc > 0) {
                    lastX = x
                    gap = 0
                } else {
                    gap += 1
                    if (gap > maxGap) break
                }
            }
        }
        if (firstX == -1) return null

        var iy1Tight = iy0
        empty = 0
        active = 0
        val yEndTight = min(h - 1, iy0 + maxRh - 1)
        for (y in iy0..yEndTight) {
            val rowOff = y * w
            var rc = 0
            for (x in firstX..lastX) {
                if (classifyPkvInk(pixels[rowOff + x], bgLum) != 0) {
                    rc = 1
                    break
                }
            }
            if (rc > 0) {
                iy1Tight = y
                active += 1
                empty = 0
            } else {
                empty += 1
                if (active >= shortActiveCut && empty >= 1) break
                if (active >= minActiveCut && empty >= 2) break
            }
        }
        iy1 = iy1Tight

        val minLeft = (card.left + 2).coerceAtLeast(0)
        while (firstX > minLeft) {
            var has = false
            for (y in iy0..iy1) {
                if (classifyPkvInk(pixels[y * w + (firstX - 1)], bgLum) != 0) {
                    has = true
                    break
                }
            }
            if (has) firstX -= 1 else break
        }
        val limY = min(iy1, iy0 + max(5, (ch * 0.13f).toInt()))
        val maxRight = min(w - 1, card.left + (cw * 0.34f).toInt())
        while (lastX < maxRight) {
            var has = false
            for (y in iy0..limY) {
                if (classifyPkvInk(pixels[y * w + (lastX + 1)], bgLum) != 0) {
                    has = true
                    break
                }
            }
            if (has) lastX += 1 else break
        }

        if (lastX - firstX < 3 || iy1 - iy0 < 5) return null
        return Rect(firstX, iy0, lastX, iy1)
    }

    private fun extractRankBitmap10x14(pixels: IntArray, w: Int, box: Rect, bgLum: Int = 240): IntArray {
        val bw = box.width() + 1
        val bh = box.height() + 1
        val out = IntArray(14)
        for (ry in 0 until 14) {
            val sy0 = box.top + ((ry * bh) / 14f).toInt()
            val sy1 = max(sy0 + 1, box.top + (((ry + 1) * bh) / 14f).toInt()).coerceAtMost(box.bottom + 1)
            var mask = 0
            for (rx in 0 until 10) {
                val sx0 = box.left + ((rx * bw) / 10f).toInt()
                val sx1 = max(sx0 + 1, box.left + (((rx + 1) * bw) / 10f).toInt()).coerceAtMost(box.right + 1)
                var tot = 0
                var on = 0
                for (y in sy0 until sy1) {
                    val rowOff = y * w
                    for (x in sx0 until sx1) {
                        tot += 1
                        if (classifyPkvInk(pixels[rowOff + x], bgLum) != 0) on += 1
                    }
                }
                if (tot > 0 && on * 2 >= tot) {
                    mask = mask or (1 shl (9 - rx))
                }
            }
            out[ry] = mask
        }
        return out
    }

    private fun bitCount10(v: Int): Int = Integer.bitCount(v and 0x3FF)

    private fun iou10x14(a: IntArray, b: IntArray): Float {
        var inter = 0
        var union = 0
        for (r in 0 until 14) {
            inter += bitCount10(a[r] and b[r])
            union += bitCount10(a[r] or b[r])
        }
        return if (union > 0) inter.toFloat() / union else 0f
    }

    private fun classifyPkvRank(bm: IntArray, ratio: Float): List<CardRankScore> {
        val ranked = mutableListOf<CardRankScore>()
        for ((rk, templates) in pkvRankTemplates) {
            var best = 0f
            for (tpl in templates) {
                val sc = iou10x14(bm, tpl)
                if (sc > best) best = sc
            }
            if (rk == "10" && ratio < 0.62f) best -= 0.15f
            ranked.add(CardRankScore(rk, best))
        }
        ranked.sortByDescending { it.score }
        var top = ranked[0]
        var second = ranked[1]

        // Structural PKV disambiguation for 3 vs 5
        if (top.rank == "3" || top.rank == "5") {
            var ulBits = 0
            var urBits = 0
            for (r in 2..5) {
                ulBits += Integer.bitCount((bm[r] shr 7) and 7)
                urBits += Integer.bitCount(bm[r] and 7)
            }
            val ul = ulBits / 12f
            val ur = urBits / 12f
            if (ul >= 0.58f && ur <= 0.25f && top.rank != "5") {
                second = top
                top = CardRankScore("5", max(top.score, 0.85f))
            } else if (ul <= 0.45f && ur >= 0.25f && top.rank != "3") {
                second = top
                top = CardRankScore("3", max(top.score, 0.85f))
            }
        }

        // Structural PKV disambiguation for 9 vs Q
        if (top.rank == "9" || top.rank == "Q") {
            var llBits = 0
            for (r in 8..11) {
                llBits += Integer.bitCount((bm[r] shr 7) and 7)
            }
            if (llBits <= 4 && top.rank != "9") {
                second = top
                top = CardRankScore("9", max(top.score, 0.85f))
            } else if (llBits >= 9 && top.rank != "Q") {
                second = top
                top = CardRankScore("Q", max(top.score, 0.85f))
            }
        }

        val out = mutableListOf(top)
        if (second.rank != top.rank) {
            out.add(second)
        } else if (ranked.size > 2) {
            out.add(ranked[2])
        }
        return out
    }

    private fun extractPkvSuit(
        pixels: IntArray,
        w: Int,
        h: Int,
        card: Rect,
        rbox: Rect,
        rank: String,
        bgLum: Int = 240
    ): Pair<String, Float>? {
        val below = rank in belowSuitRanks
        val cw = card.width() + 1
        val ch = card.height() + 1

        val sx0: Int
        val sx1: Int
        val sy0: Int
        val sy1: Int
        // Aspect-based narrowStrip: true for overlapped portrait cards (70x120), false for full landscape cards (80x96)
        val narrowStrip = cw < (ch * 0.62f).toInt()
        if (below) {
            sx0 = max(card.left + 1, rbox.left - 3).coerceIn(0, w - 1)
            val belowLim = if (narrowStrip) max(14, (cw * 0.42f).toInt()) else (cw * 0.23f).toInt()
            sx1 = min(card.right - 1, card.left + belowLim).coerceIn(sx0, w - 1)
            sy0 = (rbox.bottom + 1).coerceIn(0, h - 1)
            sy1 = min(card.bottom - 2, card.top + (ch * 0.44f).toInt()).coerceIn(sy0, h - 1)
        } else {
            sx0 = (rbox.right + 1).coerceIn(0, w - 1)
            val rightFrac = if (narrowStrip) 0.62f else 0.44f
            val rightLimit = min(rbox.right + max(11, (cw * (if (narrowStrip) 0.34f else 0.23f)).toInt()), card.left + (cw * rightFrac).toInt())
            sx1 = min(card.right - 1, rightLimit).coerceIn(sx0, w - 1)
            sy0 = (card.top + (ch * 0.11f).toInt()).coerceIn(0, h - 1)
            sy1 = min(card.bottom - 2, card.top + (ch * 0.44f).toInt()).coerceIn(sy0, h - 1)
        }
        if (sx1 - sx0 < 4 || sy1 - sy0 < 4) return null

        val maxSuitH = if (below) max(10, (ch * 0.18f).toInt()) else max(9, (ch * 0.145f).toInt())
        val minActiveH = max(5, (ch * 0.06f).toInt())

        var iy0 = -1
        var iy1 = -1
        var empty = 0
        var active = 0
        for (y in sy0..sy1) {
            val rowOff = y * w
            var rc = 0
            for (x in sx0..sx1) {
                if (classifyPkvInk(pixels[rowOff + x], bgLum) != 0) rc += 1
            }
            if (rc >= 1) {
                if (iy0 == -1) iy0 = y
                iy1 = y
                active += 1
                empty = 0
                if (iy1 - iy0 + 1 >= maxSuitH) break
            } else if (iy0 != -1) {
                empty += 1
                if (empty >= 2) {
                    if (active >= minActiveH) break
                    iy0 = -1
                    iy1 = -1
                    empty = 0
                    active = 0
                }
            }
        }
        if (iy0 == -1 || iy1 - iy0 < 3) return null

        val bandW = sx1 - sx0 + 1
        val strongCols = IntArray(bandW)
        val colCounts = IntArray(bandW)
        for (y in iy0..iy1) {
            val rowOff = y * w
            for (dx in 0 until bandW) {
                val p = pixels[rowOff + sx0 + dx]
                if (classifyPkvInk(p, bgLum) != 0) colCounts[dx] += 1
                if (isStrongPkvInk(p, bgLum)) strongCols[dx] += 1
            }
        }

        val searchLim = max(1, (bandW * (if (below) 0.85f else 0.78f)).toInt()).coerceAtMost(bandW)
        var bestClx = -1
        var bestCrx = -1
        var bestScore = -1f
        var dx = 0
        while (dx < bandW) {
            if (strongCols[dx] > 0) {
                val s = dx
                var mass = 0
                var mx = 0
                while (dx < bandW && strongCols[dx] > 0) {
                    val v = strongCols[dx]
                    mass += v
                    if (v > mx) mx = v
                    dx += 1
                }
                val e = dx - 1
                if ((e - s + 1) >= 3 && mx >= 3 && s < max(4, searchLim)) {
                    val sc = if (below || s <= (bandW * 0.45f).toInt()) mass.toFloat() else mass * 0.6f
                    if (sc > bestScore) {
                        bestScore = sc
                        bestClx = s
                        bestCrx = e
                    }
                }
            } else {
                dx += 1
            }
        }

        var clx: Int
        var crx: Int
        if (bestClx != -1) {
            clx = bestClx
            crx = bestCrx
            if (clx > 0 && colCounts[clx - 1] > 0 && (clx == 1 || strongCols[clx - 2] == 0)) clx -= 1
            if (crx < bandW - 1 && colCounts[crx + 1] > 0 && (crx == bandW - 2 || strongCols[crx + 2] == 0)) crx += 1
        } else {
            var pk = 0
            for (k in 1 until searchLim) {
                if (colCounts[k] > colCounts[pk]) pk = k
            }
            clx = pk
            while (clx > 0 && colCounts[clx - 1] > 0) clx -= 1
            crx = pk
            while (crx < bandW - 1 && colCounts[crx + 1] > 0) crx += 1
        }

        val fx0 = sx0 + clx
        val fx1 = sx0 + crx
        val yCap = min(sy1, iy0 + maxSuitH - 1)
        var ny0 = -1
        var ny1 = -1
        var emp = 0
        var act = 0
        for (y in iy0..yCap) {
            val rowOff = y * w
            var rc = 0
            for (x in fx0..fx1) {
                if (classifyPkvInk(pixels[rowOff + x], bgLum) != 0) rc += 1
            }
            if (rc >= 1) {
                if (ny0 == -1) ny0 = y
                ny1 = y
                act += 1
                emp = 0
            } else if (ny0 != -1) {
                emp += 1
                if (emp >= 2 && act >= 4) break
            }
        }
        if (ny0 != -1 && ny1 - ny0 >= 3) {
            iy0 = ny0
            iy1 = ny1
        }

        val sw = fx1 - fx0 + 1
        val sh = iy1 - iy0 + 1
        if (sw < 4 || sh < 4) return null

        val spans = FloatArray(sh)
        val runs = IntArray(sh)
        val inkWidths = IntArray(sh)
        val dWidths = IntArray(sh)
        val rowCols = IntArray(sw)
        var redCnt = 0
        var darkCnt = 0
        var blueCnt = 0
        var greenCnt = 0

        for (r in 0 until sh) {
            val rowOff = (iy0 + r) * w
            var lm = -1
            var rm = -1
            var dlm = -1
            var drm = -1
            var inRun = false
            var rn = 0
            var colLen = 0
            for (c in 0 until sw) {
                val p = pixels[rowOff + fx0 + c]
                val k = classifyPkvInk(p, bgLum)
                if (k != 0) {
                    rowCols[colLen++] = c
                    when (k) {
                        1 -> redCnt += 1
                        3 -> blueCnt += 1
                        4 -> greenCnt += 1
                        else -> darkCnt += 1
                    }
                    if (lm == -1) lm = c
                    rm = c
                    if (!inRun) {
                        rn += 1
                        inRun = true
                    }
                } else {
                    inRun = false
                }
                if (isCoreBlackInk(p, bgLum)) {
                    if (dlm == -1) dlm = c
                    drm = c
                }
            }
            spans[r] = if (lm != -1) (rm - lm + 1).toFloat() / sw else 0f
            dWidths[r] = if (dlm != -1) drm - dlm + 1 else 0
            runs[r] = rn

            if (colLen == 0) {
                inkWidths[r] = 0
            } else {
                var segCount = 0
                var bestSegCnt = 0
                var bestSegW = 0
                var hasSingleSpeck = false
                var segStart = rowCols[0]
                var segPrev = rowCols[0]
                var segPix = 1
                for (idx in 1 until colLen) {
                    val col = rowCols[idx]
                    if (col - segPrev <= 2) {
                        segPrev = col
                        segPix += 1
                    } else {
                        segCount += 1
                        if (segPix == 1) hasSingleSpeck = true
                        if (segPix > bestSegCnt) {
                            bestSegCnt = segPix
                            bestSegW = segPrev - segStart + 1
                        }
                        segStart = col
                        segPrev = col
                        segPix = 1
                    }
                }
                segCount += 1
                if (segPix == 1) hasSingleSpeck = true
                if (segPix > bestSegCnt) {
                    bestSegCnt = segPix
                    bestSegW = segPrev - segStart + 1
                }
                inkWidths[r] = if (segCount >= 2 && bestSegCnt > 1 && hasSingleSpeck) {
                    bestSegW
                } else {
                    rm - lm + 1
                }
            }
        }

        if (blueCnt >= max(6, (redCnt + darkCnt) * 2)) return "D" to 0.96f
        if (greenCnt >= max(6, (redCnt + darkCnt) * 2)) return "C" to 0.96f

        val isRed = redCnt >= darkCnt
        fun avgSpan(f0: Float, f1: Float): Float {
            val r0 = (f0 * sh).toInt().coerceIn(0, sh - 1)
            val r1 = (f1 * sh).toInt().coerceIn(r0, sh - 1)
            var sum = 0f
            for (r in r0..r1) sum += spans[r]
            return sum / (r1 - r0 + 1)
        }

        if (isRed) {
            var notch = false
            val nLim = max(1, (0.32f * sh).toInt()).coerceAtMost(sh)
            for (r in 0 until nLim) {
                if (runs[r] >= 2) {
                    notch = true
                    break
                }
            }
            val avgTop2 = (spans[0] + spans[min(1, sh - 1)]) / 2f
            val topBody2 = (spans[min(1, sh - 1)] + spans[min(2, sh - 1)]) / 2f
            val topEdge = avgSpan(0.0f, 0.25f)
            val botEdge = avgSpan(0.75f, 1.0f)
            val topMid = avgSpan(0.12f, 0.42f)
            val botMid = avgSpan(0.62f, 0.92f)
            var pkRow = 0
            for (r in 1 until sh) {
                if (spans[r] > spans[pkRow]) pkRow = r
            }
            val pkFrac = pkRow.toFloat() / max(1, sh - 1)
            val isH = notch ||
                avgTop2 >= 0.65f ||
                (topBody2 >= 0.80f && topMid >= botMid * 1.38f && pkFrac <= 0.36f) ||
                (topEdge >= botEdge * 1.48f && spans[min(1, sh - 1)] >= 0.72f)
            return if (isH) "H" to 0.95f else "D" to 0.95f
        } else {
            var maxIw = 1
            for (v in inkWidths) if (v > maxIw) maxIw = v
            val head = ArrayList<Float>(sh)
            var peakSeen = false
            for (r in 0 until sh) {
                val iw = inkWidths[r]
                if (iw >= maxIw * 0.78f) peakSeen = true
                if (peakSeen && iw < maxIw * 0.48f && r >= sh * 0.55f) break
                if (iw > 0) head.add(iw.toFloat() / maxIw)
            }
            if (head.size >= 5) {
                val wideTop = head[0] >= 0.37f ||
                    (head[0] >= 0.33f && (head[1] - head[0]) <= 0.12f && head.size <= 10)
                var hasPlateau = false
                var hasPinch = false
                val lim = min(5, head.size - 2)
                for (r in 0 until lim) {
                    if (r >= 1 && head[r] < 0.80f && head[r + 1] < head[r] - 0.08f) {
                        hasPinch = true
                    }
                    if (head[r] in 0.34f..0.68f) {
                        if ((head[r + 2] - head[r]) <= 0.085f) {
                            hasPlateau = true
                        } else if (head.size <= 11 && (head[r + 1] - head[r]) <= 0.045f && head[0] >= 0.31f) {
                            hasPlateau = true
                        }
                    }
                }
                var hasJump = false
                val jumpLim = min(5, head.size - 1)
                for (r in 1 until jumpLim) {
                    if (head[r] in 0.34f..0.58f &&
                        (head[r] - head[r - 1]) <= 0.12f &&
                        (head[r + 1] - head[r]) >= 0.27f
                    ) {
                        hasJump = true
                        break
                    }
                }
                var maxDw = 1
                for (v in dWidths) if (v > maxDw) maxDw = v
                val dHead = ArrayList<Float>(sh)
                var dPeakSeen = false
                for (r in 0 until sh) {
                    val dw = dWidths[r]
                    if (dw >= maxDw * 0.75f) dPeakSeen = true
                    if (dPeakSeen && dw < maxDw * 0.45f && r >= sh * 0.55f) break
                    if (dw > 0) dHead.add(dw.toFloat() / maxDw)
                }
                var tinyClub = false
                if (head.size <= 8 && dHead.size >= 5) {
                    val dLim = min(4, dHead.size - 2)
                    for (r in 1 until dLim) {
                        if (dHead[r] in 0.36f..0.60f && abs(dHead[r + 1] - dHead[r]) <= 0.04f) {
                            tinyClub = true
                            break
                        }
                    }
                }
                return if (wideTop || hasPlateau || hasPinch || hasJump || tinyClub) {
                    "C" to 0.94f
                } else {
                    "S" to 0.94f
                }
            } else {
                val avgTop2 = (spans[0] + spans[min(1, sh - 1)]) / 2f
                return if (avgTop2 >= 0.44f) "C" to 0.85f else "S" to 0.85f
            }
        }
    }

    private fun ocrZoomedSingleCardRank(src: Bitmap, card: Rect): String? {
        val x0 = card.left.coerceIn(0, src.width - 1)
        val y0 = card.top.coerceIn(0, src.height - 1)
        if (src.width - x0 < 14 || src.height - y0 < 14) return null
        val cw = (card.width() * 0.44f).toInt().coerceIn(14, src.width - x0)
        val ch = (card.height() * 0.34f).toInt().coerceIn(14, src.height - y0)
        val crop = Bitmap.createBitmap(src, x0, y0, cw, ch)
        val scale = 4
        val up = Bitmap.createScaledBitmap(crop, cw * scale, ch * scale, true)
        crop.recycle()
        val padded = Bitmap.createBitmap(up.width + 24, up.height + 24, Bitmap.Config.ARGB_8888)
        val c = Canvas(padded)
        c.drawColor(Color.WHITE)
        c.drawBitmap(up, 12f, 12f, Paint(Paint.FILTER_BITMAP_FLAG))
        up.recycle()
        val txt = try {
            runOcrSync(padded)
        } finally {
            padded.recycle()
        } ?: return null

        for (block in txt.textBlocks) {
            for (line in block.lines) {
                for (el in line.elements) {
                    val rk = normalizeRankToken(el.text)
                    if (rk != null) return rk
                }
            }
        }
        return normalizeRankToken(txt.text.replace(Regex("\\s+"), ""))
    }

    private fun estimateCardWhiteLum(pixels: IntArray, w: Int, h: Int, card: Rect): Int {
        val x0 = (card.left + max(2, (card.width() * 0.12f).toInt())).coerceIn(0, w - 1)
        val x1 = (card.right - max(2, (card.width() * 0.12f).toInt())).coerceIn(x0, w - 1)
        val y0 = (card.top + max(2, (card.height() * 0.08f).toInt())).coerceIn(0, h - 1)
        val y1 = (card.top + max(8, (card.height() * 0.55f).toInt())).coerceIn(y0, h - 1)
        val lums = IntArray(((y1 - y0 + 1) / 2 + 1) * ((x1 - x0 + 1) / 2 + 1))
        var cnt = 0
        var y = y0
        while (y <= y1) {
            val rowOff = y * w
            var x = x0
            while (x <= x1) {
                val p = pixels[rowOff + x]
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val lum = (30 * r + 59 * g + 11 * b) / 100
                if (lum >= 140 && (max(r, max(g, b)) - min(r, min(g, b))) <= 78 && cnt < lums.size) {
                    lums[cnt++] = lum
                }
                x += 2
            }
            y += 2
        }
        if (cnt < 8) return 240
        java.util.Arrays.sort(lums, 0, cnt)
        return lums[(cnt * 3) / 4].coerceIn(145, 252)
    }

    // Detects 13 non-overlapping cards in 1 horizontal row on PKV landscape tables (calibrated across 1280x576, 1600x720, 1608x720)
    private fun detectPkvLandscapeHandBoxes(pixels: IntArray, w: Int, h: Int, relaxedWhite: Boolean = false): List<Rect> {
        if (w <= h || w < 360 || h < 240) return emptyList()
        val y0 = (h * 0.57f).toInt().coerceIn(0, h - 1)
        val y1 = (h * 0.81f).toInt().coerceIn(y0, h - 1)
        val minBandWhite = max(40, (w * 0.30f).toInt())
        var topBand = -1
        var botBand = -1
        for (y in y0..y1) {
            val rowOff = y * w
            var c = 0
            var x = 0
            while (x < w) {
                if (isCardFaceWhite(pixels[rowOff + x], relaxedWhite)) c += 1
                x += 2
            }
            if (c * 2 >= minBandWhite) {
                if (topBand == -1) topBand = y
                botBand = y
            }
        }
        if (topBand == -1 || botBand - topBand < max(24, (h * 0.08f).toInt())) return emptyList()

        val ch = botBand - topBand + 1
        val minColWhite = max(6, (ch * 0.35f).toInt())
        val colWhite = IntArray(w)
        for (x in 0 until w) {
            var c = 0
            var y = topBand
            while (y <= botBand) {
                if (isCardFaceWhite(pixels[y * w + x], relaxedWhite)) c += 1
                y += 2
            }
            colWhite[x] = c * 2
        }

        val minCardW = max(16, (w * 0.028f).toInt())
        val maxGap = max(1, (w * 0.002f).toInt())
        val rawSegs = mutableListOf<Rect>()
        var inSeg = false
        var sx = 0
        var gap = 0
        for (x in 0 until w) {
            if (colWhite[x] >= minColWhite) {
                if (!inSeg) {
                    inSeg = true
                    sx = x
                }
                gap = 0
            } else if (inSeg) {
                gap += 1
                if (gap > maxGap) {
                    val ex = x - gap
                    if (ex - sx >= minCardW) {
                        rawSegs.add(Rect(sx, topBand, ex, botBand))
                    }
                    inSeg = false
                }
            }
        }
        if (inSeg && (w - 1 - sx) >= minCardW) {
            rawSegs.add(Rect(sx, topBand, w - 1, botBand))
        }
        if (rawSegs.isEmpty()) return emptyList()

        // Split any rare merged pair evenly using median single-card width
        val widths = rawSegs.map { it.width() + 1 }.sorted()
        val medW = widths[widths.size / 2].coerceAtLeast(1)
        val out = mutableListOf<Rect>()
        for (seg in rawSegs) {
            val sw = seg.width() + 1
            if (sw > (medW * 1.65f).toInt()) {
                val n = max(2, Math.round(sw.toFloat() / medW.toFloat()))
                for (k in 0 until n) {
                    val ns = seg.left + (k * sw) / n
                    val ne = seg.left + ((k + 1) * sw) / n - 1
                    out.add(Rect(ns, seg.top, ne.coerceAtLeast(ns), seg.bottom))
                }
            } else {
                out.add(seg)
            }
        }
        return out
    }

    private fun scanPkvPortraitHand(bmp: Bitmap, maxCards: Int, relaxedWhite: Boolean = false): List<String> {
        val w = bmp.width
        val h = bmp.height
        if (min(w, h) < 240) return emptyList()
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)

        val cards = if (w > h) {
            detectPkvLandscapeHandBoxes(pixels, w, h, relaxedWhite = relaxedWhite)
        } else {
            detectPkvHandBoxes(pixels, w, h, relaxedWhite = relaxedWhite)
        }
        if (cards.isEmpty()) return emptyList()

        val slots = mutableListOf<PkvCardSlot>()
        val bgLums = IntArray(cards.size) { 240 }
        for ((idx, cardBox) in cards.withIndex()) {
            val bgLum = if (relaxedWhite) estimateCardWhiteLum(pixels, w, h, cardBox) else 240
            bgLums[idx] = bgLum
            val rbox = extractPkvRankBox(pixels, w, h, cardBox, bgLum) ?: continue
            val bw = rbox.width() + 1
            val bh = rbox.height() + 1
            val ratio = bw.toFloat() / max(1, bh)
            val bm = extractRankBitmap10x14(pixels, w, rbox, bgLum)
            val ranked = classifyPkvRank(bm, ratio)
            var topRk = ranked[0].rank
            var topSc = ranked[0].score
            val secRk = ranked.getOrNull(1)?.rank ?: topRk
            val secSc = ranked.getOrNull(1)?.score ?: 0f

            if (topSc < 0.62f) {
                val ocrRk = ocrZoomedSingleCardRank(bmp, cardBox)
                if (ocrRk != null) {
                    topRk = ocrRk
                    topSc = max(topSc, 0.80f)
                }
            }

            val suitRes = extractPkvSuit(pixels, w, h, cardBox, rbox, topRk, bgLum)
                ?: extractPkvSuit(pixels, w, h, cardBox, rbox, secRk, bgLum)
                ?: continue
            slots.add(
                PkvCardSlot(
                    index = idx,
                    box = cardBox,
                    rankBox = rbox,
                    topRank = topRk,
                    topScore = topSc,
                    secondRank = secRk,
                    secondScore = secSc,
                    suit = suitRes.first,
                    suitConf = suitRes.second
                )
            )
        }
        if (slots.isEmpty()) return emptyList()

        // Bidirectional collision resolution across the 13 cards so duplicate rank+suit swaps cleanly to runner-up
        val chosenCodes = Array(slots.size) { i -> slots[i].topRank + slots[i].suit }
        val used = linkedMapOf<String, Int>()
        for (i in slots.indices) {
            val code = chosenCodes[i]
            val prevIdx = used[code]
            if (prevIdx == null) {
                used[code] = i
            } else {
                val prev = slots[prevIdx]
                val cur = slots[i]
                val curBgLum = bgLums[cur.index]
                val prevBgLum = bgLums[prev.index]
                val altCurSuit = extractPkvSuit(pixels, w, h, cur.box, cur.rankBox, cur.secondRank, curBgLum)?.first ?: cur.suit
                val altCur = cur.secondRank + altCurSuit
                val altPrevSuit = extractPkvSuit(pixels, w, h, prev.box, prev.rankBox, prev.secondRank, prevBgLum)?.first ?: prev.suit
                val altPrev = prev.secondRank + altPrevSuit

                if (cur.topScore < prev.topScore && cur.secondScore >= 0.55f && !used.containsKey(altCur)) {
                    chosenCodes[i] = altCur
                    used[altCur] = i
                } else if (prev.secondScore >= 0.55f && !used.containsKey(altPrev)) {
                    chosenCodes[prevIdx] = altPrev
                    used[altPrev] = prevIdx
                    used[code] = i
                }
            }
        }

        val out = linkedSetOf<String>()
        for (c in chosenCodes) {
            out.add(c)
            if (out.size >= maxCards) break
        }
        return out.toList()
    }

    private fun normalizeRankToken(raw: String): String? {
        val clean = raw.trim().uppercase().replace(".", "").replace(",", "")
        if (clean.isEmpty() || clean.startsWith("+") || clean.startsWith("-")) return null
        return when (clean) {
            "10", "IO", "I0", "L0", "1O", "T" -> "10"
            "A" -> "A"
            "K" -> "K"
            "Q", "O" -> "Q"
            "J" -> "J"
            "9", "8", "7", "6", "5", "4", "3", "2" -> clean
            else -> null
        }
    }

    private fun scanBitmapDirect(bmp: Bitmap, maxCards: Int): List<String> {
        val w = bmp.width
        val h = bmp.height
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)

        val txt = runOcrSync(bmp) ?: return emptyList()
        val estCardW = max(36, (w * 0.11f).toInt())
        val estCardH = max(54, (h * 0.07f).toInt())
        val candidates = mutableListOf<Candidate>()

        for (block in txt.textBlocks) {
            for (line in block.lines) {
                for (el in line.elements) {
                    val box = el.boundingBox ?: continue
                    val rk = normalizeRankToken(el.text) ?: continue
                    if (box.top < (h * 0.14f).toInt()) continue
                    val pseudoCard = Rect(
                        max(0, box.left - 4),
                        max(0, box.top - 6),
                        min(w - 1, box.left + estCardW),
                        min(h - 1, box.top + estCardH)
                    )
                    val suit = extractPkvSuit(pixels, w, h, pseudoCard, box, rk) ?: continue
                    candidates.add(Candidate(rk + suit.first, suit.second, box.centerX(), box.centerY()))
                }
            }
        }
        val rowStep = max(36, h / 14)
        val ordered = candidates.sortedWith(compareBy<Candidate>({ it.cy / rowStep }, { it.cx }))
        val out = linkedMapOf<String, Candidate>()
        for (c in ordered) {
            val prev = out[c.code]
            if (prev == null || c.score > prev.score) out[c.code] = c
        }
        return out.keys.take(maxCards)
    }

    data class StripReadResult(
        val pairs: List<Pair<String, Rect>>,
        val stripBoxes: List<Rect>,
        val source: String
    )

    // PKV v2.3 Auto-Arrange helper: read the 1-row 13-card strip (y = 0.57..0.75) accounting for wider 13th rightmost card + valley snapping
    private fun detectPkvBottomStripModels(pixels: IntArray, w: Int, h: Int, relaxedWhite: Boolean): List<List<Rect>> {
        val y0 = (h * 0.570f).toInt().coerceIn(0, h - 1)
        val y1 = (h * 0.755f).toInt().coerceIn(y0, h - 1)
        val x0 = (w * 0.005f).toInt().coerceIn(0, w - 1)
        val x1 = (w * 0.995f).toInt().coerceIn(x0, w - 1)

        val minBandWhite = max(44, (w * 0.36f).toInt()) / 2
        var topBand = -1
        var botBand = -1
        for (y in y0..y1) {
            val off = y * w
            var c = 0
            var x = x0
            while (x <= x1) {
                if (isCardFaceWhite(pixels[off + x], relaxedWhite)) c += 1
                x += 2
            }
            if (c >= minBandWhite) {
                if (topBand == -1) topBand = y
                botBand = y
            }
        }
        if (topBand == -1 || botBand - topBand < max(24, (h * 0.042f).toInt())) return emptyList()

        val ch = botBand - topBand + 1
        val minColWhite = max(5, (ch * 0.22f).toInt())
        var leftEdge = -1
        var rightEdge = -1
        val colEdgeDark = IntArray(w)
        for (x in x0..x1) {
            var c = 0
            var d = 0
            for (y in topBand..botBand) {
                val p = pixels[y * w + x]
                if (isCardFaceWhite(p, relaxedWhite)) c += 1
                else d += 1
            }
            colEdgeDark[x] = d
            if (c >= minColWhite) {
                if (leftEdge == -1) leftEdge = x
                rightEdge = x
            }
        }
        if (leftEdge == -1 || rightEdge - leftEdge < (w * 0.52f).toInt()) return emptyList()

        val totalW = (rightEdge - leftEdge + 1).toFloat()
        val tailRatios = floatArrayOf(1.62f, 1.85f, 1.38f, 1.0f)
        val models = mutableListOf<List<Rect>>()
        for (tailRatio in tailRatios) {
            val step = totalW / (12f + tailRatio)
            val boxes = mutableListOf<Rect>()
            var prev = leftEdge
            for (i in 0 until 13) {
                val idealEnd = if (i < 12) (leftEdge + (i + 1) * step).toInt() else rightEdge
                var endX = idealEnd.coerceIn(prev + 4, rightEdge)
                if (i < 12 && tailRatio > 1.01f) {
                    val searchR = max(2, (step * 0.14f).toInt())
                    val lo = (idealEnd - searchR).coerceAtLeast(prev + max(8, (step * 0.65f).toInt()))
                    val hi = (idealEnd + searchR).coerceAtMost(rightEdge - 8)
                    var bestX = endX
                    var bestD = -1
                    for (sx in lo..hi) {
                        if (colEdgeDark[sx] > bestD) {
                            bestD = colEdgeDark[sx]
                            bestX = sx
                        }
                    }
                    if (bestD > max(3, (ch * 0.10f).toInt())) {
                        endX = bestX
                    }
                }
                boxes.add(Rect(prev.coerceIn(0, w - 1), topBand, endX.coerceIn(prev, w - 1), botBand))
                prev = endX + 1
            }
            if (boxes.size == 13) {
                models.add(boxes)
            }
        }
        return models
    }

    private fun readBoxesIntoCardPairs(
        bmp: Bitmap,
        pixels: IntArray,
        w: Int,
        h: Int,
        cards: List<Rect>,
        relaxedWhite: Boolean
    ): List<Pair<String, Rect>> {
        val slots = mutableListOf<PkvCardSlot>()
        val bgLums = IntArray(cards.size) { 240 }
        for ((idx, cardBox) in cards.withIndex()) {
            val bgLum = if (relaxedWhite) estimateCardWhiteLum(pixels, w, h, cardBox) else 240
            bgLums[idx] = bgLum
            val rbox = extractPkvRankBox(pixels, w, h, cardBox, bgLum) ?: continue
            val bw = rbox.width() + 1
            val bh = rbox.height() + 1
            val ratio = bw.toFloat() / max(1, bh)
            val bm = extractRankBitmap10x14(pixels, w, rbox, bgLum)
            val ranked = classifyPkvRank(bm, ratio)
            var topRk = ranked[0].rank
            var topSc = ranked[0].score
            val secRk = ranked.getOrNull(1)?.rank ?: topRk
            val secSc = ranked.getOrNull(1)?.score ?: 0f

            if (topSc < 0.62f) {
                val ocrRk = ocrZoomedSingleCardRank(bmp, cardBox)
                if (ocrRk != null) {
                    topRk = ocrRk
                    topSc = max(topSc, 0.80f)
                }
            }

            val suitRes = extractPkvSuit(pixels, w, h, cardBox, rbox, topRk, bgLum)
                ?: extractPkvSuit(pixels, w, h, cardBox, rbox, secRk, bgLum)
                ?: continue
            slots.add(
                PkvCardSlot(
                    index = idx,
                    box = cardBox,
                    rankBox = rbox,
                    topRank = topRk,
                    topScore = topSc,
                    secondRank = secRk,
                    secondScore = secSc,
                    suit = suitRes.first,
                    suitConf = suitRes.second
                )
            )
        }
        if (slots.isEmpty()) return emptyList()

        val chosenCodes = Array(slots.size) { i -> slots[i].topRank + slots[i].suit }
        val used = linkedMapOf<String, Int>()
        for (i in slots.indices) {
            val code = chosenCodes[i]
            val prevIdx = used[code]
            if (prevIdx == null) {
                used[code] = i
            } else {
                val prev = slots[prevIdx]
                val cur = slots[i]
                val altCurSuit = extractPkvSuit(pixels, w, h, cur.box, cur.rankBox, cur.secondRank, bgLums[cur.index])?.first ?: cur.suit
                val altCur = cur.secondRank + altCurSuit
                val altPrevSuit = extractPkvSuit(pixels, w, h, prev.box, prev.rankBox, prev.secondRank, bgLums[prev.index])?.first ?: prev.suit
                val altPrev = prev.secondRank + altPrevSuit
                if (cur.topScore < prev.topScore && cur.secondScore >= 0.55f && !used.containsKey(altCur)) {
                    chosenCodes[i] = altCur
                    used[altCur] = i
                } else if (prev.secondScore >= 0.55f && !used.containsKey(altPrev)) {
                    chosenCodes[prevIdx] = altPrev
                    used[altPrev] = prevIdx
                    used[code] = i
                }
            }
        }
        val out = mutableListOf<Pair<String, Rect>>()
        val seen = mutableSetOf<String>()
        for (i in slots.indices) {
            val c = chosenCodes[i]
            if (seen.add(c)) {
                out.add(c to slots[i].box)
            }
        }
        return out
    }

    fun recognizeStripWithBoxesDetailed(bmp: Bitmap): StripReadResult {
        val w = bmp.width
        val h = bmp.height
        if (min(w, h) < 240) return StripReadResult(emptyList(), emptyList(), "small")
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)

        var bestPairs: List<Pair<String, Rect>> = emptyList()
        var bestStripBoxes: List<Rect> = emptyList()
        var bestSource = "none"

        // Primary for landscape tables: exact 1-row 13-card non-overlapping detector
        if (w > h) {
            for (relaxed in booleanArrayOf(false, true)) {
                val lsBoxes = detectPkvLandscapeHandBoxes(pixels, w, h, relaxedWhite = relaxed)
                if (lsBoxes.isNotEmpty()) {
                    val res = readBoxesIntoCardPairs(bmp, pixels, w, h, lsBoxes, relaxedWhite = relaxed)
                    if (res.size > bestPairs.size) {
                        bestPairs = res
                        bestStripBoxes = lsBoxes
                        bestSource = if (relaxed) "ls_r" else "ls"
                    }
                    if (bestPairs.size >= 13) {
                        return StripReadResult(bestPairs, bestStripBoxes, bestSource)
                    }
                }
            }
            return StripReadResult(bestPairs, bestStripBoxes, bestSource)
        }

        for (relaxed in booleanArrayOf(false, true)) {
            val models = detectPkvBottomStripModels(pixels, w, h, relaxedWhite = relaxed)
            for (model in models) {
                val res = readBoxesIntoCardPairs(bmp, pixels, w, h, model, relaxedWhite = relaxed)
                if (res.size > bestPairs.size) {
                    bestPairs = res
                    bestStripBoxes = model
                    bestSource = if (relaxed) "strip_r" else "strip"
                }
                if (bestPairs.size >= 13) {
                    return StripReadResult(bestPairs, bestStripBoxes, bestSource)
                }
            }
        }
        // Always fall back to 2-row hand detector unless 1-row strip read a full 13/13
        val handStrict = detectPkvHandBoxes(pixels, w, h, relaxedWhite = false)
        if (handStrict.size >= 11) {
            val res = readBoxesIntoCardPairs(bmp, pixels, w, h, handStrict, relaxedWhite = false)
            if (res.size > bestPairs.size) {
                bestPairs = res
                bestStripBoxes = handStrict
                bestSource = "hand"
            }
        }
        if (bestPairs.size < 13) {
            val handRelaxed = detectPkvHandBoxes(pixels, w, h, relaxedWhite = true)
            if (handRelaxed.size >= 11) {
                val res = readBoxesIntoCardPairs(bmp, pixels, w, h, handRelaxed, relaxedWhite = true)
                if (res.size > bestPairs.size) {
                    bestPairs = res
                    bestStripBoxes = handRelaxed
                    bestSource = "hand_r"
                }
            }
        }
        return StripReadResult(bestPairs, bestStripBoxes, bestSource)
    }

    fun recognizeCardsWithBoxes(bmp: Bitmap): List<Pair<String, Rect>> =
        recognizeStripWithBoxesDetailed(bmp).pairs
}

class ScreenScanService : Service() {

    companion object {
        const val DEFAULT_BASE_URL = "https://capsa-susun-scanner.ai.studio"
        fun normalizeBaseUrl(raw: String?): String {
            val cleaned = (raw ?: "").trim().trimEnd('/')
            return if (
                cleaned.isEmpty() ||
                cleaned.contains("ais-dev-") ||
                cleaned.contains("ais-pre-") ||
                cleaned.contains("localhost") ||
                cleaned.contains("127.0.0.1")
            ) {
                DEFAULT_BASE_URL
            } else {
                cleaned
            }
        }
        const val ACTION_START = "START_SCAN"
        const val ACTION_STOP = "STOP_SCAN"
        const val ACTION_SCAN_NOW = "SCAN_NOW"
        const val ACTION_TOGGLE_STRATEGY = "TOGGLE_STRATEGY"
        const val ACTION_TOGGLE_MODE = "TOGGLE_MODE"
        const val ACTION_TOGGLE_AUTO = "TOGGLE_AUTO"
        const val ACTION_STATUS_BROADCAST = "com.capsa.pkvreader.STATUS"

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_ROOM_CODE = "room_code"
        const val EXTRA_SLOT = "slot"
        const val EXTRA_SERVER_URL = "server_url"
        const val EXTRA_SCAN_ENGINE = "scan_engine"
        const val EXTRA_TRIGGER_MODE = "trigger_mode"
        const val EXTRA_TABLE_MODE = "table_mode"
        const val EXTRA_AUTO_ARRANGE = "auto_arrange"
        const val EXTRA_AUTO_ENEMY_DETECT = "auto_enemy_detect"
        const val EXTRA_STATUS_MSG = "status_msg"

        private const val CHANNEL_ID = "capsa_pkv_screen_scan"
        private const val NOTIF_ID = 201
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var cachedScreenBmp: Bitmap? = null
    private val captureLock = Any()

    private var baseUrl = DEFAULT_BASE_URL
    private var roomCode = "5396"
    private var slot = "p1"
    private var scanEngine = "local"
    @Volatile private var triggerMode = "auto"
    @Volatile private var tableMode = "lawan"
    @Volatile private var currentStrategyMode = "normal"
    @Volatile private var currentSeriStyle = "zero"
    @Volatile private var autoArrangeEnabled = true
    @Volatile private var autoEnemyDetectEnabled = true
    @Volatile private var lastEnemyDetectAt = 0L
    @Volatile private var lastAutoEnemySwitchAt = 0L
    @Volatile private var enemyPresentStreak = 0
    @Volatile private var enemyAbsentStreak = 0
    @Volatile private var lastDetectedOppCount = -1
    @Volatile private var lastEnemyDetectLabel = ""
    @Volatile private var lastKnownModeSeq = -1
    @Volatile private var lastKnownSeriResetSeq = -1
    @Volatile private var targetKonfSecP1 = 9
    @Volatile private var targetKonfSecP2 = 7
    @Volatile private var targetKonfSecP3 = 5
    @Volatile private var lastSeriResultSummary = ""
    @Volatile private var lastSeriExactZero = false
    @Volatile private var lastSeriFullCount = 0
    @Volatile private var lastSeriHttpCode = 0
    @Volatile private var lastSeriHttpErr = ""
    @Volatile private var lastStripReadCount = 0
    @Volatile private var lastAutoArrangeStatus = ""
    @Volatile private var latestSeriJson: JSONObject? = null
    @Volatile private var lastArrangedRoundKey = ""
    @Volatile private var lastArrangedHandKey = ""
    @Volatile private var lastScannedPtsHandKey = ""
    @Volatile private var lastSeriPollAt = 0L
    @Volatile private var lastSeriResyncAt = 0L
    @Volatile private var lastSeriErrToastAt = 0L
    @Volatile private var lastNoAccToastAt = 0L
    @Volatile private var seriSyncStartedAt = 0L
    @Volatile private var seriWaitFor3StartedAt = 0L
    @Volatile private var lastAutoArrangeRetryAt = 0L
    @Volatile private var lastArrangeFinishedAt = 0L
    @Volatile private var autoArrangeFailCount = 0
    private val isArranging = AtomicBoolean(false)

    private var capWidth = 720
    private var capHeight = 1280
    private var lastDisplayW = 0
    private var lastDisplayH = 0
    private var prevThumb: IntArray? = null
    private var lastScanAt = 0L
    private var lastCardsCount = 0
    private var preferredRotationDeg = 0
    private var rotationLocked = false
    private var lastAltRotTryAt = 0L
    private var lastSentSignature = ""
    @Volatile private var lastSentCardsSet: Set<String> = emptySet()
    @Volatile private var roundLocked = false
    @Volatile private var lastRoundLockedAt = 0L
    @Volatile private var roundFirstSeenAt = 0L
    @Volatile private var newRoundEmptyGridStreak = 0
    @Volatile private var lastNewRoundCheckAt = 0L
    @Volatile private var lastRoundChangeScanAt = 0L
    private val roundGeneration = AtomicInteger(0)
    @Volatile private var lastSyncedFullCards: List<String> = emptyList()
    @Volatile private var blockedResetSigSet: Set<String> = emptySet()
    @Volatile private var awaitingPostResetClear: Boolean = false
    @Volatile private var staticRescanCount: Int = 0
    @Volatile private var pendingRetryCards: List<String>? = null
    @Volatile private var pendingRetryKeepFull: Boolean = true
    @Volatile private var pendingRetryGen: Int = 0
    private var lastRetryAt = 0L
    private var noCardsStreak = 0
    private var emptyScanStreak = 0
    @Volatile private var lastKnownScanSeq = -1
    @Volatile private var lastKnownResetSeq = -1
    @Volatile private var lastKnownIndukSeq = -1
    @Volatile private var lastKnownStrategyRev = ""
    @Volatile private var currentKingSlot = ""
    @Volatile private var latestStrategyJson: JSONObject? = null
    private val isScanning = AtomicBoolean(false)
    @Volatile private var isPausedByUser = false

    private var windowManager: WindowManager? = null
    private var floatingCoinView: TextView? = null
    private var floatingCoinParams: WindowManager.LayoutParams? = null
    private var coinBgDrawable: GradientDrawable? = null
    private var strategyPanelView: LinearLayout? = null
    private var strategyPanelParams: WindowManager.LayoutParams? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val pollExecutor = Executors.newSingleThreadExecutor()
    private val triggerExecutor = Executors.newSingleThreadExecutor()
    private val arrangeExecutor = Executors.newSingleThreadExecutor()
    @Volatile private var triggerPollingActive = false
    private var pollRunnable: Runnable? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                cleanup()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_SCAN_NOW -> {
                isPausedByUser = false
                roundLocked = false
                rotationLocked = false
                awaitingPostResetClear = false
                blockedResetSigSet = emptySet()
                staticRescanCount = 0
                prevThumb = null
                pendingRetryCards = null
                lastArrangedRoundKey = ""
                lastArrangedHandKey = ""
                autoArrangeFailCount = 0
                lastAutoArrangeRetryAt = 0L
                updateFloatingCoin(lastCardsCount)
                if (!isScanning.get()) {
                    captureAndSendFrame(force = true, manualTap = true)
                }
                return START_STICKY
            }
            ACTION_TOGGLE_STRATEGY -> {
                mainHandler.post {
                    if (strategyPanelView != null) {
                        removeStrategyPanelImmediate()
                    } else {
                        val cached = latestStrategyJson
                        if (cached != null) {
                            showStrategyPanel(cached)
                        }
                        triggerExecutor.execute { fetchAndShowStrategy(openPanel = true) }
                    }
                }
                return START_STICKY
            }
            ACTION_TOGGLE_MODE -> {
                val nextMode = if (tableMode == "seri") "lawan" else "seri"
                tableMode = nextMode
                if (autoEnemyDetectEnabled) {
                    autoEnemyDetectEnabled = false
                    enemyPresentStreak = 0
                    enemyAbsentStreak = 0
                    getSharedPreferences("capsa_pkv_prefs", MODE_PRIVATE).edit().putBoolean("autoEnemyDetect", false).apply()
                }
                lastArrangedRoundKey = ""
                lastArrangedHandKey = ""
                autoArrangeFailCount = 0
                lastAutoArrangeRetryAt = 0L
                seriWaitFor3StartedAt = 0L
                getSharedPreferences("capsa_pkv_prefs", MODE_PRIVATE).edit().putString("tableMode", nextMode).apply()
                updateFloatingCoin(lastCardsCount)
                triggerExecutor.execute {
                    postSeriMode(nextMode)
                    if (lastSyncedFullCards.size == 13) {
                        pushCardsToSeriRoom(lastSyncedFullCards)
                    }
                }
                mainHandler.post {
                    updateStatus(if (nextMode == "seri") "Mode diubah ke SERI (manual · deteksi musuh OFF)" else "Mode diubah ke LAWAN (manual · deteksi musuh OFF)")
                }
                return START_STICKY
            }
            ACTION_TOGGLE_AUTO -> {
                autoArrangeEnabled = !autoArrangeEnabled
                lastArrangedRoundKey = ""
                lastArrangedHandKey = ""
                lastScannedPtsHandKey = ""
                autoArrangeFailCount = 0
                lastAutoArrangeRetryAt = 0L
                getSharedPreferences("capsa_pkv_prefs", MODE_PRIVATE).edit().putBoolean("autoArrange", autoArrangeEnabled).apply()
                updateFloatingCoin(lastCardsCount)
                mainHandler.post {
                    updateStatus(if (autoArrangeEnabled) "Susun Otomatis PKV: AKTIF" else "Susun Otomatis PKV: NONAKTIF")
                }
                return START_STICKY
            }
            ACTION_START -> {
                roomCode = intent.getStringExtra(EXTRA_ROOM_CODE) ?: "5396"
                slot = intent.getStringExtra(EXTRA_SLOT) ?: "p1"
                scanEngine = intent.getStringExtra(EXTRA_SCAN_ENGINE) ?: "local"
                triggerMode = intent.getStringExtra(EXTRA_TRIGGER_MODE) ?: "auto"
                tableMode = intent.getStringExtra(EXTRA_TABLE_MODE) ?: "lawan"
                autoArrangeEnabled = intent.getBooleanExtra(EXTRA_AUTO_ARRANGE, true)
                autoEnemyDetectEnabled = intent.getBooleanExtra(EXTRA_AUTO_ENEMY_DETECT, true)
                enemyPresentStreak = 0
                enemyAbsentStreak = 0
                lastEnemyDetectAt = 0L
                lastDetectedOppCount = -1
                lastEnemyDetectLabel = ""
                baseUrl = normalizeBaseUrl(intent.getStringExtra(EXTRA_SERVER_URL))

                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }

                if (resultCode != Activity.RESULT_OK || resultData == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }

                try {
                    val modeLabel = if (triggerMode == "display") "Siaga DISPLAY Induk" else "Otomatis 13 Kartu PKV"
                    startForegroundWithNotif("Aktif PKV ($modeLabel): Kamar $roomCode ($slot)")
                    initMediaProjection(resultCode, resultData)
                    showFloatingCoin()
                } catch (e: Exception) {
                    updateStatus("Error izin layar: ${e.message ?: "Gagal memulai"}")
                    stopSelf()
                    return START_NOT_STICKY
                }
            }
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        syncDisplayRotationSize()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun showFloatingCoin() {
        if (!Settings.canDrawOverlays(this)) return
        mainHandler.post {
            try {
                removeFloatingCoinImmediate()
                val wm = getSystemService(WINDOW_SERVICE) as WindowManager
                windowManager = wm
                val sizePx = dp(58)
                val bg = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#0284C7"))
                    setStroke(dp(2), Color.parseColor("#BAE6FD"))
                }
                coinBgDrawable = bg

                val coin = TextView(this).apply {
                    text = "${slot.uppercase()}\n0/13"
                    setTextColor(Color.WHITE)
                    textSize = 11f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    background = bg
                    elevation = 14f
                }

                val params = WindowManager.LayoutParams(
                    sizePx,
                    sizePx,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = dp(14)
                    y = dp(120)
                }

                var startX = 0
                var startY = 0
                var touchX = 0f
                var touchY = 0f
                var moved = false
                var downAt = 0L
                var longPressHandled = false
                val longPressRunnable = Runnable {
                    if (!moved) {
                        longPressHandled = true
                        isPausedByUser = !isPausedByUser
                        updateFloatingCoin(lastCardsCount)
                    }
                }

                coin.setOnTouchListener { _, event ->
                    when (event.action) {
                        MotionEvent.ACTION_DOWN -> {
                            startX = params.x
                            startY = params.y
                            touchX = event.rawX
                            touchY = event.rawY
                            moved = false
                            longPressHandled = false
                            downAt = SystemClock.uptimeMillis()
                            mainHandler.postDelayed(longPressRunnable, 650L)
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dx = (event.rawX - touchX).toInt()
                            val dy = (event.rawY - touchY).toInt()
                            if (abs(dx) > 12 || abs(dy) > 12) {
                                moved = true
                                mainHandler.removeCallbacks(longPressRunnable)
                                params.x = startX + dx
                                params.y = startY + dy
                                try {
                                    wm.updateViewLayout(coin, params)
                                } catch (_: Exception) {
                                }
                            }
                            true
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            mainHandler.removeCallbacks(longPressRunnable)
                            if (!moved && !longPressHandled && SystemClock.uptimeMillis() - downAt < 550L) {
                                val hasReadyStrategy = roundLocked && lastCardsCount >= 13 &&
                                    (latestStrategyJson != null || lastKnownIndukSeq > 0)
                                if (hasReadyStrategy) {
                                    if (strategyPanelView != null) {
                                        removeStrategyPanelImmediate()
                                    } else {
                                        latestStrategyJson?.let { showStrategyPanel(it) }
                                        triggerExecutor.execute { fetchAndShowStrategy(openPanel = true) }
                                    }
                                } else {
                                    isPausedByUser = false
                                    roundLocked = false
                                    rotationLocked = false
                                    awaitingPostResetClear = false
                                    blockedResetSigSet = emptySet()
                                    staticRescanCount = 0
                                    emptyScanStreak = 0
                                    prevThumb = null
                                    pendingRetryCards = null
                                    if (lastCardsCount < 13) {
                                        coin.text = "${slot.uppercase()}\nSCAN"
                                    }
                                    captureAndSendFrame(force = true, manualTap = true)
                                }
                            }
                            true
                        }
                        else -> false
                    }
                }

                wm.addView(coin, params)
                floatingCoinView = coin
                floatingCoinParams = params
                updateFloatingCoin(lastCardsCount)
            } catch (_: Exception) {
            }
        }
    }

    private fun updateFloatingCoin(cardCount: Int, pendingSync: Boolean = false) {
        val coin = floatingCoinView ?: return
        val bg = coinBgDrawable ?: return
        val isKing = currentKingSlot.equals(slot, ignoreCase = true)
        val hasInduk = latestStrategyJson?.optBoolean("hasInduk", false) == true
        val applyUi = {
            when {
                isPausedByUser -> {
                    coin.text = "${slot.uppercase()}\nJEDA"
                    bg.setColor(Color.parseColor("#475569"))
                    bg.setStroke(dp(2), Color.parseColor("#CBD5E1"))
                }
                tableMode == "seri" -> {
                    val isAntiBust = currentSeriStyle == "antibust"
                    val shortTag = if (isAntiBust) "AB" else "SERI"
                    val line2 = when {
                        lastSeriHttpCode in 300..399 -> "LOGIN!"
                        lastSeriHttpErr.isNotEmpty() -> "ERR"
                        isArranging.get() -> "SUSUN"
                        autoArrangeEnabled && !PkvAutoTapService.isReady() -> "NO ACC"
                        lastSeriExactZero && cardCount >= 13 -> if (isAntiBust) "AB OK" else "SERI 0"
                        cardCount >= 13 -> "$shortTag $lastSeriFullCount/3"
                        cardCount > 0 -> "S $cardCount/13"
                        else -> "$shortTag $lastSeriFullCount/3"
                    }
                    coin.text = "${slot.uppercase()}\n$line2"
                    val coinBg = when {
                        lastSeriHttpCode in 300..399 || lastSeriHttpErr.isNotEmpty() -> "#B91C1C"
                        autoArrangeEnabled && !PkvAutoTapService.isReady() -> "#B45309"
                        isAntiBust -> "#0F766E"
                        else -> "#6D28D9"
                    }
                    bg.setColor(Color.parseColor(coinBg))
                    bg.setStroke(dp(2), Color.parseColor(if (lastSeriExactZero) "#6EE7B7" else "#DDD6FE"))
                }
                pendingSync && cardCount >= 13 -> {
                    coin.text = "${slot.uppercase()}\n13..."
                    bg.setColor(Color.parseColor("#D97706"))
                    bg.setStroke(dp(2), Color.parseColor("#FDE68A"))
                }
                isKing && cardCount >= 13 -> {
                    val kingLine = if (currentStrategyMode == "keliling") "RAJA-K" else "RAJA"
                    coin.text = "$kingLine\n${slot.uppercase()}"
                    bg.setColor(Color.parseColor("#B45309"))
                    bg.setStroke(dp(2), Color.parseColor("#FDE047"))
                }
                hasInduk && cardCount >= 13 -> {
                    coin.text = "${slot.uppercase()}\nSUSUN"
                    bg.setColor(Color.parseColor("#047857"))
                    bg.setStroke(dp(2), Color.parseColor("#6EE7B7"))
                }
                cardCount >= 13 -> {
                    coin.text = "${slot.uppercase()}\n13/13"
                    bg.setColor(Color.parseColor("#059669"))
                    bg.setStroke(dp(2), Color.parseColor("#A7F3D0"))
                }
                cardCount > 0 -> {
                    coin.text = "${slot.uppercase()}\n$cardCount/13"
                    bg.setColor(Color.parseColor("#0284C7"))
                    bg.setStroke(dp(2), Color.parseColor("#BAE6FD"))
                }
                else -> {
                    coin.text = "${slot.uppercase()}\nPKV"
                    bg.setColor(Color.parseColor("#0284C7"))
                    bg.setStroke(dp(2), Color.parseColor("#BAE6FD"))
                }
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyUi()
        } else {
            mainHandler.post(applyUi)
        }
    }

    private fun removeFloatingCoinImmediate() {
        val coin = floatingCoinView
        val wm = windowManager
        floatingCoinView = null
        floatingCoinParams = null
        coinBgDrawable = null
        if (coin != null && wm != null) {
            try {
                wm.removeView(coin)
            } catch (_: Exception) {
            }
        }
    }

    private fun removeStrategyPanelImmediate() {
        val panel = strategyPanelView
        val wm = windowManager
        strategyPanelView = null
        if (panel != null && wm != null) {
            try {
                wm.removeView(panel)
            } catch (_: Exception) {
            }
        }
    }

    private fun cardArrayToList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        val out = mutableListOf<String>()
        for (i in 0 until arr.length()) {
            val v = arr.optString(i).trim()
            if (v.isNotEmpty()) out.add(v)
        }
        return out
    }

    private fun formatColoredCards(cards: List<String>): SpannableStringBuilder {
        val ssb = SpannableStringBuilder()
        cards.forEachIndexed { idx, raw ->
            if (idx > 0) ssb.append(" ")
            val token = raw.trim().uppercase()
            val suit = token.lastOrNull() ?: ' '
            val rank = if (token.length >= 2) token.dropLast(1) else token
            val suitSym = when (suit) {
                'S' -> "♠"
                'H' -> "♥"
                'D' -> "♦"
                'C' -> "♣"
                else -> suit.toString()
            }
            val display = rank + suitSym
            val start = ssb.length
            ssb.append(display)
            val color = if (suit == 'H' || suit == 'D') {
                Color.parseColor("#FB7185")
            } else {
                Color.parseColor("#F8FAFC")
            }
            ssb.setSpan(ForegroundColorSpan(color), start, ssb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return ssb
    }

    private fun outcomeBadgeText(outcome: String): Pair<String, Int> = when (outcome.uppercase()) {
        "WIN" -> "MENANG" to Color.parseColor("#34D399")
        "DRAW" -> "SERI" to Color.parseColor("#FBBF24")
        else -> "KALAH" to Color.parseColor("#FB7185")
    }

    private fun showStrategyPanel(data: JSONObject) {
        if (!Settings.canDrawOverlays(this)) return
        mainHandler.post {
            try {
                removeStrategyPanelImmediate()
                val wm = (windowManager ?: getSystemService(WINDOW_SERVICE) as WindowManager).also {
                    windowManager = it
                }

                val strat = data.optJSONObject("strategy")
                val autoSusun = data.optJSONObject("autoSusun")
                val stratMode = strat?.optString("strategyMode", data.optString("strategyMode", currentStrategyMode)) ?: currentStrategyMode
                val isKelilingMode = stratMode == "keliling"
                val modeTag = if (isKelilingMode) "KELILING" else "NORMAL"
                val isAntiBust = currentSeriStyle == "antibust"
                val seriLabel = if (isAntiBust) "ANTI-BUST" else "SERI 0-0-0"
                val kingSlot = strat?.optString("kingSlot", "").orEmpty()
                val isKing = kingSlot.equals(slot, ignoreCase = true)
                val kingReason = strat?.optString("kingReason", "").orEmpty()
                val myPlayer = strat?.optJSONObject("players")?.optJSONObject(slot)
                val indukObj = strat?.optJSONObject("induk")

                val panelBg = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(14).toFloat()
                    setColor(Color.parseColor("#EB0D1A15"))
                    setStroke(dp(2), Color.parseColor(if (isKing) "#FACC15" else "#10B981"))
                }

                val container = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = panelBg
                    setPadding(dp(11), dp(10), dp(11), dp(10))
                    elevation = 18f
                }

                val header = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(2), dp(2), dp(2), dp(6))
                }

                val titleTv = TextView(this).apply {
                    text = when {
                        tableMode == "seri" -> "$seriLabel · ${slot.uppercase()}"
                        isKing -> "RAJA ($modeTag): ${slot.uppercase()}"
                        kingSlot.isNotEmpty() -> "RAJA: ${kingSlot.uppercase()} · ${slot.uppercase()} ($modeTag)"
                        else -> "SUSUN ${slot.uppercase()} ($modeTag)"
                    }
                    setTextColor(Color.parseColor(if (tableMode == "seri") (if (isAntiBust) "#5EEAD4" else "#DDD6FE") else if (isKing) "#FDE047" else "#6EE7B7"))
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }
                header.addView(titleTv)

                val btnRefresh = TextView(this).apply {
                    text = "Segarkan"
                    setTextColor(Color.parseColor("#E2E8F0"))
                    textSize = 11f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(6).toFloat()
                        setColor(Color.parseColor("#1E293B"))
                    }
                    setOnClickListener {
                        triggerExecutor.execute { fetchAndShowStrategy(openPanel = true) }
                    }
                }
                header.addView(btnRefresh)

                val btnClose = TextView(this).apply {
                    text = "✕"
                    setTextColor(Color.WHITE)
                    textSize = 13f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(dp(9), dp(3), dp(9), dp(3))
                    val lp = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                    lp.marginStart = dp(6)
                    layoutParams = lp
                    background = GradientDrawable().apply {
                        cornerRadius = dp(6).toFloat()
                        setColor(Color.parseColor("#7F1D1D"))
                    }
                    setOnClickListener { removeStrategyPanelImmediate() }
                }
                header.addView(btnClose)
                container.addView(header)

                // Quick 1-tap controls synced across all 3-4 PKV phones
                val toggleBar = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 0, 0, dp(7))
                }
                val btnModeToggle = TextView(this).apply {
                    text = if (tableMode == "seri") "MODE: $seriLabel" else "MODE: LAWAN ($modeTag)"
                    setTextColor(Color.WHITE)
                    textSize = 11f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(6), dp(8), dp(6))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(7).toFloat()
                        setColor(Color.parseColor(if (tableMode == "seri") (if (isAntiBust) "#0F766E" else "#6D28D9") else "#0284C7"))
                    }
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(5)
                    }
                    setOnClickListener {
                        val next = if (tableMode == "seri") "lawan" else "seri"
                        tableMode = next
                        if (autoEnemyDetectEnabled) {
                            autoEnemyDetectEnabled = false
                            enemyPresentStreak = 0
                            enemyAbsentStreak = 0
                            getSharedPreferences("capsa_pkv_prefs", MODE_PRIVATE).edit().putBoolean("autoEnemyDetect", false).apply()
                        }
                        lastArrangedRoundKey = ""
                        lastArrangedHandKey = ""
                        lastScannedPtsHandKey = ""
                        autoArrangeFailCount = 0
                        lastAutoArrangeRetryAt = 0L
                        seriWaitFor3StartedAt = 0L
                        getSharedPreferences("capsa_pkv_prefs", MODE_PRIVATE).edit().putString("tableMode", next).apply()
                        updateFloatingCoin(lastCardsCount)
                        triggerExecutor.execute {
                            postSeriMode(next)
                            if (lastSyncedFullCards.size == 13) {
                                pushCardsToSeriRoom(lastSyncedFullCards)
                            }
                        }
                        showStrategyPanel(data)
                    }
                }
                toggleBar.addView(btnModeToggle)
                if (tableMode == "seri") {
                    val btnSeriStyle = TextView(this).apply {
                        text = if (isAntiBust) "ANTI-BUST" else "0-0-0"
                        setTextColor(Color.WHITE)
                        textSize = 10.5f
                        setTypeface(null, Typeface.BOLD)
                        gravity = Gravity.CENTER
                        setPadding(dp(7), dp(6), dp(7), dp(6))
                        background = GradientDrawable().apply {
                            cornerRadius = dp(7).toFloat()
                            setColor(Color.parseColor(if (isAntiBust) "#14B8A6" else "#7C3AED"))
                        }
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.72f).apply {
                            marginEnd = dp(5)
                        }
                        setOnClickListener {
                            val nextStyle = if (currentSeriStyle == "antibust") "zero" else "antibust"
                            currentSeriStyle = nextStyle
                            lastArrangedRoundKey = ""
                            lastArrangedHandKey = ""
                            lastScannedPtsHandKey = ""
                            autoArrangeFailCount = 0
                            lastAutoArrangeRetryAt = 0L
                            updateFloatingCoin(lastCardsCount)
                            triggerExecutor.execute { postSeriStyle(nextStyle, activate = true) }
                            showStrategyPanel(data)
                        }
                    }
                    toggleBar.addView(btnSeriStyle)
                }
                val btnAutoToggle = TextView(this).apply {
                    text = if (autoArrangeEnabled) "AUTO: ON" else "AUTO: OFF"
                    setTextColor(Color.WHITE)
                    textSize = 11f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(6), dp(8), dp(6))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(7).toFloat()
                        setColor(Color.parseColor(if (autoArrangeEnabled) "#059669" else "#475569"))
                    }
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.75f)
                    setOnClickListener {
                        autoArrangeEnabled = !autoArrangeEnabled
                        lastArrangedRoundKey = ""
                        lastArrangedHandKey = ""
                        lastScannedPtsHandKey = ""
                        autoArrangeFailCount = 0
                        lastAutoArrangeRetryAt = 0L
                        getSharedPreferences("capsa_pkv_prefs", MODE_PRIVATE).edit().putBoolean("autoArrange", autoArrangeEnabled).apply()
                        updateFloatingCoin(lastCardsCount)
                        showStrategyPanel(data)
                    }
                }
                toggleBar.addView(btnAutoToggle)
                container.addView(toggleBar)

                val enemyRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, 0, 0, dp(6))
                }
                val oppBadge = if (lastDetectedOppCount in 0..3) "$lastDetectedOppCount/3" else "-"
                val btnEnemyAuto = TextView(this).apply {
                    text = if (autoEnemyDetectEnabled) {
                        "DETEKSI MUSUH: ON (Kursi $oppBadge)"
                    } else {
                        "DETEKSI MUSUH: OFF (Manual)"
                    }
                    setTextColor(Color.WHITE)
                    textSize = 10.5f
                    setTypeface(null, Typeface.BOLD)
                    gravity = Gravity.CENTER
                    setPadding(dp(8), dp(5), dp(8), dp(5))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(7).toFloat()
                        setColor(Color.parseColor(if (autoEnemyDetectEnabled) "#B45309" else "#334155"))
                    }
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                    setOnClickListener {
                        autoEnemyDetectEnabled = !autoEnemyDetectEnabled
                        enemyPresentStreak = 0
                        enemyAbsentStreak = 0
                        lastEnemyDetectAt = 0L
                        getSharedPreferences("capsa_pkv_prefs", MODE_PRIVATE).edit().putBoolean("autoEnemyDetect", autoEnemyDetectEnabled).apply()
                        updateStatus(if (autoEnemyDetectEnabled) "Deteksi Musuh Otomatis: AKTIF" else "Deteksi Musuh Otomatis: NONAKTIF (manual)")
                        showStrategyPanel(data)
                    }
                }
                enemyRow.addView(btnEnemyAuto)
                container.addView(enemyRow)

                val diagAcc = if (PkvAutoTapService.isReady()) "ON" else "OFF!"
                val diagHttp = when {
                    lastSeriHttpCode in 300..399 -> "HTTP$lastSeriHttpCode"
                    lastSeriHttpErr.isNotEmpty() -> "ERR"
                    lastSeriHttpCode in 200..299 -> "OK"
                    else -> "..."
                }
                val diagTv = TextView(this).apply {
                    val enemyInfo = if (autoEnemyDetectEnabled && lastEnemyDetectLabel.isNotEmpty()) " · $lastEnemyDetectLabel" else ""
                    val base = "Tim: $lastSeriFullCount/3 · Akses: $diagAcc · Strip: $lastStripReadCount/13 · $diagHttp$enemyInfo"
                    text = if (lastAutoArrangeStatus.isNotEmpty()) "$base\n$lastAutoArrangeStatus" else base
                    setTextColor(Color.parseColor(if (diagAcc == "OFF!" || diagHttp != "OK") "#FDE68A" else "#94A3B8"))
                    textSize = 10f
                    setPadding(dp(4), 0, dp(4), dp(6))
                }
                container.addView(diagTv)

                val dm = resources.displayMetrics
                val maxScrollH = (dm.heightPixels * 0.54f).toInt().coerceAtLeast(dp(220))
                val scroll = object : ScrollView(this) {
                    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                        val capped = MeasureSpec.makeMeasureSpec(maxScrollH, MeasureSpec.AT_MOST)
                        super.onMeasure(widthMeasureSpec, capped)
                    }
                }
                val body = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                }
                scroll.addView(body)
                container.addView(scroll)

                fun addSectionCard(borderColor: String, bgColor: String): LinearLayout {
                    val box = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        setPadding(dp(8), dp(7), dp(8), dp(7))
                        background = GradientDrawable().apply {
                            cornerRadius = dp(10).toFloat()
                            setColor(Color.parseColor(bgColor))
                            setStroke(dp(1), Color.parseColor(borderColor))
                        }
                        val lp = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                        lp.bottomMargin = dp(7)
                        layoutParams = lp
                    }
                    body.addView(box)
                    return box
                }

                fun addRowLine(
                    parent: LinearLayout,
                    rowLabel: String,
                    handName: String,
                    cards: List<String>,
                    outcome: String? = null
                ) {
                    val topLine = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    topLine.addView(TextView(this).apply {
                        text = "$rowLabel: $handName"
                        setTextColor(Color.parseColor("#CBD5E1"))
                        textSize = 11f
                        setTypeface(null, Typeface.BOLD)
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    if (outcome != null && outcome.isNotEmpty()) {
                        val (badge, col) = outcomeBadgeText(outcome)
                        topLine.addView(TextView(this).apply {
                            text = badge
                            setTextColor(col)
                            textSize = 10.5f
                            setTypeface(null, Typeface.BOLD)
                        })
                    }
                    parent.addView(topLine)

                    val cardsTv = TextView(this).apply {
                        text = formatColoredCards(cards)
                        textSize = 13.5f
                        setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
                        val lp = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                        lp.bottomMargin = dp(4)
                        layoutParams = lp
                    }
                    parent.addView(cardsTv)
                }

                if (strat != null) {
                    if (kingReason.isNotEmpty()) {
                        val banner = addSectionCard(
                            if (isKing) "#FACC15" else "#334155",
                            if (isKing) "#3B2F0B" else "#13201B"
                        )
                        banner.addView(TextView(this).apply {
                            val modeBanner = if (isKelilingMode) "[MODE RAJA TEMBAK KELILING]\n" else "[MODE NORMAL · PKV v2.11]\n"
                            text = modeBanner + kingReason
                            setTextColor(Color.parseColor(if (isKing) "#FEF08A" else "#E2E8F0"))
                            textSize = 11.2f
                            setTypeface(null, Typeface.BOLD)
                        })
                    }

                    if (myPlayer != null) {
                        val myBox = addSectionCard("#10B981", "#0F241D")
                        myBox.addView(TextView(this).apply {
                            val sp = myPlayer.optString("specialHand", "")
                            val sum = myPlayer.optString("summary", "")
                            val kelRole = myPlayer.optString("kelilingRole", "")
                            val setorOk = myPlayer.optBoolean("losesToKing3Zero", false)
                            val roleLabel = when {
                                isKelilingMode && (kelRole == "raja" || kelRole == "king" || isKing) -> " · RAJA KELILING"
                                isKelilingMode && setorOk -> " · PENDAMPING (Setor 3-0)"
                                isKelilingMode -> " · PENDAMPING"
                                else -> ""
                            }
                            text = "SUSUNAN ${slot.uppercase()} (LAWAN INDUK)" +
                                roleLabel +
                                (if (sp.isNotEmpty()) " · $sp" else "") +
                                (if (sum.isNotEmpty()) "\n$sum" else "")
                            setTextColor(Color.parseColor("#6EE7B7"))
                            textSize = 11.5f
                            setTypeface(null, Typeface.BOLD)
                            val lp = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                            lp.bottomMargin = dp(5)
                            layoutParams = lp
                        })
                        val et = myPlayer.optJSONObject("et")?.optString("name", "-") ?: "-"
                        val em = myPlayer.optJSONObject("em")?.optString("name", "-") ?: "-"
                        val eb = myPlayer.optJSONObject("eb")?.optString("name", "-") ?: "-"
                        addRowLine(myBox, "ATAS (3)", et, cardArrayToList(myPlayer.optJSONArray("top")), myPlayer.optString("topOutcome", ""))
                        addRowLine(myBox, "TENGAH (5)", em, cardArrayToList(myPlayer.optJSONArray("middle")), myPlayer.optString("middleOutcome", ""))
                        addRowLine(myBox, "BAWAH (5)", eb, cardArrayToList(myPlayer.optJSONArray("bottom")), myPlayer.optString("bottomOutcome", ""))
                    } else {
                        val waitBox = addSectionCard("#D97706", "#23190B")
                        waitBox.addView(TextView(this).apply {
                            text = "Kartu ${slot.uppercase()} belum genap 13/13 (baru $lastCardsCount/13). Scan dulu supaya susunan otomatis lawan Induk keluar."
                            setTextColor(Color.parseColor("#FDE68A"))
                            textSize = 11.5f
                        })
                    }

                    if (indukObj != null) {
                        val indukBox = addSectionCard("#F59E0B", "#1F1A10")
                        val isIndukValid = indukObj.optBoolean("valid", true)
                        val foulText = indukObj.optString("foulReason", "")
                        indukBox.addView(TextView(this).apply {
                            text = if (isIndukValid) {
                                "KARTU INDUK (SUDAH DISUSUN)"
                            } else {
                                "KARTU INDUK (FOUL: $foulText)"
                            }
                            setTextColor(Color.parseColor(if (isIndukValid) "#FCD34D" else "#FB7185"))
                            textSize = 11.5f
                            setTypeface(null, Typeface.BOLD)
                            val lp = LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT
                            )
                            lp.bottomMargin = dp(5)
                            layoutParams = lp
                        })
                        val iet = indukObj.optJSONObject("et")?.optString("name", "-") ?: "-"
                        val iem = indukObj.optJSONObject("em")?.optString("name", "-") ?: "-"
                        val ieb = indukObj.optJSONObject("eb")?.optString("name", "-") ?: "-"
                        addRowLine(indukBox, "ATAS (3)", iet, cardArrayToList(indukObj.optJSONArray("top")))
                        addRowLine(indukBox, "TENGAH (5)", iem, cardArrayToList(indukObj.optJSONArray("middle")))
                        addRowLine(indukBox, "BAWAH (5)", ieb, cardArrayToList(indukObj.optJSONArray("bottom")))
                    }

                    val rankArr = strat.optJSONArray("ranking")
                    val playersMap = strat.optJSONObject("players")
                    if (rankArr != null && rankArr.length() > 0 && playersMap != null) {
                        val parts = mutableListOf<String>()
                        for (i in 0 until rankArr.length()) {
                            val sKey = rankArr.optString(i)
                            val pObj = playersMap.optJSONObject(sKey)
                            if (pObj != null) {
                                val pts = pObj.optInt("netPoints", 0)
                                val wins = pObj.optInt("wins", 0)
                                val ptsStr = if (pts >= 0) "+$pts" else "$pts"
                                val kelRole = pObj.optString("kelilingRole", "")
                                val setorOk = pObj.optBoolean("losesToKing3Zero", false)
                                val crown = when {
                                    sKey == kingSlot && isKelilingMode -> "RAJA-K "
                                    sKey == kingSlot -> "RAJA "
                                    isKelilingMode && (kelRole == "raja" || kelRole == "king") -> "RAJA-K "
                                    isKelilingMode && setorOk -> "S3-0 "
                                    else -> ""
                                }
                                parts.add("#${i + 1} $crown${sKey.uppercase()} (${wins}/3 · $ptsStr)")
                            }
                        }
                        if (parts.isNotEmpty()) {
                            val rankBox = addSectionCard("#334155", "#0F172A")
                            rankBox.addView(TextView(this).apply {
                                text = parts.joinToString("  |  ")
                                setTextColor(Color.parseColor("#CBD5E1"))
                                textSize = 10.5f
                                setTypeface(null, Typeface.BOLD)
                            })
                        }
                    }
                } else if (autoSusun != null) {
                    val autoBox = addSectionCard("#0284C7", "#0C1E2C")
                    autoBox.addView(TextView(this).apply {
                        text = "SUSUN OTOMATIS ${slot.uppercase()} (Menunggu susunan Induk)"
                        setTextColor(Color.parseColor("#7DD3FC"))
                        textSize = 11.5f
                        setTypeface(null, Typeface.BOLD)
                        val lp = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                        lp.bottomMargin = dp(5)
                        layoutParams = lp
                    })
                    val aet = autoSusun.optJSONObject("et")?.optString("name", "-") ?: "-"
                    val aem = autoSusun.optJSONObject("em")?.optString("name", "-") ?: "-"
                    val aeb = autoSusun.optJSONObject("eb")?.optString("name", "-") ?: "-"
                    addRowLine(autoBox, "ATAS (3)", aet, cardArrayToList(autoSusun.optJSONArray("top")))
                    addRowLine(autoBox, "TENGAH (5)", aem, cardArrayToList(autoSusun.optJSONArray("middle")))
                    addRowLine(autoBox, "BAWAH (5)", aeb, cardArrayToList(autoSusun.optJSONArray("bottom")))
                } else {
                    val emptyBox = addSectionCard("#475569", "#131F1B")
                    emptyBox.addView(TextView(this).apply {
                        text = "Belum ada susunan dari Induk dan kartu ${slot.uppercase()} baru $lastCardsCount/13. Scan 13 kartu dulu atau susun kartu sisa di HP Induk."
                        setTextColor(Color.parseColor("#CBD5E1"))
                        textSize = 11.5f
                    })
                }

                val footer = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.END
                    setPadding(0, dp(2), 0, 0)
                }
                val btnRescan = TextView(this).apply {
                    text = "Scan Ulang 13"
                    setTextColor(Color.parseColor("#0B1310"))
                    textSize = 11.5f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(dp(10), dp(6), dp(10), dp(6))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(8).toFloat()
                        setColor(Color.parseColor("#F59E0B"))
                    }
                    setOnClickListener {
                        removeStrategyPanelImmediate()
                        isPausedByUser = false
                        roundLocked = false
                        rotationLocked = false
                        emptyScanStreak = 0
                        prevThumb = null
                        pendingRetryCards = null
                        captureAndSendFrame(force = true, manualTap = true)
                    }
                }
                footer.addView(btnRescan)

                val btnHide = TextView(this).apply {
                    text = "Tutup"
                    setTextColor(Color.WHITE)
                    textSize = 11.5f
                    setTypeface(null, Typeface.BOLD)
                    setPadding(dp(12), dp(6), dp(12), dp(6))
                    val lp = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                    lp.marginStart = dp(8)
                    layoutParams = lp
                    background = GradientDrawable().apply {
                        cornerRadius = dp(8).toFloat()
                        setColor(Color.parseColor("#334155"))
                    }
                    setOnClickListener { removeStrategyPanelImmediate() }
                }
                footer.addView(btnHide)
                container.addView(footer)

                val panelW = minOf(dp(344), dm.widthPixels - dp(16))
                val existingParams = strategyPanelParams
                val params = WindowManager.LayoutParams(
                    panelW,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = existingParams?.x ?: dp(8)
                    y = existingParams?.y ?: dp(70)
                }

                var startX = 0
                var startY = 0
                var touchX = 0f
                var touchY = 0f
                header.setOnTouchListener { _, event ->
                    when (event.action) {
                        MotionEvent.ACTION_DOWN -> {
                            startX = params.x
                            startY = params.y
                            touchX = event.rawX
                            touchY = event.rawY
                            true
                        }
                        MotionEvent.ACTION_MOVE -> {
                            params.x = startX + (event.rawX - touchX).toInt()
                            params.y = startY + (event.rawY - touchY).toInt()
                            try {
                                wm.updateViewLayout(container, params)
                            } catch (_: Exception) {
                            }
                            true
                        }
                        else -> false
                    }
                }

                wm.addView(container, params)
                strategyPanelView = container
                strategyPanelParams = params
            } catch (_: Exception) {
            }
        }
    }

    private fun fetchAndShowStrategy(openPanel: Boolean, onlyIfInduk: Boolean = false) {
        try {
            val conn = (URL("$baseUrl/api/room/$roomCode/strategy?slot=$slot").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                val cookie = CookieManager.getInstance().getCookie(baseUrl)
                if (!cookie.isNullOrBlank()) {
                    setRequestProperty("Cookie", cookie)
                }
                instanceFollowRedirects = false
                connectTimeout = 4500
                readTimeout = 4500
            }
            val code = conn.responseCode
            if (code in 200..299) {
                val txt = conn.inputStream.bufferedReader().use { it.readText() }
                val obj = JSONObject(txt)
                val hasInduk = obj.optBoolean("hasInduk", false)
                val iSeq = obj.optInt("indukSeq", lastKnownIndukSeq)
                val stratMode = obj.optString("strategyMode", currentStrategyMode)
                currentStrategyMode = stratMode
                val strat = obj.optJSONObject("strategy")
                val king = strat?.optString("kingSlot", "").orEmpty()
                currentKingSlot = king
                latestStrategyJson = obj
                updateFloatingCoin(lastCardsCount)

                val myPlayer = strat?.optJSONObject("players")?.optJSONObject(slot)
                val bArr = cardArrayToList(myPlayer?.optJSONArray("bottom"))
                val mArr = cardArrayToList(myPlayer?.optJSONArray("middle"))
                val tArr = cardArrayToList(myPlayer?.optJSONArray("top"))
                val has13Plan = hasInduk && myPlayer != null && bArr.size == 5 && mArr.size == 5 && tArr.size == 3
                val indukAutoKey = if (has13Plan) {
                    "induk:${roundGeneration.get()}:$iSeq:$stratMode:${(bArr + mArr + tArr).joinToString(",")}"
                } else ""
                val myHandKey = if (has13Plan) (bArr + mArr + tArr).sorted().joinToString(",") else ""
                val canAutoRunFromInduk = has13Plan &&
                    slot != "induk" &&
                    autoArrangeEnabled &&
                    PkvAutoTapService.isReady() &&
                    !isPausedByUser &&
                    lastCardsCount >= 13 &&
                    indukAutoKey != lastArrangedRoundKey

                if (hasInduk && king.isNotEmpty()) {
                    mainHandler.post {
                        val modeLabel = if (stratMode == "keliling") "Keliling" else "Normal"
                        val msg = when {
                            canAutoRunFromInduk -> "Induk terkirim ($modeLabel) — otomatis menyusun ${slot.uppercase()}..."
                            king.equals(slot, ignoreCase = true) -> "KAMU JADI RAJA ($modeLabel · ${slot.uppercase()})!"
                            else -> "Induk disusun ($modeLabel) · RAJA: ${king.uppercase()}"
                        }
                        updateStatus(msg)
                    }
                } else if (!hasInduk && onlyIfInduk) {
                    mainHandler.post { removeStrategyPanelImmediate() }
                }

                if (canAutoRunFromInduk && myPlayer != null) {
                    tryTriggerAutoArrange(myPlayer, indukAutoKey, myHandKey, false)
                } else if (openPanel && (!onlyIfInduk || hasInduk)) {
                    showStrategyPanel(obj)
                }
            }
            conn.disconnect()
        } catch (_: Exception) {
        }
    }

    private fun startForegroundWithNotif(contentText: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            val ch = NotificationChannel(
                CHANNEL_ID,
                "PKV Capsa Auto Reader",
                NotificationManager.IMPORTANCE_LOW
            )
            nm.createNotificationChannel(ch)
        }

        val notif = buildNotification(contentText)
        val fgType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        } else 0
        ServiceCompat.startForeground(this, NOTIF_ID, notif, fgType)
    }

    private fun buildNotification(text: String): Notification {
        val scanNowIntent = PendingIntent.getService(
            this, 11,
            Intent(this, ScreenScanService::class.java).apply { action = ACTION_SCAN_NOW },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val toggleStrategyIntent = PendingIntent.getService(
            this, 13,
            Intent(this, ScreenScanService::class.java).apply { action = ACTION_TOGGLE_STRATEGY },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val toggleModeIntent = PendingIntent.getService(
            this, 14,
            Intent(this, ScreenScanService::class.java).apply { action = ACTION_TOGGLE_MODE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 12,
            Intent(this, ScreenScanService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val modeSubLabel = if (tableMode == "seri") {
            if (currentSeriStyle == "antibust") "ANTI-BUST" else "SERI 0-0-0"
        } else {
            if (currentStrategyMode == "keliling") "KELILING" else "NORMAL"
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("PKV v2.11 · $slot ($roomCode) · $modeSubLabel")
            .setContentText(text)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_search, "Scan", scanNowIntent)
            .addAction(android.R.drawable.ic_menu_rotate, if (tableMode == "seri") "Ke LAWAN" else "Ke SERI", toggleModeIntent)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", stopIntent)
            .build()
    }

    private fun updateStatus(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(text))
        sendBroadcast(Intent(ACTION_STATUS_BROADCAST).apply {
            setPackage(packageName)
            putExtra(EXTRA_STATUS_MSG, text)
        })
    }

    private fun getRealDisplayMetrics(): DisplayMetrics {
        val dm = DisplayMetrics()
        val wm = getSystemService(WINDOW_SERVICE) as WindowManager
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(dm)
        return dm
    }

    private fun computeScaledSize(): Pair<Int, Int> {
        val metrics = getRealDisplayMetrics()
        lastDisplayW = metrics.widthPixels
        lastDisplayH = metrics.heightPixels
        val scale = minOf(1f, 1920f / maxOf(metrics.widthPixels, metrics.heightPixels).toFloat())
        val w = ((metrics.widthPixels * scale).toInt().coerceAtLeast(360)) and 1.inv()
        val h = ((metrics.heightPixels * scale).toInt().coerceAtLeast(360)) and 1.inv()
        return w to h
    }

    private fun syncDisplayRotationSize() {
        val metrics = getRealDisplayMetrics()
        if (metrics.widthPixels == lastDisplayW && metrics.heightPixels == lastDisplayH) return
        val vd = virtualDisplay ?: return
        synchronized(captureLock) {
            val (w, h) = computeScaledSize()
            capWidth = w
            capHeight = h
            val oldReader = imageReader
            val newReader = ImageReader.newInstance(capWidth, capHeight, PixelFormat.RGBA_8888, 2)
            imageReader = newReader
            vd.setSurface(newReader.surface)
            vd.resize(capWidth, capHeight, metrics.densityDpi)
            oldReader?.close()
            prevThumb = null
            preferredRotationDeg = 0
            rotationLocked = false
            lastAltRotTryAt = 0L
        }
        mainHandler.postDelayed({
            if (!isScanning.get() && !isPausedByUser) captureAndSendFrame(force = false)
        }, 400L)
    }

    private fun initMediaProjection(resultCode: Int, data: Intent) {
        cleanup()
        val (w, h) = computeScaledSize()
        capWidth = w
        capHeight = h

        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp: MediaProjection? = mpm.getMediaProjection(resultCode, data)
        if (mp == null) {
            stopSelf()
            return
        }
        mediaProjection = mp

        mp.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                cleanup()
                stopSelf()
            }
        }, mainHandler)

        val reader = ImageReader.newInstance(capWidth, capHeight, PixelFormat.RGBA_8888, 2)
        imageReader = reader

        virtualDisplay = mp.createVirtualDisplay(
            "CapsaPkvCapture",
            capWidth,
            capHeight,
            getRealDisplayMetrics().densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            mainHandler
        )

        worker.execute { LocalCardReader.warmUp() }
        startPolling()
        startRoomTriggerLoop()
    }

    private fun startRoomTriggerLoop() {
        triggerPollingActive = true
        lastKnownScanSeq = -1
        lastKnownResetSeq = -1
        lastKnownIndukSeq = -1
        lastKnownStrategyRev = ""
        pollExecutor.execute {
            while (triggerPollingActive && !Thread.currentThread().isInterrupted) {
                try {
                    val conn = (URL("$baseUrl/api/room/$roomCode/poll").openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        val cookie = CookieManager.getInstance().getCookie(baseUrl)
                        if (!cookie.isNullOrBlank()) {
                            setRequestProperty("Cookie", cookie)
                        }
                        instanceFollowRedirects = false
                        connectTimeout = 4000
                        readTimeout = 4000
                    }
                    val code = conn.responseCode
                    if (code in 200..299) {
                        val txt = conn.inputStream.bufferedReader().use { it.readText() }
                        val obj = JSONObject(txt)
                        val sSeq = obj.optInt("scanSeq", 0)
                        val rSeq = obj.optInt("resetSeq", 0)
                        val iSeq = obj.optInt("indukSeq", 0)
                        val sRev = obj.optString("strategyRev", "")
                        val srvStratMode = obj.optString("strategyMode", currentStrategyMode)
                        if (srvStratMode != currentStrategyMode) {
                            currentStrategyMode = srvStratMode
                            updateFloatingCoin(lastCardsCount)
                        }
                        if (lastKnownResetSeq == -1) {
                            lastKnownResetSeq = rSeq
                        } else if (rSeq != lastKnownResetSeq) {
                            lastKnownResetSeq = rSeq
                            lastKnownIndukSeq = iSeq
                            lastKnownStrategyRev = sRev
                            currentKingSlot = ""
                            latestStrategyJson = null
                            lastArrangedRoundKey = ""
                            lastArrangedHandKey = ""
                            lastScannedPtsHandKey = ""
                            seriSyncStartedAt = 0L
                            seriWaitFor3StartedAt = 0L
                            autoArrangeFailCount = 0
                            lastAutoArrangeRetryAt = 0L
                            lastAutoArrangeStatus = ""
                            roundGeneration.incrementAndGet()
                            val prevRoundCards = when {
                                lastSyncedFullCards.isNotEmpty() -> lastSyncedFullCards.toSet()
                                lastSentCardsSet.isNotEmpty() -> lastSentCardsSet
                                else -> emptySet()
                            }
                            blockedResetSigSet = prevRoundCards
                            awaitingPostResetClear = prevRoundCards.isNotEmpty()
                            roundLocked = false
                            lastRoundLockedAt = 0L
                            roundFirstSeenAt = 0L
                            newRoundEmptyGridStreak = 0
                            lastArrangeFinishedAt = 0L
                            rotationLocked = false
                            staticRescanCount = 0
                            emptyScanStreak = 0
                            noCardsStreak = 0
                            lastSentSignature = ""
                            lastSentCardsSet = emptySet()
                            lastCardsCount = 0
                            lastSyncedFullCards = emptyList()
                            pendingRetryCards = null
                            prevThumb = null
                            updateFloatingCoin(0)
                            mainHandler.post {
                                removeStrategyPanelImmediate()
                                val resetMsg = if (awaitingPostResetClear) {
                                    "Meja di-reset, menunggu ronde PKV baru ($slot)"
                                } else {
                                    "Meja di-reset, siap ronde PKV baru ($slot)"
                                }
                                updateStatus(resetMsg)
                            }
                        }
                        if (lastKnownIndukSeq == -1) {
                            lastKnownIndukSeq = iSeq
                            lastKnownStrategyRev = sRev
                            if (iSeq > 0) {
                                fetchAndShowStrategy(openPanel = lastCardsCount >= 13, onlyIfInduk = true)
                            }
                        } else if (iSeq > 0 && (iSeq != lastKnownIndukSeq || (lastCardsCount >= 13 && sRev.isNotEmpty() && sRev != lastKnownStrategyRev))) {
                            lastKnownIndukSeq = iSeq
                            lastKnownStrategyRev = sRev
                            fetchAndShowStrategy(openPanel = true, onlyIfInduk = true)
                        } else if (iSeq == 0 && lastKnownIndukSeq > 0) {
                            lastKnownIndukSeq = 0
                            lastKnownStrategyRev = sRev
                            currentKingSlot = ""
                            latestStrategyJson = null
                            updateFloatingCoin(lastCardsCount)
                            mainHandler.post { removeStrategyPanelImmediate() }
                        }
                        if (lastKnownScanSeq == -1) {
                            lastKnownScanSeq = sSeq
                        } else if (sSeq != lastKnownScanSeq) {
                            lastKnownScanSeq = sSeq
                            awaitingPostResetClear = false
                            blockedResetSigSet = emptySet()
                            staticRescanCount = 0
                            mainHandler.post {
                                if (!isPausedByUser) {
                                    captureAndSendFrame(force = true, manualTap = false)
                                }
                            }
                        }
                    }
                    conn.disconnect()
                } catch (_: Exception) {
                }
                val nowPoll = System.currentTimeMillis()
                if (nowPoll - lastSeriPollAt >= 450L) {
                    lastSeriPollAt = nowPoll
                    pollPkvSeriRoom()
                }
                try {
                    Thread.sleep(200L)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
    }

    private fun reportSeriHttpIssue(code: Int, errMsg: String) {
        lastSeriHttpCode = code
        lastSeriHttpErr = errMsg
        val now = System.currentTimeMillis()
        if (now - lastSeriErrToastAt >= 5000L) {
            lastSeriErrToastAt = now
            val msg = when {
                code in 300..399 -> "Server tolak akses (HTTP $code)! Tekan 1. LOGIN atau ganti URL ke https://capsa-susun-scanner.ai.studio"
                code > 0 -> "Sinkron Seri gagal (HTTP $code): $errMsg"
                else -> "Sinkron Seri gagal: $errMsg"
            }
            mainHandler.post { updateStatus(msg) }
        }
        updateFloatingCoin(lastCardsCount)
    }

    private fun postSeriMode(mode: String) {
        try {
            val conn = (URL("$baseUrl/api/pkv/seri/$roomCode/action").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                val cookie = CookieManager.getInstance().getCookie(baseUrl)
                if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
                instanceFollowRedirects = false
                connectTimeout = 4500
                readTimeout = 4500
                doOutput = true
            }
            val body = JSONObject().apply {
                put("type", "mode:set")
                put("mode", mode)
            }
            OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
            val code = conn.responseCode
            try {
                (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes() }
            } catch (_: Exception) {
            }
            conn.disconnect()
            if (code in 200..299) {
                lastSeriHttpCode = code
                lastSeriHttpErr = ""
            } else {
                reportSeriHttpIssue(code, "mode:set ditolak")
            }
        } catch (e: Exception) {
            reportSeriHttpIssue(0, e.message ?: "koneksi mode gagal")
        }
    }

    private fun postRoomAction(payload: JSONObject) {
        try {
            val conn = (URL("$baseUrl/api/room/$roomCode/action").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                val cookie = CookieManager.getInstance().getCookie(baseUrl)
                if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
                instanceFollowRedirects = false
                connectTimeout = 4500
                readTimeout = 4500
                doOutput = true
            }
            OutputStreamWriter(conn.outputStream).use { it.write(payload.toString()) }
            val code = conn.responseCode
            try {
                (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes() }
            } catch (_: Exception) {
            }
            conn.disconnect()
        } catch (_: Exception) {
        }
    }

    private fun maybeRunAutoEnemyDetect(bmp: Bitmap) {
        if (!autoEnemyDetectEnabled || slot == "induk") return
        val now = System.currentTimeMillis()
        if (now - lastEnemyDetectAt < 650L) return
        lastEnemyDetectAt = now

        val res = LocalCardReader.detectEnemyPresence(bmp)
        if (!res.isTableValid) return
        lastDetectedOppCount = res.occupiedCount
        lastEnemyDetectLabel = res.detail

        val enemyPresent = res.enemyPresent ?: run {
            // Empty lobby / <2 opponents seated: reset debounce streaks without flipping mode
            enemyPresentStreak = 0
            enemyAbsentStreak = 0
            return
        }

        if (enemyPresent) {
            enemyPresentStreak += 1
            enemyAbsentStreak = 0
            val alreadyLawanKeliling = (tableMode == "lawan" && currentStrategyMode == "keliling")
            if (!alreadyLawanKeliling && enemyPresentStreak >= 2 && !isArranging.get() && now - lastAutoEnemySwitchAt >= 5000L) {
                lastAutoEnemySwitchAt = now
                enemyPresentStreak = 0
                tableMode = "lawan"
                currentStrategyMode = "keliling"
                lastArrangedRoundKey = ""
                lastArrangedHandKey = ""
                lastScannedPtsHandKey = ""
                autoArrangeFailCount = 0
                lastAutoArrangeRetryAt = 0L
                seriWaitFor3StartedAt = 0L
                getSharedPreferences("capsa_pkv_prefs", MODE_PRIVATE).edit().putString("tableMode", "lawan").apply()
                updateFloatingCoin(lastCardsCount)
                triggerExecutor.execute {
                    postSeriMode("lawan")
                    postRoomAction(JSONObject().apply {
                        put("type", "room:setStrategyMode")
                        put("mode", "keliling")
                    })
                    postRoomAction(JSONObject().apply {
                        put("type", "room:setAutoSend")
                        put("autoSend", true)
                    })
                }
                mainHandler.post {
                    updateStatus("Musuh masuk (3/3 kursi) → Otomatis LAWAN + RAJA KELILING")
                }
            }
        } else {
            enemyAbsentStreak += 1
            enemyPresentStreak = 0
            val alreadySeriZero = (tableMode == "seri" && currentSeriStyle == "zero")
            if (!alreadySeriZero && enemyAbsentStreak >= 4 && !isArranging.get() && now - lastAutoEnemySwitchAt >= 6000L) {
                lastAutoEnemySwitchAt = now
                enemyAbsentStreak = 0
                tableMode = "seri"
                currentSeriStyle = "zero"
                lastArrangedRoundKey = ""
                lastArrangedHandKey = ""
                lastScannedPtsHandKey = ""
                autoArrangeFailCount = 0
                lastAutoArrangeRetryAt = 0L
                seriWaitFor3StartedAt = 0L
                getSharedPreferences("capsa_pkv_prefs", MODE_PRIVATE).edit().putString("tableMode", "seri").apply()
                updateFloatingCoin(lastCardsCount)
                triggerExecutor.execute {
                    postSeriStyle("zero", activate = true)
                    if (lastSyncedFullCards.size == 13) {
                        pushCardsToSeriRoom(lastSyncedFullCards)
                    }
                }
                mainHandler.post {
                    updateStatus("Tidak ada musuh (2/3 kursi) → Otomatis SERI 0-0-0")
                }
            }
        }
    }

    private fun postSeriStyle(style: String, activate: Boolean = false) {
        try {
            val conn = (URL("$baseUrl/api/pkv/seri/$roomCode/action").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                val cookie = CookieManager.getInstance().getCookie(baseUrl)
                if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
                instanceFollowRedirects = false
                connectTimeout = 4500
                readTimeout = 4500
                doOutput = true
            }
            val body = JSONObject().apply {
                put("type", "style:set")
                put("seriStyle", style)
                if (activate) put("activate", true)
            }
            OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
            val code = conn.responseCode
            try {
                (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes() }
            } catch (_: Exception) {
            }
            conn.disconnect()
            if (code in 200..299) {
                lastSeriHttpCode = code
                lastSeriHttpErr = ""
            } else {
                reportSeriHttpIssue(code, "style:set ditolak")
            }
        } catch (e: Exception) {
            reportSeriHttpIssue(0, e.message ?: "koneksi style gagal")
        }
    }

    private fun pushCardsToSeriRoom(cards: List<String>) {
        if (cards.size != 13) return
        try {
            val conn = (URL("$baseUrl/api/pkv/seri/$roomCode/action").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json")
                val cookie = CookieManager.getInstance().getCookie(baseUrl)
                if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
                instanceFollowRedirects = false
                connectTimeout = 4500
                readTimeout = 4500
                doOutput = true
            }
            val body = JSONObject().apply {
                put("type", "slot:set")
                put("slot", slot)
                put("cards", JSONArray(cards))
            }
            OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
            val code = conn.responseCode
            try {
                (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes() }
            } catch (_: Exception) {
            }
            conn.disconnect()
            if (code in 200..299) {
                lastSeriHttpCode = code
                lastSeriHttpErr = ""
            } else {
                reportSeriHttpIssue(code, "slot:set ditolak")
            }
        } catch (e: Exception) {
            reportSeriHttpIssue(0, e.message ?: "koneksi kirim seri gagal")
        }
    }

    private fun pollPkvSeriRoom() {
        try {
            val conn = (URL("$baseUrl/api/pkv/seri/$roomCode").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                val cookie = CookieManager.getInstance().getCookie(baseUrl)
                if (!cookie.isNullOrBlank()) setRequestProperty("Cookie", cookie)
                instanceFollowRedirects = false
                connectTimeout = 3500
                readTimeout = 3500
            }
            val code = conn.responseCode
            if (code in 200..299) {
                val txt = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                lastSeriHttpCode = code
                lastSeriHttpErr = ""
                val obj = JSONObject(txt)
                latestSeriJson = obj
                val serverMode = obj.optString("mode", "lawan")
                val serverStyle = obj.optString("seriStyle", "zero")
                val modeSeq = obj.optInt("modeSeq", 0)
                val seriResetSeq = obj.optInt("resetSeq", 0)
                if (lastKnownSeriResetSeq == -1) {
                    lastKnownSeriResetSeq = seriResetSeq
                } else if (seriResetSeq != lastKnownSeriResetSeq) {
                    lastKnownSeriResetSeq = seriResetSeq
                    val prevRoundCards = when {
                        lastSyncedFullCards.isNotEmpty() -> lastSyncedFullCards.toSet()
                        lastSentCardsSet.isNotEmpty() -> lastSentCardsSet
                        else -> emptySet()
                    }
                    blockedResetSigSet = prevRoundCards
                    awaitingPostResetClear = prevRoundCards.isNotEmpty()
                    lastArrangedRoundKey = ""
                    lastArrangedHandKey = ""
                    lastScannedPtsHandKey = ""
                    seriSyncStartedAt = 0L
                    seriWaitFor3StartedAt = 0L
                    autoArrangeFailCount = 0
                    lastAutoArrangeRetryAt = 0L
                    lastAutoArrangeStatus = ""
                    roundGeneration.incrementAndGet()
                    roundLocked = false
                    lastRoundLockedAt = 0L
                    roundFirstSeenAt = 0L
                    newRoundEmptyGridStreak = 0
                    lastArrangeFinishedAt = 0L
                    rotationLocked = false
                    staticRescanCount = 0
                    emptyScanStreak = 0
                    noCardsStreak = 0
                    lastSentSignature = ""
                    lastSentCardsSet = emptySet()
                    lastCardsCount = 0
                    lastSyncedFullCards = emptyList()
                    pendingRetryCards = null
                    prevThumb = null
                    updateFloatingCoin(0)
                    mainHandler.post {
                        removeStrategyPanelImmediate()
                        updateStatus(
                            if (awaitingPostResetClear) "Meja di-reset, menunggu ronde PKV baru ($slot)"
                            else "Meja di-reset, siap ronde PKV baru ($slot)"
                        )
                    }
                    return
                }
                var modeChanged = false
                if (serverStyle != currentSeriStyle) {
                    currentSeriStyle = serverStyle
                    modeChanged = true
                }
                if (lastKnownModeSeq == -1 || modeSeq != lastKnownModeSeq) {
                    lastKnownModeSeq = modeSeq
                }
                if (serverMode != tableMode) {
                    tableMode = serverMode
                    getSharedPreferences("capsa_pkv_prefs", MODE_PRIVATE).edit().putString("tableMode", serverMode).apply()
                    modeChanged = true
                }
                if (modeChanged) {
                    lastArrangedRoundKey = ""
                    lastArrangedHandKey = ""
                    lastScannedPtsHandKey = ""
                    autoArrangeFailCount = 0
                    seriSyncStartedAt = 0L
                    seriWaitFor3StartedAt = 0L
                    updateFloatingCoin(lastCardsCount)
                    val modeMsg = when {
                        tableMode == "lawan" -> "Mode meja: LAWAN (OFF · manual)"
                        currentSeriStyle == "antibust" -> "Mode meja: ANTI-BUST aktif"
                        else -> "Mode meja: SERI 0-0-0 aktif"
                    }
                    mainHandler.post { updateStatus(modeMsg) }
                }

                val konfObj = obj.optJSONObject("konfirmasiSecBySlot")
                if (konfObj != null) {
                    if (konfObj.has("p1")) targetKonfSecP1 = konfObj.optInt("p1", 9).coerceIn(2, 35)
                    if (konfObj.has("p2")) targetKonfSecP2 = konfObj.optInt("p2", 7).coerceIn(2, 35)
                    if (konfObj.has("p3")) targetKonfSecP3 = konfObj.optInt("p3", 5).coerceIn(2, 35)
                }
                val resObj = obj.optJSONObject("result")
                lastSeriExactZero = resObj?.optBoolean("exactZero", false) == true
                lastSeriResultSummary = resObj?.optString("summary", "").orEmpty()
                val dupArr = obj.optJSONArray("duplicateCards")
                if (tableMode == "seri" && dupArr != null && dupArr.length() > 0) {
                    val dList = mutableListOf<String>()
                    for (i in 0 until minOf(dupArr.length(), 4)) {
                        val dc = dupArr.optString(i).trim()
                        if (dc.isNotEmpty()) dList.add(dc)
                    }
                    if (dList.isNotEmpty()) {
                        lastSeriResultSummary = "Kartu dobel: ${dList.joinToString(",")}"
                    }
                }
                val fullCount = obj.optInt("fullCount", 0)
                lastSeriFullCount = fullCount

                // Self-healing sync: only in SERI mode and NEVER after Reset Meja/Ronde while awaiting new cards
                val now = System.currentTimeMillis()
                val myServerCount = obj.optJSONObject("slotCounts")?.optInt(slot, 0) ?: 0
                if (tableMode == "seri" && !awaitingPostResetClear && slot != "induk" && lastSyncedFullCards.size == 13 && myServerCount < 13 && now - lastSeriResyncAt >= 1500L) {
                    lastSeriResyncAt = now
                    val handCopy = lastSyncedFullCards.toList()
                    triggerExecutor.execute { pushCardsToSeriRoom(handCopy) }
                }

                // Auto-arrange from Seri polling runs STRICTLY in SERI / ANTI-BUST mode.
                // In LAWAN (OFF) mode, phones stay at 13/13 so the player arranges manually or follows Induk strategy.
                if (tableMode == "seri" && autoArrangeEnabled && !isPausedByUser && slot != "induk" && lastSyncedFullCards.size == 13) {
                    if (!PkvAutoTapService.isReady()) {
                        lastAutoArrangeStatus = "Izin Aksesibilitas belum aktif!"
                        if (now - lastNoAccToastAt >= 6000L) {
                            lastNoAccToastAt = now
                            mainHandler.post {
                                updateStatus("Auto berhenti: Aktifkan Izin Aksesibilitas 'PKV Capsa 4HP' di pengaturan HP!")
                            }
                        }
                    } else {
                        val myHandKey = lastSyncedFullCards.sorted().joinToString(",")
                        if (lastArrangedHandKey != myHandKey && autoArrangeFailCount < 25 && now - lastAutoArrangeRetryAt >= 650L) {
                            if (fullCount >= 3) {
                                seriWaitFor3StartedAt = 0L
                                val myPlan = resObj?.optJSONObject("plans")?.optJSONObject(slot)
                                if (myPlan != null) {
                                    tryTriggerAutoArrange(myPlan, "seri:3:${myHandKey}", myHandKey, true)
                                }
                            } else if (fullCount == 2) {
                                if (seriWaitFor3StartedAt == 0L) seriWaitFor3StartedAt = now
                                val waitedMs = now - seriWaitFor3StartedAt
                                if (waitedMs < 5500L) {
                                    lastAutoArrangeStatus = "Sinkron 2/3 HP — menunggu HP ke-3..."
                                } else {
                                    val myPlan = resObj?.optJSONObject("plans")?.optJSONObject(slot)
                                    if (myPlan != null) {
                                        tryTriggerAutoArrange(myPlan, "seri:2:${myHandKey}", myHandKey, true)
                                    }
                                }
                            } else if (fullCount == 1) {
                                if (seriSyncStartedAt == 0L) seriSyncStartedAt = now
                                val waitedMs = now - seriSyncStartedAt
                                if (waitedMs < 6500L) {
                                    lastAutoArrangeStatus = "Sinkron 1/3 HP — menunggu teman..."
                                } else {
                                    val singlePlan = obj.optJSONObject("singlePlans")?.optJSONObject(slot)
                                    if (singlePlan != null) {
                                        tryTriggerAutoArrange(singlePlan, "seri_fb:${myHandKey}", myHandKey, false)
                                    }
                                }
                            }
                        }
                    }
                } else {
                    seriSyncStartedAt = 0L
                    seriWaitFor3StartedAt = 0L
                }
                updateFloatingCoin(lastCardsCount)
            } else {
                try {
                    conn.errorStream?.use { it.readBytes() }
                } catch (_: Exception) {
                }
                conn.disconnect()
                reportSeriHttpIssue(code, "GET /api/pkv/seri/$roomCode ditolak")
            }
        } catch (e: Exception) {
            reportSeriHttpIssue(0, e.message ?: "polling seri gagal")
        }
    }

    // Dynamically locates the bright red OK button center in BOTH landscape and portrait
    // (landscape stops at x <= 0.756f to NEVER false-trigger on the right opponent's red card back at x >= 0.762f)
    private fun findRedOkButtonCenter(bmp: Bitmap): Pair<Float, Float>? {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0) return null
        if (w > h) {
            val x0 = (w * 0.60f).toInt().coerceIn(0, w - 1)
            val x1 = (w * 0.756f).toInt().coerceIn(x0, w - 1)
            val y0 = (h * 0.255f).toInt().coerceIn(0, h - 1)
            val y1 = (h * 0.340f).toInt().coerceIn(y0, h - 1)
            var sumX = 0L
            var sumY = 0L
            var hits = 0
            var minX = x1
            var maxX = x0
            var minY = y1
            var maxY = y0
            var y = y0
            while (y <= y1) {
                var x = x0
                while (x <= x1) {
                    val p = bmp.getPixel(x, y)
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    if (r > 145 && r - g > 70 && r - b > 70) {
                        sumX += x
                        sumY += y
                        hits += 1
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                        if (y < minY) minY = y
                        if (y > maxY) maxY = y
                    }
                    x += 2
                }
                y += 2
            }
            if (hits >= 30 && (maxX - minX) >= (w * 0.028f).toInt() && (maxY - minY) <= (h * 0.085f).toInt()) {
                return (sumX.toFloat() / hits.toFloat()) to (sumY.toFloat() / hits.toFloat())
            }
            return null
        }

        val cx = (w * 0.74f).toInt().coerceIn(4, w - 5)
        val cy = (h * 0.295f).toInt().coerceIn(4, h - 5)
        var redHits = 0
        for (dy in -14..14 step 4) {
            for (dx in -24..24 step 6) {
                val p = bmp.getPixel((cx + dx).coerceIn(0, w - 1), (cy + dy).coerceIn(0, h - 1))
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                if (r > 155 && r - g > 60 && r - b > 60) {
                    redHits += 1
                }
            }
        }
        return if (redHits >= 3) cx.toFloat() to cy.toFloat() else null
    }

    private fun isRedOkButtonVisible(bmp: Bitmap): Boolean = findRedOkButtonCenter(bmp) != null

    // Measures longest contiguous countdown bar run fraction (0f..1f)
    // Landscape (y = 0.92..0.99, x = 0.36..0.65) tracks GREEN, YELLOW, AND RED bar colors so Mode Seri waits accurately to the end!
    private fun getGreenTimerBarFraction(bmp: Bitmap): Float {
        val w = bmp.width
        val h = bmp.height
        val isLandscape = w > h
        val x0 = (w * (if (isLandscape) 0.36f else 0.08f)).toInt().coerceIn(0, w - 1)
        val x1 = (w * (if (isLandscape) 0.65f else 0.92f)).toInt().coerceIn(x0, w - 1)
        val y0 = (h * (if (isLandscape) 0.92f else 0.72f)).toInt().coerceIn(0, h - 1)
        val y1 = (h * (if (isLandscape) 0.99f else 0.90f)).toInt().coerceIn(y0, h - 1)
        val stepX = if (isLandscape) 2 else 3
        val stepY = if (isLandscape) 2 else 3
        val totalSpan = ((x1 - x0) / stepX).coerceAtLeast(1)
        var bestRun = 0
        var y = y0
        while (y <= y1) {
            var curRun = 0
            var rowBest = 0
            var x = x0
            while (x <= x1) {
                val p = bmp.getPixel(x, y)
                val r = (p shr 16) and 0xFF
                val g = (p shr 8) and 0xFF
                val b = p and 0xFF
                val isGreenBar = g > 130 && g - r > 40 && g - b > 40
                val isYellowBar = isLandscape && r > 165 && g > 145 && b < 100
                val isRedBar = isLandscape && r > 165 && g < 110 && b < 95
                if (isGreenBar || isYellowBar || isRedBar) {
                    curRun += 1
                    if (curRun > rowBest) rowBest = curRun
                } else {
                    curRun = 0
                }
                x += stepX
            }
            if (rowBest > bestRun) bestRun = rowBest
            y += stepY
        }
        return (bestRun.toFloat() / totalSpan.toFloat()).coerceIn(0f, 1f)
    }

    private fun isLandscapeCardWhitePixel(p: Int): Boolean {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val mx = maxOf(r, g, b)
        val mn = minOf(r, g, b)
        return r >= 200 && g >= 200 && b >= 200 && (mx - mn) <= 35
    }

    // Checks whether the first slot of the 3-5-5 bottom row (x=0.355..0.435, y=0.46..0.59) has a white card face
    private fun isLandscapeFirstSlotFilled(bmp: Bitmap): Boolean {
        val w = bmp.width
        val h = bmp.height
        if (w <= h || w < 240 || h < 180) return false
        val x0 = (w * 0.355f).toInt().coerceIn(0, w - 1)
        val x1 = (w * 0.435f).toInt().coerceIn(x0, w - 1)
        val y0 = (h * 0.460f).toInt().coerceIn(0, h - 1)
        val y1 = (h * 0.590f).toInt().coerceIn(y0, h - 1)
        var whiteCnt = 0
        var tot = 0
        var y = y0
        while (y <= y1) {
            var x = x0
            while (x <= x1) {
                if (isLandscapeCardWhitePixel(bmp.getPixel(x, y))) whiteCnt += 1
                tot += 1
                x += 2
            }
            y += 2
        }
        return tot > 0 && (whiteCnt.toFloat() / tot.toFloat()) >= 0.20f
    }

    // Measures white card face fraction around a normalized/pixel card coordinate in the bottom strip
    private fun cardWhiteFracNear(bmp: Bitmap, bmpX: Float, bmpY: Float): Float {
        val w = bmp.width
        val h = bmp.height
        if (w <= 0 || h <= 0) return 0f
        val hw = (w * 0.015f).toInt().coerceAtLeast(6)
        val hh = (h * 0.035f).toInt().coerceAtLeast(6)
        val x0 = (bmpX.toInt() - hw).coerceIn(0, w - 1)
        val x1 = (bmpX.toInt() + hw).coerceIn(x0, w - 1)
        val y0 = (bmpY.toInt() - hh).coerceIn(0, h - 1)
        val y1 = (bmpY.toInt() + hh).coerceIn(y0, h - 1)
        var whiteCnt = 0
        var tot = 0
        var y = y0
        while (y <= y1) {
            var x = x0
            while (x <= x1) {
                if (isLandscapeCardWhitePixel(bmp.getPixel(x, y))) whiteCnt += 1
                tot += 1
                x += 2
            }
            y += 2
        }
        return if (tot > 0) whiteCnt.toFloat() / tot.toFloat() else 0f
    }

    // Detects 1..13 remaining cards in the landscape bottom hand band (y=0.635..0.775) WITHOUT the 30% band-width gate
    // so even a SINGLE stuck leftover card (e.g. JD on P2 or KS on P3) is ALWAYS found and tapped up!
    // Arranged 3-5-5 bottom row ends strictly at y<=0.61 on real PKV landscape screens, so zero false hits on placed cards.
    private fun detectLeftoverLandscapeCardCenters(bmp: Bitmap): List<Pair<Float, Float>> {
        val w = bmp.width
        val h = bmp.height
        if (w <= h || w < 360 || h < 240) return emptyList()
        val x0 = (w * 0.06f).toInt().coerceIn(0, w - 1)
        val x1 = (w * 0.92f).toInt().coerceIn(x0, w - 1)
        val y0 = (h * 0.635f).toInt().coerceIn(0, h - 1)
        val y1 = (h * 0.775f).toInt().coerceIn(y0, h - 1)
        val bandH = (y1 - y0 + 1).coerceAtLeast(1)
        val minColWhite = (bandH * 0.34f).toInt().coerceAtLeast(6)
        val minSegW = (w * 0.028f).toInt().coerceAtLeast(14)
        val maxGap = (w * 0.005f).toInt().coerceAtLeast(2)

        val colWhite = IntArray(x1 - x0 + 1)
        for (x in x0..x1) {
            var c = 0
            var y = y0
            while (y <= y1) {
                if (isLandscapeCardWhitePixel(bmp.getPixel(x, y))) c += 1
                y += 2
            }
            colWhite[x - x0] = c * 2
        }

        val out = mutableListOf<Pair<Float, Float>>()
        var inSeg = false
        var sx = 0
        var gap = 0
        fun flushSeg(ex: Int) {
            val sw = ex - sx + 1
            if (sw < minSegW) return
            val gx0 = x0 + sx
            val gx1 = x0 + ex
            // Find exact vertical bounds inside this segment
            var topY = -1
            var botY = -1
            var y = y0
            while (y <= y1) {
                var rc = 0
                var x = gx0
                while (x <= gx1) {
                    if (isLandscapeCardWhitePixel(bmp.getPixel(x, y))) rc += 1
                    x += 2
                }
                if (rc * 2 >= (sw * 0.35f).toInt().coerceAtLeast(4)) {
                    if (topY == -1) topY = y
                    botY = y
                }
                y += 2
            }
            if (topY == -1 || (botY - topY) < (h * 0.065f).toInt().coerceAtLeast(18)) return
            val cy = (topY + botY) * 0.5f
            val splitThreshold = (w * 0.078f).toInt().coerceAtLeast(40)
            if (sw > splitThreshold) {
                val estCardW = (w * 0.056f).coerceAtLeast(24f)
                val n = Math.round(sw.toFloat() / estCardW).coerceIn(2, 13)
                for (k in 0 until n) {
                    val cx = gx0 + ((k + 0.5f) * sw.toFloat() / n.toFloat())
                    out.add(cx to cy)
                }
            } else {
                out.add(((gx0 + gx1) * 0.5f) to cy)
            }
        }

        for (i in colWhite.indices) {
            if (colWhite[i] >= minColWhite) {
                if (!inSeg) {
                    inSeg = true
                    sx = i
                }
                gap = 0
            } else if (inSeg) {
                gap += 1
                if (gap > maxGap) {
                    flushSeg(i - gap)
                    inSeg = false
                }
            }
        }
        if (inSeg) {
            flushSeg(colWhite.size - 1)
        }
        return out
    }

    private fun tapWithRetry(tx: Float, ty: Float, durationMs: Long = 115L, maxAttempts: Int = 3): Boolean {
        for (attempt in 0 until maxAttempts) {
            if (isPausedByUser || !PkvAutoTapService.isReady()) return false
            if (PkvAutoTapService.tap(tx, ty, durationMs)) {
                return true
            }
            try {
                Thread.sleep(160L)
            } catch (_: InterruptedException) {
                return false
            }
        }
        return false
    }

    private fun tryTriggerAutoArrange(plan: JSONObject, roundKey: String, handKey: String, isSeriPlan: Boolean) {
        if (!isArranging.compareAndSet(false, true)) return
        lastAutoArrangeRetryAt = System.currentTimeMillis()
        arrangeExecutor.execute {
            try {
                if (!PkvAutoTapService.isReady() || isPausedByUser) {
                    lastAutoArrangeStatus = "Aksesibilitas OFF!"
                    return@execute
                }
                val bottom = cardArrayToList(plan.optJSONArray("bottom"))
                val middle = cardArrayToList(plan.optJSONArray("middle"))
                val top = cardArrayToList(plan.optJSONArray("top"))
                if (bottom.size != 5 || middle.size != 5 || top.size != 3) {
                    lastAutoArrangeStatus = "Rencana server tidak lengkap"
                    return@execute
                }
                val tapOrder = bottom + middle + top
                val tapOrderSet = tapOrder.map { it.uppercase() }.toSet()
                val expectedGen = roundGeneration.get()

                val bmp = acquireFrameOrCached(useCacheIfEmpty = true)
                if (bmp == null) {
                    lastAutoArrangeStatus = "Frame layar belum tersedia"
                    autoArrangeFailCount += 1
                    return@execute
                }
                val bmpW = bmp.width.coerceAtLeast(1)
                val bmpH = bmp.height.coerceAtLeast(1)
                val stripRes = try {
                    LocalCardReader.recognizeStripWithBoxesDetailed(bmp)
                } finally {
                    bmp.recycle()
                }
                val detected = stripRes.pairs
                lastStripReadCount = detected.size

                val boxMap = linkedMapOf<String, Rect>()
                val usedRects = mutableSetOf<Rect>()
                for ((code, rect) in detected) {
                    val key = code.uppercase()
                    if (!boxMap.containsKey(key)) {
                        boxMap[key] = rect
                        usedRects.add(rect)
                    }
                }

                // Safe unique 12/13 bijection: if exactly 1 card is missing AND exactly 1 strip box is unmatched, map them 1-to-1
                val missing = tapOrder.filter { !boxMap.containsKey(it.uppercase()) }
                if (missing.size == 1 && stripRes.stripBoxes.size == 13) {
                    val unusedBoxes = stripRes.stripBoxes.filter { box ->
                        usedRects.none { u -> u.left == box.left && u.top == box.top && u.right == box.right && u.bottom == box.bottom }
                    }
                    if (unusedBoxes.size == 1) {
                        boxMap[missing[0].uppercase()] = unusedBoxes[0]
                    }
                }

                val stillMissing = tapOrder.filter { !boxMap.containsKey(it.uppercase()) }
                if (stillMissing.isNotEmpty()) {
                    autoArrangeFailCount += 1
                    val missTxt = stillMissing.take(4).joinToString(",")
                    lastAutoArrangeStatus = "Strip baca ${detected.size}/13 (${stripRes.source}) · kurang: $missTxt"
                    mainHandler.post {
                        updateStatus("Auto tunggu ($autoArrangeFailCount/25): strip baca ${detected.size}/13 · kurang $missTxt")
                    }
                    return@execute
                }

                val dm = getRealDisplayMetrics()
                val scaleX = dm.widthPixels.toFloat() / bmpW.toFloat()
                val scaleY = dm.heightPixels.toFloat() / bmpH.toFloat()
                val targets = tapOrder.map { code ->
                    val r = boxMap[code.uppercase()]!!
                    (r.exactCenterX() * scaleX) to (r.exactCenterY() * scaleY)
                }

                val isLandscapeBmp = bmpW > bmpH
                val tapDurationMs = if (isLandscapeBmp) 130L else 115L
                val interTapGapMs = if (isLandscapeBmp) 235L else 195L
                val firstCardRect = boxMap[tapOrder[0].uppercase()]!!

                lastArrangedRoundKey = roundKey
                lastArrangedHandKey = handKey
                lastScannedPtsHandKey = handKey
                autoArrangeFailCount = 0
                val label = if (isSeriPlan) (if (currentSeriStyle == "antibust") "ANTI-BUST" else "SERI") else (if (currentStrategyMode == "keliling") "KELILING" else "AUTO")
                lastAutoArrangeStatus = "Menyusun 13 kartu ($label)..."
                updateFloatingCoin(lastCardsCount)
                mainHandler.post {
                    updateStatus("Menyusun otomatis 13 kartu ($label)...")
                }

                // Short settle delay in landscape so PKV finishes the deal animation before accepting the 1st tap
                if (isLandscapeBmp) {
                    Thread.sleep(260L)
                }

                // Slightly gentler tap duration + inter-tap gap + retry per card + FIRST-TAP verification gate in landscape
                // (prevents PKV from swallowing targets[0], which would shift all 12 remaining cards left by 1 slot!)
                var droppedCount = 0
                for ((idx, pt) in targets.withIndex()) {
                    val (tx, ty) = pt
                    if (isPausedByUser || !PkvAutoTapService.isReady()) {
                        lastAutoArrangeStatus = "Dihentikan: Aksesibilitas/Jeda"
                        return@execute
                    }
                    val ok = tapWithRetry(tx, ty, durationMs = tapDurationMs, maxAttempts = 3)
                    if (!ok) {
                        droppedCount += 1
                        lastAutoArrangeStatus = "Kartu lewat ($droppedCount): ${PkvAutoTapService.lastError}"
                    }
                    if (idx == 0 && isLandscapeBmp) {
                        var firstLanded = false
                        for (verifyTry in 0..2) {
                            Thread.sleep(360L)
                            val vBmp = acquireFrameOrCached(useCacheIfEmpty = false)
                            if (vBmp == null) {
                                firstLanded = true
                                break
                            }
                            val slotFilled = isLandscapeFirstSlotFilled(vBmp)
                            val okShown = isRedOkButtonVisible(vBmp)
                            val vScaleX = vBmp.width.toFloat() / bmpW.toFloat()
                            val vScaleY = vBmp.height.toFloat() / bmpH.toFloat()
                            val stillWhite = cardWhiteFracNear(
                                vBmp,
                                firstCardRect.exactCenterX() * vScaleX,
                                firstCardRect.exactCenterY() * vScaleY
                            )
                            vBmp.recycle()
                            if (slotFilled || okShown || stillWhite < 0.35f) {
                                firstLanded = true
                                break
                            }
                            if (verifyTry < 2 && !isPausedByUser && PkvAutoTapService.isReady()) {
                                tapWithRetry(tx, ty, durationMs = tapDurationMs, maxAttempts = 2)
                            }
                        }
                        if (!firstLanded) {
                            Thread.sleep(120L)
                        }
                    } else {
                        Thread.sleep(interTapGapMs)
                    }
                }

                // Auto-recovery pass: if red OK button is not visible yet, find ANY remaining cards still stuck below
                // (in landscape, detectLeftoverLandscapeCardCenters finds even a SINGLE stuck card without the 30% band gate!)
                var okVisible = false
                for (recoveryPass in 0..3) {
                    Thread.sleep(if (recoveryPass == 0) 460L else 400L)
                    val recBmp = acquireFrameOrCached(useCacheIfEmpty = false) ?: continue
                    val recW = recBmp.width.coerceAtLeast(1)
                    val recH = recBmp.height.coerceAtLeast(1)
                    val seenOk = isRedOkButtonVisible(recBmp)
                    if (seenOk) {
                        recBmp.recycle()
                        okVisible = true
                        break
                    }
                    if (recoveryPass == 3) {
                        recBmp.recycle()
                        break
                    }
                    val rScaleX = dm.widthPixels.toFloat() / recW.toFloat()
                    val rScaleY = dm.heightPixels.toFloat() / recH.toFloat()
                    val rescueCenters: List<Pair<Float, Float>> = if (recW > recH) {
                        val lsLeft = detectLeftoverLandscapeCardCenters(recBmp)
                        recBmp.recycle()
                        if (lsLeft.isNotEmpty() && lsLeft.size < 13) lsLeft else emptyList()
                    } else {
                        val remRes = try {
                            LocalCardReader.recognizeStripWithBoxesDetailed(recBmp)
                        } finally {
                            recBmp.recycle()
                        }
                        val remaining = remRes.pairs.filter { it.first.uppercase() in tapOrderSet }
                        if (remaining.isNotEmpty() && remaining.size < 13) {
                            remaining.map { (_, rect) -> rect.exactCenterX() to rect.exactCenterY() }
                        } else emptyList()
                    }
                    if (rescueCenters.isEmpty()) {
                        continue
                    }
                    lastAutoArrangeStatus = "Pulihkan ${rescueCenters.size} kartu sisa ($label)..."
                    mainHandler.post {
                        updateStatus("Merapikan ${rescueCenters.size} kartu yang masih di bawah ($label)...")
                    }
                    for ((rx, ry) in rescueCenters) {
                        if (isPausedByUser || !PkvAutoTapService.isReady()) return@execute
                        tapWithRetry(rx * rScaleX, ry * rScaleY, durationMs = tapDurationMs, maxAttempts = 2)
                        Thread.sleep(interTapGapMs)
                    }
                }

                // Live countdown OK hold controlled by HP Induk's P1/P2/P3 SISA settings (re-read every tick).
                // Uses roundFirstSeenAt (wall-clock since cards first opened) so arranging delay NEVER causes early/late drift,
                // and removes any hard readyDelayMs cap so P1=2d waits the full ~43s just like IDNPoker.
                fun currentTargetSec(): Int = when (slot.lowercase()) {
                    "p1" -> targetKonfSecP1
                    "p2" -> targetKonfSecP2
                    else -> targetKonfSecP3
                }.coerceIn(2, 35)
                val holdStartAt = System.currentTimeMillis()
                val startRefMs = if (roundFirstSeenAt in (holdStartAt - 59000L)..holdStartAt) roundFirstSeenAt else holdStartAt
                var stillHasOk = okVisible
                var seenAnyBar = false
                var emptyBarStreak = 0
                var noOkStreak = 0

                while (true) {
                    if (roundGeneration.get() != expectedGen || isPausedByUser || !PkvAutoTapService.isReady()) return@execute
                    val targetSecLeft = currentTargetSec()
                    val targetElapsedMs = ((60 - targetSecLeft).coerceIn(2, 58) * 1000L)
                    val now = System.currentTimeMillis()
                    val elapsedRound = now - startRefMs
                    val elapsedHold = now - holdStartAt
                    if (elapsedRound >= targetElapsedMs) break

                    val tBmp = acquireFrameOrCached(useCacheIfEmpty = false)
                    if (tBmp != null) {
                        val okNow = isRedOkButtonVisible(tBmp)
                        val greenFrac = getGreenTimerBarFraction(tBmp)
                        tBmp.recycle()
                        stillHasOk = okNow
                        if (!okNow) {
                            noOkStreak += 1
                            if (elapsedHold >= 3500L && noOkStreak >= 3) {
                                lastAutoArrangeStatus = "Ronde sudah berjalan ($label)"
                                return@execute
                            }
                        } else {
                            noOkStreak = 0
                        }
                        if (greenFrac >= 0.05f) {
                            seenAnyBar = true
                            emptyBarStreak = 0
                        } else if (seenAnyBar && greenFrac <= 0.02f && elapsedRound >= 12000L) {
                            // Emergency safety guard: bar genuinely ran empty so click OK immediately before auto-fold
                            emptyBarStreak += 1
                            if (emptyBarStreak >= 3) break
                        }
                        val secLeftToClick = ((targetElapsedMs - elapsedRound + 999L) / 1000L).coerceAtLeast(0L)
                        val estGameLeft = (60L - (elapsedRound / 1000L)).coerceAtLeast(0L)
                        lastAutoArrangeStatus = "Tahan OK ($label) · tekan ${secLeftToClick}d lagi (sisa ~${estGameLeft}d → target ${targetSecLeft}d)"
                        mainHandler.post {
                            updateStatus("Kartu rapi! Tahan OK (${slot.uppercase()}) · ${secLeftToClick}d lagi (target sisa ${targetSecLeft}d)")
                        }
                    }
                    Thread.sleep(350L)
                }

                val checkBmp = acquireFrameOrCached(useCacheIfEmpty = false)
                val checkBmpW = checkBmp?.width?.coerceAtLeast(1) ?: bmpW
                val checkBmpH = checkBmp?.height?.coerceAtLeast(1) ?: bmpH
                val okBmpCenter = if (checkBmp != null) {
                    try {
                        findRedOkButtonCenter(checkBmp)
                    } finally {
                        checkBmp.recycle()
                    }
                } else null
                val canTapOk = if (checkBmp != null) okBmpCenter != null else stillHasOk
                val isLandscapeScreen = dm.widthPixels > dm.heightPixels

                if (canTapOk && PkvAutoTapService.isReady() && !isPausedByUser) {
                    val okX = if (okBmpCenter != null) {
                        okBmpCenter.first * (dm.widthPixels.toFloat() / checkBmpW.toFloat())
                    } else {
                        dm.widthPixels * (if (isLandscapeScreen) 0.728f else 0.74f)
                    }
                    val okY = if (okBmpCenter != null) {
                        okBmpCenter.second * (dm.heightPixels.toFloat() / checkBmpH.toFloat())
                    } else {
                        dm.heightPixels * (if (isLandscapeScreen) 0.300f else 0.295f)
                    }
                    tapWithRetry(okX, okY, durationMs = 115L, maxAttempts = 2)
                    val extra = if (isSeriPlan && lastSeriResultSummary.isNotEmpty()) " · $lastSeriResultSummary" else ""
                    lastAutoArrangeStatus = "Selesai OK ($label)$extra"
                    mainHandler.post {
                        updateStatus("Siap! OK ditekan ($label)$extra")
                    }
                } else {
                    lastAutoArrangeStatus = "13 kartu ter-tap ($label) — cek OK merah"
                    mainHandler.post {
                        updateStatus("13 kartu ter-tap ($label) — cek tombol OK merah secara manual.")
                    }
                }
            } catch (e: Exception) {
                autoArrangeFailCount += 1
                lastAutoArrangeStatus = "Error auto: ${e.message ?: "unknown"}"
            } finally {
                lastArrangeFinishedAt = System.currentTimeMillis()
                isArranging.set(false)
                updateFloatingCoin(lastCardsCount)
            }
        }
    }

    private fun flushPendingRetry() {
        val retryCards = pendingRetryCards ?: return
        val retryGen = pendingRetryGen
        if (retryGen != roundGeneration.get()) {
            pendingRetryCards = null
            return
        }
        if (!isScanning.compareAndSet(false, true)) return
        lastRetryAt = System.currentTimeMillis()
        val keepFullFlag = pendingRetryKeepFull
        worker.execute {
            try {
                if (retryGen != roundGeneration.get()) return@execute
                pushCardsToRoom(retryCards, keepFull = keepFullFlag)
                if (retryGen == roundGeneration.get()) {
                    pendingRetryCards = null
                    lastSentSignature = retryCards.joinToString(",")
                    lastCardsCount = retryCards.size
                    if (retryCards.size >= 13) {
                        roundLocked = true
                        lastSyncedFullCards = retryCards
                    }
                    updateFloatingCoin(retryCards.size, pendingSync = false)
                    mainHandler.post {
                        val tag = if (scanEngine == "local") "Lokal PKV" else "AI Server"
                        updateStatus("Terkirim ${retryCards.size}/13 ke Induk ($roomCode · $tag): ${retryCards.joinToString(" ")}")
                    }
                }
            } catch (_: Exception) {
                if (retryGen == roundGeneration.get()) {
                    updateFloatingCoin(retryCards.size, pendingSync = true)
                }
            } finally {
                isScanning.set(false)
            }
        }
    }

    private fun startPolling() {
        val r = object : Runnable {
            override fun run() {
                if (imageReader == null) return
                syncDisplayRotationSize()
                if (pendingRetryCards != null && !isScanning.get() && System.currentTimeMillis() - lastRetryAt >= 600L) {
                    flushPendingRetry()
                }
                if (triggerMode == "auto" || tableMode == "seri") {
                    val stepMs = if (scanEngine == "local") 220L else 500L
                    val minGap = if (scanEngine == "local") 160L else 3800L
                    if (!isPausedByUser && !isScanning.get() && !isArranging.get() && System.currentTimeMillis() - lastScanAt >= minGap) {
                        checkFrameChange()
                    }
                    mainHandler.postDelayed(this, stepMs)
                } else {
                    if (!isScanning.get() && !isArranging.get()) {
                        refreshCachedScreenFrame()
                    }
                    mainHandler.postDelayed(this, 350L)
                }
            }
        }
        pollRunnable = r
        mainHandler.postDelayed(r, 220L)
    }

    private fun refreshCachedScreenFrame() {
        val fresh = acquireLatestBitmap() ?: return
        synchronized(captureLock) {
            cachedScreenBmp?.recycle()
            cachedScreenBmp = fresh
        }
    }

    private fun acquireFrameOrCached(useCacheIfEmpty: Boolean): Bitmap? {
        val fresh = acquireLatestBitmap()
        if (fresh != null) {
            synchronized(captureLock) {
                cachedScreenBmp?.recycle()
                cachedScreenBmp = fresh.copy(Bitmap.Config.ARGB_8888, false)
            }
            return fresh
        }
        if (!useCacheIfEmpty) return null
        return synchronized(captureLock) {
            val c = cachedScreenBmp
            if (c != null && !c.isRecycled) c.copy(Bitmap.Config.ARGB_8888, false) else null
        }
    }

    private fun acquireLatestBitmap(): Bitmap? {
        synchronized(captureLock) {
            val image = imageReader?.acquireLatestImage() ?: return null
            return try {
                val plane = image.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * capWidth
                val fullBitmap = Bitmap.createBitmap(
                    capWidth + rowPadding / pixelStride,
                    capHeight,
                    Bitmap.Config.ARGB_8888
                )
                fullBitmap.copyPixelsFromBuffer(buffer)
                if (rowPadding == 0) {
                    fullBitmap
                } else {
                    val cropped = Bitmap.createBitmap(fullBitmap, 0, 0, capWidth, capHeight)
                    fullBitmap.recycle()
                    cropped
                }
            } catch (_: Exception) {
                null
            } finally {
                image.close()
            }
        }
    }

    private fun checkFrameChange() {
        val fresh = acquireLatestBitmap()
        if (fresh != null) {
            synchronized(captureLock) {
                cachedScreenBmp?.recycle()
                cachedScreenBmp = fresh.copy(Bitmap.Config.ARGB_8888, false)
            }
        }
        // Only fall back to cached frame on first frame OR a single 9..12 confirmation check
        val allowCachedFallback = !roundLocked && (
            prevThumb == null ||
                (!awaitingPostResetClear && lastCardsCount in 9..12 && staticRescanCount == 0 && System.currentTimeMillis() - lastScanAt >= 650L)
            )
        val bmp = fresh ?: if (allowCachedFallback) {
            synchronized(captureLock) {
                val c = cachedScreenBmp
                if (c != null && !c.isRecycled) c.copy(Bitmap.Config.ARGB_8888, false) else null
            }
        } else {
            null
        } ?: return

        val thumb = Bitmap.createScaledBitmap(bmp, 32, 18, false)
        val pixels = IntArray(32 * 18)
        thumb.getPixels(pixels, 0, 32, 0, 0, 32, 18)
        thumb.recycle()

        // Run calibrated enemy seat check before the no-cards branch so we catch
        // enemies joining during showdown / waiting between rounds as well.
        maybeRunAutoEnemyDetect(bmp)

        val hasCards = LocalCardReader.hasWhiteCardAreaInThumb(pixels)
        val prev = prevThumb
        prevThumb = pixels
        if (!hasCards) {
            bmp.recycle()
            noCardsStreak += 1
            staticRescanCount = 0
            if (awaitingPostResetClear && noCardsStreak >= 2) {
                awaitingPostResetClear = false
                blockedResetSigSet = emptySet()
            }
            val clearTicksNeeded = if (tableMode == "seri") 4 else 10
            if (!roundLocked && noCardsStreak >= 3 && lastCardsCount != 0) {
                lastCardsCount = 0
                lastSentSignature = ""
                lastSentCardsSet = emptySet()
                pendingRetryCards = null
                updateFloatingCoin(0)
            } else if (roundLocked && noCardsStreak >= clearTicksNeeded) {
                unlockForNewRound("Meja kosong — siap ronde baru")
            }
            return
        }
        noCardsStreak = 0

        if (roundLocked && pendingRetryCards == null) {
            val now = System.currentTimeMillis()
            if (!isArranging.get() && !isScanning.get() && now - lastNewRoundCheckAt >= 650L) {
                lastNewRoundCheckAt = now
                // Fast zero-OCR detector: after Round 1 is arranged, an empty blue 3-5-5 grid with white cards at bottom
                // for 2 consecutive checks guarantees Round 2 has been dealt (no Induk Reset needed!)
                val gridResetEligible = lastArrangedHandKey.isNotEmpty() && lastArrangeFinishedAt > 0L && now - lastArrangeFinishedAt >= 2800L
                if (gridResetEligible && LocalCardReader.isNewRoundTableOpen(bmp)) {
                    newRoundEmptyGridStreak += 1
                    if (newRoundEmptyGridStreak >= 2) {
                        unlockForNewRound("Ronde baru terdeteksi otomatis")
                        captureAndSendFrame(force = false, manualTap = false, preCapturedBmp = bmp)
                        return
                    }
                } else {
                    newRoundEmptyGridStreak = 0
                }
                // Fallback detector: if Round 1 wasn't arranged or cards swapped directly, compare live strip against locked hand
                if (lastSyncedFullCards.size == 13 && now - lastRoundLockedAt >= 5000L && now - lastRoundChangeScanAt >= 2000L) {
                    lastRoundChangeScanAt = now
                    val prevSet = lastSyncedFullCards.map { it.uppercase() }.toSet()
                    val genSnapshot = roundGeneration.get()
                    val bmpCopy = bmp
                    triggerExecutor.execute {
                        try {
                            if (!roundLocked || genSnapshot != roundGeneration.get() || isArranging.get()) return@execute
                            val res = LocalCardReader.recognizeStripWithBoxesDetailed(bmpCopy)
                            val found = res.pairs.map { it.first.uppercase() }.distinct()
                            if (found.size >= 9) {
                                val diffCount = found.count { it !in prevSet }
                                if (diffCount >= 4 && genSnapshot == roundGeneration.get()) {
                                    unlockForNewRound("Kartu ronde baru terdeteksi")
                                    captureAndSendFrame(force = false, manualTap = false, preCapturedBmp = null)
                                }
                            }
                        } catch (_: Exception) {
                        } finally {
                            if (!bmpCopy.isRecycled) bmpCopy.recycle()
                        }
                    }
                    return
                }
            }
            bmp.recycle()
            return
        }

        if (prev == null) {
            staticRescanCount = 0
            captureAndSendFrame(force = false, manualTap = false, preCapturedBmp = bmp)
            return
        }

        // Measure visual change strictly across the hand card zone (y = 44%..78%),
        // ignoring PKV top marquee/opponents AND bottom green timer bar / nav bar.
        var diffSum = 0L
        val startIdx = 32 * 8
        val endIdx = min(pixels.size, 32 * 14)
        for (i in startIdx until endIdx) {
            val c1 = pixels[i]
            val c2 = prev[i]
            diffSum += abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF))
            diffSum += abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF))
            diffSum += abs((c1 and 0xFF) - (c2 and 0xFF))
        }
        val avgDiff = diffSum.toDouble() / ((endIdx - startIdx).coerceAtLeast(1) * 3)

        if (avgDiff > 2.2) {
            staticRescanCount = 0
            captureAndSendFrame(force = false, manualTap = false, preCapturedBmp = bmp)
        } else if (!awaitingPostResetClear && lastCardsCount < 13 && staticRescanCount < 2 && System.currentTimeMillis() - lastScanAt >= 650L) {
            staticRescanCount += 1
            captureAndSendFrame(force = false, manualTap = false, preCapturedBmp = bmp)
        } else {
            bmp.recycle()
        }
    }

    private fun unlockForNewRound(reason: String) {
        roundGeneration.incrementAndGet()
        roundLocked = false
        lastRoundLockedAt = 0L
        roundFirstSeenAt = 0L
        newRoundEmptyGridStreak = 0
        rotationLocked = false
        emptyScanStreak = 0
        lastArrangedRoundKey = ""
        lastArrangedHandKey = ""
        lastArrangeFinishedAt = 0L
        seriSyncStartedAt = 0L
        seriWaitFor3StartedAt = 0L
        autoArrangeFailCount = 0
        lastAutoArrangeRetryAt = 0L
        lastAutoArrangeStatus = reason
        lastSeriExactZero = false
        lastSeriResultSummary = ""
        lastCardsCount = 0
        lastSentSignature = ""
        lastSentCardsSet = emptySet()
        lastSyncedFullCards = emptyList()
        pendingRetryCards = null
        staticRescanCount = 0
        noCardsStreak = 0
        updateFloatingCoin(0)
        mainHandler.post {
            updateStatus("$reason ($slot) — scan otomatis...")
        }
    }

    private fun captureAndSendFrame(
        force: Boolean,
        manualTap: Boolean = false,
        preCapturedBmp: Bitmap? = null
    ) {
        val bmp = preCapturedBmp ?: acquireFrameOrCached(useCacheIfEmpty = force) ?: return
        if (!isScanning.compareAndSet(false, true)) {
            bmp.recycle()
            return
        }
        val scanGen = roundGeneration.get()
        lastScanAt = System.currentTimeMillis()

        worker.execute {
            try {
                val cards = if (scanEngine == "local") {
                    try {
                        val now = System.currentTimeMillis()
                        val allowAltRot = !rotationLocked && (force || manualTap || now - lastAltRotTryAt >= 1600L)
                        if (allowAltRot) lastAltRotTryAt = now
                        val (res, usedDeg) = LocalCardReader.recognizeCardsWithRotationHint(
                            bmp,
                            "pkv",
                            13,
                            preferredRotationDeg,
                            allowFallbackRotations = allowAltRot,
                            stripOnly = true
                        )
                        if (res.size >= 9) {
                            preferredRotationDeg = usedDeg
                            rotationLocked = true
                            emptyScanStreak = 0
                        } else {
                            emptyScanStreak += 1
                            if (emptyScanStreak >= 2) {
                                rotationLocked = false
                            }
                        }
                        res
                    } finally {
                        bmp.recycle()
                    }
                } else {
                    val base64 = try {
                        val out = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
                        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                    } finally {
                        bmp.recycle()
                    }
                    callScanCardsApi(base64)
                }

                if (scanGen != roundGeneration.get()) {
                    return@execute
                }

                // After Reset Meja: do not immediately re-push the exact same finished round back into Induk
                // until cards leave the table OR a genuinely new hand (>= 4 new cards) appears OR user presses DISPLAY/tap.
                if (!force && !manualTap && awaitingPostResetClear) {
                    val prevSet = blockedResetSigSet
                    val newCardsCount = if (prevSet.isEmpty()) cards.size else cards.count { it !in prevSet }
                    if (cards.size >= 9 && newCardsCount >= 4) {
                        awaitingPostResetClear = false
                        blockedResetSigSet = emptySet()
                    } else {
                        return@execute
                    }
                }

                if (roundLocked && !manualTap && cards.size < 13) {
                    val cachedFull = lastSyncedFullCards
                    if (force && cachedFull.size == 13) {
                        try {
                            pushCardsToRoom(cachedFull, keepFull = true)
                            pendingRetryCards = null
                            updateFloatingCoin(13, pendingSync = false)
                        } catch (_: Exception) {
                            pendingRetryCards = cachedFull
                            pendingRetryKeepFull = true
                            pendingRetryGen = scanGen
                            lastRetryAt = System.currentTimeMillis()
                            updateFloatingCoin(13, pendingSync = true)
                        }
                    } else {
                        updateFloatingCoin(lastCardsCount)
                    }
                    return@execute
                }

                // In automatic background mode, never push tiny <9 partial noise (like 3/13 or 7/13);
                // wait until at least 9+ real PKV hand cards are cleanly open (and lock as soon as 13/13 is read).
                val minAutoCount = if (force || manualTap) 1 else 9
                if (cards.size >= minAutoCount) {
                    if (!force && !manualTap && lastCardsCount >= 9 && cards.size < lastCardsCount) {
                        return@execute
                    }
                    if (!force && !manualTap && cards.size < 13 && staticRescanCount == 0) {
                        // Give one quick follow-up frame when 9..12 cards are first seen so the 13th card can finish settling
                        if (roundFirstSeenAt == 0L) roundFirstSeenAt = System.currentTimeMillis()
                        lastCardsCount = cards.size
                        updateFloatingCoin(cards.size, pendingSync = false)
                        return@execute
                    }
                    lastCardsCount = cards.size
                    val sig = cards.joinToString(",")
                    val shouldPush = force || manualTap || sig != lastSentSignature || (cards.size >= 13 && lastSyncedFullCards.size < 13)
                    if (shouldPush) {
                        if (tableMode == "seri" && cards.size >= 13) {
                            if (scanGen != roundGeneration.get()) return@execute
                            val handCopy = cards.toList()
                            pendingRetryCards = null
                            lastSentSignature = sig
                            lastSentCardsSet = handCopy.toSet()
                            roundLocked = true
                            lastRoundLockedAt = System.currentTimeMillis()
                            if (roundFirstSeenAt == 0L) roundFirstSeenAt = lastRoundLockedAt
                            newRoundEmptyGridStreak = 0
                            lastSyncedFullCards = handCopy
                            triggerExecutor.execute { pushCardsToSeriRoom(handCopy) }
                            updateFloatingCoin(handCopy.size, pendingSync = false)
                            mainHandler.post {
                                val tag = if (scanEngine == "local") "Lokal PKV" else "AI Server"
                                updateStatus("Kirim Seri ${handCopy.size}/13 ($slot · $tag): ${handCopy.joinToString(" ")}")
                            }
                            try {
                                pushCardsToRoom(handCopy, keepFull = !manualTap, skipSeriPush = true)
                            } catch (_: Exception) {
                            }
                        } else {
                            try {
                                pushCardsToRoom(cards, keepFull = !manualTap)
                                if (scanGen != roundGeneration.get()) return@execute
                                pendingRetryCards = null
                                lastSentSignature = sig
                                lastSentCardsSet = cards.toSet()
                                if (cards.size >= 13) {
                                    roundLocked = true
                                    lastRoundLockedAt = System.currentTimeMillis()
                                    if (roundFirstSeenAt == 0L) roundFirstSeenAt = lastRoundLockedAt
                                    newRoundEmptyGridStreak = 0
                                    lastSyncedFullCards = cards
                                }
                                updateFloatingCoin(cards.size, pendingSync = false)
                                mainHandler.post {
                                    val tag = if (scanEngine == "local") "Lokal PKV" else "AI Server"
                                    updateStatus("Terkirim ${cards.size}/13 ke Induk ($roomCode · $tag): ${cards.joinToString(" ")}")
                                }
                            } catch (pushErr: Exception) {
                                if (scanGen == roundGeneration.get()) {
                                    pendingRetryCards = cards
                                    pendingRetryKeepFull = !manualTap
                                    pendingRetryGen = scanGen
                                    lastRetryAt = System.currentTimeMillis()
                                    updateFloatingCoin(cards.size, pendingSync = true)
                                    mainHandler.post {
                                        updateStatus("Ulang kirim ${cards.size}/13: ${pushErr.message ?: "Koneksi sibuk"}")
                                    }
                                }
                            }
                        }
                    } else {
                        if (cards.size >= 13 && lastSyncedFullCards.size == 13) {
                            roundLocked = true
                        }
                        updateFloatingCoin(cards.size, pendingSync = false)
                    }
                } else {
                    if (!roundLocked) {
                        lastCardsCount = 0
                        updateFloatingCoin(0)
                    }
                    if (force) {
                        mainHandler.post {
                            updateStatus("Kartu 13 lembar PKV belum tampil di meja ($slot)")
                        }
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    updateStatus("Error: ${e.message ?: "Gagal koneksi"}")
                }
            } finally {
                isScanning.set(false)
            }
        }
    }

    private fun callScanCardsApi(base64: String): List<String> {
        val conn = (URL("$baseUrl/api/scan-cards").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json")
            val cookie = CookieManager.getInstance().getCookie(baseUrl)
            if (!cookie.isNullOrBlank()) {
                setRequestProperty("Cookie", cookie)
            }
            instanceFollowRedirects = false
            connectTimeout = 15000
            readTimeout = 30000
            doOutput = true
        }

        val body = JSONObject().apply {
            put("imageBase64", base64)
            put("mimeType", "image/jpeg")
            put("mode", "cepat")
            put("targetCount", 13)
            put("gamePlatform", "pkv")
        }

        OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }

        val code = conn.responseCode
        if (code in 300..399) {
            conn.disconnect()
            throw RuntimeException("Server butuh login! Buka APK lalu tekan '1. LOGIN SERVER' dulu.")
        }
        val stream = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?: throw RuntimeException("HTTP $code")
        var latestCards = emptyList<String>()
        BufferedReader(InputStreamReader(stream)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val trimmed = line?.trim().orEmpty()
                if (trimmed.isEmpty()) continue
                if (trimmed.startsWith("<")) {
                    throw RuntimeException("Belum login server! Tekan '1. LOGIN SERVER' di APK.")
                }
                val obj = JSONObject(trimmed)
                if (obj.has("error")) {
                    throw RuntimeException(obj.getString("error"))
                }
                val arr = obj.optJSONArray("cards")
                if (arr != null) {
                    val list = mutableListOf<String>()
                    for (i in 0 until arr.length()) {
                        list.add(arr.getString(i))
                    }
                    if (list.isNotEmpty()) latestCards = list
                }
            }
        }
        conn.disconnect()
        return latestCards.take(13)
    }

    private fun pushCardsToRoom(cards: List<String>, keepFull: Boolean = true, skipSeriPush: Boolean = false) {
        val conn = (URL("$baseUrl/api/room/$roomCode/action").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            setRequestProperty("Content-Type", "application/json")
            val cookie = CookieManager.getInstance().getCookie(baseUrl)
            if (!cookie.isNullOrBlank()) {
                setRequestProperty("Cookie", cookie)
            }
            instanceFollowRedirects = false
            connectTimeout = 5000
            readTimeout = 6000
            doOutput = true
        }

        val body = JSONObject().apply {
            put("type", "slot:set")
            put("slot", slot)
            put("cards", JSONArray(cards))
            put("keepFull", keepFull)
        }

        OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
        val code = conn.responseCode
        try {
            val s = if (code in 200..299) conn.inputStream else conn.errorStream
            s?.use { it.readBytes() }
        } catch (_: Exception) {
        }
        if (code in 300..399) {
            conn.disconnect()
            throw RuntimeException("Kirim kamar ditolak! Tekan '1. LOGIN SERVER' di APK.")
        }
        if (code !in 200..299) {
            conn.disconnect()
            throw RuntimeException("Gagal kirim ke kamar (HTTP $code).")
        }
        conn.disconnect()
        if (!skipSeriPush && cards.size == 13) {
            triggerExecutor.execute { pushCardsToSeriRoom(cards) }
        }
    }

    private fun cleanup() {
        triggerPollingActive = false
        roundGeneration.incrementAndGet()
        pendingRetryCards = null
        lastSyncedFullCards = emptyList()
        lastSentCardsSet = emptySet()
        blockedResetSigSet = emptySet()
        awaitingPostResetClear = false
        staticRescanCount = 0
        currentKingSlot = ""
        latestStrategyJson = null
        latestSeriJson = null
        lastArrangedRoundKey = ""
        lastArrangedHandKey = ""
        lastArrangeFinishedAt = 0L
        lastRoundLockedAt = 0L
        roundFirstSeenAt = 0L
        newRoundEmptyGridStreak = 0
        lastNewRoundCheckAt = 0L
        lastRoundChangeScanAt = 0L
        seriSyncStartedAt = 0L
        seriWaitFor3StartedAt = 0L
        autoArrangeFailCount = 0
        lastAutoArrangeRetryAt = 0L
        lastAutoArrangeStatus = ""
        lastStripReadCount = 0
        lastSeriFullCount = 0
        lastSeriExactZero = false
        lastSeriResultSummary = ""
        lastKnownModeSeq = -1
        lastKnownSeriResetSeq = -1
        pollRunnable?.let { mainHandler.removeCallbacks(it) }
        pollRunnable = null
        mainHandler.post {
            removeFloatingCoinImmediate()
            removeStrategyPanelImmediate()
        }
        synchronized(captureLock) {
            cachedScreenBmp?.recycle()
            cachedScreenBmp = null
            virtualDisplay?.release()
            virtualDisplay = null
            imageReader?.close()
            imageReader = null
        }
        mediaProjection?.stop()
        mediaProjection = null
    }

    override fun onDestroy() {
        cleanup()
        arrangeExecutor.shutdownNow()
        pollExecutor.shutdownNow()
        triggerExecutor.shutdownNow()
        worker.shutdownNow()
        super.onDestroy()
    }
}
