package com.foodtrucktranslator.translate

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions

/**
 * Free, offline translation with Google ML Kit.
 * The language model (about 30 MB) downloads once, then works with no signal.
 *
 * [sourceLanguage] and [targetLanguage] are ML Kit codes such as
 * TranslateLanguage.SPANISH or TranslateLanguage.HAITIAN_CREOLE.
 */
class MlKitTranslator(
    private val sourceLanguage: String = TranslateLanguage.SPANISH,
    private val targetLanguage: String = TranslateLanguage.ENGLISH,
) : Translator {

    private val client = Translation.getClient(
        TranslatorOptions.Builder()
            .setSourceLanguage(sourceLanguage)
            .setTargetLanguage(targetLanguage)
            .build()
    )

    override val engineName: String = "Google ML Kit (offline)"

    override fun prepare(onResult: (error: String?) -> Unit) {
        client.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener { onResult(null) }
            .addOnFailureListener { e ->
                onResult("Couldn't download the translation pack. Connect to the internet once and try again. (${e.message})")
            }
    }

    override fun translate(text: String, onResult: (translation: String?, error: String?) -> Unit) {
        client.translate(text)
            .addOnSuccessListener { onResult(it, null) }
            .addOnFailureListener { e -> onResult(null, e.message ?: "Translation failed") }
    }

    override fun release() {
        client.close()
    }
}
