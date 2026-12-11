# Klik

An Android keyboard that types exactly what you press.

No word suggestions. No autocorrect. No tracking. Built and tuned on a Google Pixel 11 Pro, works on any phone with Android 12 or newer.

**[Download the latest APK](https://github.com/dmytrokozhara/klik/releases/download/latest/klik.apk)**

## Why

Stock keyboards keep "fixing" what you type and get glitchy with every update. Klik does the opposite: the keys type what they say, and anything smart only happens when you press a button for it.

## Principles

- **What you press is what you get.** No suggestions, no autocorrect, no surprise changes.
- **Smart features are opt-in, per press.** Voice, text fixing and translation run only when you tap their button, and always show you the change before applying it.
- **Your keys, your API.** Cloud features will use *your own* Gemini or Claude API key, stored encrypted on the phone. No Klik server in the middle.
- **Nothing leaves the phone unless you ask.** Klik's own code makes no network requests. Clipboard history is stored only on the phone, and anything an app marks as sensitive (passwords) is never stored. Note: since 0.3 the APK lists the internet permission, added by Google's ML Kit library for the built-in AI check; whether Klik keeps it is still being decided.

## Status

| Feature | Status |
|---|---|
| Ukrainian and English layouts, numbers and symbols | ✅ 0.1 |
| Long press for digits and extra letters (ґ, ', !, ?) | ✅ 0.1 |
| Crisp key vibration (Pixel haptic primitives) | ✅ 0.1 |
| Material You colours, light and dark | ✅ 0.1 |
| Enter key follows the app (send, search, next, done) | ✅ 0.1 |
| Optional capital letter at sentence start (off by default) | ✅ 0.1 |
| Clipboard: 3 pinned, Saved (named templates), 30 recent, images too | ✅ 0.2 |
| "Just copied" chip: paste a copied image or text in one tap | ✅ 0.2 |
| Emoji panel in Google's order: recent, categories, skin tones (long press) | ✅ 0.2 |
| Voice input, offline: instant start, up to 10+ minutes, recognised while you speak (NVIDIA Parakeet TDT 0.6B v3, ~25× faster than real time on the phone; Gemini cloud as an option) | ✅ 0.1 |
| Hold the mic to dictate in Ukrainian and get English (Gemma 4 E4B on the phone); optional tidy-up; "heard = written" replacements | ✅ 0.1 |
| ✦ fix: offline dictionary check (Hunspell, Ukrainian dict_uk + English) with keyboard-aware candidates, then Gemma 4 E4B by meaning; shows the changes | ✅ 0.1 |
| Screenshots in the clipboard history (optional) | ✅ 0.1 |
| ✦ Fix text with Gemini or Claude, with preview | 🔜 |
| Copied message → translation and reply options | 🔜 |
| Save a note to your wiki / any webhook (title, date, source app) | 🔜 |

## Install

1. Download [klik.apk](https://github.com/dmytrokozhara/klik/releases/download/latest/klik.apk) on your phone and open it. Allow installing from your browser if Android asks.
2. Open **Klik** from the app list.
3. Tap **Open keyboard settings** and turn Klik on.
4. Tap **Choose keyboard** and pick Klik.

Updates: open Klik; when a new build is out, the top of the settings says **Update available → Update**. Klik downloads it from this repository's releases and opens Android's installer (allow Klik to install apps the first time).

Tips: switch language with Android's own language button (bottom right, under the keyboard) or long-press the space bar. Hide the keyboard with Android's button bottom left. Double-tap Shift for Caps Lock.

## Add a language

Klik ships Ukrainian, English, German, French, Spanish, Polish, Italian and Portuguese. Turn languages on in Android: Settings → System → Keyboard → On-screen keyboard → Klik.

Layouts are JSON files in [`app/src/main/assets/layouts`](app/src/main/assets/layouts). To add one: copy `en.json` and change the keys, add a `<subtype>` for it in [`res/xml/method.xml`](app/src/main/res/xml/method.xml) with a new `subtypeId`, and its name as `subtype_<id>` in the strings files. No Kotlin code needed.

```json
{
  "id": "pl",
  "name": "Polski",
  "abc": "ABC",
  "rows": [
    ["q:1", "w:2", "e:ę", "..."],
    ["{shift}", "z:ż", "...", "{bksp}"],
    ["{sym}", ",:?", "{lang}", "{space:4}", ".:!", "{enter}"]
  ]
}
```

- `"q"` types q. `"q:1"` types q and 1 on long press.
- Special keys: `{shift}` `{bksp}` `{sym}` `{lang}` `{space}` `{enter}` `{gap}`. Add a width with `{space:4}`; a letter key is 1.
- For a key whose character is `:` or anything unusual, use the object form: `{"k": ":", "alt": ";", "w": 1}`.

## Build

```bash
./gradlew assembleRelease
```

Every push to `main` is built by GitHub Actions and published as the [latest release](https://github.com/dmytrokozhara/klik/releases/tag/latest).

Kotlin + Jetpack Compose, written from scratch. Icons are [Material Symbols](https://fonts.google.com/icons) (Apache-2.0).

### Signing

Official builds are signed with a private key kept only in this repository's secrets, so no one else can make an APK that installs over them. Install Klik only from this repository's releases.

Builds of forks or local builds are signed with the debug key instead: they install as a separate app signature and can't update (or be updated by) the official one. To publish your own signed builds from a fork, add a repository secret `KLIK_SIGNING` with the value `password:base64-of-your-pkcs12-keystore` (key alias `klik`).

Builds up to 0.1.42 used a key that was public; if you have one of those, uninstall it and install 1.0 or newer.

## License

[Apache-2.0](LICENSE)
