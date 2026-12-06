# Truck Translator

Hear your Spanish-speaking customers in English, live, through your Bluetooth earbuds.

The phone's microphone listens to the customer, the app turns their Spanish into English text, and a voice reads the English into your earbuds. Everything runs **on the phone, for free**, and keeps working with no signal once the language packs are downloaded.

> Status: early prototype, built for a food truck and tested on a Samsung Galaxy S20 (Android 13).

## Install it on your phone

1. On your Android phone, open this project's **Releases** page and tap **TruckTranslator.apk** under "Latest test build".
2. When the download finishes, tap it. If Android asks, allow your browser (or Files app) to **Install unknown apps**, then tap **Install**.
3. Open **Truck Translator**. On the first START it asks for the microphone; tap **While using the app**.
4. The first START needs internet (Wi-Fi is best). It downloads the free Spanish translation pack (about 30 MB) and, on Android 13, the offline Spanish speech pack.

Each new test build installs over the old one, so you don't have to uninstall first.

## Use it

1. Connect your Bluetooth earbuds and tap **Test earbuds**. You should hear a short sentence.
2. Tap **START** and hold the phone with the microphone toward the customer.
3. The screen shows what it's hearing in Spanish, then the English translation in bold, and you hear the English in your earbuds.
4. Tap **STOP** when you're done. The screen stays on while it's listening.

Tips
- Pick your customers' accent at the bottom: "US / Central America" (es-US) or "Mexico" (es-MX).
- Drag **Voice speed** to make the English voice faster or slower.
- Without earbuds, the English plays from the phone speaker and the app pauses listening while it talks, so it doesn't translate itself.

### Make it work fully offline (recommended)

Samsung phones may use Samsung's recognizer, which needs signal. To use Google's offline one:

1. Make sure the **Google** app is installed and updated from the Play Store.
2. In the Google app: tap your profile picture → **Settings** → **Voice** → **Offline speech recognition** → **All** → download **Español (Estados Unidos)**.
The app picks Google's recognizer by itself when it's installed. The bottom line of the app shows which speech engine it's using.

## How it works

| Step | Free engine used now | File |
|---|---|---|
| Hear Spanish | Android `SpeechRecognizer` (Google on-device when available) | `speech/AndroidSpeechSource.kt` |
| Translate | Google ML Kit on-device translation | `translate/MlKitTranslator.kt` |
| Speak English | Android text-to-speech, played as media so it goes to the earbuds | `audio/EarbudSpeaker.kt` |

`TranslationSession.kt` connects the three. Each step sits behind a small interface (`SpeechSource`, `Translator`), so a paid cloud engine such as Soniox, or Haitian Creole support, can be added later without rewriting the app.

## Known limits of the prototype

- Android's free recognizer works one sentence at a time, so you get each translation right after the customer pauses, not word by word.
- It translates whatever Spanish it hears, including other people nearby. It doesn't yet tell your voice apart from the customer's.
- Phone calls are not supported yet. Android doesn't let apps hear the other side of a call; speakerphone is the likely workaround.
- Accuracy with strong accents and truck noise still needs field testing.

## Build it yourself

Every push to `main` is built by GitHub Actions (see `.github/workflows/build.yml`) and published on the Releases page.

Locally, with Android Studio or the Android SDK installed:

```
./gradlew assembleDebug
```

The APK is at `app/build/outputs/apk/debug/app-debug.apk`.

`keystore/test-debug.keystore` is a public test key (password `android`) so test builds install over each other. It is not used for the Play Store.

## License

Apache License 2.0. See [LICENSE](LICENSE). ML Kit is provided by Google under the [ML Kit terms](https://developers.google.com/ml-kit/terms).
