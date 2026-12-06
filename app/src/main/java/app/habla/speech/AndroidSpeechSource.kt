package app.habla.speech

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/**
 * Free speech recognition using the recognizers already on the phone.
 *
 * Phones differ a lot (Samsung ships its own recognizer, the Google app may or may not have
 * the offline Spanish pack), so this class tries several setups in order and keeps the first
 * one that accepts Spanish:
 *
 *  1. Google's recognizer, offline if the Spanish pack is installed
 *  2. Google's recognizer, online
 *  3. The phone's default recognizer (on Samsung, usually Samsung's own)
 *  4. The same again with other Spanish variants (Mexico, Spain, plain "es")
 *
 * Android's recognizer listens one sentence at a time, so this class restarts it
 * after every sentence to keep listening continuously.
 */
class AndroidSpeechSource(
    private val context: Context,
    /** Preferred BCP-47 language tag, for example "es-US" or "es-MX". */
    private val languageTag: String,
    private val listener: SpeechSource.Listener,
) : SpeechSource {

    private data class Setup(val service: ComponentName?, val serviceLabel: String, val offline: Boolean, val tag: String) {
        val description: String
            get() = "$serviceLabel, $tag, " + if (offline) "offline" else "online"
    }

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var setups: List<Setup> = emptyList()
    private var setupIndex = 0
    private var running = false
    private var paused = false
    private var consecutiveErrors = 0
    private var heardSomething = false
    private var recognizersFound = ""
    private val attemptLog = mutableListOf<String>()

    override val engineName: String
        get() = setups.getOrNull(setupIndex)?.description ?: "Android speech recognizer"

    private val listenRunnable = Runnable { listenNow() }

    // ---------------------------------------------------------------- setup

    override fun prepare(onReady: () -> Unit) {
        setups = buildSetups()
        setupIndex = 0
        if (setups.isEmpty()) {
            listener.onError("This phone has no speech recognizer. Install or update the Google app from the Play Store.", null)
            return
        }
        createRecognizer()
        onReady()
    }

    private fun buildSetups(): List<Setup> {
        val services = try {
            context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        } catch (e: Throwable) {
            emptyList()
        }
        // Every Google recognizer on the phone, the Google app first (it can work online).
        val googles = services.filter { it.serviceInfo.packageName.startsWith("com.google.") }
            .sortedBy { if (it.serviceInfo.packageName == GOOGLE_APP) 0 else 1 }
            .map { ComponentName(it.serviceInfo.packageName, it.serviceInfo.name) to labelFor(it.serviceInfo.packageName) }
        val hasDefault = SpeechRecognizer.isRecognitionAvailable(context)
        recognizersFound = services.joinToString { it.serviceInfo.packageName } + " (default available: $hasDefault)"
        Log.i(TAG, "recognizers found: $recognizersFound")

        val tags = (listOf(languageTag) + listOf("es-US", "es-MX", "es-419", "es-ES", "es")).distinct()
        val list = mutableListOf<Setup>()
        for ((i, tag) in tags.withIndex()) {
            for ((component, label) in googles) {
                if (i == 0) list += Setup(component, label, offline = true, tag = tag)
                list += Setup(component, label, offline = false, tag = tag)
            }
            if (hasDefault) list += Setup(null, "phone's default", offline = false, tag = tag)
        }
        return list
    }

    private fun labelFor(pkg: String) = when (pkg) {
        GOOGLE_APP -> "Google app"
        "com.google.android.tts" -> "Speech Services by Google"
        "com.google.android.as" -> "Android System Intelligence"
        else -> pkg
    }

    private fun createRecognizer() {
        try { recognizer?.destroy() } catch (_: Throwable) {}
        val setup = setups[setupIndex]
        recognizer = try {
            if (setup.service != null) SpeechRecognizer.createSpeechRecognizer(context, setup.service)
            else SpeechRecognizer.createSpeechRecognizer(context)
        } catch (e: Throwable) {
            Log.w(TAG, "couldn't create ${setup.description}", e)
            SpeechRecognizer.createSpeechRecognizer(context)
        }
        recognizer?.setRecognitionListener(recognitionListener)
        Log.i(TAG, "using ${setup.description}")
    }

    private fun buildIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        val setup = setups[setupIndex]
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, setup.tag)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        // Only send this when we want offline; some recognizers treat its mere presence as "offline only".
        if (setup.offline) putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        // Finish a sentence after a short pause so the translation arrives sooner.
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 700L)
    }

    /** Move on to the next setup. Returns false when there are none left. */
    private fun tryNextSetup(reason: String): Boolean {
        Log.i(TAG, "${setups[setupIndex].description} failed: $reason")
        attemptLog += "${setups[setupIndex].description}: $reason"
        if (setupIndex + 1 >= setups.size) return false
        setupIndex++
        consecutiveErrors = 0
        createRecognizer()
        listener.onStatus("Trying ${setups[setupIndex].description}…")
        listener.onEngineChanged(engineName)
        scheduleListen(200)
        return true
    }

    // ------------------------------------------------------------- control

    override fun start() {
        running = true
        paused = false
        consecutiveErrors = 0
        scheduleListen(0)
    }

    override fun pause() {
        if (!running) return
        paused = true
        main.removeCallbacks(listenRunnable)
        try { recognizer?.cancel() } catch (_: Throwable) {}
    }

    override fun resume() {
        if (!running || !paused) return
        paused = false
        scheduleListen(150)
    }

    override fun stop() {
        running = false
        paused = false
        main.removeCallbacks(listenRunnable)
        try { recognizer?.cancel() } catch (_: Throwable) {}
    }

    override fun release() {
        stop()
        try { recognizer?.destroy() } catch (_: Throwable) {}
        recognizer = null
    }

    private fun scheduleListen(delayMs: Long) {
        main.removeCallbacks(listenRunnable)
        main.postDelayed(listenRunnable, delayMs)
    }

    private fun listenNow() {
        if (!running || paused) return
        try {
            recognizer?.startListening(buildIntent())
        } catch (e: Throwable) {
            Log.w(TAG, "startListening failed", e)
            if (!tryNextSetup("${e.javaClass.simpleName}: ${e.message}")) {
                giveUp()
            }
        }
    }

    private fun giveUp() {
        running = false
        listener.onError(
            "None of this phone's speech recognizers would accept Spanish. " +
                "Open the Play Store and update the \"Google\" app, then try again. " +
                "To work offline, also download Spanish in the Google app: Settings > Voice > Offline speech recognition.",
            "Recognizers on phone: $recognizersFound\nTried:\n" + attemptLog.joinToString("\n") +
                "\n" + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + ", Android " + android.os.Build.VERSION.RELEASE
        )
    }

    // ------------------------------------------------------------ callbacks

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (running && !paused) listener.onStatus("Listening…")
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            val text = firstResult(partialResults)
            if (!text.isNullOrBlank()) {
                heardSomething = true
                listener.onPartialText(text)
            }
        }

        override fun onResults(results: Bundle?) {
            consecutiveErrors = 0
            val text = firstResult(results)
            if (!text.isNullOrBlank()) {
                heardSomething = true
                listener.onFinalText(text.trim())
            }
            scheduleListen(0)
        }

        override fun onError(error: Int) {
            if (!running || paused) return
            Log.d(TAG, "recognizer error $error (${setups.getOrNull(setupIndex)?.description})")
            when (error) {
                // Nobody spoke, or nothing understandable: just listen again.
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    consecutiveErrors = 0
                    scheduleListen(0)
                }

                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    running = false
                    listener.onError("The app needs microphone permission.", null)
                }

                // This recognizer can't do this language (or its offline pack is missing): try the next setup.
                ERROR_LANGUAGE_NOT_SUPPORTED, ERROR_LANGUAGE_UNAVAILABLE -> {
                    if (!tryNextSetup("language error $error")) giveUp()
                }

                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                SpeechRecognizer.ERROR_SERVER -> {
                    listener.onStatus("No signal, retrying…")
                    retryWithBackoff()
                }

                else -> {
                    // Busy, client error, etc. A fresh recognizer usually fixes it,
                    // but if this setup never worked at all, move on to the next one.
                    consecutiveErrors++
                    if (!heardSomething && consecutiveErrors >= 4) {
                        if (!tryNextSetup("error $error repeated")) giveUp()
                    } else {
                        createRecognizer()
                        scheduleListen((250L * consecutiveErrors).coerceAtMost(3000L))
                    }
                }
            }
        }
    }

    private fun retryWithBackoff() {
        consecutiveErrors++
        scheduleListen((250L * consecutiveErrors).coerceAtMost(3000L))
    }

    private fun firstResult(bundle: Bundle?): String? =
        bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    companion object {
        private const val TAG = "AndroidSpeechSource"
        private const val GOOGLE_APP = "com.google.android.googlequicksearchbox"

        // Values of SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED / ERROR_LANGUAGE_UNAVAILABLE (API 31+).
        private const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        private const val ERROR_LANGUAGE_UNAVAILABLE = 13
    }
}
