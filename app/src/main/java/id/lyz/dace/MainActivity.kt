package id.lyz.dace

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity(), TextToSpeech.OnInitListener {

    private val prefsName = "dace_prefs"
    private lateinit var rootContainer: LinearLayout
    private var statusLabel: TextView? = null
    private var chatLog: LinearLayout? = null
    private var chatScroll: ScrollView? = null
    private var inputBox: EditText? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var voiceEnabled = true
    private var torchOn = false

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val grantedCount = results.values.count { it }
        Toast.makeText(this, "Izin diberikan: $grantedCount / ${results.size}", Toast.LENGTH_SHORT).show()
        getSharedPreferences(prefsName, MODE_PRIVATE).edit().putBoolean("installed", true).apply()
        renderScreen()
    }

    private val voiceLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val spoken = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) {
            inputBox?.setText(spoken)
            sendToDace(spoken)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rootContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B1120"))
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        setContentView(rootContainer)
        tts = TextToSpeech(this, this)
        renderScreen()
    }

    override fun onResume() {
        super.onResume()
        if (!isTermuxApiInstalled() || !isSetupComplete()) {
            renderScreen()
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val engine = tts ?: return
            val idLocale = Locale("id", "ID")
            val langResult = engine.setLanguage(idLocale)
            if (langResult == TextToSpeech.LANG_MISSING_DATA || langResult == TextToSpeech.LANG_NOT_SUPPORTED) {
                engine.language = Locale.US
            }
            // Pilih suara laki-laki Indonesia jika tersedia, dan atur pitch lebih rendah agar bernuansa Jarvis
            try {
                val maleVoice = engine.voices?.firstOrNull { v ->
                    v.locale.language == "id" && (
                        v.name.contains("male", ignoreCase = true) ||
                        v.name.contains("idm", ignoreCase = true) ||
                        v.name.contains("-b", ignoreCase = true) ||
                        v.name.contains("dad", ignoreCase = true)
                    )
                }
                if (maleVoice != null) {
                    engine.voice = maleVoice
                }
            } catch (_: Exception) {}
            engine.setPitch(0.84f)
            engine.setSpeechRate(0.98f)
            ttsReady = true
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }

    private fun isTermuxApiInstalled(): Boolean {
        return try {
            packageManager.getPackageInfo("com.termux.api", 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun isSetupComplete(): Boolean {
        return getSharedPreferences(prefsName, MODE_PRIVATE).getBoolean("installed", false)
    }

    private fun renderScreen() {
        rootContainer.removeAllViews()
        when {
            !isTermuxApiInstalled() -> renderMissingTermuxApi()
            !isSetupComplete() -> renderInstallStep()
            else -> renderChatScreen()
        }
    }

    private fun renderMissingTermuxApi() {
        val card = cardBox().apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(28), dp(20), dp(28))
        }

        card.addView(TextView(this).apply {
            text = "LYZ-DACE-0.2"
            textSize = 24f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#38BDF8"))
        })
        card.addView(spacer(10))
        card.addView(TextView(this).apply {
            text = "Termux:API belum terpasang"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        card.addView(spacer(8))
        card.addView(TextView(this).apply {
            text = "Sebelum memasang Dace, instal aplikasi Termux:API dari F-Droid terlebih dahulu agar Dace dapat terhubung dengan perangkatmu."
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#94A3B8"))
        })
        card.addView(spacer(22))

        card.addView(primaryButton("Download Termux:API (F-Droid)") {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://f-droid.org/packages/com.termux.api/")))
        })
        card.addView(spacer(10))
        card.addView(secondaryButton("Cek Ulang") {
            renderScreen()
        })

        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
            addView(card)
        }
        rootContainer.addView(wrapper)
    }

    private fun renderInstallStep() {
        val card = cardBox().apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(28), dp(20), dp(28))
        }

        card.addView(TextView(this).apply {
            text = "Termux:API Terdeteksi"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#34D399"))
        })
        card.addView(spacer(8))
        card.addView(TextView(this).apply {
            text = "Pasang Dace ke HP"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        card.addView(spacer(10))
        card.addView(TextView(this).apply {
            text = "Klik tombol di bawah agar Dace meminta izin akses file/media, mikrofon (perintah suara), kamera (senter), dan notifikasi, serta menyiapkan suara TTS bergaya asisten pria."
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor("#94A3B8"))
        })
        card.addView(spacer(20))

        card.addView(primaryButton("Pasang Dace ke HP") {
            requestAllNeededPermissions()
        })
        card.addView(spacer(10))
        card.addView(secondaryButton("Atur / Unduh Suara TTS Indonesia") {
            try {
                startActivity(Intent("com.android.settings.TTS_SETTINGS"))
            } catch (_: Exception) {
                Toast.makeText(this, "Buka Pengaturan → Aksesibilitas → Text-to-speech", Toast.LENGTH_LONG).show()
            }
        })

        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
            addView(card)
        }
        rootContainer.addView(wrapper)
    }

    private fun requestAllNeededPermissions() {
        val perms = mutableListOf(
            Manifest.permission.RECORD_AUDIO,
            Manifest.permission.CAMERA
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
            perms.add(Manifest.permission.READ_MEDIA_IMAGES)
            perms.add(Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        permLauncher.launch(perms.toTypedArray())
    }

    private fun renderChatScreen() {
        // Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(12))
        }

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(this).apply {
            text = "LYZ-DACE-0.2"
            textSize = 18f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        statusLabel = TextView(this).apply {
            text = "Termux:API aktif · Suara: ON"
            textSize = 12f
            setTextColor(Color.parseColor("#34D399"))
        }
        titleCol.addView(statusLabel)
        header.addView(titleCol)

        val voiceBtn = smallButton(if (voiceEnabled) "Suara" else "Mute") {
            voiceEnabled = !voiceEnabled
            statusLabel?.text = "Termux:API aktif · Suara: ${if (voiceEnabled) "ON" else "OFF"}"
            (it as Button).text = if (voiceEnabled) "Suara" else "Mute"
            if (!voiceEnabled) tts?.stop()
        }
        header.addView(voiceBtn)
        header.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(6), 1) })
        header.addView(smallButton("Atur") { showSettingsDialog() })

        rootContainer.addView(header)

        // Chat area
        chatScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        chatLog = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(12))
        }
        chatScroll?.addView(chatLog)
        rootContainer.addView(chatScroll)

        addBubble("Dace siap. Coba bilang atau ketik: \"dace buka wa\", \"nyalakan senter\", atau \"cek baterai\".", isUser = false)

        // Input row
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, 0)
        }

        val micBtn = smallButton("Mic") { startVoiceInput() }
        inputRow.addView(micBtn)
        inputRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(6), 1) })

        inputBox = EditText(this).apply {
            hint = "Ketik perintah ke Dace..."
            setHintTextColor(Color.parseColor("#64748B"))
            setTextColor(Color.WHITE)
            textSize = 14f
            background = roundedBg("#1E293B", 14, "#334155")
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        inputRow.addView(inputBox)
        inputRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(6), 1) })

        inputRow.addView(smallButton("Kirim") {
            val txt = inputBox?.text?.toString()?.trim().orEmpty()
            if (txt.isNotEmpty()) {
                inputBox?.setText("")
                sendToDace(txt)
            }
        })
        rootContainer.addView(inputRow)
    }

    private fun startVoiceInput() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            permLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "id-ID")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Bicara dengan Dace...")
        }
        try {
            voiceLauncher.launch(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "Layanan pengenalan suara belum tersedia di HP ini.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun sendToDace(text: String) {
        addBubble(text, isUser = true)
        val lower = text.lowercase(Locale.getDefault())

        // Eksekusi perintah cepat lokal agar instan seperti Jarvis
        when {
            lower.contains("buka wa") || lower.contains("buka whatsapp") -> {
                val ok = openAppIntent("whatsapp://", "com.whatsapp")
                val reply = if (ok) "Siap, membuka WhatsApp sekarang." else "WhatsApp tidak ditemukan di perangkat ini."
                respond(reply); return
            }
            lower.contains("buka youtube") -> {
                openUrl("https://www.youtube.com")
                respond("Siap, membuka YouTube."); return
            }
            lower.contains("buka chrome") -> {
                openAppIntent("https://www.google.com", "com.android.chrome")
                respond("Membuka Chrome."); return
            }
            lower.contains("buka pengaturan") || lower.contains("buka setting") -> {
                startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
                respond("Membuka pengaturan perangkat."); return
            }
            lower.contains("nyalakan senter") || lower.contains("senter on") || lower.contains("hidupkan senter") -> {
                respond(toggleTorch(true)); return
            }
            lower.contains("matikan senter") || lower.contains("senter off") -> {
                respond(toggleTorch(false)); return
            }
            lower.contains("cek baterai") || lower.contains("baterai berapa") -> {
                val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
                val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                respond("Sisa baterai saat ini $pct persen."); return
            }
        }

        // Jika bukan perintah cepat lokal, teruskan ke Ollama / Base URL
        val prefs = getSharedPreferences(prefsName, MODE_PRIVATE)
        val baseUrl = prefs.getString("base_url", "http://127.0.0.1:11434/v1")!!.trim().trimEnd('/')
        val apiKey = prefs.getString("api_key", "")!!.trim()
        val model = prefs.getString("model", "LYZ-DACE-0.2")!!.trim()

        thread {
            val reply = try {
                val url = URL("$baseUrl/chat/completions")
                val conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 10000
                    readTimeout = 60000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    if (apiKey.isNotEmpty()) {
                        setRequestProperty("Authorization", "Bearer $apiKey")
                    }
                }
                val body = JSONObject().apply {
                    put("model", model)
                    put("stream", false)
                    put("messages", JSONArray().put(JSONObject().apply {
                        put("role", "user")
                        put("content", text)
                    }))
                }
                OutputStreamWriter(conn.outputStream).use { it.write(body.toString()) }
                val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
                val raw = BufferedReader(InputStreamReader(stream)).use { it.readText() }
                val json = JSONObject(raw)
                json.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.takeIf { it.isNotBlank() }
                    ?: "Tidak ada balasan dari server."
            } catch (e: Exception) {
                "Gagal terhubung ke $baseUrl. Pastikan Ollama atau API aktif. (${e.message})"
            }
            runOnUiThread { respond(reply) }
        }
    }

    private fun respond(reply: String) {
        addBubble(reply, isUser = false)
        if (voiceEnabled && ttsReady) {
            tts?.speak(reply, TextToSpeech.QUEUE_FLUSH, null, "dace-${System.currentTimeMillis()}")
        }
    }

    private fun openAppIntent(uriString: String, pkg: String): Boolean {
        return try {
            val launch = packageManager.getLaunchIntentForPackage(pkg)
            if (launch != null) {
                startActivity(launch)
                true
            } else {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uriString)))
                true
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {}
    }

    private fun toggleTorch(on: Boolean): String {
        return try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull() ?: return "Kamera tidak ditemukan."
            cm.setTorchMode(id, on)
            torchOn = on
            if (on) "Senter dinyalakan." else "Senter dimatikan."
        } catch (e: Exception) {
            "Gagal mengatur senter: ${e.message}"
        }
    }

    private fun showSettingsDialog() {
        val prefs = getSharedPreferences(prefsName, MODE_PRIVATE)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), dp(4))
        }
        val baseInput = EditText(this).apply {
            hint = "Base URL (contoh: http://127.0.0.1:11434/v1)"
            setText(prefs.getString("base_url", "http://127.0.0.1:11434/v1"))
        }
        val modelInput = EditText(this).apply {
            hint = "Nama Model"
            setText(prefs.getString("model", "LYZ-DACE-0.2"))
        }
        val keyInput = EditText(this).apply {
            hint = "API Key (opsional)"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("api_key", ""))
        }
        layout.addView(TextView(this).apply { text = "Base URL" })
        layout.addView(baseInput)
        layout.addView(TextView(this).apply { text = "Model" })
        layout.addView(modelInput)
        layout.addView(TextView(this).apply { text = "API Key (opsional)" })
        layout.addView(keyInput)

        AlertDialog.Builder(this)
            .setTitle("Pengaturan LYZ-DACE-0.2")
            .setView(layout)
            .setPositiveButton("Simpan") { _, _ ->
                prefs.edit()
                    .putString("base_url", baseInput.text.toString().trim())
                    .putString("model", modelInput.text.toString().trim().ifEmpty { "LYZ-DACE-0.2" })
                    .putString("api_key", keyInput.text.toString().trim())
                    .apply()
                Toast.makeText(this, "Pengaturan disimpan", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Reset Izin") { _, _ ->
                prefs.edit().putBoolean("installed", false).apply()
                renderScreen()
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun addBubble(msg: String, isUser: Boolean) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = if (isUser) Gravity.END else Gravity.START
            setPadding(0, dp(4), 0, dp(4))
        }
        val bubble = TextView(this).apply {
            text = msg
            textSize = 14f
            setTextColor(Color.WHITE)
            background = roundedBg(if (isUser) "#4F46E5" else "#1E293B", 16, if (isUser) "#6366F1" else "#334155")
            setPadding(dp(14), dp(10), dp(14), dp(10))
            maxWidth = (resources.displayMetrics.widthPixels * 0.80).toInt()
        }
        row.addView(bubble)
        chatLog?.addView(row)
        chatScroll?.post { chatScroll?.fullScroll(View.FOCUS_DOWN) }
    }

    private fun cardBox() = LinearLayout(this).apply {
        background = roundedBg("#111827", 20, "#1F2937")
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
    }

    private fun primaryButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.WHITE)
        background = roundedBg("#4F46E5", 14, "#6366F1")
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        setOnClickListener { onClick() }
    }

    private fun secondaryButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.parseColor("#CBD5E1"))
        background = roundedBg("#1E293B", 14, "#334155")
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        setOnClickListener { onClick() }
    }

    private fun smallButton(label: String, onClick: (View) -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        textSize = 12f
        setTextColor(Color.WHITE)
        background = roundedBg("#1E293B", 12, "#334155")
        setPadding(dp(10), dp(6), dp(10), dp(6))
        minWidth = 0
        minimumWidth = 0
        setOnClickListener { onClick(it) }
    }

    private fun roundedBg(fillHex: String, radiusDp: Int, strokeHex: String) = GradientDrawable().apply {
        setColor(Color.parseColor(fillHex))
        cornerRadius = dp(radiusDp).toFloat()
        setStroke(dp(1), Color.parseColor(strokeHex))
    }

    private fun spacer(hDp: Int) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(hDp))
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
