# Changelog

## 0.1.0-beta.1

**It will not be released until stability has been fully achieved for imports and exports, as well as for the ZIP data format.**

### Added on Android

- **Export history** now lets you protect a backup with its own password. The encrypted `.thenfold` file includes every version, reflection, photo and TXT attachment. **Import history** asks for the password and verifies the backup before adding anything. You can also encrypt repaired copies. Unencrypted ZIP backups remain available for use with Thenfold Desktop.

### Fixed on Android

- **Import history** now checks the length of the selected `.thenfold` document when a storage provider keeps it inside a larger file. Previously, extra data after the document could make Thenfold reject a complete backup or ask for a password for an incomplete one.
- **Import history** no longer asks for a password when a `.thenfold` export stops after a full encrypted block and leaves too few bytes to verify the final block.
- **Import history** no longer asks for a password when an interrupted `.thenfold` export is too short to contain the ZIP headers and the required history manifest.
- The app lock now masks passwords correctly when you enter or change them. Previously, setting the fields to a single line could make the password visible.
- Thenfold now checks local checksums when reading saved versions and reflections. If the latest version fails the check, the chronicle shows the most recent readable version. **As of…** and **Chronicle Diff** stop at the first damaged version of each entry and skip damaged reflections.
- Entries and reflections now follow the same UTF-8 rules. Saving rejects incomplete characters, such as half an emoji, before copying photos or TXT files. When reading saved text, Thenfold rejects malformed UTF-8 and preserves intentional replacement characters (U+FFFD).
- Local checksums now cover the location of each newly saved or imported version and reflection. Thenfold detects files moved to another entry, renumbered versions and renamed reflections. Older records remain readable with their original checks.
- When you keep a photo while editing an entry, Thenfold now checks the saved copy just as it checks TXT attachments. If the photo is missing or damaged, saving stops before Thenfold writes a new version or TXT file. You can select the original photo again to restore it, choose another photo or remove it.

## 0.0.19-alpha.4

### Added on Android

- Attach a TXT file to an entry and tap its name to read it or save a copy. Replace or remove it in a later version and compare the files in **History**. **Chronicle Diff** shows file changes and includes them in the word totals. History ZIPs now include TXT attachments on export and restore them on import.
- You can now select “French” in the settings section

### Fixed

- A shortened `.txt` extension in a history ZIP with checksums no longer blocks **Repair a copy**. Thenfold skips the misnamed attachment and keeps earlier versions and other verified entries. Export now counts the omitted file and checks it for changes before repair.
- When you only change the formatting of a long TXT file or entry, **History** and **Chronicle Diff** now leave unchanged words unmarked. Previously, moving a line of dashes could make a heading count as both added and removed.
- When you move a divider above a heading and edit a word elsewhere in a long TXT file, **History** now leaves the heading unmarked and **Chronicle Diff** counts only the word you changed.

### Fixed on Android

- **History** and **Chronicle Diff** now warn you when a saved TXT file is missing or damaged, even if only its name changed between versions.
- When you edit only a thought or photo, **History** and **Chronicle Diff** now flag a missing or damaged TXT attachment without counting it as a file change.

### Fixed on desktop

- Entries with only a TXT attachment now show the filename in the sidebar and in the entry itself. Previously, they appeared as “Photo memory” and opened to a blank page.

## 0.0.18-alpha.2

### Fixed

- If an entry’s latest version is unreadable, the current chronicle now shows its most recent readable version. If none are readable, only that entry is hidden. Other entries still open normally.
- Export now detects shortened or altered text in newly saved or imported versions and reflections, even if the text is still readable. **Repair a copy** skips the damaged records and keeps earlier intact versions.
- **Chronicle Diff** no longer counts unchanged words as both added and removed when you make many edits throughout a long entry, even if you only change punctuation.

### Fixed on Android

- When you use a keyboard in a small window, returning from **Settings** now keeps your place in the chronicle even if only the header was visible. Previously, the list could jump to the first entry.
- **History** now keeps your place when you return from **Revisit** or the share card preview. Previously, the comparison jumped back to the top.
- You now keep your place in an entry when you return from **History**, the share card preview, or the editor without changing the entry.

## 0.0.17-alpha.2

### Fixed on Android

