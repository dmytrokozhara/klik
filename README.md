# Klik — Android keyboard with built-in AI

An Android keyboard with on-device AI: offline voice typing, translation and typo fixing, all on the phone, in the languages you choose. Otherwise it types exactly what you press.

No word suggestions. No autocorrect. No ads, no accounts, no Klik server.

**[Download the latest APK](https://github.com/dmytrokozhara/klik/releases/latest/download/klik.apk)** · Android 13 or newer, 64-bit ARM phones. Built and tuned on a Google Pixel 11 Pro.

## What it does

- **Keys type what they say.** Nothing is changed behind your back. Long-press for digits and extra characters; double-tap Shift for Caps Lock; long-press the space bar to switch language.
- **Voice typing, offline.** Choose the language you speak, tap the mic and talk for as long as you like: the text appears in the field as you speak.
- **Dictate in one language, get another.** Choose the language to translate into; hold the mic until it buzzes twice. Translated offline on the phone when you finish: instantly by Google's offline translator, or more precisely by Gemma if you choose.
- **✦ Fix.** Fixes the selection or the whole field instantly: dictionaries find typos (they know which keys are neighbours and which words are common). **Deeper** asks Gemma to check the meaning too. You see every change and accept or close.
- **Light.** The big AI model is loaded only when you ask for it and let go a minute later; the rest of the time Klik uses about as much memory as any keyboard.
- **Clipboard that remembers.** 3 pinned items, Saved items with names, the last 30 copies including pictures, and new screenshots if you allow it. What you just copied shows up as a one-tap chip. Anything an app marks as sensitive (passwords) is never stored.
- **Emoji** in Google's order, with recents that stay put while you tap.
- **Reply in WhatsApp.** Copy a message and tap **Reply** on its chip: say or type what you want to answer (or tap Agree, Decline, Ask back, Thank), and Gemma writes the reply in the chat's language, on the phone. You see it translated back into your language, can make it shorter, warmer or more formal, and insert it yourself. Nothing is sent by Klik.
- **Stickers.** Switch between emoji and stickers at the bottom of the emoji page. Packs have their own tabs: hold one and drag it to reorder. Make your own packs from pictures on the phone. Comes with 16 ironic Ukrainian stickers drawn like enamel pin badges. Sent as real stickers in WhatsApp, as pictures elsewhere.
- **Looks like Android.** Material You colours, Google Sans, crisp Pixel haptics, light and dark.

## Languages

| | Languages | How |
|---|---|---|
| Voice, fast | 25 European languages: Bulgarian, Croatian, Czech, Danish, Dutch, English, Estonian, Finnish, French, German, Greek, Hungarian, Italian, Latvian, Lithuanian, Maltese, Polish, Portuguese, Romanian, Russian, Slovak, Slovenian, Spanish, Swedish, Ukrainian | NVIDIA Parakeet on the phone, about 25 times faster than real time |
| Voice, other | Arabic, Belarusian, Catalan, Chinese, Georgian, Hebrew, Hindi, Indonesian, Japanese, Kazakh, Korean, Norwegian, Persian, Serbian, Thai, Turkish, Vietnamese | Whisper on the phone, about real time |
| Translation | 59 languages offline (Google ML Kit); any of the above with Gemma | on the phone |
| ✦ Fix dictionaries | most of the above (not Chinese, Japanese, Thai, Finnish, Maltese, Georgian, Kazakh) | Hunspell; Ukrainian and English included, others download once |
| Keyboard layouts | Ukrainian, English, German, French, Spanish, Polish, Italian, Portuguese | add more as JSON, see below |

Klik doesn't guess the language: you choose it, so recognition and translation never mix it up.

## Install

1. On your phone, download [klik.apk](https://github.com/dmytrokozhara/klik/releases/latest/download/klik.apk) and open it. Allow your browser to install apps if Android asks.
2. Open **Klik** and follow the setup: turn the keyboard on and choose it.
3. **Voice input:** allow the microphone, choose **I speak** and **Translate into**, and download the speech model it shows (Parakeet 670 MB, or Whisper 547 MB for the other languages).
4. Optional, **Built-in AI:** download **Gemma 4 E4B** (3.7 GB, Wi-Fi recommended) for ✦ **Deeper** and the more precise translation. Everything else works without it.

**Updates:** open Klik; when a new build is out, the top of its settings says **Update available → Update**.

## Privacy

Everything runs on the phone: typing, voice, translation, fixing. Klik connects to the internet only to download its models, dictionaries, translation packs and updates (from Hugging Face, the LibreOffice dictionaries, FrequencyWords, Google ML Kit and this repository), and, if you choose it, to send dictation to Google Gemini with your own API key. Clipboard history stays on the phone and is excluded from Android backups.

## Add a keyboard layout

Turn on the layouts you want in Android: Settings → System → Keyboard → On-screen keyboard → Klik.

Layouts are JSON files in [`app/src/main/assets/layouts`](app/src/main/assets/layouts). To add one: copy `en.json` and change the keys, add a `<subtype>` for it in [`res/xml/method.xml`](app/src/main/res/xml/method.xml) with a new `subtypeId`, and its name as `subtype_<id>` in the strings files. No Kotlin code needed.

- `"q"` types q. `"q:1"` types q, and 1 on long press.
- Special keys: `{shift}` `{bksp}` `{sym}` `{emoji}` `{space}` `{enter}` `{gap}`. Add a width with `{space:6}`; a letter key is 1.
- For a key whose character is `:` or anything unusual, use the object form: `{"k": ":", "alt": ";", "w": 1}`.

## Build

```bash
./gradlew assembleRelease
```

Needs the Android NDK and CMake (for Hunspell and whisper.cpp). The CI workflow also fetches the spelling dictionaries and the sherpa-onnx libraries; see [`.github/workflows/build.yml`](.github/workflows/build.yml). Every push to `main` is built and published as the latest release.

Kotlin + Jetpack Compose, written from scratch.

### Signing and forks

Official builds are signed with a private key kept only in this repository's secrets, so no one else can make an APK that installs over them. Install Klik only from this repository's releases.

Forks and local builds are signed with the debug key: they can't update, or be updated by, the official app. To publish your own signed builds from a fork, add a repository secret `KLIK_SIGNING` with the value `password:base64-of-your-pkcs12-keystore` (key alias `klik`), and point `Updater.kt` at your repository.

Builds up to 0.1.42 were signed with a public key; if you have one of those, uninstall it and install 1.0 or newer.

## Built with

[NVIDIA Parakeet TDT 0.6B v3](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3) (CC-BY-4.0) via [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache-2.0) · [OpenAI Whisper](https://github.com/openai/whisper) (MIT) via [whisper.cpp](https://github.com/ggml-org/whisper.cpp) (MIT) · [Gemma 4](https://ai.google.dev/gemma) (Gemma Terms of Use) via [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) (Apache-2.0) · [Hunspell](https://github.com/hunspell/hunspell) (MPL-1.1/GPL-2.0/LGPL-2.1) with [dict_uk](https://github.com/brown-uk/dict_uk) and the [LibreOffice dictionaries](https://github.com/LibreOffice/dictionaries) (each under its own licence) · [Google ML Kit Translation](https://developers.google.com/ml-kit/language/translation) · [FrequencyWords](https://github.com/hermitdave/FrequencyWords) (CC-BY-SA-4.0) · [Material Symbols](https://fonts.google.com/icons) (Apache-2.0) · [Google emoji metadata](https://github.com/googlefonts/emoji-metadata) (Apache-2.0) · sticker lettering in Montserrat, Caveat, Pangolin and Rubik Mono One (SIL OFL 1.1).

Models are downloaded by the app from their publishers' pages and are not part of this repository.

## License

Klik's own code: [Apache-2.0](LICENSE).
