package com.capsa.pkvreader

import android.Manifest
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
import android.util.Base64
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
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

            savePrefs(room, slot, serverUrl, engine, triggerMode)

            val svcIntent = Intent(this, ScreenScanService::class.java).apply {
                action = ScreenScanService.ACTION_START
                putExtra(ScreenScanService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenScanService.EXTRA_RESULT_DATA, result.data)
                putExtra(ScreenScanService.EXTRA_ROOM_CODE, room)
                putExtra(ScreenScanService.EXTRA_SLOT, slot)
                putExtra(ScreenScanService.EXTRA_SERVER_URL, serverUrl)
                putExtra(ScreenScanService.EXTRA_SCAN_ENGINE, engine)
                putExtra(ScreenScanService.EXTRA_TRIGGER_MODE, triggerMode)
            }
            ContextCompat.startForegroundService(this, svcIntent)
            val engineLabel = if (engine == "local") "Lokal Cepat" else "AI Server"
            val trigLabel = if (triggerMode == "display") "Tekan DISPLAY Induk" else "Otomatis"
            tvStatus.text = "Aktif PKV ($slot · $room · $engineLabel · $trigLabel). Buka aplikasi PKV Games!"
        } else {
            Toast.makeText(this, "Izin tangkap layar dibatalkan", Toast.LENGTH_SHORT).show()
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun currentRoomCode(): String =
        etRoomCode.text.toString().trim().uppercase()
            .replace(Regex("[^A-Z0-9]"), "").ifEmpty { "5396" }

    private fun currentServerUrl(): String =
        etServerUrl.text.toString().trim()
            .trimEnd('/').ifEmpty { ScreenScanService.DEFAULT_BASE_URL }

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

    private fun savePrefs(room: String, role: String, serverUrl: String, engine: String, triggerMode: String) {
        getSharedPreferences("capsa_pkv_prefs", MODE_PRIVATE).edit()
            .putString("room", room)
            .putString("slot", role)
            .putString("serverUrl", serverUrl)
            .putString("engine", engine)
            .putString("triggerMode", triggerMode)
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
            text = "PKV Capsa 4 HP (Khusus PKV Games)"
            setTextColor(Color.WHITE)
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = "Kalibrasi khusus 52 kartu meja PKV Games Portrait — Terpisah dari Beta39 v3.3"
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
        prefs.getString("serverUrl", null)?.let { etServerUrl.setText(it) }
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
            savePrefs(room, role, serverUrl, engine, triggerMode)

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
        val indukUrl = "$serverUrl/induk?room=$room&apk=1&engine=$engine"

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
            text = "HP Induk PKV · Kamar $room"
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
        tvStatus.text = "Mode Induk PKV aktif (Kamar $room)."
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

    // Skip top 6 rows of 32x18 (0..33% height) so PKV balance/table chips never false-trigger
    fun hasWhiteCardAreaInThumb(thumbPixels: IntArray): Boolean {
        var whiteSamples = 0
        val startIdx = 32 * 6
        for (i in startIdx until thumbPixels.size) {
            if (isPureCardFaceWhite(thumbPixels[i])) {
                whiteSamples += 1
                if (whiteSamples >= 4) return true
            }
        }
        return false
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
            scanSingleOrientation(firstBmp, maxCards)
        } finally {
            if (firstBmp !== src) firstBmp.recycle()
        }
        if (firstRes.size >= 9 || !allowFallbackRotations) {
            return firstRes to preferredDeg
        }
        var bestList = firstRes
        var bestDeg = preferredDeg
        for (deg in intArrayOf(0, 90, 270)) {
            if (deg == preferredDeg) continue
            val rotated = rotateBitmap(src, deg)
            val res = try {
                scanSingleOrientation(rotated, maxCards)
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
        val best = scanSingleOrientation(src, maxCards)
        if (best.size >= 9 || !allowRotated) {
            return best
        }
        var topList = best
        for (deg in intArrayOf(90, 270)) {
            val rotated = rotateBitmap(src, deg)
            val res = try {
                scanSingleOrientation(rotated, maxCards)
            } finally {
                if (rotated !== src) rotated.recycle()
            }
            if (res.size > topList.size) topList = res
            if (topList.size >= 9) break
        }
        return topList
    }

    private fun scanSingleOrientation(bmp: Bitmap, maxCards: Int): List<String> {
        // Primary: exact PKV portrait 2-row 13-card live table detector
        val pkvHand = scanPkvPortraitHand(bmp, maxCards)
        if (pkvHand.size >= 9) return pkvHand

        // Secondary fallback: full-frame OCR + PKV suit detector (for showdown or gallery screenshots)
        val direct = scanBitmapDirect(bmp, maxCards)
        return if (direct.size > pkvHand.size) direct else pkvHand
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

    // 0=bg, 1=red, 2=black/dark, 3=blue, 4=green
    private fun classifyPkvInk(p: Int): Int {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        if (r >= 170 && g >= 165 && b >= 160 && (maxC - minC) <= 45) return 0
        if (r >= 120 && r - max(g, b) >= 42) return 1
        val lum = (30 * r + 59 * g + 11 * b) / 100
        if (b >= r + 28 && b >= g + 14 && lum < 178) return 3
        if (g >= r + 20 && g >= b + 12 && lum < 178) return 4
        if (lum < 135) return 2
        if (lum < 175 && (maxC - minC) <= 35) return 2
        return 0
    }

    private fun isCoreBlackInk(p: Int): Boolean {
        val r = (p shr 16) and 0xFF
        val g = (p shr 8) and 0xFF
        val b = p and 0xFF
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val lum = (30 * r + 59 * g + 11 * b) / 100
        return lum < 105 && (maxC - minC) <= 45
    }

    private fun detectPkvHandBoxes(pixels: IntArray, w: Int, h: Int): List<Rect> {
        if (w < 240 || h < 360) return emptyList()
        val y0 = (h * 0.44f).toInt().coerceIn(0, h - 1)
        val y1 = (h * 0.86f).toInt().coerceIn(y0, h - 1)
        val x0 = (w * 0.02f).toInt().coerceIn(0, w - 1)
        val x1 = (w * 0.98f).toInt().coerceIn(x0, w - 1)

        val minBandWhite = max(50, (w * 0.25f).toInt()) / 2
        val minBandH = max(14, (h * 0.035f).toInt())

        val bands = mutableListOf<Pair<Int, Int>>()
        var inBand = false
        var bandStart = 0

        for (y in y0..y1) {
            val rowOff = y * w
            var c = 0
            var x = x0
            while (x <= x1) {
                if (isPureCardFaceWhite(pixels[rowOff + x])) c += 1
                x += 2
            }
            if (c >= minBandWhite && !inBand) {
                inBand = true
                bandStart = y
            } else if (c < minBandWhite && inBand) {
                inBand = false
                if (y - bandStart >= minBandH) {
                    bands.add(bandStart to (y - 1))
                }
            }
        }
        if (inBand && (y1 - bandStart + 1) >= minBandH) {
            bands.add(bandStart to y1)
        }
        if (bands.isEmpty()) return emptyList()

        val minCardW = max(18, (w * 0.07f).toInt())
        val maxCardW = (w * 0.24f).toInt()
        val boxes = mutableListOf<Rect>()

        for ((by0, by1) in bands) {
            val ch = by1 - by0 + 1
            val minColWhite = max(4, (ch * 0.14f).toInt())
            var inCard = false
            var cardStart = x0
            for (x in x0..x1) {
                var c = 0
                for (y in by0..by1) {
                    if (isPureCardFaceWhite(pixels[y * w + x])) c += 1
                }
                if (c >= minColWhite && !inCard) {
                    inCard = true
                    cardStart = x
                } else if (c < minColWhite && inCard) {
                    inCard = false
                    val cw = x - cardStart
                    if (cw in minCardW..maxCardW) {
                        boxes.add(Rect(cardStart, by0, x - 1, by1))
                    }
                }
            }
            if (inCard) {
                val cw = x1 - cardStart + 1
                if (cw in minCardW..maxCardW) {
                    boxes.add(Rect(cardStart, by0, x1, by1))
                }
            }
        }
        return boxes
    }

    private fun extractPkvRankBox(pixels: IntArray, w: Int, h: Int, card: Rect): Rect? {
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
                if (classifyPkvInk(pixels[rowOff + x]) != 0) rc += 1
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
                if (classifyPkvInk(pixels[y * w + x]) != 0) {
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
                if (classifyPkvInk(pixels[rowOff + x]) != 0) {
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
                if (classifyPkvInk(pixels[y * w + (firstX - 1)]) != 0) {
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
                if (classifyPkvInk(pixels[y * w + (lastX + 1)]) != 0) {
                    has = true
                    break
                }
            }
            if (has) lastX += 1 else break
        }

        if (lastX - firstX < 3 || iy1 - iy0 < 5) return null
        return Rect(firstX, iy0, lastX, iy1)
    }

    private fun extractRankBitmap10x14(pixels: IntArray, w: Int, box: Rect): IntArray {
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
                        if (classifyPkvInk(pixels[rowOff + x]) != 0) on += 1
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
        rank: String
    ): Pair<String, Float>? {
        val below = rank in belowSuitRanks
        val cw = card.width() + 1
        val ch = card.height() + 1

        val sx0: Int
        val sx1: Int
        val sy0: Int
        val sy1: Int
        if (below) {
            sx0 = max(card.left + 2, rbox.left - 2).coerceIn(0, w - 1)
            sx1 = min(card.left + (cw * 0.195f).toInt(), rbox.right + 2).coerceIn(sx0, w - 1)
            sy0 = (rbox.bottom + 1).coerceIn(0, h - 1)
            sy1 = min(card.bottom - 2, card.top + (ch * 0.42f).toInt()).coerceIn(sy0, h - 1)
        } else {
            sx0 = (rbox.right + 2).coerceIn(0, w - 1)
            sx1 = min(card.right - 2, card.left + (cw * 0.48f).toInt()).coerceIn(sx0, w - 1)
            sy0 = (card.top + (ch * 0.14f).toInt()).coerceIn(0, h - 1)
            sy1 = min(card.bottom - 2, card.top + (ch * 0.43f).toInt()).coerceIn(sy0, h - 1)
        }
        if (sx1 - sx0 < 4 || sy1 - sy0 < 4) return null

        var iy0 = -1
        var iy1 = -1
        var empty = 0
        var active = 0
        for (y in sy0..sy1) {
            val rowOff = y * w
            var rc = 0
            for (x in sx0..sx1) {
                if (classifyPkvInk(pixels[rowOff + x]) != 0) rc += 1
            }
            if (rc >= 1) {
                if (iy0 == -1) iy0 = y
                iy1 = y
                active += 1
                empty = 0
            } else if (iy0 != -1) {
                empty += 1
                if (empty >= 2) {
                    if (active >= 4) break
                    iy0 = -1
                    iy1 = -1
                    empty = 0
                    active = 0
                }
            }
        }
        if (iy0 == -1 || iy1 - iy0 < 3) return null

        val bandW = sx1 - sx0 + 1
        val colCounts = IntArray(bandW)
        for (y in iy0..iy1) {
            val rowOff = y * w
            for (x in sx0..sx1) {
                if (classifyPkvInk(pixels[rowOff + x]) != 0) {
                    colCounts[x - sx0] += 1
                }
            }
        }
        var pk = 0
        for (i in 1 until bandW) {
            if (colCounts[i] > colCounts[pk]) pk = i
        }
        var cl = pk
        var emp = 0
        while (cl > 0) {
            cl -= 1
            if (colCounts[cl] == 0) {
                emp += 1
                if (emp >= 2) {
                    cl += 2
                    break
                }
            } else emp = 0
        }
        var cr = pk
        emp = 0
        while (cr < bandW - 1) {
            cr += 1
            if (colCounts[cr] == 0) {
                emp += 1
                if (emp >= 2) {
                    cr -= 2
                    break
                }
            } else emp = 0
        }
        while (cl < cr && colCounts[cl] == 0) cl += 1
        while (cr > cl && colCounts[cr] == 0) cr -= 1

        val sw = cr - cl + 1
        val sh = iy1 - iy0 + 1
        if (sw < 4 || sh < 4) return null

        val spans = FloatArray(sh)
        val runs = IntArray(sh)
        val coreWidths = ArrayList<Int>(sh)
        var redCnt = 0
        var darkCnt = 0
        var blueCnt = 0
        var greenCnt = 0

        for (r in 0 until sh) {
            val rowOff = (iy0 + r) * w
            var lm = -1
            var rm = -1
            var inRun = false
            var rn = 0
            var clm = -1
            var crm = -1
            for (c in 0 until sw) {
                val p = pixels[rowOff + sx0 + cl + c]
                val k = classifyPkvInk(p)
                if (k != 0) {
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
                if (isCoreBlackInk(p)) {
                    if (clm == -1) clm = c
                    crm = c
                }
            }
            spans[r] = if (lm != -1) (rm - lm + 1).toFloat() / sw else 0f
            runs[r] = rn
            if (clm != -1) coreWidths.add(crm - clm + 1)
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

        return if (isRed) {
            var notch = false
            val nLim = max(1, (0.30f * sh).toInt()).coerceAtMost(sh)
            for (r in 0 until nLim) {
                if (runs[r] >= 2) {
                    notch = true
                    break
                }
            }
            val avgTop2 = (spans[0] + spans[min(1, sh - 1)]) / 2f
            val topS = avgSpan(0.10f, 0.35f)
            val botS = avgSpan(0.66f, 0.90f)
            if (notch || avgTop2 >= 0.68f || topS >= botS * 1.38f) {
                "H" to 0.95f
            } else {
                "D" to 0.95f
            }
        } else {
            if (coreWidths.size >= 5) {
                var mcw = 1
                for (v in coreWidths) if (v > mcw) mcw = v
                val cs = FloatArray(coreWidths.size) { i -> coreWidths[i].toFloat() / mcw }
                var hasPlateau = false
                val lim = min(4, cs.size - 2)
                for (r in 0 until lim) {
                    if (cs[r] in 0.43f..0.68f && (cs[r + 1] - cs[r]) <= 0.05f) {
                        hasPlateau = true
                        break
                    }
                }
                if (cs[0] >= 0.40f || hasPlateau) "C" to 0.94f else "S" to 0.94f
            } else {
                val avgTop2 = (spans[0] + spans[min(1, sh - 1)]) / 2f
                if (avgTop2 >= 0.44f) "C" to 0.85f else "S" to 0.85f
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

    private fun scanPkvPortraitHand(bmp: Bitmap, maxCards: Int): List<String> {
        val w = bmp.width
        val h = bmp.height
        if (w < 240 || h < 360) return emptyList()
        val pixels = IntArray(w * h)
        bmp.getPixels(pixels, 0, w, 0, 0, w, h)

        val cards = detectPkvHandBoxes(pixels, w, h)
        if (cards.isEmpty()) return emptyList()

        val slots = mutableListOf<PkvCardSlot>()
        for ((idx, cardBox) in cards.withIndex()) {
            val rbox = extractPkvRankBox(pixels, w, h, cardBox) ?: continue
            val bw = rbox.width() + 1
            val bh = rbox.height() + 1
            val ratio = bw.toFloat() / max(1, bh)
            val bm = extractRankBitmap10x14(pixels, w, rbox)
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

            val suitRes = extractPkvSuit(pixels, w, h, cardBox, rbox, topRk)
                ?: extractPkvSuit(pixels, w, h, cardBox, rbox, secRk)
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
                val altCurSuit = extractPkvSuit(pixels, w, h, cur.box, cur.rankBox, cur.secondRank)?.first ?: cur.suit
                val altCur = cur.secondRank + altCurSuit
                val altPrevSuit = extractPkvSuit(pixels, w, h, prev.box, prev.rankBox, prev.secondRank)?.first ?: prev.suit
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
}

class ScreenScanService : Service() {

    companion object {
        const val DEFAULT_BASE_URL = "https://ais-pre-cpobxuy43ggs4nnfuq3hdb-221067954590.asia-northeast1.run.app"
        const val ACTION_START = "START_SCAN"
        const val ACTION_STOP = "STOP_SCAN"
        const val ACTION_SCAN_NOW = "SCAN_NOW"
        const val ACTION_STATUS_BROADCAST = "com.capsa.pkvreader.STATUS"

        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val EXTRA_ROOM_CODE = "room_code"
        const val EXTRA_SLOT = "slot"
        const val EXTRA_SERVER_URL = "server_url"
        const val EXTRA_SCAN_ENGINE = "scan_engine"
        const val EXTRA_TRIGGER_MODE = "trigger_mode"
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
    @Volatile private var roundLocked = false
    private val roundGeneration = AtomicInteger(0)
    @Volatile private var lastSyncedFullCards: List<String> = emptyList()
    @Volatile private var pendingRetryCards: List<String>? = null
    @Volatile private var pendingRetryKeepFull: Boolean = true
    @Volatile private var pendingRetryGen: Int = 0
    private var lastRetryAt = 0L
    private var noCardsStreak = 0
    private var emptyScanStreak = 0
    @Volatile private var lastKnownScanSeq = -1
    @Volatile private var lastKnownResetSeq = -1
    private val isScanning = AtomicBoolean(false)
    @Volatile private var isPausedByUser = false

    private var windowManager: WindowManager? = null
    private var floatingCoinView: TextView? = null
    private var floatingCoinParams: WindowManager.LayoutParams? = null
    private var coinBgDrawable: GradientDrawable? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val triggerExecutor = Executors.newSingleThreadExecutor()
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
                prevThumb = null
                pendingRetryCards = null
                updateFloatingCoin(lastCardsCount)
                if (!isScanning.get()) {
                    captureAndSendFrame(force = true, manualTap = true)
                }
                return START_STICKY
            }
            ACTION_START -> {
                roomCode = intent.getStringExtra(EXTRA_ROOM_CODE) ?: "5396"
                slot = intent.getStringExtra(EXTRA_SLOT) ?: "p1"
                scanEngine = intent.getStringExtra(EXTRA_SCAN_ENGINE) ?: "local"
                triggerMode = intent.getStringExtra(EXTRA_TRIGGER_MODE) ?: "auto"
                baseUrl = (intent.getStringExtra(EXTRA_SERVER_URL) ?: DEFAULT_BASE_URL).trimEnd('/')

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
                                isPausedByUser = false
                                roundLocked = false
                                rotationLocked = false
                                emptyScanStreak = 0
                                prevThumb = null
                                pendingRetryCards = null
                                if (lastCardsCount < 13) {
                                    coin.text = "${slot.uppercase()}\nPKV"
                                }
                                captureAndSendFrame(force = true, manualTap = true)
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
        val applyUi = {
            when {
                isPausedByUser -> {
                    coin.text = "${slot.uppercase()}\nJEDA"
                    bg.setColor(Color.parseColor("#475569"))
                    bg.setStroke(dp(2), Color.parseColor("#CBD5E1"))
                }
                pendingSync && cardCount >= 13 -> {
                    coin.text = "${slot.uppercase()}\n13..."
                    bg.setColor(Color.parseColor("#D97706"))
                    bg.setStroke(dp(2), Color.parseColor("#FDE68A"))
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
        val stopIntent = PendingIntent.getService(
            this, 12,
            Intent(this, ScreenScanService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("PKV 4HP · $slot ($roomCode)")
            .setContentText(text)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_menu_search, "Scan PKV", scanNowIntent)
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
        triggerExecutor.execute {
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
                        if (lastKnownResetSeq == -1) {
                            lastKnownResetSeq = rSeq
                        } else if (rSeq != lastKnownResetSeq) {
                            lastKnownResetSeq = rSeq
                            roundGeneration.incrementAndGet()
                            roundLocked = false
                            rotationLocked = false
                            emptyScanStreak = 0
                            noCardsStreak = 0
                            lastSentSignature = ""
                            lastCardsCount = 0
                            lastSyncedFullCards = emptyList()
                            pendingRetryCards = null
                            prevThumb = null
                            updateFloatingCoin(0)
                            mainHandler.post {
                                updateStatus("Meja di-reset, siap ronde PKV baru ($slot)")
                            }
                        }
                        if (lastKnownScanSeq == -1) {
                            lastKnownScanSeq = sSeq
                        } else if (sSeq != lastKnownScanSeq) {
                            lastKnownScanSeq = sSeq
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
                try {
                    Thread.sleep(200L)
                } catch (_: InterruptedException) {
                    break
                }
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
                if (triggerMode == "auto") {
                    val stepMs = if (scanEngine == "local") 220L else 500L
                    val minGap = if (scanEngine == "local") 160L else 3800L
                    if (!isPausedByUser && !isScanning.get() && System.currentTimeMillis() - lastScanAt >= minGap) {
                        checkFrameChange()
                    }
                    mainHandler.postDelayed(this, stepMs)
                } else {
                    if (!isScanning.get()) {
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
        val allowCachedFallback = !roundLocked && (prevThumb == null || (lastCardsCount in 0..12 && System.currentTimeMillis() - lastScanAt >= 280L))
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

        val hasCards = LocalCardReader.hasWhiteCardAreaInThumb(pixels)
        val prev = prevThumb
        prevThumb = pixels
        if (!hasCards) {
            bmp.recycle()
            noCardsStreak += 1
            if (!roundLocked && noCardsStreak >= 3 && lastCardsCount != 0) {
                lastCardsCount = 0
                lastSentSignature = ""
                pendingRetryCards = null
                updateFloatingCoin(0)
            } else if (roundLocked && noCardsStreak >= 10) {
                roundGeneration.incrementAndGet()
                roundLocked = false
                rotationLocked = false
                emptyScanStreak = 0
                lastCardsCount = 0
                lastSentSignature = ""
                lastSyncedFullCards = emptyList()
                pendingRetryCards = null
                updateFloatingCoin(0)
            }
            return
        }
        noCardsStreak = 0

        if (roundLocked && pendingRetryCards == null) {
            bmp.recycle()
            return
        }

        if (prev == null) {
            captureAndSendFrame(force = false, manualTap = false, preCapturedBmp = bmp)
            return
        }

        var diffSum = 0L
        val startIdx = 32 * 6
        for (i in startIdx until pixels.size) {
            val c1 = pixels[i]
            val c2 = prev[i]
            diffSum += abs(((c1 shr 16) and 0xFF) - ((c2 shr 16) and 0xFF))
            diffSum += abs(((c1 shr 8) and 0xFF) - ((c2 shr 8) and 0xFF))
            diffSum += abs((c1 and 0xFF) - (c2 and 0xFF))
        }
        val avgDiff = diffSum.toDouble() / ((pixels.size - startIdx) * 3)

        if (avgDiff > 2.6 || (lastCardsCount in 0..12 && System.currentTimeMillis() - lastScanAt >= 280L)) {
            captureAndSendFrame(force = false, manualTap = false, preCapturedBmp = bmp)
        } else {
            bmp.recycle()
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

                if (cards.isNotEmpty()) {
                    lastCardsCount = cards.size
                    val sig = cards.joinToString(",")
                    val shouldPush = force || manualTap || sig != lastSentSignature || (cards.size >= 13 && lastSyncedFullCards.size < 13)
                    if (shouldPush) {
                        try {
                            pushCardsToRoom(cards, keepFull = !manualTap)
                            if (scanGen != roundGeneration.get()) return@execute
                            pendingRetryCards = null
                            lastSentSignature = sig
                            if (cards.size >= 13) {
                                roundLocked = true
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

    private fun pushCardsToRoom(cards: List<String>, keepFull: Boolean = true) {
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
    }

    private fun cleanup() {
        triggerPollingActive = false
        roundGeneration.incrementAndGet()
        pendingRetryCards = null
        lastSyncedFullCards = emptyList()
        pollRunnable?.let { mainHandler.removeCallbacks(it) }
        pollRunnable = null
        mainHandler.post { removeFloatingCoinImmediate() }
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
        triggerExecutor.shutdownNow()
        worker.shutdownNow()
        super.onDestroy()
    }
}
