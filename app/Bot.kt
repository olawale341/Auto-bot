package com.example.autobot

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.io.File

// ================= SHARED DATA =================
object DataStore {
    var numbers = mutableListOf<String>()
    var singlePassword = ""
    var currentIndex = 0
    var speedMultiplier: Float = 1.0f
    val takenNumbers = mutableListOf<String>()

    fun getDelay(baseMs: Long): Long {
        val speed = speedMultiplier.coerceIn(0.1f, 10.0f)
        return (baseMs / speed).toLong().coerceIn(100L, 5000L)
    }

    fun formatTo10Digits(raw: String): String {
        var s = raw.filter { it.isDigit() }
        if (s.startsWith("234") && s.length >= 13) {
            s = s.substring(3)
        }
        if (s.startsWith("0") && s.length == 11) {
            s = s.substring(1)
        }
        return s
    }

    fun saveNumbersToFile(context: Context, list: List<String>) {
        val cleaned = list.map { formatTo10Digits(it) }.filter { it.isNotEmpty() }
        val file = File(context.filesDir, "numbers_data.txt")
        file.writeText(cleaned.joinToString("\n"))
        numbers.clear()
        numbers.addAll(cleaned)
    }

    fun loadNumbersFromFile(context: Context): List<String> {
        val file = File(context.filesDir, "numbers_data.txt")
        return if (file.exists()) {
            file.readLines().map { formatTo10Digits(it) }.filter { it.isNotEmpty() }
        } else emptyList()
    }

    fun addTakenNumber(context: Context, entry: String) {
        if (!takenNumbers.contains(entry)) {
            takenNumbers.add(entry)
            val file = File(context.filesDir, "taken_numbers.txt")
            file.appendText("$entry\n")
        }
    }

    fun loadTakenNumbers(context: Context): List<String> {
        val file = File(context.filesDir, "taken_numbers.txt")
        return if (file.exists()) {
            file.readLines().filter { it.isNotBlank() }
        } else emptyList()
    }

    fun clearTakenNumbers(context: Context) {
        takenNumbers.clear()
        val file = File(context.filesDir, "taken_numbers.txt")
        if (file.exists()) file.delete()
    }
}

// ================= MAIN WINPESA BROWSER ACTIVITY =================
class MainActivity : AppCompatActivity() {

    private lateinit var webView: WebView
    private lateinit var tvAccInfo: TextView
    private lateinit var btnAuto: Button
    private lateinit var btnData: Button
    private lateinit var btnRedNext: Button

    private var isAutoRunning = false
    private val autoHandler = Handler(Looper.getMainLooper())
    private val PICK_FILE_CODE = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Load saved state
        val prefs = getSharedPreferences("autobot_prefs", Context.MODE_PRIVATE)
        DataStore.singlePassword = prefs.getString("saved_pass", "") ?: ""
        DataStore.speedMultiplier = prefs.getFloat("saved_speed", 1.0f)
        DataStore.currentIndex = (prefs.getInt("saved_start_index", 1) - 1).coerceAtLeast(0)

        val savedList = DataStore.loadNumbersFromFile(this)
        if (savedList.isNotEmpty()) {
            DataStore.numbers.clear()
            DataStore.numbers.addAll(savedList)
        }

        DataStore.takenNumbers.clear()
        DataStore.takenNumbers.addAll(DataStore.loadTakenNumbers(this))

