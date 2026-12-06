package app.habla

import android.content.Context
import app.habla.audio.EarbudSpeaker
import app.habla.speech.AndroidSpeechSource
import app.habla.speech.SpeechSource
import app.habla.translate.MlKitTranslator
import app.habla.translate.Translator

/**
 * Wires the three steps together: hear Spanish -> translate -> speak English into the earbuds.
 * To try a different engine later, change only the two lines that create [speech] and [translator].
 */
class TranslationSession(
    context: Context,
    languageTag: String,
    private val ui: Ui,
) {
    interface Ui {
        fun showStatus(message: String)
        fun showHearing(text: String)
        fun showTranslation(original: String, english: String)
        fun showError(message: String, details: String? = null)
        fun onReady(speechEngine: String, translationEngine: String)
    }

    private val speechListener = object : SpeechSource.Listener {
        override fun onPartialText(text: String) = ui.showHearing(text)
        override fun onStatus(message: String) = ui.showStatus(message)
        override fun onEngineChanged(name: String) = ui.onReady(name, translator.engineName)
        override fun onError(message: String, details: String?) {
            running = false
            ui.showError(message, details)
        }
        override fun onFinalText(text: String) {
            ui.showHearing("")
            translateAndSpeak(text)
        }
    }

    private val speech: SpeechSource = AndroidSpeechSource(context, languageTag, speechListener)
    private val translator: Translator = MlKitTranslator()
    val speaker = EarbudSpeaker(context) { speaking -> onSpeakingChanged(speaking) }

    var running = false
        private set
    private var prepared = false

    fun start() {
        try {
            startUnsafe()
        } catch (e: Throwable) {
            fail("starting", e)
        }
    }

    private fun fail(where: String, e: Throwable) {
        running = false
        try { speech.stop() } catch (_: Throwable) {}
        ui.showError("Something went wrong while $where (${e.javaClass.simpleName}). Tap \"Copy error report\" and send it to Claude.", CrashLog.describe(e, where))
    }

    private fun startUnsafe() {
        running = true
        if (prepared) {
            speech.start()
            ui.showStatus("Listening…")
            return
        }
        ui.showStatus("Getting the Spanish translation pack ready (first time only, needs internet)…")
        translator.prepare { error ->
            if (!running) return@prepare
            if (error != null) {
                running = false
                ui.showError(error)
                return@prepare
            }
            ui.showStatus("Getting speech recognition ready…")
            try {
                speech.prepare {
                    try {
                        prepared = true
                        ui.onReady(speech.engineName, translator.engineName)
                        if (running) speech.start()
                    } catch (e: Throwable) {
                        fail("starting the microphone", e)
                    }
                }
            } catch (e: Throwable) {
                fail("setting up speech recognition", e)
            }
        }
    }

    fun stop() {
        running = false
        speech.stop()
        speaker.stopSpeaking()
        ui.showHearing("")
        ui.showStatus("Stopped")
    }

    private fun translateAndSpeak(spanish: String) {
        try {
            translator.translate(spanish) { english, error ->
                if (english != null) {
                    ui.showTranslation(spanish, english)
                    if (running) {
                        try { speaker.speak(english) } catch (e: Throwable) { fail("speaking the translation", e) }
                    }
                } else {
                    ui.showStatus("Couldn't translate: $error")
                }
            }
        } catch (e: Throwable) {
            fail("translating", e)
        }
    }

    /**
     * With earbuds in, the phone mic can't hear the translation, so we keep listening.
     * Without earbuds the translation comes out of the phone speaker, so we pause listening
     * while it talks; otherwise the app would try to translate its own voice.
     */
    private fun onSpeakingChanged(speaking: Boolean) {
        if (!running) return
        if (speaking) {
            if (!speaker.headphonesConnected()) speech.pause()
        } else {
            speech.resume() // does nothing if we weren't paused
        }
    }

    fun release() {
        running = false
        speech.release()
        translator.release()
        speaker.release()
    }
}
