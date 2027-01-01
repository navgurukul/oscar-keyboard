# Oscar and HeliBoard

Oscar AI Keyboard is [HeliBoard](https://github.com/HeliBorg/HeliBoard) with our own features added. Both share one git
history, so a new HeliBoard version is a normal `git merge`. This only stays easy if we keep to these rules:

- **Our code goes in `app/src/oscar`** (tests in `app/src/testOscar`): Kotlin and Java, texts, pictures, layouts, and
  the manifest entries. Build settings go in `app/oscar.gradle`. HeliBoard has none of these files, so they never
  conflict.
- **Never rename or move HeliBoard's files or packages.** Its code stays in `helium314.keyboard`; only the
  application id is `com.oscar.aikeyboard`. Our own code is in the package `org.oscar.kb`, the application id of Oscar up to version 2.4,
  which is another app on Google Play.
- **A change in a HeliBoard file is one or two lines that call our code**, marked with `OSCAR`, and is in the list below.
- **Merge, never squash or rebase** a branch that contains a HeliBoard version. Git finds the last version we took
  from the merge commit.

## Taking a new HeliBoard version

On the 1st of every month, the workflow "Take a new HeliBoard version" merges HeliBoard's latest release on a branch of
its own, builds and tests it, and opens a pull request. Review that and do steps 2, 6 and 8. If the merge has conflicts,
it opens an issue instead, and a person does all the steps. It can also be started by hand, for a version of your choice.

1. See what it would bring, without changing anything: `scripts/merge-upstream.sh --try v4.3`.
2. Read HeliBoard's release notes, and look for changes in the files that the script lists as repeated by Oscar.
3. `scripts/merge-upstream.sh v4.3` merges it on the new local branch `heliboard-v4.3`. In a conflict, take HeliBoard's
   side and put our marked lines back.
4. Check that the marked lines are still there: `git grep -In OSCAR -- . ':!app/src/oscar' ':!app/src/testOscar'`.
5. Run `scripts/oscar_names.py`, which puts Oscar's name in new translations (the script does it when there was no
   conflict).
6. Raise `oscarVersion` in `app/oscar.gradle`.
7. Run the tests, with Java 21: `./gradlew assembleOscarDebug testOscarRunTestsUnitTest`. HeliBoard's own tests run too,
   except the check of links in its documents. These are ours:

   | Test | Checks |
   | --- | --- |
   | `UpdateTest` | settings, languages and layouts of people who update; swipe typing without a library; the names Android remembers |
   | `SwipeTypingTest` | swipes on the real keyboards in English, Hinglish and Hindi; common Hindi and Marathi words can be swiped |
   | `VoiceTypingTest` | dictated words are typed once, and not after Cancel or closing the keyboard |
   | `ScreensTest` | Oscar's welcome, home, history and settings screens open |
   | `TidySpeechTest` | "um", repeated words and "you know" are left out of speech, and nothing else |
   | `SavedWordsTest` | voice typing gets the words of the personal dictionary; the built libraries fit the code |
   | `VoicePackTest` | download and check of the voice packs |
   | `OscarTextTest` | improved text replaces the right words, or nothing |
   | `OscarAccountTest` | sign-in, credits and the online extra |

   The workflow "Phone test" also swipes English and Hindi words on an Android emulator. `scripts/phone_test.sh` does it on
   a phone that is connected with a cable.

8. On a phone, install the new version over the one from Google Play. The keyboard must still be the chosen one, with
   the same languages. Try voice typing and the settings.
9. Open a pull request from `heliboard-v4.3` and merge it with a merge commit.

The branch `upstream` is an untouched HeliBoard version. Move it along with `git branch -f upstream v4.3`.

## Our changes in HeliBoard's files