- The chronicle now keeps your place when you return from an unchanged entry, even if you tapped **Save** in the editor.
- Rotating your device while writing an entry or a reflection now keeps the cursor and any selected text in place.
- **Chronicle Diff** now keeps your place in the summary or the list of changes when you rotate your device.

## 0.0.16-alpha.2 & 0.0.16-alpha-desktop

### Fixed

- **Revisit** now keeps your draft open if it contains an incomplete Unicode character, such as half of an emoji. Previously, saving could silently replace it with a question mark.
- **Revisit** no longer saves blank reflections containing only control characters such as NUL (U+0000), even when mixed with spaces or line breaks.
- When you retry a save, **Revisit** now checks the saved text for invalid UTF-8. Previously, it could report success despite a damaged file if your draft contained the replacement character (U+FFFD).
- **As of…** and **Chronicle Diff** now skip reflections with invalid UTF-8 text, including those cut off in the middle of a character.
- If a damaged reflection file has no text left or contains only whitespace, **As of…** now skips the blank reflection and **Chronicle Diff** no longer counts it. Other reflections remain visible.
- If a damaged version has only whitespace left and no photo, **As of…** and **Chronicle Diff** now show only earlier versions of that entry and their reflections.

## 0.0.15-alpha.2

### Changed on Android

- Thenfold now follows your device’s light or dark theme. Shared cards keep their original colors in both modes.
- The chronicle shows your entry count above **Diff** and **As of…**. Day headings include the weekday, and entries show longer text previews and larger photo thumbnails.
- The editor highlights the active field. History, Chronicle Diff, and Settings group related controls and stack them when space is tight or you use larger text.

### Fixed on Android

- Chronicle previews now show the entry text even when the first few lines contain only non-breaking or zero-width spaces.
- Share cards now skip leading blank lines that contain zero-width spaces so the entry text stays visible in both the preview and the shared image.
- If a new entry contains only whitespace and no photo, you can now go back or open a memory recap without being asked to discard changes.

## 0.0.14-alpha.2 & 0.0.14-alpha-desktop

### Fixed

- If a truncated version file contains neither text nor a photo, **As of…** and **Chronicle Diff** now show only earlier versions of that entry and their reflections.
- A misnamed version file no longer prevents **As of…** or **Chronicle Diff** from loading. If the file leaves a gap, both views still show earlier versions, their reflections, and other entries.
- Export now warns you about entry folders stored directly under the top-level `revisits/` folder. Previously, it could report an empty backup as complete. During export or when importing a backup with checksums, **Repair a copy** skips the misplaced entries and keeps the other verified records.
- Export now warns you about versions and reflections stored in `photos/photos/`, `entries/<id>/photos/`, or `entries/<id>/revisits/photos/`. During export or when importing a backup with checksums, **Repair a copy** skips these files and keeps the other verified records.
- Photos stored at the top level, directly in `entries/`, or alongside versions or reflections no longer block **Repair a copy** when importing a backup with checksums. Export now counts these misplaced photos as omitted files and checks them for changes before saving a repaired copy.
- Export now warns you when an `entries` folder is inside an entry or its `revisits` folder. During export or when importing a backup with checksums, **Repair a copy** skips the misplaced entries and keeps the other verified versions, reflections, and photos.
- Export now counts photos stored under `entries/<id>/photos/` or `entries/<id>/revisits/photos/` as omitted files and checks them for changes before saving a repaired copy. When importing a backup with checksums, **Repair a copy** skips those photos and any versions and reflections that depend on them. Other verified records remain available.
- Export now warns you about reflections in a top-level `revisits/` folder or in `photos/revisits/`. **Repair a copy** skips these files and keeps the other verified records during export and when importing a backup with checksums.
- Export now warns you about reflections stored under `revisits/revisits/`. During export or when importing a backup with checksums, **Repair a copy** skips those reflections and keeps the verified versions, photos, and other reflections.
- During export or when importing a backup with checksums, **Repair a copy** now skips photos stored under `entries/photos/` or `photos/photos/` and any versions and reflections that depend on them. Earlier versions and other verified entries remain available. Export counts the misplaced photos among the omitted files and checks them for changes before saving the copy.

## 0.0.13-alpha.2

### Fixed