        // Create Full App Layout (Top Bar + WebView + Bottom Dock)
        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        // 1. TOP STATUS BAR (Acc #, Auto Button, Data Button)
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(16, 12, 16, 12)
            setBackgroundColor(Color.parseColor("#15171C"))
        }

        tvAccInfo = TextView(this).apply {
            textSize = 12f
            setTextColor(Color.parseColor("#FFCC00"))
            setPadding(0, 0, 10, 0)
        }

        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, 0, 1.0f)
        }

        btnAuto = Button(this).apply {
            text = "▶ AUTO"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#28A745"))
            setPadding(14, 4, 14, 4)
            minHeight = 0
            minimumHeight = 0
            setOnClickListener { toggleAuto() }
        }

        btnData = Button(this).apply {
            text = "⚙ DATA"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#6C5CE7"))
            setPadding(14, 4, 14, 4)
            minHeight = 0
            minimumHeight = 0
            setOnClickListener { showSettingsDialog() }
        }

        topBar.addView(tvAccInfo)
        topBar.addView(spacer)
        topBar.addView(btnAuto)
        topBar.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(12, 0) })
        topBar.addView(btnData)

        // 2. EMBEDDED WINPESA WEBVIEW
        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                useWideViewPort = true
                loadWithOverviewMode = true
                cacheMode = WebSettings.LOAD_NO_CACHE
                userAgentString = "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                }
            }
            webChromeClient = WebChromeClient()
        }

        // 3. BOTTOM CONTROL DOCK (1.LOGIN | 2.MAHARA | 3.BET | 4.NEXT)
        val bottomDock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 0)
            setBackgroundColor(Color.parseColor("#090A0D"))
        }

        val btnBlueLogin = Button(this).apply {
            text = "1.LOGIN"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#007BFF"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                webView.loadUrl("https://winpesa.ng/login")
            }
        }

        val btnOrangeMahara = Button(this).apply {
            text = "2.MAHARA"
            textSize = 10f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#FF8C00"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        val btnGreenBet = Button(this).apply {
            text = "3.BET"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#28A745"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        // RED 4.NEXT: Clears cache, wipes session, advances index, and reloads!
        btnRedNext = Button(this).apply {
            text = "4.NEXT"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#DC3545"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                wipeCacheAndAdvanceToNext()
            }
        }

        bottomDock.addView(btnBlueLogin)
        bottomDock.addView(btnOrangeMahara)
        bottomDock.addView(btnGreenBet)
        bottomDock.addView(btnRedNext)

        rootLayout.addView(topBar)
        rootLayout.addView(webView)
        rootLayout.addView(bottomDock)

        setContentView(rootLayout)

        updateTopBar()

        // Load WinPesa
        webView.loadUrl("https://winpesa.ng/")
    }

    private fun updateTopBar() {
        val total = DataStore.numbers.size
        val curNum = if (DataStore.currentIndex < total) DataStore.numbers[DataStore.currentIndex] else "None"
        val idx = DataStore.currentIndex + 1
        tvAccInfo.text = "Acc #$idx/$total [${DataStore.speedMultiplier}x]:\n$curNum"
    }

    /**
     * RED 4.NEXT: Wipes all cookies, clears cache, and loads fresh Winpesa page for next account!
     */
    fun wipeCacheAndAdvanceToNext(onComplete: (() -> Unit)? = null) {
        // 1. Check if "already taken" error is on screen before wiping
        webView.evaluateJavascript(
            "(function() { var t = (document.body.innerText || '').toLowerCase(); return t.includes('already taken') || t.includes('already exist'); })();"
        ) { result ->
            if (result == "true" && DataStore.currentIndex < DataStore.numbers.size) {
                val num = DataStore.numbers[DataStore.currentIndex]
                DataStore.addTakenNumber(this, "Acc #${DataStore.currentIndex + 1}: $num (Already taken)")
                Toast.makeText(this, "⚠️ Number $num logged as Already Taken!", Toast.LENGTH_SHORT).show()
            }

            // 2. Wipe everything clean
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            webView.clearCache(true)
            webView.clearHistory()

            // 3. Advance to next account
            DataStore.currentIndex++
            updateTopBar()

            // 4. Reload Winpesa clean
            webView.loadUrl("https://winpesa.ng/")

            onComplete?.invoke()
        }
    }

    /**
     * FULL AUTO-REGISTRATION SEQUENCE:
     * 1. Tap Register -> wait 1.2s
     * 2. Paste 10-digit number and password
     * 3. Tap Yellow NEXT -> wait 2s
     * 4. Wipe cache & load next account!
     */
    private fun toggleAuto() {
        if (!isAutoRunning) {
            if (DataStore.numbers.isEmpty()) {
                Toast.makeText(this, "Tap ⚙ DATA to import numbers first!", Toast.LENGTH_LONG).show()
                showSettingsDialog()
                return
            }
            if (DataStore.singlePassword.isEmpty()) {
                Toast.makeText(this, "Tap ⚙ DATA to set password first!", Toast.LENGTH_LONG).show()
                showSettingsDialog()
                return
            }

            isAutoRunning = true
            btnAuto.text = "⏸ PAUSE"
            btnAuto.setBackgroundColor(Color.parseColor("#E67E22"))
            runAutoCycle()
        } else {
            isAutoRunning = false
            btnAuto.text = "▶ AUTO"
            btnAuto.setBackgroundColor(Color.parseColor("#28A745"))
            autoHandler.removeCallbacksAndMessages(null)
            Toast.makeText(this, "Paused.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun runAutoCycle() {
        if (!isAutoRunning) return

        if (DataStore.currentIndex >= DataStore.numbers.size) {
            Toast.makeText(this, "All accounts completed!", Toast.LENGTH_LONG).show()
            toggleAuto()
            return
        }

        val currentNum = DataStore.formatTo10Digits(DataStore.numbers[DataStore.currentIndex])
        val pass = DataStore.singlePassword

        updateTopBar()

        // STEP 1: Tap REGISTER via JavaScript
        webView.evaluateJavascript("""
            (function() {
                var items = document.querySelectorAll('a, button, div, span');
                for (var i = 0; i < items.length; i++) {
                    var t = (items[i].innerText || '').trim();
                    if (t === 'REGISTER') {
                        items[i].click();
                        return true;
                    }
                }
                return false;
            })();
        """.trimIndent(), null)

        // Wait 1.2s for registration form to open
        autoHandler.postDelayed({
            if (!isAutoRunning) return@postDelayed

            // STEP 2: Paste Phone & Password via direct DOM insertion (Triggers events)
            val fillJs = """
                (function() {
                    var inputs = document.querySelectorAll('input');
                    var phone = null;
                    var pwd = null;
                    for (var i = 0; i < inputs.length; i++) {
                        var ph = (inputs[i].placeholder || '') + (inputs[i].getAttribute('type') || '');
                        if (!phone && (ph.includes('Phone') || inputs[i].type === 'tel' || inputs[i].type === 'number')) {
                            phone = inputs[i];
                        } else if (!pwd && (inputs[i].type === 'password' || ph.includes('Password'))) {
                            pwd = inputs[i];
                        }
                    }
                    if (!phone && inputs.length >= 1) phone = inputs[0];
                    if (!pwd && inputs.length >= 2) pwd = inputs[1];

                    if (phone && pwd) {
                        phone.value = '$currentNum';
                        phone.dispatchEvent(new Event('input', { bubbles: true }));
                        phone.dispatchEvent(new Event('change', { bubbles: true }));

                        pwd.value = '$pass';
                        pwd.dispatchEvent(new Event('input', { bubbles: true }));
                        pwd.dispatchEvent(new Event('change', { bubbles: true }));
                        return true;
                    }
                    return false;
                })();
            """.trimIndent()

            webView.evaluateJavascript(fillJs, null)

            // Wait 500ms
            autoHandler.postDelayed({
                if (!isAutoRunning) return@postDelayed

                // STEP 3: Tap Yellow NEXT via direct DOM click
                webView.evaluateJavascript("""
                    (function() {
                        var buttons = document.querySelectorAll('button, div, a');
                        for (var i = 0; i < buttons.length; i++) {
                            var t = (buttons[i].innerText || '').trim();
                            if (t === 'NEXT') {
                                buttons[i].click();
                                return true;
                            }
                        }
                        return false;
                    })();
                """.trimIndent(), null)

                // Wait 2.0s for submission, check for "Phone already taken", then wipe!
                autoHandler.postDelayed({
                    if (!isAutoRunning) return@postDelayed

                    // STEP 4: Wipe cache, clear cookies, advance, reload
                    wipeCacheAndAdvanceToNext {
                        // Wait 2 seconds for fresh clean page, then repeat!
                        autoHandler.postDelayed({
                            if (isAutoRunning) runAutoCycle()
                        }, DataStore.getDelay(2000))
                    }

                }, DataStore.getDelay(2000))

            }, DataStore.getDelay(500))

        }, DataStore.getDelay(1200))
    }

    // ================= SETTINGS & DATA DIALOG =================
    private fun showSettingsDialog() {
        val scroll = ScrollView(this)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(35, 25, 35, 25)
        }
        scroll.addView(layout)

        val tvTitle = TextView(this).apply {
            text = "Bot Settings & Data"
            textSize = 18f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 15)
        }

        val tvPassLabel = TextView(this).apply {
            text = "Single Password (for all numbers):"
            setTextColor(Color.LTGRAY)
        }
        val etPass = EditText(this).apply {
            setText(DataStore.singlePassword)
            hint = "Enter password"
            setBackgroundColor(Color.parseColor("#222222"))
            setTextColor(Color.WHITE)
            setPadding(20, 20, 20, 20)
        }

        val tvJumpLabel = TextView(this).apply {
            text = "Start from number # (Current: ${DataStore.currentIndex + 1}):"
            setTextColor(Color.parseColor("#FFCC00"))
            setPadding(0, 15, 0, 5)
        }
        val etJump = EditText(this).apply {
            setText((DataStore.currentIndex + 1).toString())
            inputType = InputType.TYPE_CLASS_NUMBER
            setBackgroundColor(Color.parseColor("#222222"))
            setTextColor(Color.WHITE)
            setPadding(20, 20, 20, 20)
        }

        val tvSpeed = TextView(this).apply {
            text = "⚡ Speed: ${String.format("%.1fx", DataStore.speedMultiplier)}"
            setTextColor(Color.parseColor("#00FFCC"))
            setPadding(0, 15, 0, 5)
        }
        val sbSpeed = SeekBar(this).apply {
            max = 99
            progress = ((DataStore.speedMultiplier * 10f) - 1f).toInt().coerceIn(0, 99)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, prog: Int, fromUser: Boolean) {
                    val spd = (prog + 1) / 10f
                    tvSpeed.text = "⚡ Speed: ${String.format("%.1fx", spd)}"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        val btnPick = Button(this).apply {
            text = "📁 Import Numbers .txt (${DataStore.numbers.size} loaded)"
            setBackgroundColor(Color.parseColor("#334455"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply { type = "text/*" }
                startActivityForResult(intent, PICK_FILE_CODE)
            }
        }

        val btnTaken = Button(this).apply {
            text = "⚠️ View Taken Numbers (${DataStore.takenNumbers.size})"
            setBackgroundColor(Color.parseColor("#C0392B"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                val list = DataStore.loadTakenNumbers(this@MainActivity)
                val msg = if (list.isEmpty()) "No taken numbers yet." else list.joinToString("\n")
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Already Taken Numbers (${list.size})")
                    .setMessage(msg)
                    .setPositiveButton("OK", null)
                    .setNegativeButton("Clear") { _, _ ->
                        DataStore.clearTakenNumbers(this@MainActivity)
                        text = "⚠️ View Taken Numbers (0)"
                    }.show()
            }
        }

        layout.addView(tvTitle)
        layout.addView(tvPassLabel)
        layout.addView(etPass)
        layout.addView(tvJumpLabel)
        layout.addView(etJump)
        layout.addView(tvSpeed)
        layout.addView(sbSpeed)
        layout.addView(btnPick)
        layout.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 15) })
        layout.addView(btnTaken)

        AlertDialog.Builder(this)
            .setView(scroll)
            .setPositiveButton("Save & Apply") { _, _ ->
                val p = etPass.text.toString().trim()
                val j = (etJump.text.toString().toIntOrNull() ?: 1)
                val spd = (sbSpeed.progress + 1) / 10f

                DataStore.singlePassword = p
                DataStore.currentIndex = (j - 1).coerceIn(0, (DataStore.numbers.size - 1).coerceAtLeast(0))
                DataStore.speedMultiplier = spd

                getSharedPreferences("autobot_prefs", Context.MODE_PRIVATE).edit()
                    .putString("saved_pass", p)
                    .putInt("saved_start_index", j)
                    .putFloat("saved_speed", spd)
                    .apply()

                updateTopBar()
                Toast.makeText(this, "Settings applied!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Close", null)
            .show()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == PICK_FILE_CODE && resultCode == Activity.RESULT_OK) {
            data?.data?.let { uri ->
                try {
                    val list = mutableListOf<String>()
                    contentResolver.openInputStream(uri)?.bufferedReader()?.useLines { lines ->
                        lines.forEach { line ->
                            val clean = DataStore.formatTo10Digits(line.trim())
                            if (clean.isNotEmpty()) list.add(clean)
                        }
                    }
                    if (list.isNotEmpty()) {
                        DataStore.saveNumbersToFile(this, list)
                        updateTopBar()
                        Toast.makeText(this, "Loaded ${list.size} numbers!", Toast.LENGTH_LONG).show()
                    }
                } catch (e: Exception) {
                    Toast.makeText(this, "Failed to read file", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        autoHandler.removeCallbacksAndMessages(null)
    }
}