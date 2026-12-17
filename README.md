# Thenfold

![Java](https://img.shields.io/badge/Language-Java-E76F00?style=for-the-badge&logo=openjdk&logoColor=white)
![Android](https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white)
[![Downloads](https://img.shields.io/github/downloads/Mcpasi/Thenfold/total?style=for-the-badge&logo=github&color=blue)](https://github.com/Mcpasi/Thenfold/releases)

Thenfold is a journal for your thoughts, photos, and the memories that go with them. When you save an edit, Thenfold creates a new dated version. You can compare any two versions in an entry's history. Thenfold highlights text changes and shows changed photos side by side.

To see your chronicle as it looked on an earlier date, tap **As of…** and choose a date. The read-only view shows entries, versions, photos, and reflections through the end of that day in your device's time zone. Tap **Now** to return to your current chronicle.

To answer your past self, open **History** and tap **How do I see this today?** on the version you want to revisit. This also works for entries with a single version. Thenfold dates your reflection and links it to that exact version. Tap the reflection count in History to read your replies alongside the original text and photo.

## Review a period with Chronicle Diff

In the current **Chronicle**, tap **Diff**. Choose **From** and **To**, then tap **Show changes**. The initial selection covers the last 30 days. Both dates are included in your device’s time zone. Choose the same date twice to review a single day.

The green **+** and red **−** totals count words added and removed across thoughts, captions, and reflections. All words in a new entry or reflection count as additions. For an edit, Thenfold compares the saved text with its previous version, even if you saved that version before the period began. If you add a word and later remove it, both changes count.

The overview counts each new or edited entry once. Each time you write, edit, or clear a thought or caption, the text change count goes up by one. Adding, replacing, or removing a photo counts as one photo change. Reflections count separately, even when you reply to an older version.

Scroll down to read the changes, newest first. Added text appears in green and removed text appears in red with a strikethrough. Changes to punctuation, spacing, and emoji are highlighted too, even when the word counts stay the same. To compare two specific versions, open the entry’s **History** and choose the older and newer versions.

## Privacy

Thenfold is built to work offline. It stores your entries, every saved version, your reflections, copies of the photos you add, and your settings in private app storage on your device. You can write entries, browse **As of…** views, compare versions, receive memory recaps, create share cards, and import or export local ZIP backups without signing in or connecting to the internet.

You choose where to save a history ZIP and which app receives a shared card. If you pick a cloud file or choose an online destination through Android's file picker or share menu, that service may need an internet connection.

Thenfold opts out of Android's automatic cloud backup. Clearing the app's data or uninstalling it deletes the journal stored in the app.

## Set up automatic memory recaps

Open **Settings** → **Automatic memory recaps** and choose **Daily**, **Weekly**, **Monthly**, **Random**, or **Off**. Recaps are off by default. **Random** chooses a new interval of 2 to 14 days each time.

Under **Versions to show**, you can include any saved version, limit recaps to earlier versions, or use only the latest version of each entry. Thenfold chooses a version at random and avoids showing the same version twice in a row when another one is available. If no version qualifies, that recap is skipped.

Recaps appear inside Thenfold while the app is open. If you allow notifications, Thenfold can also show a recap in the Android notification shade while the app is in the background. Android may delay background delivery. With password protection enabled, the notification shows a reminder and the memory opens after you unlock Thenfold. Tap **How do I see this today?** to write a Revisit reflection on the exact version shown. If you open a recap from an **As of…** view, Revisit opens in the current journal.

## Lock Thenfold with a password

Open **Settings** → **Password protection** → **Set password**. Choose a password of 8 to 256 characters and enter it again to confirm. Once enabled, Thenfold asks for your password the next time you open it or return after switching apps. Thenfold hides its content in screenshots and the recent apps screen while protection is on.

To change the password or turn off protection, return to **Password protection** in Settings and enter your current password. Keep it somewhere safe so you can reopen your journal.

The password protects access through Thenfold on this device. History ZIP files and shared cards can be opened by anyone with access to those files.

## Share a card

Open an entry or its **History** and tap **Share**. Choose one saved version or turn on **Include two versions** and choose an older and a newer version. The preview shows the selected versions' text, photos, and timestamps on a single PNG image with **Thenfold** at the top. Long text may be shortened to fit the image. Tap **Share** again and choose any app that accepts images from Android's share menu.

## Back up or move your history

Open **Settings** → **Export history**. Thenfold checks your saved versions, photos, and reflections before asking where to save the ZIP. After a successful export, Settings shows how many versions, reflections, and photos the ZIP contains.

On the receiving device, open **Settings** → **Import history** and choose the ZIP. Thenfold checks a private copy before adding anything to your journal. A complete backup adds missing records and skips identical copies. If the same record differs between the backup and your journal, the entire import stops and your history stays unchanged.

New backups include a SHA-256 checksum for each file and its path. This helps detect accidental changes even if the ZIP was unpacked and repacked. Thenfold can still read older backups using their original checks. Update Thenfold on the receiving device before importing a new backup, as older releases cannot read the new format.

### Recover memories during export or import

If Thenfold finds damaged or missing records, it stops the export or import. When it can recover part of the history, Settings shows how many versions, reflections, and photos it can keep and how many files the copy will omit.

Tap **Repair a copy** and choose where to save a new ZIP. Thenfold checks that the source has not changed since you reviewed the counts. The repair leaves your journal and any original ZIP untouched.

- **During export**, if the journal has changed, tap **Export history** again to review the updated counts. Once you have saved the copy, use **Import history** on another device to restore the recovered memories.
- **During import**, tap **Import repaired copy** to add the recovered memories, or choose the new ZIP later with **Import history**. The usual checks for damaged or conflicting records still apply.

For each entry, the copy keeps consecutive versions starting at version 1. It stops at the first missing or damaged version, including a version whose photo is missing or damaged. It keeps the photos and intact reflections linked to the retained versions. Other entries are checked independently.

If Thenfold cannot safely check the source or verify even one version, it offers no repair. Try another backup if you have one.

## Building and testing

On Linux, use JDK 21, Android SDK Platform 36, Android SDK Build Tools 36.0.0, and Info-ZIP `zip`. The build script searches local installations. Set `JAVA_HOME` and `ANDROID_HOME` to select the JDK and Android SDK. Release and unsigned builds require JDK 21. Debug builds and tests also work with JDK 17. Thenfold runs on Android 9 and later.

The compiler targets Java 11 and enables all `javac` lint checks. The standalone core JAR requires Java 11 or later. The app and its instrumentation tests compile against the Android SDK, and D8 converts their bytecode to DEX for the minimum Android version in the manifest.

```bash
./build.sh                         # Build the debug APK, then run the Java tests
./build.sh build                   # Build the debug APK and Java core
./build.sh test                    # Run the Java tests without the Android SDK
./build.sh unsigned                # Build the unsigned release APK and run the Java tests
./build.sh release KEYSTORE ALIAS  # Sign the release APK and run the Java tests
```

The default build signs `build/thenfold-debug.apk` with a local debug key. The `build/thenfold-core.jar` file contains the models, storage, password protection, recap scheduling, version comparisons, and Chronicle Diff for the JVM. The Android UI, photo picker, and notification delivery live in `app`. The platform-independent Java code and its tests live in `core`. The app version is set in the [Android manifest](app/src/main/AndroidManifest.xml).

Both release commands build the same unsigned APK. The `unsigned` command saves it as `build/thenfold-release-unsigned.apk` without using a keystore. The `release` command signs it and saves `build/thenfold-release.apk`. For GitHub Releases, use the manifest's version name as the tag and upload the signed file as `thenfold-<versionName>-release.apk`.

To test app startup, share-card rendering, history backups, Chronicle Diff, and Revisit drafts on an Android emulator or test device, build and install both APKs. Run `MainActivityTests` on Android 10 (API 29) to check that the app starts and the password screen opens. The Chronicle Diff test checks the screen in both English and German.

```bash
./build.sh android-test-apk
adb install -r build/thenfold-debug.apk
adb install -r build/thenfold-android-tests.apk
adb shell am instrument -w de.thenfold.android.tests/de.thenfold.android.MainActivityTests
adb shell am instrument -w de.thenfold.android.tests/de.thenfold.android.ShareCardRenderingTests
adb shell am instrument -w de.thenfold.android.tests/de.thenfold.android.HistoryTransferTests
adb shell am instrument -w de.thenfold.android.tests/de.thenfold.android.ChronicleDiffPageTests
adb shell am instrument -w de.thenfold.android.tests/de.thenfold.android.RevisitDraftTests
```

## License

Copyright (C) 2026 Pascal Kuster (Mcpasi).

Thenfold is licensed under the GNU General Public License, version 3 (GPL-3.0-only). See [LICENSE](LICENSE).
