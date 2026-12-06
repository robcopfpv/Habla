package app.habla.speech

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import java.util.concurrent.Executor

/**
 * Asks Android (13+) to download the offline speech pack for a language into
 * "Speech Services by Google", the on-device recognizer many phones use.
 */
object OfflineSpeechPack {
    private const val TAG = "OfflineSpeechPack"

    fun download(context: Context, languageTag: String, onMessage: (String) -> Unit) {
        if (Build.VERSION.SDK_INT < 33) {
            onMessage("This needs Android 13 or newer. Instead, open the Google app > Settings > Voice > Offline speech recognition and add Spanish.")
            return
        }
        val main = Handler(Looper.getMainLooper())
        val available = try { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) } catch (_: Throwable) { false }
        if (!available) {
            onMessage("This phone has no on-device recognizer. Install or update \"Speech Services by Google\" from the Play Store, then try again.")
            return
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
        }
        val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
        var done = false
        fun finish(message: String) {
            if (done) return
            done = true
            Log.i(TAG, message)
            onMessage(message)
            main.postDelayed({ try { recognizer.destroy() } catch (_: Throwable) {} }, 2000)
        }
        main.postDelayed({ finish("The phone didn't answer. Try again in a minute.") }, 15000)

        recognizer.checkRecognitionSupport(intent, Executor { main.post(it) }, object : RecognitionSupportCallback {
            override fun onSupportResult(support: RecognitionSupport) {
                Log.i(TAG, "installed=${support.installedOnDeviceLanguages} pending=${support.pendingOnDeviceLanguages} supported=${support.supportedOnDeviceLanguages} online=${support.onlineLanguages}")
                val tag = languageTag.lowercase()
                fun List<String>.has() = any { it.lowercase().replace('_', '-') == tag }
                when {
                    support.installedOnDeviceLanguages.has() ->
                        finish("Offline $languageTag is already installed. Tap START.")
                    support.pendingOnDeviceLanguages.has() ->
                        finish("Offline $languageTag is downloading. Keep Wi-Fi on and try START in a few minutes.")
                    support.supportedOnDeviceLanguages.has() -> {
                        try {
                            recognizer.triggerModelDownload(intent)
                            finish("Downloading offline $languageTag (may take a few minutes on Wi-Fi). You may see a notification. Then tap START.")
                        } catch (e: Throwable) {
                            finish("Couldn't start the download: ${e.message}")
                        }
                    }
                    else -> {
                        val choices = support.supportedOnDeviceLanguages.filter { it.lowercase().startsWith("es") }
                        finish(
                            if (choices.isEmpty()) "This phone's offline recognizer has no Spanish pack."
                            else "Offline $languageTag isn't offered here. Available Spanish: ${choices.joinToString()}"
                        )
                    }
                }
            }

            override fun onError(error: Int) {
                finish("The phone couldn't check offline languages (error $error).")
            }
        })
    }
}
