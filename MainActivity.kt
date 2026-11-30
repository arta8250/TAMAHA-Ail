package com.tamaha.assistant

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.app.AlertDialog
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.util.Locale
import java.net.HttpURLConnection
import java.net.URL
import java.io.OutputStreamWriter
import org.json.JSONObject
import org.json.JSONArray
import java.util.concurrent.Executors

class MainActivity : Activity(), TextToSpeech.OnInitListener {
    private var speech: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var listening = false
    private var waitingForCommand = false
    private var torchOn = false
    private var cameraId: String? = null
    private lateinit var status: TextView
    private lateinit var heard: TextView
    private lateinit var listenButton: Button
    private lateinit var backgroundButton: Button
    private lateinit var chatInput: EditText
    private lateinit var chatLog: TextView
    private val networkExecutor = Executors.newSingleThreadExecutor()
    private var aiEndpoint = "https://api.openai.com/v1/chat/completions"
    private var aiModel = "gpt-4o-mini"
    private var aiApiKey = ""
    private val wakeWords = listOf("تاماها")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tts = TextToSpeech(this, this)
        buildUi()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 100)
        }
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) {
            try {
                val manager = getSystemService(CAMERA_SERVICE) as CameraManager
                cameraId = manager.cameraIdList.firstOrNull()
            } catch (_: Exception) { }
        }
        setupSpeech()
        intent?.getStringExtra(BackgroundWakeService.EXTRA_COMMAND)?.let { command ->
            if (command.isNotBlank()) executeCommand(normalize(command))
        }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(28, 36, 28, 24)
            setBackgroundColor(0xFF090B18.toInt())
        }
        val scroll = ScrollView(this)
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        val title = TextView(this).apply {
            text = "T A M A H A"
            textSize = 25f; setTextColor(0xFFB7AEFF.toInt()); gravity = Gravity.CENTER
        }
        val subtitle = TextView(this).apply {
            text = "دستیار هوشمند فارسی"
            textSize = 17f; setTextColor(0xFFE9E8FF.toInt()); gravity = Gravity.CENTER
            setPadding(0, 10, 0, 22)
        }
        val orb = TextView(this).apply {
            text = "✦"
            textSize = 76f; gravity = Gravity.CENTER
            setTextColor(0xFF9D8CFF.toInt())
            setBackgroundColor(0xFF17162F.toInt())
            setPadding(48, 28, 48, 28)
        }
        status = TextView(this).apply {
            text = "برای شروع، دکمه شنیدن را بزن"
            textSize = 16f; gravity = Gravity.CENTER; setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, 22, 0, 10)
        }
        heard = TextView(this).apply {
            text = "فرمان شما اینجا نمایش داده می‌شود"
            textSize = 14f; gravity = Gravity.CENTER; setTextColor(0xFFB9B8C9.toInt())
            setPadding(0, 4, 0, 20)
        }
        listenButton = makeButton("🎙 شروع شنیدن") { toggleListening() }
        backgroundButton = makeButton("🌙 فعال‌سازی شنود پس‌زمینه") { toggleBackgroundService() }
        val help = TextView(this).apply {
            text = "نمونه فرمان‌ها:\n• تاماها، دوربین را باز کن\n• تاماها، ساعت هفت زنگ بگذار\n• تاماها، به علی پیام بده\n• تاماها، چراغ‌قوه را روشن کن\n• تاماها، صدای گوشی را زیاد کن\n• تاماها، واتساپ را باز کن"
            textSize = 14f; setTextColor(0xFFD4D2E8.toInt()); gravity = Gravity.RIGHT
            setPadding(4, 22, 4, 12); textDirection = View.TEXT_DIRECTION_RTL
        }
        content.addView(title); content.addView(subtitle); content.addView(orb)
        content.addView(status); content.addView(heard); content.addView(listenButton); content.addView(backgroundButton)
        val aiSettingsButton = makeButton("⚙ تنظیم اتصال هوش مصنوعی") { showAiSettings() }
        content.addView(aiSettingsButton)
        chatLog = TextView(this).apply {
            text = "گفتگوی هوشمند تاماها\\nبرای استفاده آنلاین، اتصال API را تنظیم کن."
            textSize = 14f; setTextColor(0xFFE9E8FF.toInt()); gravity = Gravity.RIGHT
            setPadding(12, 18, 12, 12); textDirection = View.TEXT_DIRECTION_RTL
        }
        chatInput = EditText(this).apply {
            hint = "پیامت را برای تاماها بنویس..."
            textSize = 15f; setTextColor(0xFFFFFFFF.toInt()); setHintTextColor(0xFFAAA7BC.toInt())
            setSingleLine(false); minLines = 2
        }
        content.addView(chatLog); content.addView(chatInput)
        content.addView(makeButton("ارسال به هوش مصنوعی") { sendChatMessage() })
        content.addView(help)
        scroll.addView(content)
        root.addView(scroll)
        setContentView(root)
    }

    private fun makeButton(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label; textSize = 16f; setTextColor(0xFFFFFFFF.toInt())
        setBackgroundColor(0xFF6254C7.toInt())
        setOnClickListener { action() }
    }

    override fun onInit(result: Int) {
        if (result == TextToSpeech.SUCCESS) {
            val available = tts?.setLanguage(Locale("fa", "IR"))
            if (available == TextToSpeech.LANG_MISSING_DATA || available == TextToSpeech.LANG_NOT_SUPPORTED) {
                status.text = "صدای فارسی روی موتور گفتار گوشی نصب نیست"
            }
        }
    }

    private fun setupSpeech() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            status.text = "سرویس تشخیص گفتار روی این گوشی موجود نیست"
            return
        }
        speech = if (Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this)) {
            SpeechRecognizer.createOnDeviceSpeechRecognizer(this)
        } else {
            // Hybrid mode: use Android's configured recognizer as an online-capable fallback.
            SpeechRecognizer.createSpeechRecognizer(this)
        }
        if (speech == null) {
            status.text = "سرویس تشخیص گفتار در این گوشی در دسترس نیست."
            listenButton.isEnabled = false
            return
        }
        speech?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) { status.text = "در حال شنیدن… بگو تاماها" }
            override fun onBeginningOfSpeech() { }
            override fun onRmsChanged(rmsdB: Float) { }
            override fun onBufferReceived(buffer: ByteArray?) { }
            override fun onEndOfSpeech() { status.text = "در حال پردازش صدا…" }
            override fun onError(error: Int) {
                if (listening) status.text = "صدا دریافت نشد؛ دوباره تلاش کن"
                if (listening) startRecognition()
            }
            override fun onResults(results: Bundle?) {
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                handleSpeech(text)
                if (listening) startRecognition()
            }
            override fun onPartialResults(partialResults: Bundle?) { }
            override fun onEvent(eventType: Int, params: Bundle?) { }
        })
    }

    private fun toggleBackgroundService() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 100)
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 102)
            return
        }
        val intent = Intent(this, BackgroundWakeService::class.java)
        try {
            if (BackgroundWakeService.isRunning) {
                stopService(intent)
                backgroundButton.text = "🌙 فعال‌سازی شنود پس‌زمینه"
                status.text = "شنود پس‌زمینه متوقف شد"
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
                backgroundButton.text = "■ توقف شنود پس‌زمینه"
                status.text = "شنود پس‌زمینه فعال شد؛ اعلان تاماها را می‌بینی"
            }
        } catch (_: Exception) {
            status.text = "شروع شنود پس‌زمینه ممکن نشد؛ مجوز میکروفون و اعلان را بررسی کن"
        }
    }

    override fun onResume() {
        super.onResume()
        if (::backgroundButton.isInitialized) {
            backgroundButton.text = if (BackgroundWakeService.isRunning)
                "■ توقف شنود پس‌زمینه" else "🌙 فعال‌سازی شنود پس‌زمینه"
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val command = intent?.getStringExtra(BackgroundWakeService.EXTRA_COMMAND)
        if (!command.isNullOrBlank()) {
            heard.text = "فرمان پس‌زمینه: $command"
            executeCommand(normalize(command))
        }
    }

    private fun toggleListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 100); return
        }
        if (speech == null) { speak("تشخیص گفتار آفلاین روی گوشی فعال نیست"); return }
        listening = !listening
        if (listening) {
            listenButton.text = "■ توقف شنیدن"
            startRecognition()
        } else {
            speech?.cancel(); listenButton.text = "🎙 شروع شنیدن"
            status.text = "شنیدن متوقف شد"
        }
    }

    private fun startRecognition() {
        if (!listening || speech == null) return
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "fa-IR")
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,
                Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(this))
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
        }
        try { speech?.startListening(intent) } catch (_: Exception) { status.text = "شروع شنیدن ممکن نشد" }
    }

    private fun handleSpeech(raw: String) {
        val text = normalize(raw)
        heard.text = "شنیده‌شده: $raw"
        if (text.isBlank()) return
        if (!waitingForCommand) {
            if (wakeWords.any { text.contains(normalize(it)) }) {
                waitingForCommand = true
                speak("جانم، چه کاری انجام بدهم؟")
                status.text = "تاماها فعال شد؛ فرمانت را بگو"
            }
            return
        }
        waitingForCommand = false
        executeCommand(text)
    }

    private fun normalize(value: String): String = value
        .replace('ي', 'ی').replace('ك', 'ک').replace("‌", " ")
        .replace(Regex("[،.!؟?]"), " ").trim().lowercase(Locale("fa", "IR"))

    private fun executeCommand(command: String) {
        when {
            command.contains("دوربین") || command.contains("عکس") -> openCamera()
            command.contains("زنگ") || command.contains("آلارم") || command.contains("بیدار") -> setAlarm(command)
            command.contains("پیام") || command.contains("اس ام اس") -> composeMessage(command)
            command.contains("تماس") || command.contains("زنگ بزن") || command.contains("شماره گیری") -> openDialer()
            command.contains("چراغ قوه") || command.contains("فلاش") -> setTorch(command.contains("روشن"))
            command.contains("صدا") && (command.contains("زیاد") || command.contains("بالا")) -> adjustVolume(true)
            command.contains("صدا") && (command.contains("کم") || command.contains("پایین")) -> adjustVolume(false)
            command.contains("روشنایی") || command.contains("نور صفحه") -> openDisplaySettings()
            command.contains("تنظیمات") -> startActivity(Intent(Settings.ACTION_SETTINGS))
            command.contains("برنامه") || command.startsWith("باز کن") || command.startsWith("بازکردن") -> launchNamedApp(command)
            else -> askAi(command)
        }
    }


    private fun showAiSettings() {
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(28, 12, 28, 4)
        }
        val endpoint = EditText(this).apply { hint = "API endpoint"; setText(aiEndpoint) }
        val model = EditText(this).apply { hint = "Model"; setText(aiModel) }
        val key = EditText(this).apply {
            hint = "API key (در حافظه برنامه ذخیره نمی‌شود)"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(aiApiKey)
        }
        panel.addView(endpoint); panel.addView(model); panel.addView(key)
        AlertDialog.Builder(this)
            .setTitle("تنظیم هوش مصنوعی آنلاین")
            .setMessage("یک سرویس سازگار با API قالب OpenAI وارد کن. کلید فقط تا زمان بسته‌شدن برنامه در حافظه می‌ماند.")
            .setView(panel)
            .setNegativeButton("انصراف", null)
            .setPositiveButton("ذخیره") { _, _ ->
                aiEndpoint = endpoint.text.toString().trim()
                aiModel = model.text.toString().trim().ifBlank { "gpt-4o-mini" }
                aiApiKey = key.text.toString().trim()
                status.text = if (aiApiKey.isBlank()) "کلید API تنظیم نشده است" else "اتصال هوش مصنوعی تنظیم شد"
            }.show()
    }

    private fun sendChatMessage() {
        val message = chatInput.text.toString().trim()
        if (message.isBlank()) return
        chatInput.setText("")
        chatLog.append("\\n\\nتو: $message")
        askAi(message)
    }

    private fun askAi(message: String) {
        if (aiApiKey.isBlank()) {
            speak("برای پاسخ هوشمند آنلاین، ابتدا اتصال هوش مصنوعی را از تنظیمات وارد کن.")
            chatLog.append("\\n\\nتاماها: برای گفتگوی هوشمند، ابتدا اتصال API را تنظیم کن. فرمان‌های پایه گوشی همچنان قابل استفاده‌اند.")
            return
        }
        status.text = "در حال دریافت پاسخ هوش مصنوعی..."
        networkExecutor.execute {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(aiEndpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 30000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Authorization", "Bearer $aiApiKey")
                }
                val body = JSONObject().apply {
                    put("model", aiModel)
                    put("messages", JSONArray().put(JSONObject().put("role", "system")
                        .put("content", "تو تاماها، یک دستیار فارسی‌زبان، دقیق، دوستانه و ایمن هستی. پاسخ‌ها را به فارسی بده. برای اقدام روی گوشی فقط قابلیت‌هایی را ادعا کن که برنامه واقعاً اجرا می‌کند."))
                        .put(JSONObject().put("role", "user").put("content", message)))
                    put("temperature", 0.6)
                }
                OutputStreamWriter(connection.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
                val stream = if (connection.responseCode in 200..299) connection.inputStream else connection.errorStream
                val response = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                if (connection.responseCode !in 200..299) throw Exception("HTTP ${connection.responseCode}: $response")
                val answer = JSONObject(response).getJSONArray("choices")
                    .getJSONObject(0).getJSONObject("message").getString("content").trim()
                runOnUiThread {
                    chatLog.append("\\n\\nتاماها: $answer")
                    status.text = "پاسخ آماده است"
                    tts?.speak(answer, TextToSpeech.QUEUE_FLUSH, null, "tamaha-ai")
                }
            } catch (e: Exception) {
                runOnUiThread {
                    status.text = "اتصال هوش مصنوعی ناموفق بود"
                    chatLog.append("\\n\\nخطا: ${e.message ?: "ارتباط برقرار نشد"}")
                }
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun openCamera() {
        try { startActivity(Intent("android.media.action.IMAGE_CAPTURE")); speak("دوربین باز شد") }
        catch (_: Exception) { speak("برنامه دوربین پیدا نشد") }
    }

    private fun setAlarm(command: String) {
        val match = Regex("(\\d{1,2})[:٫.]?(\\d{2})?").find(command)
        val hour = match?.groupValues?.get(1)?.toIntOrNull()
        val minute = match?.groupValues?.get(2)?.takeIf { it.isNotBlank() }?.toIntOrNull() ?: 0
        if (hour == null || hour !in 0..23 || minute !in 0..59) {
            speak("برای تنظیم زنگ، ساعت را واضح بگو؛ مثلاً ساعت هفت و سی دقیقه")
            return
        }
        val intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour)
            putExtra(AlarmClock.EXTRA_MINUTES, minute)
            putExtra(AlarmClock.EXTRA_MESSAGE, "زنگ تاماها")
            putExtra(AlarmClock.EXTRA_SKIP_UI, false)
        }
        try { startActivity(intent); speak("صفحه تنظیم زنگ باز شد") }
        catch (_: Exception) { speak("برنامه ساعت در دسترس نیست") }
    }

    private fun composeMessage(command: String) {
        // Safe-by-default: opens the SMS composer; the user reviews and sends it.
        val intent = Intent(Intent.ACTION_SENDTO).apply { data = Uri.parse("smsto:") }
        try { startActivity(intent); speak("صفحه پیام باز شد؛ گیرنده و متن را وارد و ارسال را تأیید کن") }
        catch (_: Exception) { speak("برنامه پیامک پیدا نشد") }
    }

    private fun openDialer() {
        try { startActivity(Intent(Intent.ACTION_DIAL)); speak("صفحه تماس باز شد") }
        catch (_: Exception) { speak("برنامه تماس در دسترس نیست") }
    }

    private fun setTorch(enable: Boolean) {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 101); speak("برای چراغ‌قوه اجازه دوربین لازم است"); return
        }
        try {
            val id = cameraId ?: run { speak("چراغ‌قوه در این گوشی پیدا نشد"); return }
            val manager = getSystemService(CAMERA_SERVICE) as CameraManager
            manager.setTorchMode(id, enable); torchOn = enable
            speak(if (enable) "چراغ‌قوه روشن شد" else "چراغ‌قوه خاموش شد")
        } catch (_: Exception) { speak("تغییر وضعیت چراغ‌قوه ممکن نشد") }
    }

    private fun adjustVolume(up: Boolean) {
        val audio = getSystemService(AUDIO_SERVICE) as AudioManager
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC,
            if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
            AudioManager.FLAG_SHOW_UI)
        speak(if (up) "صدای رسانه بیشتر شد" else "صدای رسانه کمتر شد")
    }

    private fun openDisplaySettings() {
        try { startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)); speak("تنظیمات نمایشگر باز شد") }
        catch (_: Exception) { speak("تنظیمات نمایشگر در دسترس نیست") }
    }

    private fun launchNamedApp(command: String) {
        val candidates = mapOf(
            "واتساپ" to listOf("com.whatsapp"), "تلگرام" to listOf("org.telegram.messenger"),
            "اینستاگرام" to listOf("com.instagram.android"), "یوتیوب" to listOf("com.google.android.youtube"),
            "کروم" to listOf("com.android.chrome"), "گالری" to listOf("com.google.android.apps.photos", "com.sec.android.gallery3d"),
            "تنظیمات" to listOf("com.android.settings"), "پیامک" to listOf("com.google.android.apps.messaging", "com.android.mms")
        )
        val entry = candidates.entries.firstOrNull { command.contains(it.key) }
        if (entry == null) { speak("نام این برنامه را در فهرست فرمان‌های من ندارم") ; return }
        for (pkg in entry.value) {
            val launch = packageManager.getLaunchIntentForPackage(pkg)
            if (launch != null) { startActivity(launch); speak("برنامه ${entry.key} باز شد"); return }
        }
        speak("این برنامه نصب نیست یا قابل بازکردن نیست")
    }

    private fun speak(message: String) {
        status.text = message
        tts?.speak(message, TextToSpeech.QUEUE_FLUSH, null, "tamaha-${System.currentTimeMillis()}")
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 100 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) setupSpeech()
        if (requestCode == 101 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) setTorch(true)
    }

    override fun onDestroy() {
        listening = false
        speech?.destroy(); speech = null
        networkExecutor.shutdownNow()
        tts?.stop(); tts?.shutdown(); tts = null
        super.onDestroy()
    }
}
