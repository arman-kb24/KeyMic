# Contributing to KeyMic

Thank you for helping. KeyMic is in beta, and small contributions matter: a clear bug report, a tested keyboard, a better translation, or code.

## Report a problem

Open an [issue](../../issues/new/choose) with your phone model, Android version, keyboard app, speech language, and what you said against what was typed. **Please leave out private text and recordings.** Read a made-up sentence aloud instead.

## Good places to start

- **Another keyboard:** one line in `Keyboards.kt`, tested on a phone.
- **A language pack:** tell us how well it hears you. The models come from TinyASR, so recognition mistakes inside one language are best reported there too.
- **A translation of the app:** copy `res/values/strings.xml` to `res/values-xx/` and add the language to `res/xml/locales.xml` and `MainActivity.kt`.

## Send code

1. For a larger change, open an issue first, so nobody works in vain.
2. Build as the [README](README.md#build) says and run `gradle testReleaseUnitTest` in `android/`.
3. Keep the promises: speech stays on the phone, no analytics, and `Packs.kt` stays the only file that touches the network.
4. Add a test for changed logic. `Transcript`, `Tongue`, `Mixer` and `Swap` are plain Kotlin and need no phone.
5. Open a pull request that says what changed and on which phone you tried it.

Contributions are accepted under the [Apache License 2.0](LICENSE). Be kind and patient with each other.