| File | Change | Why |
| --- | --- | --- |
| `app/build.gradle.kts` | applies `oscar.gradle` | everything about the Oscar app |
| `app/src/main/res/layout/suggestions_strip.xml` | `VoiceStripView` | the microphone and Oscar's other buttons |
| `latin/AppUpgrade.kt` | uses `SettingsVersion` as `BuildConfig`, and calls its `prepare` | HeliBoard upgrades saved settings by its own version number; Oscar's is lower |
| `latin/SystemBroadcastReceiver.java` | `SetupActivity` in place of `SettingsActivity` (import and use) | the icon that the "show app icon" setting hides |
| `latin/utils/SubtypeSettings.kt` | `setOldLanguagesAside` and `upgradeOldLanguages` in `init` | HeliBoard's start forgets languages in the old format before it upgrades them |
| `latin/spellcheck/AndroidSpellCheckerService.java` | not `final` | Oscar's subclass has the name that phones remember |
| `settings/screens/MainSettingsScreen.kt` | `TidyPreference()`, `SavedWordsPreference()` and `OnlinePreference()` | the lines "Tidy what I say", "Names and words I use" and "Online extras" |
| `latin/DictionaryFacilitatorImpl.kt` | `swipeLanguages`, `swipedWords`, and one line that calls it | swipe typing, see below |
| `latin/utils/JniUtils.java` | `sHaveGestureLib` is always true | swipe typing and its settings are there without Google's library |
| `keyboard/internal/GestureEnabler.java` | asks `SwipeTyping.hasOwnWords` | Hindi and Marathi can be swiped without a dictionary |
| `com/android/inputmethod/latin/BinaryDictionary.java`, `latin/dictionary/ReadOnlyBinaryDictionary.java`, `ExpandableBinaryDictionary.java`, `DictionaryCollection.java` | fields that are not `private` | `OscarAccess.kt` reads all words of a dictionary |
| `settings/screens/AdvancedScreen.kt`, `GestureTypingScreen.kt` | two settings removed | loading a swipe library, which Google Play forbids, and swiping several words at once, which we don't support |
| `settings/screens/gesturedata/GestureDataScreen.kt` | the end date is in 1970 | HeliBoard's author collects swipes to train a decoder; we never ask for them |
| `app/src/test/…/Shadows.kt` | the application id | the tests run as `com.oscar.aikeyboard` |
| `.gitignore`, `.github/workflows/build-*.yml` | our signing files, script, build tasks, and Java 21 | |

The Kotlin and Java files are in `app/src/main/java/helium314/keyboard`.

## Swipe typing

HeliBoard swipes only with Google's library, which nobody may distribute. `org.oscar.kb.swipe` does it instead, on the
phone:

- **KeyTrace** (MIT), a small neural network, for English and Hindi in Latin letters. It only knows the letters a to z.
- **Zefir** (GPL-3.0), which compares shapes, for all other languages. We taught it vowel signs, and letters that are
  behind shift or a long press.

`SwipeTyping.kt` connects them to the keyboard. The words of English, Hindi, Hindi in Latin letters and Marathi are in
`app/src/oscar/assets/swipe`, with their sources in `LICENSES.txt`. Other languages use the dictionary of the keyboard,
and cannot be swiped until one is installed.

## Names that must never change

Android stores these on people's phones. Changing one switches the keyboard off, or removes its icon.

- `com.oscar.aikeyboard/org.oscar.kb.latin.LatinIME` and `com.oscar.aikeyboard/org.oscar.kb.latin.spellcheck.AndroidSpellCheckerService`: small subclasses of
  HeliBoard's services. `app/src/oscar/AndroidManifest.xml` declares them in place of HeliBoard's.
- `com.oscar.aikeyboard/org.oscar.kb.latin.setup.SetupActivity`: the app's icon.
- `org.oscar.kb.speechRecognition.TinyAsr`: the voice engine's library looks for this name.
- The database `prompt_database` and the settings file `com.oscar.aikeyboard_preferences`.

## Releasing

Write what's new in `store/release-notes.txt`, then run the workflow "Release Oscar on Google Play". It tests, builds and
signs, takes the next version code of Google Play, and releases to internal testing; with "production" ticked, also to
everyone. The secrets it needs are listed at its top.

## Version numbers

`versionCode` and `versionName` in `app/oscar.gradle` are Oscar's, for Google Play. The saved settings hold HeliBoard's
number (`BuildConfig.HELIBOARD_VERSION_CODE`, taken from HeliBoard's `app/build.gradle.kts`). Oscar up to version 14
stored its own number there; `SettingsVersion.prepare` replaces it once with the HeliBoard version it was made from.
