package app.habla

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView

/**
 * One screen: a big Start/Stop button, what the app is hearing, and the translations so far.
 * The layout is built in code to keep the project small and easy to follow.
 */
class MainActivity : Activity(), TranslationSession.Ui {

    private data class Accent(val label: String, val tag: String)

    private val accents = listOf(
        Accent("Spanish: US / Central America", "es-US"),
        Accent("Spanish: Mexico", "es-MX"),
    )

    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private var session: TranslationSession? = null
    private val history = ArrayDeque<Pair<String, String>>()

    private lateinit var startButton: Button
    private lateinit var statusText: TextView
    private lateinit var earbudsText: TextView
    private lateinit var engineText: TextView
    private lateinit var hearingText: TextView
    private lateinit var historyText: TextView
    private lateinit var copyReportButton: Button
    private val buttonShape = GradientDrawable()
    private var errorReport: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.install(this)
        BuildConfigInfo.versionName = try {
            packageManager.getPackageInfo(packageName, 0).versionName ?: "?"
        } catch (_: Throwable) { "?" }
        setContentView(buildLayout())
        CrashLog.takeLast(this)?.let { report ->
            showError("Habla closed unexpectedly last time. Tap \"Copy error report\" and send it to Claude so it can be fixed.", report)
        }
        try {
            newSession()
        } catch (e: Throwable) {
            showError("Habla couldn't start (${e.javaClass.simpleName}).", CrashLog.describe(e, "creating session"))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshEarbuds()
    }

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }

    // ------------------------------------------------------------------ actions

    private fun newSession() {
        session?.release()
        val tag = prefs.getString(KEY_ACCENT, accents[0].tag) ?: accents[0].tag
        session = TranslationSession(this, tag, this).also {
            it.speaker.speechRate = prefs.getFloat(KEY_RATE, 1.1f)
        }
        engineText.text = ""
    }

    private fun toggle() {
        val s = session ?: return
        if (s.running) {
            s.stop()
            setRunningUi(false)
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            return
        }
        refreshEarbuds()
        hideReport()
        setRunningUi(true)
        s.start()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) toggle()
            else showError("The app needs the microphone to hear customers. Tap Start again to allow it.", null)
        }
    }

    private fun setRunningUi(running: Boolean) {
        startButton.text = if (running) "STOP" else "START"
        buttonShape.setColor(if (running) RED else GREEN)
        if (running) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun refreshEarbuds() {
        val connected = session?.speaker?.headphonesConnected() == true
        earbudsText.text = if (connected) "🎧 Earbuds connected" else "🔈 No earbuds: translations will play from the phone speaker"
        earbudsText.setTextColor(if (connected) GREEN else AMBER)
    }

    // ----------------------------------------------------------- session -> UI

    override fun showStatus(message: String) = runOnUiThread { statusText.text = message }

    override fun showHearing(text: String) = runOnUiThread {
        hearingText.text = if (text.isBlank()) "" else "Hearing: $text"
    }

    override fun showTranslation(original: String, english: String) = runOnUiThread {
        history.addFirst(original to english)
        while (history.size > 40) history.removeLast()
        renderHistory()
    }

    override fun showError(message: String, details: String?) = runOnUiThread {
        statusText.text = "⚠ $message"
        if (session?.running != true) setRunningUi(false)
        if (details != null) {
            errorReport = details
            copyReportButton.visibility = View.VISIBLE
        }
    }

    private fun hideReport() {
        errorReport = null
        copyReportButton.visibility = View.GONE
    }

    private fun copyReport() {
        val report = errorReport ?: return
        val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Habla error report", report))
        android.widget.Toast.makeText(this, "Error report copied. Paste it into your chat with Claude.", android.widget.Toast.LENGTH_LONG).show()
    }

    override fun onReady(speechEngine: String, translationEngine: String) = runOnUiThread {
        engineText.text = "Speech: $speechEngine · Translation: $translationEngine"
    }

    private fun renderHistory() {
        val sb = SpannableStringBuilder()
        for ((es, en) in history) {
            val enStart = sb.length
            sb.append(en).append('\n')
            sb.setSpan(StyleSpan(Typeface.BOLD), enStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            sb.setSpan(RelativeSizeSpan(1.15f), enStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            val esStart = sb.length
            sb.append(es).append("\n\n")
            sb.setSpan(ForegroundColorSpan(GREY), esStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        historyText.text = sb
    }

    // ------------------------------------------------------------------- layout

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun buildLayout(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(16))
            setBackgroundColor(Color.parseColor("#121212"))
        }

        root.addView(TextView(this).apply {
            text = "Spanish → English"
            textSize = 22f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })

        earbudsText = TextView(this).apply { textSize = 15f; setPadding(0, dp(6), 0, 0) }
        root.addView(earbudsText)

        startButton = Button(this).apply {
            text = "START"
            textSize = 30f
            setTextColor(Color.WHITE)
            background = buttonShape.apply { cornerRadius = dp(20).toFloat(); setColor(GREEN) }
            setOnClickListener { toggle() }
        }
        root.addView(startButton, LinearLayout.LayoutParams(MATCH_PARENT, dp(120)).apply { topMargin = dp(14) })

        statusText = TextView(this).apply {
            textSize = 15f
            setTextColor(Color.LTGRAY)
            text = "Put your earbuds in, then tap START."
            setPadding(0, dp(10), 0, 0)
        }
        root.addView(statusText)

        copyReportButton = Button(this).apply {
            text = "Copy error report"
            visibility = View.GONE
            setOnClickListener { copyReport() }
        }
        root.addView(copyReportButton, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        hearingText = TextView(this).apply {
            textSize = 17f
            setTextColor(Color.parseColor("#80CBC4"))
            setTypeface(typeface, Typeface.ITALIC)
            setPadding(0, dp(8), 0, dp(8))
        }
        root.addView(hearingText)

        historyText = TextView(this).apply {
            textSize = 18f
            setTextColor(Color.WHITE)
            setTextIsSelectable(true)
        }
        root.addView(ScrollView(this).apply { addView(historyText) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        root.addView(buildSettings())

        engineText = TextView(this).apply { textSize = 11f; setTextColor(GREY); setPadding(0, dp(6), 0, 0) }
        root.addView(engineText)
        return root
    }

    private fun buildSettings(): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, 0) }

        // Accent picker
        val spinner = Spinner(this)
        // Explicit text colors: the default spinner text is dark and disappears on this dark screen.
        spinner.adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, accents.map { it.label }) {
            override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View =
                (super.getView(position, convertView, parent) as TextView).apply {
                    setTextColor(Color.WHITE)
                    textSize = 16f
                }

            override fun getDropDownView(position: Int, convertView: View?, parent: android.view.ViewGroup): View =
                (super.getDropDownView(position, convertView, parent) as TextView).apply {
                    setTextColor(Color.WHITE)
                    setBackgroundColor(Color.parseColor("#2A2A2A"))
                    textSize = 18f
                    setPadding(dp(16), dp(14), dp(16), dp(14))
                }
        }
        val saved = prefs.getString(KEY_ACCENT, accents[0].tag)
        spinner.setSelection(accents.indexOfFirst { it.tag == saved }.coerceAtLeast(0), false)
        spinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val tag = accents[position].tag
                if (tag == prefs.getString(KEY_ACCENT, accents[0].tag)) return
                prefs.edit().putString(KEY_ACCENT, tag).apply()
                val wasRunning = session?.running == true
                newSession()
                setRunningUi(false)
                statusText.text = "Switched to ${accents[position].label}." + if (wasRunning) " Tap START." else ""
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        box.addView(spinner)

        // Voice speed
        val rateLabel = TextView(this).apply { textSize = 14f; setTextColor(Color.LTGRAY) }
        fun showRate(r: Float) { rateLabel.text = "Voice speed: ${"%.1f".format(r)}×" }
        val initialRate = prefs.getFloat(KEY_RATE, 1.1f)
        showRate(initialRate)
        val seek = SeekBar(this).apply {
            max = 15 // 0.5x .. 2.0x in 0.1 steps
            progress = ((initialRate - 0.5f) * 10).toInt()
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val r = 0.5f + p / 10f
                    showRate(r)
                    session?.speaker?.speechRate = r
                    prefs.edit().putFloat(KEY_RATE, r).apply()
                }

                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        val rateRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(rateLabel, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(seek, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        }
        box.addView(rateRow)

        box.addView(Button(this).apply {
            text = "Download offline Spanish"
            setOnClickListener {
                statusText.text = "Checking offline Spanish…"
                val tag = prefs.getString(KEY_ACCENT, accents[0].tag) ?: accents[0].tag
                try {
                    app.habla.speech.OfflineSpeechPack.download(this@MainActivity, tag) { msg -> showStatus(msg) }
                } catch (e: Throwable) {
                    showError("Couldn't check offline Spanish (${e.javaClass.simpleName}).", CrashLog.describe(e, "offline pack download"))
                }
            }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        box.addView(Button(this).apply {
            text = "Test earbuds"
            setOnClickListener {
                refreshEarbuds()
                session?.speaker?.speak("If you can hear this in your earbuds, you're all set.")
            }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        return box
    }

    companion object {
        private const val REQ_MIC = 1
        private const val KEY_ACCENT = "accent"
        private const val KEY_RATE = "rate"
        private val GREEN = Color.parseColor("#2E7D32")
        private val RED = Color.parseColor("#C62828")
        private val AMBER = Color.parseColor("#FFB300")
        private val GREY = Color.parseColor("#9E9E9E")
    }
}
