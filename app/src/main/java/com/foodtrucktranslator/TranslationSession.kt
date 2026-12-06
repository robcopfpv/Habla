package com.foodtrucktranslator

import android.content.Context
import com.foodtrucktranslator.audio.EarbudSpeaker
import com.foodtrucktranslator.speech.AndroidSpeechSource
import com.foodtrucktranslator.speech.SpeechSource
import com.foodtrucktranslator.translate.MlKitTranslator
import com.foodtrucktranslator.translate.Translator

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
        fun showError(message: String)
        fun onReady(speechEngine: String, translationEngine: String)
    }

    private val speechListener = object : SpeechSource.Listener {
        override fun onPartialText(text: String) = ui.showHearing(text)
        override fun onStatus(message: String) = ui.showStatus(message)
        override fun onError(message: String) = ui.showError(message)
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
                ui.showError(error)
                running = false
                return@prepare
            }
            ui.showStatus("Getting speech recognition ready…")
            speech.prepare {
                prepared = true
                ui.onReady(speech.engineName, translator.engineName)
                if (running) {
                    speech.start()
                }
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
        translator.translate(spanish) { english, error ->
            if (english != null) {
                ui.showTranslation(spanish, english)
                if (running) speaker.speak(english)
            } else {
                ui.showError("Couldn't translate: $error")
            }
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
