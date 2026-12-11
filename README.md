# Klik — Android keyboard with built-in AI

An Android keyboard with on-device AI: offline voice typing, Ukrainian → English translation and typo fixing, all on the phone. Otherwise it types exactly what you press. Ukrainian and English first, more layouts included.

No word suggestions. No autocorrect. No ads, no accounts, no Klik server.

**[Download the latest APK](https://github.com/dmytrokozhara/klik/releases/latest/download/klik.apk)** · Android 13 or newer, 64-bit ARM phones. Built and tuned on a Google Pixel 11 Pro.

## What it does

- **Keys type what they say.** Nothing is changed behind your back. Long-press for digits and extra characters; double-tap Shift for Caps Lock; long-press the space bar to switch language.
- **Voice input, offline.** Tap the mic and speak, for as long as you like: the text appears in the field as you talk. Recognition is NVIDIA Parakeet running on the phone, about 25 times faster than real time, with punctuation and capitals. A "heard = written" list fixes names it can't know (Клод = Claude).
- **Dictate in Ukrainian, get English.** Hold the mic until it buzzes twice; Gemma translates on the phone when you finish.
- **✦ Fix.** Fixes the selection, or the whole field: a Ukrainian and English dictionary finds typos instantly (it knows which keys are neighbours), then Gemma checks the meaning. You see every change and accept or close.
- **Clipboard that remembers.** 3 pinned items, Saved items with names, the last 30 copies including pictures, and new screenshots if you allow it. What you just copied shows up as a one-tap chip. Anything an app marks as sensitive (passwords) is never stored.
- **Emoji** in Google's order, with recents that stay put while you tap.
- **Looks like Android.** Material You colours, Google Sans, crisp Pixel haptics, light and dark.

## Install

1. On your phone, download [klik.apk](https://github.com/dmytrokozhara/klik/releases/latest/download/klik.apk) and open it. Allow your browser to install apps if Android asks.
2. Open **Klik** and follow the setup: turn the keyboard on and choose it.
3. For voice: **Voice input → Allow microphone**, then download **Parakeet** (670 MB).
4. For translation and ✦ Fix by meaning: **Built-in AI → Gemma 4 E4B** (3.7 GB, Wi-Fi recommended). Without it, ✦ Fix still corrects clear typos from the dictionary.

**Updates:** open Klik; when a new build is out, the top of its settings says **Update available → Update**.

## Privacy

Everything runs on the phone: typing, voice, translation, fixing. Klik connects to the internet only to download its models and updates (from Hugging Face and this repository), and, if you choose it, to send dictation to Google Gemini with your own API key. Clipboard history stays on the phone and is excluded from Android backups.

## Add a language

Klik ships Ukrainian, English, German, French, Spanish, Polish, Italian and Portuguese layouts. Turn them on in Android: Settings → System → Keyboard → On-screen keyboard → Klik.

Layouts are JSON files in [`app/src/main/assets/layouts`](app/src/main/assets/layouts). To add one: copy `en.json` and change the keys, add a `<subtype>` for it in [`res/xml/method.xml`](app/src/main/res/xml/method.xml) with a new `subtypeId`, and its name as `subtype_<id>` in the strings files. No Kotlin code needed.

- `"q"` types q. `"q:1"` types q, and 1 on long press.
- Special keys: `{shift}` `{bksp}` `{sym}` `{emoji}` `{space}` `{enter}` `{gap}`. Add a width with `{space:6}`; a letter key is 1.
- For a key whose character is `:` or anything unusual, use the object form: `{"k": ":", "alt": ";", "w": 1}`.

## Build

```bash
./gradlew assembleRelease
```

Needs the Android NDK and CMake (for Hunspell). The CI workflow also fetches the spelling dictionaries and the sherpa-onnx libraries; see [`.github/workflows/build.yml`](.github/workflows/build.yml). Every push to `main` is built and published as the latest release.

Kotlin + Jetpack Compose, written from scratch.

### Signing and forks

Official builds are signed with a private key kept only in this repository's secrets, so no one else can make an APK that installs over them. Install Klik only from this repository's releases.

Forks and local builds are signed with the debug key: they can't update, or be updated by, the official app. To publish your own signed builds from a fork, add a repository secret `KLIK_SIGNING` with the value `password:base64-of-your-pkcs12-keystore` (key alias `klik`), and point `Updater.kt` at your repository.

Builds up to 0.1.42 were signed with a public key; if you have one of those, uninstall it and install 1.0 or newer.

## Built with

[NVIDIA Parakeet TDT 0.6B v3](https://huggingface.co/nvidia/parakeet-tdt-0.6b-v3) (CC-BY-4.0) via [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) (Apache-2.0) · [Gemma 4](https://ai.google.dev/gemma) (Gemma Terms of Use) via [LiteRT-LM](https://github.com/google-ai-edge/LiteRT-LM) (Apache-2.0) · [Hunspell](https://github.com/hunspell/hunspell) (MPL-1.1/GPL-2.0/LGPL-2.1) with [dict_uk](https://github.com/brown-uk/dict_uk) and the [LibreOffice English dictionaries](https://github.com/LibreOffice/dictionaries) · [Material Symbols](https://fonts.google.com/icons) (Apache-2.0) · [Google emoji metadata](https://github.com/googlefonts/emoji-metadata) (Apache-2.0).

Models are downloaded by the app from their publishers' pages and are not part of this repository.

## License

Klik's own code: [Apache-2.0](LICENSE).
