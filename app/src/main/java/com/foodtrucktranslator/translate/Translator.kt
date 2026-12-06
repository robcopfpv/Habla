package com.foodtrucktranslator.translate

/**
 * Translates text from the customer's language into English.
 * Swap in another implementation (for example a cloud service) without touching the rest of the app.
 */
interface Translator {
    val engineName: String

    /** Gets the translation model ready (may download once). */
    fun prepare(onResult: (error: String?) -> Unit)

    fun translate(text: String, onResult: (translation: String?, error: String?) -> Unit)

    fun release()
}
