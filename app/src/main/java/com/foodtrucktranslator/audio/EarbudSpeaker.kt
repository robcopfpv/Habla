package com.foodtrucktranslator.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger

/**
 * Speaks English translations using the phone's built-in text-to-speech.
 * Sound is played as media, so Android sends it to connected Bluetooth earbuds automatically.
 */
class EarbudSpeaker(context: Context, private val onSpeakingChanged: (speaking: Boolean) -> Unit) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    private val pending = AtomicInteger(0)
    private var ready = false
    private var counter = 0

    /** 1.0 is normal speed. */
    var speechRate: Float = 1.1f
        set(value) {
            field = value
            tts.setSpeechRate(value)
        }

    private val tts: TextToSpeech = TextToSpeech(appContext) { status ->
        if (status == TextToSpeech.SUCCESS) {
            ready = true
            tts.language = Locale.US
            tts.setSpeechRate(speechRate)
            tts.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
        }
    }

    init {
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) = finished()
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) = finished()
            override fun onError(utteranceId: String?, errorCode: Int) = finished()
            override fun onStop(utteranceId: String?, interrupted: Boolean) = finished()
        })
    }

    private fun finished() {
        if (pending.decrementAndGet() <= 0) {
            pending.set(0)
            main.post { onSpeakingChanged(false) }
        }
    }

    fun speak(text: String) {
        if (!ready || text.isBlank()) return
        if (pending.getAndIncrement() == 0) onSpeakingChanged(true)
        val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f) }
        // QUEUE_ADD: if two customers talk back to back, you hear both, in order.
        tts.speak(text, TextToSpeech.QUEUE_ADD, params, "utt-${counter++}")
    }

    fun stopSpeaking() {
        tts.stop()
        pending.set(0)
        onSpeakingChanged(false)
    }

    /** True when Bluetooth earbuds or a wired headset is connected. */
    fun headphonesConnected(): Boolean {
        val wanted = setOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            TYPE_BLE_HEADSET,
        )
        return audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in wanted }
    }

    fun release() {
        tts.stop()
        tts.shutdown()
    }

    companion object {
        /** AudioDeviceInfo.TYPE_BLE_HEADSET (Android 12+), e.g. newer Galaxy Buds. */
        private const val TYPE_BLE_HEADSET = 26
    }
}
