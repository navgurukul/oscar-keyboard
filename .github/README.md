# Oscar AI Keyboard

An Android keyboard with voice typing that works on the phone, in 75 languages. It is
[HeliBoard](https://github.com/HeliBorg/HeliBoard) plus Oscar's own features:

- **Voice typing:** tap the microphone, speak, and tap Done. The words are recognised on the phone. The first use of a
  language downloads its voice pack; after that no internet is needed.
- **Swipe typing** in English, Hindi, Marathi and Hindi in Latin letters, with open-source engines that work on the phone.
- **Online extra (optional, off at first):** after signing in, punctuation, grammar and repeated words are fixed online,
  and the Oscar button does the same for typed text.
- **History** of what was dictated, welcome screens and a menu.

HeliBoard's own description is in [README.md](../README.md).

## Working on it

- Oscar's code, texts, pictures and manifest entries are in `app/src/oscar`, its tests in `app/src/testOscar`, and its
  build settings in `app/oscar.gradle`. The voice engine's source is in `native/voice`.
- Everything else belongs to HeliBoard. Before changing it, read [docs/UPSTREAM.md](../docs/UPSTREAM.md): it lists the
  few changes we made there, and explains how to take a new HeliBoard version.
- Build and test, with Java 21: `./gradlew assembleOscarDebug testOscarRunTestsUnitTest`
- Every pull request is built and tested, and its keyboard is tried on an Android emulator: `scripts/phone_test.sh`.
- Once a month a pull request brings HeliBoard's latest release.
- Releases on Google Play are made by the workflow "Release Oscar on Google Play", see
  [docs/UPSTREAM.md](../docs/UPSTREAM.md#releasing).

## License

GNU General Public License v3.0, like HeliBoard, see [LICENSE](../LICENSE). HeliBoard is based on OpenBoard and the
Android Open Source Project's keyboard (Apache 2.0). HeliBoard's icon, which Oscar does not use, is CC BY-SA 4.0. The
voice engine uses [tinyasr](https://github.com/dkaraush/tinyasr) (Apache 2.0). Swipe typing uses KeyTrace (MIT) and Zefir
(GPL-3.0); its word lists have their own licenses, see [LICENSES.txt](../app/src/oscar/assets/swipe/LICENSES.txt).
