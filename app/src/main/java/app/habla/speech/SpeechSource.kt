package app.habla.speech

/**
 * Turns what a customer says into text.
 *
 * The prototype uses Android's own speech recognizer (on-device when the phone supports it).
 * A paid cloud engine such as Soniox can be added later by writing another class
 * that implements this interface.
 */
interface SpeechSource {

    interface Listener {
        /** Words heard so far in the current sentence. They may still change. */
        fun onPartialText(text: String)

        /** A finished sentence, ready to translate. */
        fun onFinalText(text: String)

        /** Short status for the screen, such as "Listening" or "Downloading Spanish speech pack". */
        fun onStatus(message: String)

        /** The recognizer setup in use changed (for the info line at the bottom of the screen). */
        fun onEngineChanged(name: String) {}

        /** Something went wrong that the person needs to know about. */
        fun onError(message: String, details: String? = null)
    }

    /** Human-readable name of the engine actually in use, for the screen. */
    val engineName: String

    /** Gets models ready (may download once), then calls [onReady]. */
    fun prepare(onReady: () -> Unit)

    fun start()

    /** Stop listening for a moment without tearing everything down. */
    fun pause()

    fun resume()

    fun stop()

    fun release()
}
