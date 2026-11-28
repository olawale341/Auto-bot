package com.example.autobot

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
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
import android.widget.CheckBox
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
    var dataSaverEnabled: Boolean = false
    val takenNumbers = mutableListOf<String>()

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

        val prefs = getSharedPreferences("autobot_prefs", Context.MODE_PRIVATE)
        DataStore.singlePassword = prefs.getString("saved_pass", "") ?: ""
        DataStore.speedMultiplier = prefs.getFloat("saved_speed", 1.0f)
        DataStore.dataSaverEnabled = prefs.getBoolean("saved_data_saver", false)
        DataStore.currentIndex = (prefs.getInt("saved_start_index", 1) - 1).coerceAtLeast(0)

        val savedList = DataStore.loadNumbersFromFile(this)
        if (savedList.isNotEmpty()) {
            DataStore.numbers.clear()
            DataStore.numbers.addAll(savedList)
        }

        DataStore.takenNumbers.clear()
        DataStore.takenNumbers.addAll(DataStore.loadTakenNumbers(this))

        val rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        // 1. TOP STATUS BAR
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
                blockNetworkImage = DataStore.dataSaverEnabled
                loadsImagesAutomatically = !DataStore.dataSaverEnabled
            }
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
        }

        // 3. BOTTOM CONTROL DOCK
        val bottomDock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#090A0D"))
        }

        val btnBlueLogin = Button(this).apply {
            text = "1.LOGIN"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#007BFF"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { webView.loadUrl("https://winpesa.ng/login") }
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

        btnRedNext = Button(this).apply {
            text = "4.NEXT"
            textSize = 11f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#DC3545"))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { wipeCacheAndAdvanceToNext() }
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
        webView.loadUrl("https://winpesa.ng/")
    }

    private fun updateTopBar(customStatus: String? = null) {
        val total = DataStore.numbers.size
        val curNum = if (DataStore.currentIndex < total) DataStore.numbers[DataStore.currentIndex] else "None"
        val idx = DataStore.currentIndex + 1
        val statusText = customStatus ?: curNum
        tvAccInfo.text = "Acc #$idx/$total [${DataStore.speedMultiplier}x]:\n$statusText"
    }

    fun applyDataSaver() {
        webView.settings.blockNetworkImage = DataStore.dataSaverEnabled
        webView.settings.loadsImagesAutomatically = !DataStore.dataSaverEnabled
    }

    fun wipeCacheAndAdvanceToNext(onComplete: (() -> Unit)? = null) {
        webView.evaluateJavascript(
            "(function() { var t = (document.body.innerText || '').toLowerCase(); return t.includes('already taken') || t.includes('already exist'); })();"
        ) { result ->
            if (result == "true" && DataStore.currentIndex < DataStore.numbers.size) {
                val num = DataStore.numbers[DataStore.currentIndex]
                DataStore.addTakenNumber(this, "Acc #${DataStore.currentIndex + 1}: $num (Already taken)")
                Toast.makeText(this, "⚠️ $num logged as Already Taken!", Toast.LENGTH_SHORT).show()
            }

            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
            webView.clearCache(true)
            webView.clearHistory()

            DataStore.currentIndex++
            updateTopBar()

            webView.loadUrl("https://winpesa.ng/")
            onComplete?.invoke()
        }
    }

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
            runSmartVerifiedCycle()
        } else {
            isAutoRunning = false
            btnAuto.text = "▶ AUTO"
            btnAuto.setBackgroundColor(Color.parseColor("#28A745"))
            autoHandler.removeCallbacksAndMessages(null)
            Toast.makeText(this, "Paused.", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * VERIFIED CYCLE WITH AUTOMATIC RE-PASTE ON FAILURE:
     * Step 1: Open Register (skips if form is already open)
     * Step 2: Pastes credentials and VERIFIES if inputs have text.
     *         -> If empty, waits 3 seconds and re-pastes!
     * Step 3: Taps Yellow NEXT only after verified.
     * Step 4: Wipes with 4.NEXT and continues.
     */
    private fun runSmartVerifiedCycle() {
        if (!isAutoRunning) return

        if (DataStore.currentIndex >= DataStore.numbers.size) {
            Toast.makeText(this, "All accounts completed!", Toast.LENGTH_LONG).show()
            toggleAuto()
            return
        }

        val currentNum = DataStore.formatTo10Digits(DataStore.numbers[DataStore.currentIndex])
        val pass = DataStore.singlePassword
        updateTopBar()

        // 1. Check if the registration form is already open
        webView.evaluateJavascript("""
            (function() {
                var inputs = document.querySelectorAll('input');
                return inputs.length >= 2;
            })();
        """.trimIndent()) { isOpen ->
            if (isOpen == "true") {
                // Form is already open! Go straight to pasting
                attemptPasteAndVerify(currentNum, pass)
            } else {
                // Tap REGISTER
                webView.evaluateJavascript("""
                    (function() {
                        var items = document.querySelectorAll('a, button, div, span');
                        for (var i = 0; i < items.length; i++) {
                            if ((items[i].innerText || '').trim() === 'REGISTER') {
                                items[i].click();
                                return true;
                            }
                        }
                        return false;
                    })();
                """.trimIndent(), null)

                // Wait 2.0s for form to open, then paste
                autoHandler.postDelayed({
                    if (isAutoRunning) attemptPasteAndVerify(currentNum, pass)
                }, 2000)
            }
        }
    }

    /**
     * Pastes credentials and checks if they actually entered the boxes.
     * If empty, waits 3 seconds and re-pastes!
     */
    private fun attemptPasteAndVerify(phoneNum: String, passStr: String) {
        if (!isAutoRunning) return

        val pasteScript = """
            (function(pNum, pwd) {
                // Ensure checkbox is checked
                var cbs = document.querySelectorAll('input[type="checkbox"]');
                cbs.forEach(function(cb) {
                    if (!cb.checked) {
                        cb.click();
                        cb.checked = true;
                    }
                });

                var inputs = document.querySelectorAll('input');
                var phone = null;
                var pass = null;

                for (var i = 0; i < inputs.length; i++) {
                    var ph = ((inputs[i].placeholder || '') + ' ' + (inputs[i].type || '') + ' ' + (inputs[i].name || '')).toLowerCase();
                    if (!phone && (ph.includes('phone') || inputs[i].type === 'tel' || inputs[i].type === 'number')) {
                        phone = inputs[i];
                    } else if (!pass && (inputs[i].type === 'password' || ph.includes('pass'))) {
                        pass = inputs[i];
                    }
                }
                if (!phone && inputs.length >= 1) phone = inputs[0];
                if (!pass && inputs.length >= 2) pass = inputs[1];

                function setVal(el, val) {
                    if (!el) return;
                    el.focus();
                    var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value');
                    if (setter && setter.set) {
                        setter.set.call(el, val);
                    } else {
                        el.value = val;
                    }
                    el.dispatchEvent(new Event('input', { bubbles: true }));
                    el.dispatchEvent(new Event('change', { bubbles: true }));
                }

                if (phone && pass) {
                    setVal(phone, pNum);
                    setVal(pass, pwd);
                    return true;
                }
                return false;
            })('$phoneNum', '$passStr');
        """.trimIndent()

        webView.evaluateJavascript(pasteScript, null)

        // Wait 1.0s and verify if the boxes are actually filled
        autoHandler.postDelayed({
            if (!isAutoRunning) return@postDelayed

            val checkFilledScript = """
                (function() {
                    var inputs = document.querySelectorAll('input');
                    var phoneVal = '';
                    var passVal = '';
                    for (var i = 0; i < inputs.length; i++) {
                        var ph = ((inputs[i].placeholder || '') + ' ' + (inputs[i].type || '')).toLowerCase();
                        if (!phoneVal && (ph.includes('phone') || inputs[i].type === 'tel' || inputs[i].type === 'number')) {
                            phoneVal = inputs[i].value || '';
                        } else if (!passVal && (inputs[i].type === 'password' || ph.includes('pass'))) {
                            passVal = inputs[i].value || '';
                        }
                    }
                    if (!phoneVal && inputs.length >= 1) phoneVal = inputs[0].value || '';
                    if (!passVal && inputs.length >= 2) passVal = inputs[1].value || '';

                    return (phoneVal.length >= 10 && passVal.length >= 3);
                })();
            """.trimIndent()

            webView.evaluateJavascript(checkFilledScript) { isFilled ->
                if (isFilled == "true") {
                    // Credentials verified inside the boxes! Proceed to Yellow NEXT
                    proceedToYellowNext()
                } else {
                    // Boxes are still empty! Wait 3 seconds and re-paste
                    updateTopBar("Empty! Retrying in 3s...")
                    autoHandler.postDelayed({
                        if (isAutoRunning) {
                            updateTopBar()
                            attemptPasteAndVerify(phoneNum, passStr)
                        }
                    }, 3000)
                }
            }

        }, 1000)
    }

    private fun proceedToYellowNext() {
        if (!isAutoRunning) return

        // Tap Yellow NEXT
        val clickYellowJs = """
            (function() {
                var buttons = document.querySelectorAll('button, div, a, input[type="submit"]');
                for (var i = 0; i < buttons.length; i++) {
                    var t = (buttons[i].innerText || buttons[i].value || '').trim();
                    if (t === 'NEXT' || t === 'Next') {
                        buttons[i].scrollIntoView({ behavior: 'smooth', block: 'center' });
                        buttons[i].click();
                        return true;
                    }
                }
                return false;
            })();
        """.trimIndent()

        webView.evaluateJavascript(clickYellowJs, null)

        // Wait 3.0s for submission to process & check for error
        autoHandler.postDelayed({
            if (!isAutoRunning) return@postDelayed

            wipeCacheAndAdvanceToNext {
                // Wait 3.0s for fresh page, then start next account
                autoHandler.postDelayed({
                    if (isAutoRunning) runSmartVerifiedCycle()
                }, 3000)
            }

        }, 3000)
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

        val cbDataSaver = CheckBox(this).apply {
            text = "📶 Data Saver (Block game pictures to save data)"
            setTextColor(Color.parseColor("#00FFCC"))
            isChecked = DataStore.dataSaverEnabled
            setPadding(10, 25, 10, 20)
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
        layout.addView(cbDataSaver)
        layout.addView(btnPick)
        layout.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 15) })
        layout.addView(btnTaken)

        AlertDialog.Builder(this)
            .setView(scroll)
            .setPositiveButton("Save & Apply") { _, _ ->
                val p = etPass.text.toString().trim()
                val j = (etJump.text.toString().toIntOrNull() ?: 1)
                val isSaver = cbDataSaver.isChecked

                DataStore.singlePassword = p
                DataStore.currentIndex = (j - 1).coerceIn(0, (DataStore.numbers.size - 1).coerceAtLeast(0))
                DataStore.dataSaverEnabled = isSaver

                getSharedPreferences("autobot_prefs", Context.MODE_PRIVATE).edit()
                    .putString("saved_pass", p)
                    .putInt("saved_start_index", j)
                    .putBoolean("saved_data_saver", isSaver)
                    .apply()

                applyDataSaver()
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