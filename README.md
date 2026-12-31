# KeyMic

**A free, offline voice-typing microphone that sits on the keyboard you already use.**

[![Download KeyMic for Android](https://img.shields.io/badge/Download_for_Android-KeyMic.apk-3ddc84?style=for-the-badge&logo=android&logoColor=white)](../../releases/latest/download/KeyMic.apk)

**One file for every phone** with Android 13 or newer (64-bit, as nearly all of them are). Tap the button on your phone, open the file, and follow [the three steps](#install).

[![Status: beta](https://img.shields.io/badge/status-beta-orange)](#beta-what-to-expect) [![License: Apache 2.0](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE) [![Android 13+](https://img.shields.io/badge/Android-13%2B-3ddc84)](#install) [![Contributions welcome](https://img.shields.io/badge/contributions-welcome-brightgreen)](CONTRIBUTING.md)

> [!IMPORTANT]
> **KeyMic is in beta.** It is useful every day, but it makes mistakes, and things may change between versions. Read what it typed before you send it. It gets better over time, and every bug report, idea, translation or pull request helps. See [what to expect](#beta-what-to-expect) and [how to contribute](CONTRIBUTING.md).

KeyMic does not replace your keyboard. When it opens, a small microphone grows out of its top edge, in the keyboard's own colour. Tap it, speak, and the words appear live in the field you are typing in.

<p>
  <img src="docs/typing.png" width="270" alt="KeyMic listening on the edge of the keyboard">
  <img src="docs/languages.png" width="270" alt="Choosing and downloading speech languages">
</p>

If KeyMic is useful to you, a ⭐ at the top of this page helps others find it.

## What it does

- Types live into any normal text field, with punctuation.
- Recognises speech on the phone. Your voice and your text are never sent anywhere.
- English is built in. 37 more packs, about 75 languages with their variants, can be downloaded one by one or all together (1.3 GB).
- Listens in one language you choose, or in automatic mode follows you: change from one of your languages to another in the middle of speaking, and it changes too.
- Writes English phrases, and many single English words, in English letters inside Persian speech.
- Takes the colour of the keyboard under it, and slides left or right with your finger.
- The app itself is in English and Persian.

## Install

1. Download [KeyMic.apk](../../releases/latest/download/KeyMic.apk) and open it. Android asks once whether to install an app from outside the store.
2. Open KeyMic and allow the microphone.
3. Turn KeyMic on under **Accessibility**. If it is greyed out, open the app's info page, tap ⋮ and choose **Allow restricted settings**, then try again.

<details>
<summary><b>Why does Android warn me?</b></summary>

KeyMic types into the field you are in, on top of your own keyboard. Android allows that only through its accessibility service. That is a powerful permission, so Android is careful with every app that asks for it and was not installed from a store. The warning is about where the app comes from and what it asks for. It does not mean that something harmful was found.

You do not have to take our word for it. All the code is here, the only file that touches the internet is [`Packs.kt`](android/app/src/main/java/app/keymic/Packs.kt), and you can [build the app yourself](#build). [PRIVACY.md](PRIVACY.md) says what is read and why. If you are not comfortable with the permission, please do not install it.

</details>

## Permissions, and why

| Permission | Why |
| --- | --- |
| Microphone | To hear you, only after you tap the key. |
| Accessibility service | To see where the keyboard is, copy its colour from a picture of the keyboard window, and type at your cursor. |
| Internet, network state | To download a language pack you asked for, and to warn you on mobile data. |

One file, [`Packs.kt`](android/app/src/main/java/app/keymic/Packs.kt), holds the only network code. It downloads packs from one pinned address and checks each one's SHA-256. There are no accounts, ads or analytics. The key stays away from password fields.

## Beta: what to expect

KeyMic is an early project and comes [without warranty](LICENSE). Please do not rely on it for medical, legal, emergency or other text where a wrong word does harm.

- It is tuned for Gboard. Other keyboards get a general placement that is less tested.
- In automatic mode the language is checked at every pause, so the right words can appear a moment after you stop. Changing language without any pause takes two to four seconds to notice.
- Street noise and music are usually fine. Another person speaking as loudly as you is not: their words may be typed too.
- Single English words inside a Persian sentence sometimes stay in Persian letters, and now and then the speech model hears nothing in one, so it is missing.
- An English phrase inside Persian appears when the sentence ends, and a word at its edge is sometimes wrong.
- The other language packs come straight from TinyASR. We have not tested each of them.

## Build

```bash
ANDROID_NDK_HOME=/path/to/ndk ./scripts/fetch.sh          # engine source and the built-in models, pinned by checksum
cd android && gradle assembleRelease
```

You need Rust with the `aarch64-linux-android` target, Android NDK r27, JDK 17 and Gradle 8.9. To support another keyboard, add one line to [`Keyboards.kt`](android/app/src/main/java/app/keymic/Keyboards.kt).

## Contributing

Reports from real phones are the most valuable thing you can give: your phone, your keyboard, your language, and what went wrong. Start with [CONTRIBUTING.md](CONTRIBUTING.md). Security problems go through [SECURITY.md](SECURITY.md), never a public issue. What the app does with your data is in [PRIVACY.md](PRIVACY.md).

## Thanks

Speech recognition is TinyASR and the language detector is TinyLID, both with their models from [Telegram's TinyASR project](https://github.com/dkaraush/tinyasr), under Apache-2.0. Voice detection is [Silero VAD](https://github.com/snakers4/silero-vad), under MIT.

KeyMic is under the [Apache License 2.0](LICENSE). It is an independent project, not affiliated with Telegram or Google.
