# Thenfold

![Java](https://img.shields.io/badge/Language-Java-E76F00?style=for-the-badge&logo=openjdk&logoColor=white)
![Android](https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white)
![Desktop](https://img.shields.io/badge/Desktop-Linux%20%7C%20macOS%20%7C%20Windows-773E49?style=for-the-badge)
[![Downloads](https://img.shields.io/github/downloads/Mcpasi/Thenfold/total?style=for-the-badge&logo=github&color=blue)](https://github.com/Mcpasi/Thenfold/releases)

[<img src="https://f-droid.org/badge/get-it-on.png" alt="Get it on F-Droid" height="60">](https://f-droid.org/packages/de.thenfold.android/) [<img src="https://raw.githubusercontent.com/zapstore/zapstore/1.1.0/assets/images/badge.png" alt="Get it on Zapstore" height="60">](https://zapstore.dev/apps/de.thenfold.android)

Thenfold is a journal for your thoughts, photos, and the memories that go with them. When you save an edit, Thenfold creates a new dated version. You can compare any two versions in an entry's history. Thenfold highlights text changes and shows changed photos side by side. On Android you can also [attach and compare TXT files](#attach-and-compare-txt-files-on-android).

Thenfold runs on Android and as a [desktop app](#thenfold-desktop). Each installation keeps its own data. You can [move your history](#back-up-or-move-your-history) between Android devices with a password-protected backup. Android and desktop can also exchange unencrypted history ZIPs.

**Desktop UI development is paused.** No further desktop JARs will be released in this repository. You can download version `0.0.14-alpha-desktop` or build the desktop app from source.

## Thenfold Desktop

Run `java -jar thenfold-desktop.jar` in the folder containing the JAR. You need Java 11 or later with desktop support and a graphical session. The [desktop build instructions](#build-and-test-the-desktop-app) explain how to create the JAR from source.

Thenfold starts in full screen. Press **F11** to switch between full screen and a regular window. You can also press **Esc** or click **Exit full screen** to return to a window.

Open **Settings** with the gear button to change the language and size of the interface. **Device language** checks your display language at startup and uses German on German-language systems and English elsewhere. You can also choose **Deutsch** or **English**. **Automatic** sizes text, fields, buttons and icons to fit your display. Choose **Compact**, **Large** or **Extra large** to adjust how much fits on the screen. Click **Apply** to update the open journal and save both choices.

Choose **New entry** to write a thought, add a photo or do both. The sidebar lists the most recently saved entries first. Search filters the text of the versions shown in the sidebar. Select an entry and choose a version from the list under the date to see its text, photo and reflections. You can edit the latest version or write a reflection on any saved version.

The desktop app built from this source preserves TXT attachments when you import a history ZIP, edit an entry or export your history. You can open, replace and compare the files only on Android.

- Click a photo or **Enlarge photo** to open it full screen. Use the mouse wheel or **+** and **−** to zoom, then drag to move around. Double-click to zoom in or return to the whole photo. **Fit to screen** or **0** resets the view. Press **Esc** to return to the entry.
- Use **Compare** to view changes between two versions. The download button saves a PNG card of one version or the pair being compared. Check the preview before saving, as long captions may be shortened.
- **As of…** opens a read-only view through the selected local date. Choose **Now** to return. **Changes** opens Chronicle Diff for a range of dates.
- In **Settings** you can also import or export a history ZIP, set a password or schedule memory recaps. Exports and repaired copies need a new filename. The data folder is shown in Settings.
- Press **Ctrl+N** to start an entry, **Ctrl+S** to save an edit or reflection and **Ctrl+F** to search. On macOS, use **Command** instead of **Ctrl**.

### Desktop storage and privacy

| System | Per-user data folder |
| --- | --- |
| Linux and other Unix systems | `$XDG_DATA_HOME/thenfold` when the variable is an absolute path, otherwise `~/.local/share/thenfold` |
| macOS | `~/Library/Application Support/Thenfold` |
| Windows | `%LOCALAPPDATA%\Thenfold`, falling back to `%USERPROFILE%\AppData\Local\Thenfold` |

Entries, versions, reflections, original photo copies and imported TXT files live under `journal/` in that folder. Language and size preferences in `display.properties` stay on the device, as do password and recap settings. Only one desktop window can open the same journal at a time. Moving or removing the JAR leaves the journal in place.

With password protection enabled, the desktop app asks for your password at startup. Click the lock button or press **Ctrl+L** (**Command+L** on macOS) before leaving the window. Switching apps does not lock the desktop journal. The password controls access through Thenfold. The journal files, ZIPs and PNG cards remain unencrypted. Recaps appear inside the open, unlocked app. A recap that falls due while the app is closed waits until the next session.

## Using Thenfold on Android

To see your chronicle as it looked on an earlier date, tap **As of…** and choose a date. The read-only view shows entries, versions, photos, TXT files and reflections through the end of that day in your device's time zone. Tap **Now** to return to your current chronicle.

To answer your past self, open **History** and tap **How do I see this today?** on the version you want to revisit. This also works for entries with a single version. Thenfold dates your reflection and links it to that exact version. Tap the reflection count in History to read your replies alongside the original text and photo.

### Attach and compare TXT files on Android

1. Open a new entry or tap **Edit**. Under **TXT file**, tap **Attach TXT file** and choose a UTF-8 `.txt` file of up to 64 KiB. Each version can hold one file, with or without a thought or photo.
2. Tap the filename to preview the copy you selected. Close the preview and tap **Save**. You can open the saved copy from the entry, **History** or **Revisit**. Editing or deleting the original on your device leaves that copy intact.
3. To record an update, edit the entry, tap **Replace file** and select the revised file. To drop the attachment, tap **Remove file** and keep a thought or photo in the entry. Saving either change creates a new version even if your thought stays the same. Other edits keep the attachment. Selecting the same name and contents again leaves the version unchanged.
4. Open **History** and choose any two versions. Tap either filename to read that version in full. **TXT file changes** highlights added and removed text separately from the thought, even if the filename changed. A rename alone leaves the word totals unchanged.

To export a single file, open it and tap **Save copy**. Choose a destination in the Android file picker. The copy preserves the original line endings and any UTF-8 byte order mark. To move all versions together, [export your history](#back-up-or-move-your-history).

## Review a period with Chronicle Diff

In the current **Chronicle**, tap **Diff** on Android or click **Changes** on desktop. Choose **From** and **To**, then select **Show changes**. The initial selection covers the last 30 days. Both dates are included in your device’s time zone. Choose the same date twice to review a single day.

The green **+** and red **−** totals count words added and removed across thoughts, captions, reflections and attached TXT files. All words in a new entry, reflection or newly attached file count as additions. For an edit, Thenfold compares the saved text with its previous version, even if you saved that version before the period began. If you add a word and later remove it, both changes count.

The overview counts each new or edited entry once. Each time you write, edit, or clear a thought or caption, the text change count goes up by one. Adding, replacing, or removing a photo counts as one photo change. Reflections count separately, even when you reply to an older version.

On Android, the overview also counts each TXT file added, updated, renamed or removed. The details show the filename and highlight changes in the file. If a copy is missing or damaged, Thenfold flags the affected comparison and leaves its words out of the totals.

Scroll down to read the changes, newest first. Added text appears in green and removed text appears in red with a strikethrough. Changes to punctuation, spacing, and emoji are highlighted too, even when the word counts stay the same. To compare two specific versions, open **History** on Android or **Compare** on desktop and choose the older and newer versions.

## Android privacy

Thenfold is built to work offline. It stores your entries, every saved version, your reflections, copies of the photos and TXT files you add, and your settings in private app storage on your device. You can write entries, browse **As of…** views, compare versions, receive memory recaps, create share cards, and import or export local backups without signing in or connecting to the internet.

You choose where to save a backup or TXT copy and which app receives a shared card. If you pick a cloud file or choose an online destination through Android's file picker or share menu, that service may need an internet connection.

Thenfold opts out of Android's automatic cloud backup. Clearing the app's data or uninstalling it deletes the journal stored in the app.

## Set up automatic memory recaps on Android

Open **Settings** → **Automatic memory recaps** and choose **Daily**, **Weekly**, **Monthly**, **Random**, or **Off**. Recaps are off by default. **Random** chooses a new interval of 2 to 14 days each time.

Under **Versions to show**, you can include any saved version, limit recaps to earlier versions, or use only the latest version of each entry. Thenfold chooses a version at random and avoids showing the same version twice in a row when another one is available. If no version qualifies, that recap is skipped.

Recaps appear inside Thenfold while the app is open. If you allow notifications, Thenfold can also show a recap in the Android notification shade while the app is in the background. Android may delay background delivery. With password protection enabled, the notification shows a reminder and the memory opens after you unlock Thenfold. Tap **How do I see this today?** to write a Revisit reflection on the exact version shown. If you open a recap from an **As of…** view, Revisit opens in the current journal.

## Lock Thenfold with a password on Android

Open **Settings** → **Password protection** → **Set password**. Choose a password of 8 to 256 characters and enter it again to confirm. Once enabled, Thenfold asks for your password the next time you open it or return after switching apps. Thenfold hides its content in screenshots and the recent apps screen while protection is on.

To change the password or turn off protection, return to **Password protection** in Settings and enter your current password. Keep it somewhere safe so you can reopen your journal.

The app password controls access to Thenfold on this device. [Encrypted backups](#back-up-or-move-your-history) have their own passwords. Anyone with access to unencrypted ZIPs, TXT copies or shared cards can open them.

## Share a card on Android

Open an entry or its **History** and tap **Share**. Choose one saved version or turn on **Include two versions** and choose an older and a newer version. The preview shows the selected versions' text, photos, and timestamps on a single PNG image with **Thenfold** at the top. Long text may be shortened to fit the image. Tap **Share** again and choose any app that accepts images from Android's share menu.

Share cards leave out TXT filenames and contents.

## Back up or move your history

Open **Settings** → **Export history**. Thenfold checks your saved versions, photos, TXT files and reflections. On Android, choose how to save them.

- **Encrypted backup (.thenfold)** protects the entire history ZIP, including the filenames inside it. Choose a strong password of 8 to 256 characters, enter it again and tap **Continue**. Then choose where to save the file. Open it with Thenfold on Android. Standard ZIP tools and the desktop app cannot open it.
- **Unencrypted ZIP** creates a regular history ZIP that you can import on Android or desktop. Anyone with the file can read your history. This is also the format the desktop app exports.

**Keep the backup password somewhere safe.** Thenfold does not store it or offer a reset. Changing the app lock has no effect on existing backups. To use a new password, export a new encrypted backup. Previous files keep their original protection.

On the receiving device, open **Settings** → **Import history** and choose the file. On Android, Thenfold recognizes encrypted backups automatically and asks for the password used at export. If the password is wrong or the encrypted file fails verification, Thenfold leaves the journal unchanged. Check the password or try another copy.

Thenfold checks a private copy before adding anything to your journal. A complete backup adds missing records and skips identical copies. If the same record differs between the backup and your journal, the entire import stops and your history stays unchanged.

### What a backup contains

The Android export summary includes the number of distinct TXT files. Identical copies share one file in the backup. Each version keeps its own filename and points to the exact bytes you selected.

For each encrypted backup, Thenfold derives a fresh key using PBKDF2-HMAC-SHA256 with a random salt and 600,000 iterations. AES-256-GCM encrypts and authenticates the ZIP in 64 KiB segments. The backup’s own filename and size remain visible. Encryption applies only to the exported file.

Each version and reflection you save or import includes a checksum of its contents and its path within the journal. Thenfold verifies it whenever it reads or exports the record. This catches changes to the text, files moved to another entry, renumbered versions and renamed reflections. Moving the whole journal leaves these checks intact.

Older records already on your device may have a checksum that covers only the contents or no checksum at all. Thenfold still verifies any existing checksum and checks the text for valid UTF-8. It cannot detect every change to those records or tell whether they have been moved.

New backups include a SHA-256 checksum for each file and its path. This helps detect accidental changes even if the ZIP was unpacked and repacked. Thenfold can still read older backups using their original checks. Update Thenfold on the receiving device before importing a new backup, as older releases cannot read the new format.

### Recover memories during export or import

If Thenfold finds damaged or missing records, it stops the export or import. When it can recover part of the history, Settings shows what it can keep and how many files the copy will omit.

Tap **Repair a copy**. On Android, you can encrypt the copy when recovering a journal or an unencrypted ZIP. For an encrypted source, enter its password again. The copy keeps that password. Thenfold checks that the source has not changed since you reviewed the counts. The repair leaves your journal and the original backup untouched.

- **During export**, if the journal has changed, tap **Export history** again to review the updated counts. Once you have saved the copy, use **Import history** on another device to restore the recovered memories.
- **During import**, tap **Import repaired copy** to add the recovered memories, or choose the new file later with **Import history**. The usual checks for damaged or conflicting records still apply.

For each entry, the copy keeps consecutive versions starting at version 1. It stops at the first missing or damaged version, including a version whose photo or TXT file is missing or damaged. It keeps the photos, TXT files and intact reflections linked to the retained versions. Other entries are checked independently.

If Thenfold cannot authenticate an encrypted backup or verify even one version, it offers no repair. Try another backup if you have one.

## Build and test the desktop app

Build on Linux with Bash, a full JDK 17 or 21, GNU core utilities, `taskset` and `flock`. The script uses `JAVA_HOME` when set and otherwise looks on `PATH`. GitHub Actions uses JDK 21. The optional window tests also need Xvfb and `xauth`.

```bash
./desktop/build.sh                 # Build the JAR, then run core and desktop tests
./desktop/build.sh build           # Build the JAR only
./desktop/build.sh gui-test        # Also test the Swing windows at 1280 × 900 and 1920 × 1080
java -jar desktop/build/thenfold-desktop.jar
```

The desktop script compiles `core/src/main/java` and the Swing app in `desktop/src/main/java` for Java 11. It bundles both with the desktop resources in one executable JAR. Tests run against that JAR, starting with the existing `CoreTests` and continuing with `desktop/src/test/java`. The script uses one CPU core and one worker. It needs no Android SDK, Android sources or files from the root build directory.

The [desktop workflow](.github/workflows/desktop.yml) runs the full suite, rebuilds with the same JDK in a separate directory and compares both JARs byte for byte. It publishes the verified JAR as the `thenfold-desktop` workflow artifact. The Android workflow and the root build script have their own inputs and outputs.

## Build and test the Android app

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

To test app startup, share-card rendering, history backups, Chronicle Diff, and Revisit drafts on an Android emulator or test device, build and install both APKs. Run `MainActivityTests` on Android 10 (API 29) to check startup and the app and backup password forms. `HistoryTransferTests` covers both backup formats, password errors, damaged files and repaired copies. `ChronicleDiffPageTests` also covers TXT draft recovery, file previews and highlighted file changes in English, German and French.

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