- Export now warns you about entries stored under `photos/entries`, even if the backup would otherwise be empty. During export or when importing a backup with checksums, **Repair a copy** skips the misplaced entries and keeps the other verified entries, reflections, and photos.
- Export now warns you if an entry folder is inside `photos` instead of `entries`. During export or when importing a backup with checksums, **Repair a copy** skips the misplaced folder and keeps the other verified entries, reflections, and photos.
- Export now warns you if one entry folder is inside another. During export or when importing a backup with checksums, **Repair a copy** skips the nested folder and keeps the verified versions, reflections, and photos of the outer entry.
- Export now warns you if an entry folder is inside another entry's `revisits` folder. During export or when importing a backup with checksums, **Repair a copy** skips the misplaced entry and keeps the other entry's verified versions, reflections, and photos.
- Export now warns you if entries are stored under `entries/entries`, even if the backup would otherwise be empty. During export or when importing a backup with checksums, **Repair a copy** skips the misplaced entries and keeps the other verified entries, reflections, and photos.
- Revisit now rejects blank reflections made up of invisible combining grapheme joiners (U+034F), even when mixed with whitespace.
- Revisit now treats invisible emoji tags as blank input when they appear alone or with whitespace. Complete flag emoji are saved unchanged.
- Revisit no longer asks you to discard a blank reflection when you go back or open a memory recap, even if spaces or line breaks remain after you delete the text.
- Fixed a crash on Android 10 when starting Thenfold or opening a password form.

## 0.0.12-alpha.1

### Added

- **Chronicle Diff** lets you review changes across your journal for any date range. Tap **Diff** in the chronicle to see words added and removed, new or edited entries, text changes, new reflections, and photo changes.
- Scroll through each saved change, including edits you later undid. Additions appear in green and removals in red. You can still compare any two versions of an entry in **History**.

### Fixed

- **Chronicle Diff** now highlights punctuation emoji such as ‼️ and ⁉️ in full. Changing them next to a word no longer inflates the word counts.
- **Chronicle Diff** no longer counts an unchanged word as both added and removed when you add or remove ℹ️ next to it.
- **Chronicle Diff** no longer counts a word as added and removed when you move an emoji past it, as in “Coffee ☕” → “☕ Coffee”.
- **Chronicle Diff** now keeps unchanged words out of the totals when you add or remove many blank lines in a long entry.
- **Chronicle Diff** now highlights only the changed spacing when you replace many line breaks with spaces in a long entry. The word counts stay the same.

## 0.0.11-alpha.1

### Added

- History imports and exports now show the result in Settings, including counts of verified versions, reflections, and photos. Thenfold tells you when it finds damage or cannot safely process a backup.
- **Repair a copy** saves recoverable memories from a damaged or incomplete backup in a new ZIP. You can review the counts before saving and import the repaired copy separately. The original ZIP and your journal stay unchanged during repair.
- **Export history** now offers **Repair a copy** when records in your journal are damaged or missing. Review what can be saved and what will be left out, then save the verified memories in a new ZIP. Thenfold checks for changes before saving and leaves your journal untouched.
- New history backups include SHA-256 checksums for file contents and paths. Thenfold still imports earlier backups. Update the receiving device before transferring a new backup.

### Fixed

