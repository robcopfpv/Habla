package com.foodtrucktranslator.speech

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import java.util.concurrent.Executor

/**
 * Free speech recognition using the recognizer built into Android.
 *
 * On Android 12+ phones (the Galaxy S20 runs Android 13) it first tries Google's
 * on-device recognizer, which works with no internet once the Spanish speech pack
 * is downloaded. If that isn't available it uses the phone's regular recognizer and
 * asks it to stay offline when it can.
 *
 * Android's recognizer listens one sentence at a time, so this class restarts it
 * after every sentence to keep listening continuously.
 */
class AndroidSpeechSource(
    private val context: Context,
    /** BCP-47 language tag, for example "es-US" or "es-MX". */
    private val languageTag: String,
    private val listener: SpeechSource.Listener,
) : SpeechSource {

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var useOnDevice = false
    private var running = false
    private var paused = false
    private var consecutiveErrors = 0

    override var engineName: String = "Android speech recognizer"
        private set

    private val listenRunnable = Runnable { listenNow() }

    // ---------------------------------------------------------------- setup

    override fun prepare(onReady: () -> Unit) {
        if (!SpeechRecognizer.isRecognitionAvailable(context) && !onDeviceAvailable()) {
            listener.onError("This phone has no speech recognizer. Install or update the Google app from the Play Store.")
            return
        }
        if (Build.VERSION.SDK_INT >= 33 && onDeviceAvailable()) {
            checkOnDeviceLanguage(onReady)
        } else {
            useOnDevice = onDeviceAvailable()
            createRecognizer()
            onReady()
        }
    }

    private fun onDeviceAvailable(): Boolean =
        Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)

    /** Android 13+: see if the Spanish on-device pack is installed, and start its download if not. */
    private fun checkOnDeviceLanguage(onReady: () -> Unit) {
        if (Build.VERSION.SDK_INT < 33) return
        val probe = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        var answered = false
        val finish = { onDevice: Boolean ->
            if (!answered) {
                answered = true
                probe.destroy()
                useOnDevice = onDevice
                createRecognizer()
                onReady()
            }
        }
        // If the check never answers, carry on with the regular recognizer.
        main.postDelayed({ finish(false) }, 4000)

        probe.checkRecognitionSupport(buildIntent(), Executor { main.post(it) }, object : RecognitionSupportCallback {
            override fun onSupportResult(support: RecognitionSupport) {
                when {
                    matches(support.installedOnDeviceLanguages) -> finish(true)
                    matches(support.pendingOnDeviceLanguages) -> {
                        listener.onStatus("Spanish speech pack is still downloading. Using the regular recognizer for now.")
                        finish(false)
                    }
                    matches(support.supportedOnDeviceLanguages) -> {
                        try {
                            probe.triggerModelDownload(buildIntent())
                            listener.onStatus("Downloading the offline Spanish speech pack. Using the regular recognizer until it's done.")
                        } catch (e: Exception) {
                            Log.w(TAG, "triggerModelDownload failed", e)
                        }
                        finish(false)
                    }
                    else -> finish(false)
                }
            }

            override fun onError(error: Int) {
                Log.w(TAG, "checkRecognitionSupport error $error")
                finish(false)
            }
        })
    }

    private fun matches(languages: List<String>): Boolean {
        val wanted = languageTag.lowercase()
        return languages.any { it.lowercase().replace('_', '-') == wanted }
    }

    private fun createRecognizer() {
        recognizer?.destroy()
        recognizer = if (useOnDevice && Build.VERSION.SDK_INT >= 31) {
            engineName = "Google on-device (offline)"
            SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        } else {
            val google = findGoogleRecognizer()
            engineName = if (google != null) "Google recognizer (prefers offline)" else "Phone's default recognizer"
            if (google != null) SpeechRecognizer.createSpeechRecognizer(context, google)
            else SpeechRecognizer.createSpeechRecognizer(context)
        }
        recognizer?.setRecognitionListener(recognitionListener)
    }

    /** Samsung phones often default to Samsung's recognizer; Google's handles Latin American Spanish better. */
    private fun findGoogleRecognizer(): ComponentName? {
        val services = context.packageManager.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0)
        val google = services.firstOrNull { it.serviceInfo.packageName == "com.google.android.googlequicksearchbox" }
            ?: services.firstOrNull { it.serviceInfo.packageName.startsWith("com.google.") }
        return google?.serviceInfo?.let { ComponentName(it.packageName, it.name) }
    }

    private fun buildIntent(): Intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, languageTag)
        putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        // Finish a sentence after a short pause so the translation arrives sooner.
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 900L)
        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 700L)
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
        recognizer?.cancel()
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
        recognizer?.cancel()
    }

    override fun release() {
        stop()
        recognizer?.destroy()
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
        } catch (e: Exception) {
            Log.w(TAG, "startListening failed", e)
            createRecognizer()
            scheduleListen(500)
        }
    }

    // ------------------------------------------------------------ callbacks

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            listener.onStatus("Listening…")
        }

        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            val text = firstResult(partialResults)
            if (!text.isNullOrBlank()) listener.onPartialText(text)
        }

        override fun onResults(results: Bundle?) {
            consecutiveErrors = 0
            val text = firstResult(results)
            if (!text.isNullOrBlank()) listener.onFinalText(text.trim())
            scheduleListen(0)
        }

        override fun onError(error: Int) {
            if (!running || paused) return
            Log.d(TAG, "recognizer error $error")
            when (error) {
                // Nobody spoke, or nothing understandable: just listen again.
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> scheduleListen(0)

                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    listener.onError("The app needs microphone permission.")
                    running = false
                }

                ERROR_LANGUAGE_NOT_SUPPORTED, ERROR_LANGUAGE_UNAVAILABLE -> {
                    if (useOnDevice) {
                        listener.onStatus("Offline Spanish isn't ready yet. Switching to the regular recognizer.")
                        useOnDevice = false
                        createRecognizer()
                        scheduleListen(300)
                    } else {
                        listener.onError("This phone's recognizer doesn't support $languageTag. Open the Google app > Settings > Voice > Offline speech recognition and add Spanish (US).")
                        running = false
                    }
                }

                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                SpeechRecognizer.ERROR_SERVER -> {
                    listener.onStatus("No signal, retrying… (download Spanish for offline use to avoid this)")
                    retryWithBackoff()
                }

                else -> {
                    // Busy, client error, etc. A fresh recognizer usually fixes it.
                    createRecognizer()
                    retryWithBackoff()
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

        // Values of SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED / ERROR_LANGUAGE_UNAVAILABLE (API 31+).
        private const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
        private const val ERROR_LANGUAGE_UNAVAILABLE = 13
    }
}
