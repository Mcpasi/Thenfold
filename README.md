# Thenfold

![Java](https://img.shields.io/badge/Language-Java-E76F00?style=for-the-badge&logo=openjdk&logoColor=white)
![Android](https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white)

Thenfold is a journal for your thoughts, photos, and the memories that go with them. When you save an edit, Thenfold creates a new dated version. You can compare any two versions in an entry's history. Thenfold highlights text changes and shows changed photos side by side.

To see your chronicle as it looked on an earlier date, tap **As of…** and choose a date. The read-only view shows entries, versions, photos, and reflections through the end of that day in your device's time zone. Tap **Now** to return to your current chronicle.

To answer your past self, open **History** and tap **How do I see this today?** on the version you want to revisit. This also works for entries with a single version. Thenfold dates your reflection and links it to that exact version. Tap the reflection count in History to read your replies alongside the original text and photo.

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

On your old device, open **Settings** → **Export history** and save the ZIP file somewhere you can access from your new device. The backup includes every saved entry, all versions and their photos, and all reflections. On your new device, open **Settings** → **Import history** and choose the ZIP file.

Import adds missing records and skips identical copies. If the same record differs between the backup and the device, Thenfold stops the import and keeps the existing history.

## Building and testing

To build on Linux, you need JDK 17 or later, Android SDK Platform 36, and Android SDK Build Tools that include `aapt2`, `d8`, `zipalign`, and `apksigner`. The build script looks for a local SDK installation. Set `ANDROID_HOME` to use a specific SDK path. Thenfold runs on Android 9 and later.

```bash
./build.sh        # Build the APK, then run the Java tests
./build.sh build  # Build the APK and Java core
./build.sh test   # Run the Java tests without the Android SDK
```

The APK is signed with a local debug key and is available at `build/thenfold-debug.apk`. The `build/thenfold-core.jar` file contains the models, storage, password protection, recap scheduling, and text comparison logic for the JVM. The Android UI, photo picker, and notification delivery live in `app`. The platform-independent Java code and its tests live in `core`. The app version is set in the [Android manifest](app/src/main/AndroidManifest.xml).

To run the share-card rendering test on an Android emulator or test device, build and install both APKs.

```bash
./build.sh android-test-apk
adb install -r build/thenfold-debug.apk
adb install -r build/thenfold-android-tests.apk
adb shell am instrument -w de.thenfold.android.tests/de.thenfold.android.ShareCardRenderingTests
```

## License

Copyright (C) 2026 Pascal Kuster (Mcpasi).

Thenfold is licensed under the GNU General Public License, version 3 (GPL-3.0-only). See [LICENSE](LICENSE).