- **Repair a copy** now recovers verified entries from backups with file checksums even when the ZIP contains extra versions, reflections, or photos. The repaired copy omits those extra files.
- If a reflection file has an invalid ID in a backup with checksums, **Repair a copy** now skips that file and keeps the other verified memories.
- If a version file has an invalid number in a backup with checksums, **Repair a copy** now keeps earlier versions of that entry and other verified entries.
- In backups with checksums, a damaged photo filename no longer prevents **Repair a copy** from recovering earlier versions and other verified entries.
- If an entry folder has an invalid ID in a backup with checksums, **Repair a copy** now skips that folder and recovers the other verified entries and their reflections.
- Export now flags version and reflection files with extensions such as `.REV` or `.Revisit` that it previously skipped without warning. When importing a backup with checksums, **Repair a copy** now skips those files and keeps the other verified records.
- Export now warns you if a reflection folder is named `Revisits` instead of `revisits`. **Repair a copy** skips the reflections in that folder and keeps the other verified records, both during export and when importing a backup with checksums.
- Export no longer reports a complete backup when entries are stored under `Entries` instead of `entries`. During export or when importing a backup with checksums, **Repair a copy** skips the misnamed folder and keeps the other verified entries and reflections.
- If a photo folder is named `Photos` instead of `photos`, **Repair a copy** now keeps earlier versions and other verified entries during export and when importing a backup with checksums. Export also counts the misplaced photos and checks them for changes before saving the copy.
- Export now warns you when a reflection is stored alongside version files instead of in the `revisits` folder. During export or when importing a backup with checksums, **Repair a copy** skips the misplaced reflection and keeps the other verified records.
- Export now warns you when a version file is in the `revisits` folder. During export or when importing a backup with checksums, **Repair a copy** skips the misplaced version and keeps earlier versions, their reflections, and other verified entries.
- Export now warns you when versions or reflections are stored directly in `entries` outside their entry folders. During export or when importing a backup with checksums, **Repair a copy** skips those files and keeps the other verified records.
- Export now warns you about versions or reflections stored in `photos`. During export or when importing a backup with checksums, **Repair a copy** skips those misplaced files and keeps the verified versions, reflections, and photos.
- Export now warns you when versions or reflections are stored at the top level of the journal. **Repair a copy** skips these misplaced files and keeps the other verified records during export or when importing a backup with checksums.
- Export now warns you when an entire entry folder is at the top level of the journal instead of inside `entries`. During export or when importing a backup with checksums, **Repair a copy** skips the misplaced folder and keeps the other verified entries and reflections.

## 0.0.10-alpha.1

### Fixed

- Share cards now show entry text that was hidden by leading blank lines in the preview and shared image.
- Thenfold now stops importing or exporting history if a saved version contains neither text nor a photo.
- History imports and exports now stop if a saved reflection is missing its text.
- Thenfold now stops importing or exporting history if an entry or reflection contains invalid UTF-8 text.
- History imports and exports now stop if a reflection or a version without a photo contains only spaces, tabs, or line breaks.
- Thenfold now rejects photo references with invalid UTF-8 encoding when importing or exporting history.
- If a saved version is missing, **As of…** now shows only the versions before the gap and their reflections.
- If a saved version has an incomplete timestamp, **As of…** now shows earlier versions and other entries instead of failing to load the chronicle.
- If a reflection has an incomplete timestamp, **As of…** now skips it so you can still open the entry's history and read the other reflections.
- An incomplete photo reference no longer prevents **As of…** from loading the chronicle. Earlier versions and their reflections remain available.
- A photo reference with invalid characters no longer prevents **As of…** from showing earlier versions, their reflections, and other entries.
- If a saved version has an invalid file signature, **As of…** now shows earlier versions, their reflections, and other entries.
- **As of…** now skips reflections with an invalid file signature or version number so you can still open the entry's history and read the other reflections.
- If a reflection file has an invalid name, **As of…** now skips it and shows the entry's history and other reflections.

## 0.0.9-alpha.1

### Added

- Set up automatic memory recaps in Settings with daily, weekly, monthly, or random delivery. Choose which saved versions can appear or turn recaps off.
- Recaps appear in Thenfold while you use the journal and can appear as Android notifications in the background. Use **How do I see this today?** to write a Revisit reflection on the version shown.

### Fixed

- Memory recap previews now show the entry text even when it starts with non-breaking spaces or other Unicode whitespace.
- Shortening memory recap previews now keeps emoji and accents intact in the app and Android notifications.
- Memory recap previews now show the saved text after leading zero-width spaces in the app and Android notifications.
- Recap settings now save your last choice if you change the frequency or version filter again before the previous choice finishes saving.
- Android recap notifications now show a reminder when the preview is empty and the saved version has no photo.
- Android recap notifications now show a reminder when a saved photo cannot be loaded and there is no entry text to display.
- Android recap notifications now show a reminder or photo label when the entry text contains only invisible characters such as directional marks and joiners.

## 0.0.8-alpha.1

### Fixed

- Thenfold now rejects entries without a photo when their text consists only of whitespace, including Unicode Next Line characters (U+0085).
- Thenfold now restores history backups repacked inside a timestamped top-level folder such as `Thenfold 2026-01-03 08:17`.
- Thenfold now restores repacked history backups with extra `./` components in their ZIP paths.
- Thenfold now restores repacked history backups that contain `.DS_Store` files from macOS Finder.
- Thenfold now restores repacked history backups that contain macOS AppleDouble metadata in the `__MACOSX` folder.
- Selecting the original photo again now repairs a damaged copy in the journal so you can export your history.
- When you replace a flag emoji such as the flag of Scotland or Wales, the version comparison now highlights both the old and new emoji in full.
- The version comparison now highlights both emoji in full when you replace the head-shaking emoji (🙂‍↔️) with a smiling face (🙂), or the other way around.
- The version comparison now leaves unchanged text unmarked between small edits far apart in a long entry.

## 0.0.7-alpha.1

### Added

- Set an optional password in Settings to lock Thenfold when you leave it and require the password when you return. Changing the password or turning off protection requires the current password.

### Fixed

- Thenfold now rejects new passwords made up only of whitespace and invisible Unicode variation selectors.
- Thenfold now rejects Unicode line breaks when you set or change a password.
- The Java core now creates missing storage directories when saving the first password.
- The Java core now saves and updates passwords when its settings are stored on a Java NIO ZIP file system.

## 0.0.6-alpha.1

### Added

- Share one saved version or choose an older and a newer version from the same entry. Preview a Thenfold image card with the selected versions' text, photos, and timestamps, then send it to an app of your choice through Android's share menu.

### Fixed

- Turning off **Include two versions** on a share card now keeps the version you selected before adding the second one.
- If the device time zone changes while a share card from the current chronicle is open, Thenfold refreshes the preview and uses the updated dates and times in the shared image.
- When Thenfold follows the device language, an open share card now updates the date and time format in both the preview and the shared image after a language change.
- If the time zone or display language changes after you open a share card, one tap on **Share** now opens Android's share menu with the updated image.

## 0.0.5-alpha.1

### Added

- Use **As of…** to browse the chronicle as it looked through the end of an earlier day, including the versions, photos, and reflections available then. The view is read-only. Tap **Now** to return to the current chronicle.

### Fixed

- **As of…** now includes changes saved during the repeated part of a day when the clocks go back across midnight.
- Choosing a date in **As of…** now uses the device's current time zone, even if it changed while Thenfold was open.
- Confirming the same **As of…** date from an entry, its version history, or a reflection now returns to the chronicle for that date.
- Restoring an **As of…** view after a device time zone change now keeps the time zone used to select the date, so the same versions and reflections remain visible.
- When the clocks go back across midnight, **As of…** now hides entries, versions, and reflections dated the following day.

## 0.0.4-alpha.1

### Added

- Export and import your complete journal history as a ZIP file from Settings. The backup includes all entries, versions, photos, and reflections so you can restore them on another device.

### Fixed

- Thenfold now imports repacked history backups that contain ZIP entries for their folders.
- Thenfold now restores repacked history backups whose ZIP paths start with `./`.
- Thenfold now restores history backups repacked with all backup files inside a single top-level folder.
- Thenfold now restores repacked history backups with accented folder names stored in legacy ZIP encodings such as CP437.

## 0.0.3-alpha.1

### Added

- Revisit lets you respond to a past version of an entry from History. Each reflection has its own date and links to the exact version you chose, preserving the original text and photo.
- History now opens for entries with a single saved version.

### Fixed

- Revisit now rejects blank reflections that contain only whitespace, including zero-width spaces.
- Revisit now treats invisible text-direction marks as blank input when they appear alone or with whitespace.
- Revisit now treats word joiners, zero-width joiners, and zero-width non-joiners as blank input when they appear alone or with whitespace.
- Revisit now treats the Unicode Next Line character (U+0085) as whitespace when checking for empty reflections.
- Revisit now treats soft hyphens (U+00AD) as blank input when they appear alone or with whitespace.
- Revisit now treats Unicode variation selectors as blank input when they appear alone or with whitespace.
- The version comparison now highlights the full emoji when its skin tone changes, including joined emoji such as 👩🏽‍💻.
- The version comparison now highlights changed keycap emoji such as #️⃣, *️⃣, and 1️⃣ in full, even next to words or other keycaps.

## 0.0.2-alpha.1

### Added

- You can now choose German or English as your app language in Settings. Thenfold remembers your choice. By default, it follows your device's language preferences and falls back to English.

### Fixed

- When one country flag replaces another, the version comparison now highlights both flags in full.
