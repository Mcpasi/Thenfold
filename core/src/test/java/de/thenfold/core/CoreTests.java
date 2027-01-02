package de.thenfold.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public final class CoreTests {
    private static int passed;
    private static final Instant FIRST_DATE = Instant.parse("2026-01-03T08:17:12Z");
    private static final Instant SECOND_DATE = Instant.parse("2026-01-05T13:22:05Z");
    private static final byte[] FIRST_PHOTO = {11, 12, 13, 14};
    private static final byte[] SECOND_PHOTO = {21, 22, 23, 24};
    private static final String SCOTLAND_FLAG =
            "🏴\uDB40\uDC67\uDB40\uDC62\uDB40\uDC73\uDB40\uDC63\uDB40\uDC74\uDB40\uDC7F";
    private static final UUID REPACKED_ENTRY = UUID.fromString("cc5f2844-c8ac-4267-975b-b26c9632da8c");

    public static void main(String[] args) throws Exception {
        run("Text, timestamps, and versions survive a restart", CoreTests::reopenJournal);
        run("Imported photos remain available in their versions", CoreTests::preservePhotos);
        run("TXT attachments survive edits, restarts and historical views", () -> withJournal(TextFileTests::versions));
        run("History and Chronicle Diff compare TXT contents independently of captions",
                () -> withJournal(TextFileTests::comparisons));
        run("Moving a divider in a long TXT file leaves the heading and word counts unchanged",
                () -> withJournal(TextFileTests::movedDivider));
        run("Moving a divider and editing a word in a long TXT file counts only the edited word",
                () -> withJournal(TextFileTests::movedDividerWithWordEdit));
        run("History and Chronicle Diff flag damaged or missing TXT files after a rename",
                () -> withJournal(TextFileTests::unreadableRenamedFile));
        run("History and Chronicle Diff flag unreadable TXT files when only the thought changed",
                () -> withJournal(TextFileTests::unreadableKeptFile));
        run("TXT files require safe names, valid UTF-8 and bounded input", () -> withJournal(TextFileTests::validation));
        run("A damaged TXT file leaves other changes readable and can be reselected",
                () -> withJournal(TextFileTests::damagedFile));
        run("Saving an edit checks a kept photo before writing the version or a new TXT file",
                CoreTests::rejectDamagedKeptPhoto);
        run("A linked photo cannot be kept and can be replaced with a local copy",
                CoreTests::rejectLinkedPhoto);
        run("Selecting the original photo again repairs a damaged saved photo", CoreTests::repairDamagedPhoto);
        run("Saving an unchanged entry keeps its existing version", CoreTests::skipUnchanged);
        run("The chronicle shows the most recently saved entry first", CoreTests::orderChronicle);
        run("A truncated latest version leaves the previous version and other entries readable",
                () -> currentChronicleWithDamagedLatest(file ->
                        Files.write(file, Arrays.copyOf(Files.readAllBytes(file), JournalRecord.HEADER_BYTES - 1))));
        run("A changed version with readable text cannot be shown, edited or revisited",
                CoreTests::rejectChangedVersion);
        run("An invalid photo key in the latest version leaves the current chronicle readable",
                () -> currentChronicleWithDamagedLatest(file -> damagePhotoKey(file, (byte) 'x')));
        run("A malformed UTF-8 photo key in the latest version leaves the current chronicle readable",
                () -> currentChronicleWithDamagedLatest(file -> damagePhotoKey(file, (byte) 0xff)));
        run("An entry with no readable version does not block the rest of the current chronicle",
                CoreTests::currentChronicleWithUnreadableEntry);
        run("The chronicle shows entries in the order they had on the selected date",
                CoreTests::chronicleAsOf);
        run("The as-of view shows earlier text and photos while preserving the full history",
                CoreTests::entryAsOf);
        run("The as-of view shows only reflections already saved for visible versions",
                CoreTests::revisitsAsOf);
        run("Rolling back the clock keeps later versions hidden at the earlier cutoff",
                CoreTests::asOfAfterClockChange);
        run("A missing version keeps later edits and their reflections out of the as-of view",
                CoreTests::asOfWithMissingVersion);
        run("The as-of view stops before a text-only version whose entire text is missing",
                () -> asOfWithBlankVersionText(""));
        run("The as-of view stops before a text-only version with only whitespace left",
                () -> asOfWithBlankVersionText(" \t\n\u00A0"));
        run("An invalid version filename leaves earlier versions and other entries readable in the as-of view",
                CoreTests::asOfWithInvalidVersionName);
        run("An invalid version signature leaves earlier versions and other entries readable in the as-of view",
                () -> asOfWithDamagedRevisionHeader(record -> {
                    record[0] ^= 1;
                    return record;
                }));
        run("A truncated version timestamp leaves earlier versions and other entries readable in the as-of view",
                CoreTests::asOfWithTruncatedTimestamp);
        run("A truncated photo reference leaves earlier versions and their reflections readable in the as-of view",
                () -> asOfWithDamagedRevisionHeader(record -> Arrays.copyOf(record, record.length - 1)));
        run("An invalid photo reference leaves earlier versions and their reflections readable in the as-of view",
                () -> asOfWithDamagedRevisionHeader(record -> {
                    record[record.length - 1] = 'x';
                    return record;
                }));
        run("A truncated reflection timestamp leaves other reflections readable in the as-of view",
                () -> asOfWithDamagedRevisitHeader(record ->
                        Arrays.copyOf(record, 2 * Integer.BYTES + Long.BYTES - 1)));
        run("The as-of view skips a truncated reflection with only whitespace left",
                () -> asOfWithTruncatedRevisit(" \t\n\u00A0A", "The lake froze over"));
        run("The as-of view skips a truncated reflection with no text",
                () -> asOfWithTruncatedRevisit("A", "The lake froze over"));
        // Cutting the last byte of é makes both reflections look identical with lenient decoding.
        run("The as-of view skips malformed UTF-8 in reflections but keeps a literal replacement character",
                () -> asOfWithTruncatedRevisit("Café", "Caf\uFFFD"));
        run("A reflection with version number zero leaves other reflections readable in the as-of view",
                () -> asOfWithDamagedRevisitHeader(record -> {
                    ByteBuffer.wrap(record).putInt(Integer.BYTES, 0);
                    return record;
                }));
        run("An invalid reflection signature leaves other reflections readable in the as-of view",
                () -> asOfWithDamagedRevisitHeader(record -> {
                    record[0] ^= 1;
                    return record;
                }));
        run("An invalid reflection file name leaves other reflections readable in the as-of view",
                () -> asOfWithDamagedRevisitFile(file -> Files.move(file, file.resolveSibling("invalid.revisit"))));
        run("The as-of date includes the full local day during daylight saving time changes", CoreTests::asOfLocalDay);
        run("The as-of date includes time after a clock rollback across midnight",
                CoreTests::asOfAfterMidnightRollback);
        run("The as-of date excludes the first minute of the next day during a clock rollback",
                CoreTests::asOfExcludesNextDayDuringMidnightRollback);
        run("Stale edits leave saved versions intact", CoreTests::rejectStaleSave);
        run("An interrupted photo import leaves the existing version intact", CoreTests::interruptedImport);
        run("Entries without attachments need text or a photo", CoreTests::requireContent);
        run("Entries without a photo reject blank text containing Unicode Next Line characters",
                CoreTests::rejectEntryWithOnlyNextLines);
        run("Entries reject unpaired surrogates before saving photos or TXT files",
                CoreTests::rejectUnpairedSurrogatesInEntry);
        run("A reflection stays linked to its version across edits and restarts",
                CoreTests::revisitPastRevision);
        run("Automatic memory recaps start off for existing journals",
                () -> withJournal(MemoryRecapTests::startsDisabled));
        run("Daily, weekly, and monthly recaps follow the local calendar", MemoryRecapTests::followsLocalCalendar);
        run("Random recaps choose a fresh interval between two and fourteen days",
                MemoryRecapTests::choosesFreshRandomIntervals);
        run("A deferred memory recap advances the schedule once", MemoryRecapTests::advancesFromADeferredDelivery);
        run("Memory recaps select only versions that match the chosen setting",
                () -> withJournal(MemoryRecapTests::observesVersionChoices));
        run("Memory recaps handle empty journals and entries with one version",
                () -> withJournal(MemoryRecapTests::handlesUnavailableVersions));
        run("A reopened recap still creates a reflection on its exact saved version",
                () -> withJournal(MemoryRecapTests::restoresTheSelectedVersion));
        run("Dismissal remembers the previous recap and leaves newer recaps available",
                () -> withJournal(MemoryRecapTests::remembersTheLastVersionAfterDismissal));
        run("Changing the version selection or turning recaps off clears the pending recap",
                MemoryRecapTests::clearsThePendingRecapWhenSettingsChange);
        run("Reflections remain separate and sorted by date", CoreTests::orderRevisits);
        run("Reflections require text and a saved version", CoreTests::validateRevisit);
        run("Retrying a Revisit save distinguishes a literal replacement character from damaged UTF-8",
                CoreTests::retryRevisitWithDamagedText);
        run("Revisit rejects unpaired surrogates and preserves complete emoji",
                CoreTests::rejectUnpairedSurrogatesInRevisit);
        run("Reflections reject text containing only invisible whitespace", CoreTests::rejectBlankRevisit);
        run("Reflections reject text containing only Unicode line breaks", CoreTests::rejectRevisitWithOnlyNextLines);
        run("Reflections reject text containing only soft hyphens", CoreTests::rejectRevisitWithOnlySoftHyphens);
        run("Reflections reject text containing only invisible direction marks",
                CoreTests::rejectRevisitWithOnlyDirectionMarks);
        run("Reflections reject text containing only invisible joiners",
                () -> rejectBlankRevisitCharacters("\u2060\u200C\u200D", "می\u200Cبینم 👩\u200D💻\u2060!"));
        run("Reflections reject combining grapheme joiners alone or with whitespace",
                () -> rejectBlankRevisitCharacters("\u034F", "Back at the cafe\u034F\u0301."));
        run("Revisit rejects ISO control characters alone or with whitespace",
                () -> rejectBlankRevisitCharacters("\u0000\u001B\u007F\u009F", "First line\u0000\nSecond line"));
        run("Reflections reject text containing only variation selectors",
                CoreTests::rejectRevisitWithOnlyVariationSelectors);
        run("Revisit rejects isolated emoji tags and preserves complete flag emoji",
                CoreTests::rejectRevisitWithOnlyEmojiTags);
        run("A backup restores the full history on a new device", CoreTests::restoreHistory);
        run("A version 1 encrypted backup exported on Android opens on the JVM",
                () -> withJournal(EncryptedBackupTests::androidBackup));
        run("Encrypted backups preserve photos, TXT files, versions and reflections across imports",
                () -> withJournal(EncryptedBackupTests::roundTrip));
        run("The smallest encrypted ZIP with a complete manifest can be imported",
                () -> withJournal(EncryptedBackupTests::smallestBackup));
        run("Encrypted backups too short to contain the ZIP headers and manifest are rejected without a password prompt",
                () -> withJournal(EncryptedBackupTests::interruptedExport));
        run("Encrypted exports cut off after full segments are rejected without a password prompt",
                () -> withJournal(EncryptedBackupTests::interruptedSegments));
        run("Encrypted import checks the selected document's length when it shares a file with other data",
                () -> withJournal(EncryptedBackupTests::boundedDocument));
        run("Missing or incorrect passwords and tampered backups leave the journal untouched",
                () -> withJournal(EncryptedBackupTests::rejectInvalid));
        run("Encrypted streams authenticate the end even at a segment boundary",
                EncryptedBackupTests::segmentBoundary);
        run("Encrypted repairs keep the verified records and recheck the original document",
                () -> withJournal(HistoryRepairTests::encryptedRepairs));
        run("History ZIPs preserve exact TXT bytes, names and shared attachments across imports",
                () -> withJournal(HistoryRepairTests::textFileBackup));
        run("Repair isolates missing or damaged TXT files and keeps only verified dependencies",
                () -> withJournal(HistoryRepairTests::textFileRepair));
        run("A truncated TXT extension leaves earlier versions and their attachments available for repair",
                () -> withJournal(HistoryRepairTests::truncatedTextFileExtension));
        run("Import rejects invalid TXT paths, names, sizes and UTF-8 even with a matching file key",
                () -> withJournal(HistoryRepairTests::invalidTextFiles));
        run("Repacked backups with directory entries in the ZIP can be restored",
                () -> restoreRepackedHistory("", StandardCharsets.UTF_8));
        run("Repacked backups with ZIP paths starting with ./ can be restored",
                () -> restoreRepackedHistory("./", StandardCharsets.UTF_8));
        run("Repacked backups with extra ./ components in ZIP paths can be restored", () -> {
            restoreRepackedHistory("Thenfold History/./", StandardCharsets.UTF_8);
            restoreRepackedHistory("./Thenfold History/./", StandardCharsets.UTF_8);
            restoreRepackedHistory("././Thenfold History/", StandardCharsets.UTF_8);
        });
        run("Repacked backups inside a parent folder can be restored", () -> {
            restoreRepackedHistory("Thenfold History/", StandardCharsets.UTF_8);
            restoreRepackedHistory("./Sicherung für Dezember/", StandardCharsets.UTF_8);
        });
        run("Repacked backups inside a timestamped folder can be restored",
                () -> restoreRepackedHistory("Thenfold 2026-01-03 08:17/", StandardCharsets.UTF_8));
        run("Repacked backups with CP437 folder names can be restored",
                () -> restoreRepackedHistory("Sicherung für Dezember/", Charset.forName("IBM437")));
        run("Repacked backups with .DS_Store files can be restored", () -> {
            restoreRepackedHistory("", StandardCharsets.UTF_8, ".DS_Store", "entries/.DS_Store");
            String prefix = "Thenfold History/";
            restoreRepackedHistory(prefix, StandardCharsets.UTF_8,
                    ".DS_Store", prefix + ".DS_Store", prefix + "photos/.DS_Store");
        });
        run("Repacked backups with AppleDouble metadata can be restored", () -> {
            restoreRepackedHistory("", StandardCharsets.UTF_8,
                    "__MACOSX/", "__MACOSX/._thenfold-history", "__MACOSX/entries/", "__MACOSX/._entries");
            String prefix = "Thenfold History/";
            String metadata = "__MACOSX/" + prefix;
            String metadataEntry = metadata + "entries/" + REPACKED_ENTRY + "/";
            restoreRepackedHistory(prefix, StandardCharsets.UTF_8, "__MACOSX/", "__MACOSX/._Thenfold History",
                    metadata, metadata + "._thenfold-history", metadata + "entries/", metadataEntry,
                    metadataEntry + "._1.rev");
        });
        run("Repeated imports merge history without creating duplicates", CoreTests::mergeHistory);
        run("A version conflict aborts the entire import", CoreTests::rejectConflictingHistory);
        run("Import rejects invalid and truncated backups", CoreTests::rejectInvalidBackups);
        run("Import detects damaged photos and missing versions", CoreTests::rejectDamagedHistory);
        run("History backups reject versions with neither text nor a photo", () -> rejectBlankRevisionInBackup(""));
        run("History backups reject reflections with missing text", () -> rejectBlankRevisitInBackup(""));
        run("History backups reject reflections containing only whitespace",
                () -> rejectBlankRevisitInBackup(" \t\n\u00A0"));
        run("History backups reject versions with only whitespace and no photo",
                () -> rejectBlankRevisionInBackup(" \t\n\u00A0"));
        run("History backups reject malformed UTF-8 in versions and reflections", CoreTests::rejectMalformedHistoryText);
        run("History backups reject overlong UTF-8 encodings in photo keys", CoreTests::rejectMalformedPhotoKey);
        run("Restoring a backup preserves legacy entry and reflection text", CoreTests::restoreLegacyText);
        run("A complete export requires every referenced photo", CoreTests::rejectIncompleteExport);
        run("An empty backup can be imported", CoreTests::importEmptyHistory);
        run("History reports count checked versions, reflections and shared photos",
                () -> withJournal(HistoryRepairTests::completeReports));
        run("A serialized history exception preserves its repair report",
                () -> withJournal(HistoryRepairTests::serializedHistoryException));
        run("Repair keeps intact chains and their exact reflections in a separate backup",
                () -> withJournal(HistoryRepairTests::repairVersion));
        run("Repacked records cannot be moved to another entry without detection",
                () -> withJournal(HistoryRepairTests::rejectMovedRecord));
        run("Repair keeps verified entries when a repacked backup contains an extra version",
                () -> withJournal(HistoryRepairTests::extraVersion));
        run("A truncated entry folder ID leaves other entries and their reflections available for repair",
                () -> withJournal(HistoryRepairTests::damagedEntryFolder));
        run("An invalid version filename stops only the affected entry at the gap",
                () -> withJournal(HistoryRepairTests::damagedVersionName));
        run("A damaged reflection filename does not block repair of verified records",
                () -> withJournal(HistoryRepairTests::damagedReflectionName));
        run("Export and import repair isolate versions and reflections with miscapitalized file extensions",
                () -> withJournal(HistoryRepairTests::miscapitalizedExtensions));
        run("Export and import repair skip only the reflections in a miscapitalized revisits folder",
                () -> withJournal(HistoryRepairTests::miscapitalizedRevisitsFolder));
        run("Export and import repair skip reflections stored under photos/revisits",
                () -> withJournal(root -> HistoryRepairTests.misplacedRevisitsFolder(root, "photos/revisits/")));
        run("Export and import repair skip reflections in a revisits folder at the root of the journal or backup",
                () -> withJournal(root -> HistoryRepairTests.misplacedRevisitsFolder(root, "revisits/")));
        run("Export and import repair skip a reflection stored alongside the versions",
                () -> withJournal(root -> HistoryRepairTests.misplacedReflection(root, "")));
        run("Export and import repair skip a reflection nested under revisits/revisits",
                () -> withJournal(root -> HistoryRepairTests.misplacedReflection(root, "revisits/revisits/")));
        run("Export and import repair skip a version stored in the revisits folder",
                () -> withJournal(HistoryRepairTests::misplacedVersion));
        run("Export and import repair skip versions and reflections stored directly in the entries folder",
                () -> withJournal(root -> HistoryRepairTests.recordsWithoutEntryFolder(root, "entries")));
        run("Export and import repair skip versions and reflections stored in the photos folder",
                () -> withJournal(root -> HistoryRepairTests.recordsWithoutEntryFolder(root, "photos")));
        run("Export and import repair skip versions and reflections stored in nested photos folders",
                () -> withJournal(HistoryRepairTests::recordsInNestedPhotosFolders));
        run("Export and import repair skip versions and reflections at the root of the journal or backup",
                () -> withJournal(root -> HistoryRepairTests.recordsWithoutEntryFolder(root, "")));
        run("Reopening a journal with a renamed entries folder cannot produce a complete empty backup",
                () -> withJournal(root -> HistoryRepairTests.misplacedEntriesAfterRestart(root, "Entries")));
        run("Reopening a journal with all entries under photos/entries cannot produce a complete empty backup",
                () -> withJournal(root -> HistoryRepairTests.misplacedEntriesAfterRestart(root, "photos/entries")));
        run("Reopening a journal with all entries under revisits cannot produce a complete empty backup",
                () -> withJournal(root -> HistoryRepairTests.misplacedEntriesAfterRestart(root, "revisits")));
        run("Export and import repair keep only records under the correctly named entries folder",
                () -> withJournal(root -> HistoryRepairTests.misplacedEntryFolder(root, "Entries/")));
        run("Export and import repair skip an entry folder at the root of the journal or backup",
                () -> withJournal(root -> HistoryRepairTests.misplacedEntryFolder(root, "")));
        run("Export and import repair skip an entry folder misplaced inside the photos folder",
                () -> withJournal(root -> HistoryRepairTests.misplacedEntryFolder(root, "photos/")));
        run("Export and import repair skip entry folders stored under a top-level revisits folder",
                () -> withJournal(root -> HistoryRepairTests.misplacedEntryFolder(root, "revisits/")));
        run("Export and import repair skip entries stored under photos/entries",
                () -> withJournal(root -> HistoryRepairTests.misplacedEntryFolder(root, "photos/entries/")));
        run("A journal with all entries under entries/entries cannot be exported as empty",
                () -> withJournal(HistoryRepairTests::allEntriesNested));
        run("Export and import repair skip entries inside a second entries folder",
                () -> withJournal(root -> HistoryRepairTests.misplacedEntryFolder(root, "entries/entries/")));
        run("Export and import repair skip an entry folder nested inside another entry",
                () -> withJournal(HistoryRepairTests::nestedEntryFolder));
        run("Export and import repair skip an entry folder inside another entry's revisits folder",
                () -> withJournal(HistoryRepairTests::entryFolderInRevisits));
        run("Export and import repair skip an entries folder inside an entry",
                () -> withJournal(HistoryRepairTests::entriesFolderInEntry));
        run("Export and import repair skip an entries folder inside an entry's revisits folder",
                () -> withJournal(HistoryRepairTests::entriesFolderInRevisits));
        run("Renaming the entire photos folder still allows export repair before and after a restart",
                () -> withJournal(HistoryRepairTests::renamedPhotosFolder));
        run("Export and import repair isolate photos in a miscapitalized photos folder",
                () -> withJournal(root -> HistoryRepairTests.misplacedPhoto(root, "Photos/")));
        run("Export and import repair keep verified records when a photo is stored under photos/photos",
                () -> withJournal(root -> HistoryRepairTests.misplacedPhoto(root, "photos/photos/")));
        run("Export and import repair keep verified records when a photo is stored under entries/photos",
                () -> withJournal(root -> HistoryRepairTests.misplacedPhoto(root, "entries/photos/")));
        run("Export and import repair count and skip photos in an entry's photos folder",
                () -> withJournal(HistoryRepairTests::photosFolderInEntry));
        run("Export and import repair count and skip photos in a photos folder inside revisits",
                () -> withJournal(HistoryRepairTests::photosFolderInRevisits));
        run("Export and import repair count and skip photos stored without a photos folder",
                () -> withJournal(HistoryRepairTests::photoWithoutFolder));
        run("A truncated photo filename leaves earlier versions and other photos available for repair",
                () -> withJournal(HistoryRepairTests::damagedPhotoName));
        run("Older backups still import and damaged reflections can be isolated",
                () -> withJournal(HistoryRepairTests::legacyReflections));
        run("A broken shared photo excludes only the versions that depend on it",
                () -> withJournal(HistoryRepairTests::sharedPhoto));
        run("A ZIP checksum error leaves other records available for repair",
                () -> withJournal(HistoryRepairTests::badMemberChecksum));
        run("Missing files block import but verified records can be saved",
                () -> withJournal(HistoryRepairTests::incompleteBackup));
        run("An unsafe archive or an empty recovery never offers repair",
                () -> withJournal(HistoryRepairTests::unsafeBackups));
        run("A changed backup and a failed repair write leave the journal intact",
                () -> withJournal(HistoryRepairTests::failedRepair));
        run("An incomplete local journal is never exported as a complete backup",
                () -> withJournal(HistoryRepairTests::damagedExport));
        run("Export detects local version text cut short at a valid UTF-8 boundary",
                () -> withJournal(root -> HistoryRepairTests.truncatedLocalVersion(root, false)));
        run("Export detects a shortened caption even when the photo is intact",
                () -> withJournal(root -> HistoryRepairTests.truncatedLocalVersion(root, true)));
        run("The journal and export both detect a single changed character in a reflection",
                () -> withJournal(HistoryRepairTests::changedLocalReflection));
        run("Local versions cannot move to another entry or take another version number",
                () -> withJournal(HistoryRepairTests::movedLocalVersions));
        run("Imported reflections cannot change their entry or reflection ID",
                () -> withJournal(HistoryRepairTests::movedLocalReflections));
        run("Older local checksums still detect damage and match identical backup records",
                () -> withJournal(HistoryRepairTests::legacyLocalChecksums));
        run("Imported versions and reflections retain local protection after a restart",
                () -> withJournal(HistoryRepairTests::damagedAfterImport));
        run("Export never gives a changed record a fresh backup checksum after inspection",
                () -> withJournal(HistoryRepairTests::changedAfterInspection));
        run("Export repair preserves intact versions, shared photos and their reflections in a new backup",
                () -> withJournal(HistoryRepairTests::repairExport));
        run("Export repair isolates invalid local filenames and entry folders",
                () -> withJournal(HistoryRepairTests::misnamedExportRecords));
        run("A missing version or photo stops only the affected local version chain",
                () -> withJournal(HistoryRepairTests::incompleteExport));
        run("A journal without verified versions cannot be exported as a repaired copy",
                () -> withJournal(HistoryRepairTests::unsafeExport));
        run("Export repair detects renamed entries and changed photos even when the counts match",
                () -> withJournal(HistoryRepairTests::exportFingerprint));
        run("Export repair rejects changed records and leaves the journal intact after a write failure",
                () -> withJournal(HistoryRepairTests::failedExportRepair));
        run("Chronicle Diff totals a year of entries, reflections and changes to a shared photo",
                () -> withJournal(ChronicleDiffTests::annualOverview));
        run("Chronicle Diff includes every edit and undo across entries and both dates",
                () -> withJournal(ChronicleDiffTests::countsEveryEdit));
        run("Chronicle Diff includes new reflections on older versions exactly once",
                () -> withJournal(ChronicleDiffTests::includesReflectionsOnOlderVersions));
        run("Chronicle Diff distinguishes photo additions, replacements and removals at the same time",
                () -> withJournal(ChronicleDiffTests::tracksPhotoChanges));
        run("Chronicle Diff follows local midnight on a short daylight saving day",
                () -> withJournal(ChronicleDiffTests::localDay));
        run("Chronicle Diff stops at missing or future versions and skips their reflections",
                () -> withJournal(ChronicleDiffTests::respectsVisibleHistory));
        run("Chronicle Diff counts words and preserves whitespace, accents and emoji",
                () -> withJournal(ChronicleDiffTests::preservesText));
        run("Chronicle Diff highlights punctuation emoji next to a word without changing word totals",
                () -> withJournal(ChronicleDiffTests::punctuationEmoji));
        run("Chronicle Diff keeps a word unchanged when removing or adding the information emoji",
                () -> withJournal(ChronicleDiffTests::informationEmoji));
        run("Chronicle Diff keeps a word unchanged when an emoji moves across it",
                () -> withJournal(ChronicleDiffTests::movedEmoji));
        run("Chronicle Diff counts no word changes when adding and removing blank lines in a long entry",
                () -> withJournal(ChronicleDiffTests::blankLinesInLongEntry));
        run("Chronicle Diff highlights only the line breaks and spaces when joining lines in a long entry",
                () -> withJournal(ChronicleDiffTests::joinedLinesInLongEntry));
        run("Chronicle Diff counts only the replaced words across many edits in a long entry",
                () -> withJournal(ChronicleDiffTests::repeatedWordEditsInLongEntry));
        run("Chronicle Diff counts no word changes when punctuation changes throughout a long entry",
                () -> withJournal(ChronicleDiffTests::punctuationInLongEntry));
        run("Chronicle Diff respects word order when words move and new words appear in a long entry",
                () -> withJournal(ChronicleDiffTests::reorderedWordsInLongEntry));
        run("Chronicle Diff handles empty periods and rejects reversed dates",
                () -> withJournal(ChronicleDiffTests::emptyAndInvalidDates));
        run("The diff marks added and removed words", CoreTests::wordDiff);
        run("The diff preserves line breaks, whitespace, and Unicode", CoreTests::exactDiff);
        run("The diff handles large edits", CoreTests::largeDiff);
        run("The diff leaves unchanged text unmarked between small edits far apart",
                CoreTests::preserveUnchangedTextInLargeDiff);
        run("The diff marks changed flag emoji in full", CoreTests::flagDiff);
        run("The diff marks changed subdivision flag emoji in full", CoreTests::subdivisionFlagDiff);
        run("The diff marks the whole emoji when its skin tone changes", CoreTests::skinToneDiff);
        run("The diff marks a changed horizontal head-shaking emoji in full", CoreTests::horizontalHeadShakeDiff);
        run("The diff marks changed keycap emoji in full", CoreTests::keycapDiff);
        run("A share card can show a single earlier version", CoreTests::shareOneVersion);
        run("A share card includes text, photos, and timestamps from two nonconsecutive versions",
                CoreTests::shareTwoVersions);
        run("A share card shows versions in save order even after the clock changes",
                CoreTests::shareAfterClockChange);
        run("A share card offers only visible versions in the correct order",
                CoreTests::chooseShareVersions);
        run("A share card preserves the single-version selection when editing a pair",
                CoreTests::keepPrimaryShareVersion);
        run("A share card rejects duplicate versions and versions from different entries",
                CoreTests::rejectSharePair);
        run("Password protection is optional for existing journals", () -> withJournal(AppLockTests::startsUnprotected));
        run("Setting the first password creates its storage directory",
                () -> withJournal(AppLockTests::setsPasswordInNewDirectory));
        run("Passwords can be saved and changed on a ZIP file system",
                () -> withJournal(AppLockTests::persistsPasswordOnZipFileSystem));
        run("New passwords must be valid and confirmed", () -> withJournal(AppLockTests::validatesNewPassword));
        run("New passwords reject Unicode line breaks",
                () -> withJournal(AppLockTests::rejectsUnicodeLineBreaksInNewPasswords));
        run("Previously saved passwords with Unicode line breaks still unlock and can be changed",
                () -> withJournal(AppLockTests::acceptsPreviouslySavedPasswordsWithUnicodeLineBreaks));
        run("New passwords with only invisible variation selectors and whitespace are rejected",
                () -> withJournal(AppLockTests::rejectsInvisibleVariationSelectors));
        run("Previously saved passwords with only invisible variation selectors still unlock the app",
                () -> withJournal(AppLockTests::acceptsPreviouslySavedVariationSelectors));
        run("Returning to the app or restarting requires a fresh unlock",
                () -> withJournal(AppLockTests::locksOnReturnAndRestart));
        run("Changing the password requires the current one and invalidates earlier sessions",
                () -> withJournal(AppLockTests::changesOnlyWithCurrentPassword));
        run("Disabling protection requires the current password",
                () -> withJournal(AppLockTests::disablesOnlyWithCurrentPassword));
        run("Password records use independent salts", () -> withJournal(AppLockTests::usesIndependentSalts));
        run("Damaged password settings keep the app locked",
                () -> withJournal(AppLockTests::rejectsDamagedConfiguration));
        run("A failed write preserves the current password",
                () -> withJournal(AppLockTests::keepsActivePasswordOnWriteFailure));
        run("History backups preserve the password of the device that imports them",
                () -> withJournal(AppLockTests::keepsProtectionLocalWhenMovingHistory));
        System.out.println(passed + " tests passed.");
    }

    private static void reopenJournal() throws IOException {
        withJournal(directory -> {
            UUID id = UUID.randomUUID();
            String original = "Erster Schnee 🪶\nÜber den Dächern.";
            Journal first = journal(directory, FIRST_DATE);
            assert first.latestEntries().isEmpty();
            assert first.save(id, 0, original, PhotoEdit.KEEP).number() == 1;
            Journal second = journal(directory, SECOND_DATE);
            assert second.save(id, 1, "Später wurde es still.\n", PhotoEdit.KEEP).number() == 2;

            List<Revision> history = journal(directory, SECOND_DATE).history(id);
            assert history.size() == 2;
            assert history.get(0).recordedAt().equals(FIRST_DATE);
            assert history.get(0).text().equals(original);
            assert history.get(1).recordedAt().equals(SECOND_DATE);
            assert history.get(1).text().equals("Später wurde es still.\n");
            assert !history.get(0).hasPhoto();
            assert second.latestEntries().get(0).entryId().equals(id);
        });
    }

    private static void preservePhotos() throws IOException {
        withJournal(directory -> {
            UUID id = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            Path source = directory.resolve("original.jpg");
            Files.write(source, FIRST_PHOTO);
            journal.save(id, 0, "Ein Abend im Garten", PhotoEdit.KEEP);
            try (InputStream input = Files.newInputStream(source)) {
                journal.save(id, 1, "Ein Abend im Garten", PhotoEdit.replace(input));
            }
            Files.delete(source);
            journal.save(id, 2, "Der erste warme Abend", PhotoEdit.KEEP);
            journal.save(id, 3, "Der erste warme Abend", photo(SECOND_PHOTO));
            journal.save(id, 4, "Der erste warme Abend", PhotoEdit.REMOVE);

            Journal reopened = journal(directory, SECOND_DATE);
            List<Revision> history = reopened.history(id);
            assert history.size() == 5;
            assert !history.get(0).hasPhoto();
            assert history.get(1).text().equals("Ein Abend im Garten");
            assert Arrays.equals(Files.readAllBytes(reopened.photoPath(history.get(1))), FIRST_PHOTO);
            assert history.get(1).photoKey().equals(history.get(2).photoKey());
            assert Arrays.equals(Files.readAllBytes(reopened.photoPath(history.get(3))), SECOND_PHOTO);
            assert !history.get(4).hasPhoto();
        });
    }

    private static void rejectDamagedKeptPhoto() throws IOException {
        withJournal(directory -> {
            Journal journal = journal(directory, FIRST_DATE);
            UUID id = UUID.randomUUID();
            Revision first = journal.save(id, 0, "Lake", photo(FIRST_PHOTO));
            Path file = journal.photoPath(first);
            TextFile notes = TextFileTests.file("lake.txt", "Quiet morning");
            for (byte[] contents : new byte[][] {SECOND_PHOTO, new byte[0], null}) {
                if (contents == null) {
                    Files.delete(file);
                } else {
                    Files.write(file, contents);
                }
                expect(Journal.InvalidRecordException.class, () -> journal.save(id, 1, "Lake", PhotoEdit.KEEP));
                expect(Journal.InvalidRecordException.class, () -> journal.save(id, 1, "Morning", PhotoEdit.KEEP,
                        AttachmentEdit.replace(notes)));
                assert Files.notExists(directory.resolve("attachments").resolve(notes.attachment().fileName()));
                assert Files.notExists(directory.resolve("entries/" + id + "/2.rev"));
                assertRevision(first, journal.history(id).get(0));
            }
            Revision removed = journal.save(id, 1, "Lake", PhotoEdit.REMOVE);
            assert removed.number() == 2 && !removed.hasPhoto();
        });
    }

    private static void rejectLinkedPhoto() throws IOException {
        withJournal(directory -> {
            Journal journal = journal(directory, FIRST_DATE);
            UUID id = UUID.randomUUID();
            Revision first = journal.save(id, 0, "Lake", photo(FIRST_PHOTO));
            Path file = journal.photoPath(first);
            Path original = Files.move(file, directory.resolve("original.jpg"));
            Files.createSymbolicLink(file, original);
            expect(Journal.InvalidRecordException.class, () -> journal.save(id, 1, "Morning", PhotoEdit.KEEP));
            assert journal.save(id, 1, "Lake", photo(FIRST_PHOTO)).number() == 1;
            assert !Files.isSymbolicLink(file);
            Files.delete(original);
            assert journal.save(id, 1, "Morning", PhotoEdit.KEEP).number() == 2;
        });
    }

    private static void repairDamagedPhoto() throws IOException {
        withJournal(directory -> {
            Journal source = journal(directory.resolve("source"), FIRST_DATE);
            UUID id = UUID.randomUUID();
            Revision first = source.save(id, 0, "A day at the lake", photo(FIRST_PHOTO));
            Revision latest = source.save(id, 1, "Back at the lake", PhotoEdit.KEEP);
            Files.write(source.photoPath(first), SECOND_PHOTO);
            expect(IOException.class, () -> backup(source));

            Revision saved = source.save(id, latest.number(), latest.text(), photo(FIRST_PHOTO));
            assertRevision(latest, saved);
            assert Arrays.equals(Files.readAllBytes(source.photoPath(first)), FIRST_PHOTO)
                    : "Selecting the original photo left the damaged bytes in the journal.";

            Journal target = journal(directory.resolve("target"), SECOND_DATE);
            target.importHistory(new ByteArrayInputStream(backup(source)));
            List<Revision> restored = target.history(id);
            assert restored.size() == 2;
            assertRevision(first, restored.get(0));
            assertRevision(latest, restored.get(1));
            assert Arrays.equals(Files.readAllBytes(target.photoPath(restored.get(0))), FIRST_PHOTO);
        });
    }

    private static void skipUnchanged() throws IOException {
        withJournal(directory -> {
            UUID id = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            journal.save(id, 0, "Am Meer", photo(FIRST_PHOTO));
            Journal reopened = journal(directory, SECOND_DATE);
            assert reopened.save(id, 1, "Am Meer", PhotoEdit.KEEP).number() == 1;
            assert reopened.save(id, 1, "Am Meer", photo(FIRST_PHOTO)).recordedAt().equals(FIRST_DATE);
            assert reopened.history(id).size() == 1;
        });
    }

    private static void orderChronicle() throws IOException {
        withJournal(directory -> {
            UUID first = UUID.randomUUID();
            UUID second = UUID.randomUUID();
            journal(directory, FIRST_DATE).save(first, 0, "Älter", PhotoEdit.KEEP);
            Journal journal = journal(directory, SECOND_DATE);
            journal.save(second, 0, "Neuer", PhotoEdit.KEEP);
            assert journal.latestEntries().get(0).entryId().equals(second);
            Journal later = journal(directory, SECOND_DATE.plusSeconds(10));
            later.save(first, 1, "Überarbeitet", PhotoEdit.KEEP);
            assert later.latestEntries().get(0).entryId().equals(first);
            assert later.latestEntries().get(1).entryId().equals(second);
        });
    }

    private static void currentChronicleWithDamagedLatest(PathAction damage) throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            Journal first = journal(directory, FIRST_DATE);
            first.save(entry, 0, "At the lake", PhotoEdit.KEEP);
            Revision previous = first.save(entry, 1, "Morning mist", photo(FIRST_PHOTO));
            Journal later = journal(directory, SECOND_DATE);
            Revision other = later.save(UUID.randomUUID(), 0, "Another entry", PhotoEdit.KEEP);
            later.save(entry, 2, "", photo(SECOND_PHOTO));
            Path file = directory.resolve("entries/" + entry + "/3.rev");
            damage.run(file);
            byte[] damaged = Files.readAllBytes(file);

            Journal reopened = journal(directory, SECOND_DATE);
            List<Revision> current = reopened.latestEntries(null, null);
            assert current.size() == 2;
            assertRevision(other, current.get(0));
            assertRevision(previous, current.get(1));
            List<Revision> history = reopened.history(entry, null, null);
            assert history.size() == 2;
            assertRevision(previous, history.get(1));

            expect(IOException.class, () -> reopened.save(entry, previous.number(), "Another edit", PhotoEdit.KEEP));
            assert Arrays.equals(damaged, Files.readAllBytes(file)) : "A save replaced the damaged version.";
            expect(Journal.InvalidHistoryException.class, () -> backup(reopened));
            assert reopened.inspectExport().canRepair();
        });
    }

    private static void damagePhotoKey(Path file, byte lastByte) throws IOException {
        // A photo-only version ends with the photo key.
        byte[] record = plainRecord(file);
        record[record.length - 1] = lastByte;
        Files.write(file, record);
    }

    private static void rejectChangedVersion() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            Revision original = journal.save(entry, 0, "Day 1", PhotoEdit.KEEP);
            journal.save(entry, 1, "Day 2", PhotoEdit.KEEP, TextFileTests.attach("notes.txt", "Intact"));
            Path file = directory.resolve("entries/" + entry + "/2.rev");
            byte[] changed = Files.readAllBytes(file);
            changed[changed.length - 1] = '9';
            Files.write(file, changed);

            Journal reopened = journal(directory, SECOND_DATE);
            assertRevision(original, reopened.latestEntries().get(0));
            assert reopened.history(entry).size() == 1;
            expect(Journal.InvalidRecordException.class,
                    () -> reopened.memoryRecapVersion(new MemoryRecapSchedule.Source(entry, 2)));
            expect(Journal.InvalidRecordException.class, () -> reopened.save(entry, 2, "Day 3", PhotoEdit.KEEP));
            expect(Journal.InvalidRecordException.class,
                    () -> reopened.saveRevisit(entry, 2, UUID.randomUUID(), "A memory"));
            assert Arrays.equals(changed, Files.readAllBytes(file));
            assert Files.notExists(file.resolveSibling("3.rev"));
            assert reopened.revisits(entry).isEmpty();
        });
    }

    private static void currentChronicleWithUnreadableEntry() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            journal.save(entry, 0, "First entry", PhotoEdit.KEEP);
            Revision other = journal.save(UUID.randomUUID(), 0, "Another entry", PhotoEdit.KEEP);
            Files.write(directory.resolve("entries/" + entry + "/1.rev"), new byte[Integer.BYTES]);

            Journal reopened = journal(directory, SECOND_DATE);
            List<Revision> current = reopened.latestEntries();
            assert current.size() == 1;
            assertRevision(other, current.get(0));
            assert reopened.history(entry).isEmpty();
            assert reopened.save(other.entryId(), 1, "Still editable", PhotoEdit.KEEP).number() == 2;
            expect(IOException.class, () -> reopened.save(entry, 0, "Replacement", PhotoEdit.KEEP));
        });
    }

    private static void chronicleAsOf() throws IOException {
        withJournal(directory -> {
            UUID first = UUID.randomUUID();
            UUID second = UUID.randomUUID();
            UUID third = UUID.randomUUID();
            Revision original = journal(directory, FIRST_DATE).save(first, 0, "Erster Eintrag", PhotoEdit.KEEP);
            Revision next = journal(directory, SECOND_DATE).save(second, 0, "Zweiter Eintrag", PhotoEdit.KEEP);
            Journal later = journal(directory, SECOND_DATE.plusMillis(1));
            Revision added = later.save(third, 0, "Dritter Eintrag", PhotoEdit.KEEP);
            Journal now = journal(directory, SECOND_DATE.plusSeconds(1));
            Revision edited = now.save(first, 1, "Später überarbeitet", PhotoEdit.KEEP);

            assert now.latestEntries(FIRST_DATE.minusMillis(1)).isEmpty();
            assertRevision(original, now.latestEntries(FIRST_DATE).get(0));

            List<Revision> past = now.latestEntries(SECOND_DATE);
            assert past.size() == 2;
            assertRevision(next, past.get(0));
            assertRevision(original, past.get(1));
            assert now.history(third, SECOND_DATE).isEmpty();

            List<Revision> present = now.latestEntries();
            assert present.size() == 3;
            assertRevision(edited, present.get(0));
            assertRevision(added, present.get(1));
            assertRevision(next, present.get(2));
        });
    }

    private static void entryAsOf() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            Journal first = journal(directory, FIRST_DATE);
            Revision original = first.save(entry, 0, "Im Garten", photo(FIRST_PHOTO));
            Journal atCutoff = journal(directory, SECOND_DATE);
            Revision replaced = atCutoff.save(entry, 1, "Am Abend im Garten", photo(SECOND_PHOTO));
            Revision caption = atCutoff.save(entry, 2, "Der erste warme Abend", PhotoEdit.KEEP);
            Journal later = journal(directory, SECOND_DATE.plusMillis(1));
            Revision removed = later.save(entry, 3, "Ein warmer Abend", PhotoEdit.REMOVE);

            assertRevision(original, later.latestEntries(FIRST_DATE).get(0));
            assertRevision(caption, later.latestEntries(SECOND_DATE).get(0));
            List<Revision> past = later.history(entry, SECOND_DATE);
            assert past.size() == 3;
            assertRevision(original, past.get(0));
            assertRevision(replaced, past.get(1));
            assertRevision(caption, past.get(2));
            assert Arrays.equals(Files.readAllBytes(later.photoPath(past.get(0))), FIRST_PHOTO);
            assert Arrays.equals(Files.readAllBytes(later.photoPath(past.get(2))), SECOND_PHOTO);

            Journal reopened = journal(directory, SECOND_DATE.plusSeconds(1));
            assertRevision(removed, reopened.latestEntries().get(0));
            assert reopened.history(entry).size() == 4;
            assert !reopened.latestEntries().get(0).hasPhoto();
        });
    }

    private static void revisitsAsOf() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            Journal first = journal(directory, FIRST_DATE);
            first.save(entry, 0, "Am Meer", PhotoEdit.KEEP);
            Revisit early = first.saveRevisit(entry, 1, UUID.randomUUID(), "Ein erster Rückblick.");
            Journal atCutoff = journal(directory, SECOND_DATE);
            atCutoff.save(entry, 1, "Am Meer im Winter", PhotoEdit.KEEP);
            Revisit exact = atCutoff.saveRevisit(entry, 2, UUID.randomUUID(), "Ein Rückblick am Stichtag.");
            Journal later = journal(directory, SECOND_DATE.plusMillis(1));
            later.save(entry, 2, "Winter an der Küste", PhotoEdit.KEEP);
            later.saveRevisit(entry, 1, UUID.randomUUID(), "Ein späterer Rückblick auf die erste Fassung.");
            atCutoff.saveRevisit(entry, 3, UUID.randomUUID(), "Ein Rückblick nach einer Uhrkorrektur.");

            assert later.revisits(entry, FIRST_DATE.minusMillis(1)).isEmpty();
            List<Revisit> past = later.revisits(entry, SECOND_DATE);
            assert past.size() == 2;
            assert past.get(0).id().equals(exact.id());
            assert past.get(1).id().equals(early.id());
            assert later.revisits(entry).size() == 4;
        });
    }

    private static void asOfAfterClockChange() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            UUID newEntry = UUID.randomUUID();
            Revision original = journal(directory, FIRST_DATE).save(entry, 0, "Erster Gedanke", PhotoEdit.KEEP);
            Journal later = journal(directory, SECOND_DATE);
            later.save(entry, 1, "Spätere Fassung", PhotoEdit.KEEP);
            later.save(newEntry, 0, "Späterer Eintrag", PhotoEdit.KEEP);
            Instant adjustedDate = SECOND_DATE.minusSeconds(1);
            Journal adjusted = journal(directory, adjustedDate);
            Revision edited = adjusted.save(entry, 2, "Nach der Uhrkorrektur", PhotoEdit.KEEP);
            adjusted.save(newEntry, 1, "Ebenfalls nach der Uhrkorrektur", PhotoEdit.KEEP);

            List<Revision> past = adjusted.latestEntries(adjustedDate);
            assert past.size() == 1;
            assertRevision(original, past.get(0));
            assert adjusted.history(entry, adjustedDate).size() == 1;
            assert adjusted.history(newEntry, adjustedDate).isEmpty();
            List<Revision> visible = adjusted.history(entry, SECOND_DATE);
            assert visible.size() == 3;
            assertRevision(edited, visible.get(2));
        });
    }

    private static void asOfWithMissingVersion() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            Journal first = journal(directory, FIRST_DATE);
            Revision original = first.save(entry, 0, "At the lake", photo(FIRST_PHOTO));
            Revisit early = first.saveRevisit(entry, 1, UUID.randomUUID(), "A quiet morning");
            journal(directory, SECOND_DATE).save(entry, 1, "New photo", photo(SECOND_PHOTO));

            // After a clock rollback, version 3 still carries the photo from January 5.
            LocalDate day = LocalDate.of(2026, 1, 4);
            Journal adjusted = journal(directory, day.atStartOfDay(ZoneOffset.UTC).toInstant());
            Revision edited = adjusted.save(entry, 2, "New caption", PhotoEdit.KEEP);
            adjusted.saveRevisit(entry, 3, UUID.randomUUID(), "About the new photo");
            assertRevision(original, adjusted.latestEntries(day, ZoneOffset.UTC).get(0));

            Files.delete(directory.resolve("entries/" + entry + "/2.rev"));
            Revision visible = adjusted.latestEntries(day, ZoneOffset.UTC).get(0);
            assert visible.number() == 1 : "Expected version 1 before the gap but found version " + visible.number();
            assertRevision(original, visible);
            assert adjusted.history(entry, day, ZoneOffset.UTC).size() == 1;
            List<Revisit> reflections = adjusted.revisits(entry, day, ZoneOffset.UTC);
            assert reflections.size() == 1;
            assert reflections.get(0).id().equals(early.id());
            assertRevision(edited, adjusted.latestEntries().get(0));
        });
    }

    private static void asOfWithBlankVersionText(String whitespace) throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            Journal first = journal(directory, FIRST_DATE);
            Revision original = first.save(entry, 0, whitespace, photo(FIRST_PHOTO));
            Revisit early = first.saveRevisit(entry, 1, UUID.randomUUID(), "At the lake");
            LocalDate day = SECOND_DATE.atZone(ZoneOffset.UTC).toLocalDate();
            Revision textOnly = journal(directory, SECOND_DATE).save(entry, 1, whitespace + "A", PhotoEdit.REMOVE);
            Journal later = journal(directory, day.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant());
            Revision latest = later.save(entry, 2, "A quiet morning", PhotoEdit.KEEP);
            later.saveRevisit(entry, 3, UUID.randomUUID(), "I remember it well");
            assertRevision(textOnly, later.latestEntries(day, ZoneOffset.UTC).get(0));

            // Remove the only visible character but keep the header and any leading whitespace.
            Path file = directory.resolve("entries/" + entry + "/2.rev");
            Files.write(file, plainRecord(file));
            removeLastByte(file);
            Revision visible = later.latestEntries(day, ZoneOffset.UTC).get(0);
            assert visible.number() == 1 : "Expected the original photo but found version " + visible.number();
            assertRevision(original, visible);
            assert later.history(entry, latest.recordedAt()).size() == 1;
            List<Revisit> reflections = later.revisits(entry, latest.recordedAt());
            assert reflections.size() == 1 && reflections.get(0).id().equals(early.id());
            assert later.chronicleDiff(day, day.plusDays(1), ZoneOffset.UTC).changes().isEmpty();
            assertRevision(latest, later.latestEntries().get(0));
        });
    }

    private static void asOfWithInvalidVersionName() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            Journal first = journal(directory, FIRST_DATE);
            Revision original = first.save(entry, 0, "At the lake", photo(FIRST_PHOTO));
            Revisit early = first.saveRevisit(entry, 1, UUID.randomUUID(), "A quiet morning");
            Journal later = journal(directory, SECOND_DATE);
            Revision other = later.save(UUID.randomUUID(), 0, "Another entry", PhotoEdit.KEEP);
            later.save(entry, 1, "New photo", photo(SECOND_PHOTO));
            Revision latest = later.save(entry, 2, "New caption", PhotoEdit.KEEP);
            later.saveRevisit(entry, 3, UUID.randomUUID(), "About the new photo");

            Path file = directory.resolve("entries/" + entry + "/2.rev");
            Path misnamed = Files.move(file, file.resolveSibling("02.rev"));
            LocalDate day = SECOND_DATE.atZone(ZoneOffset.UTC).toLocalDate();
            List<Revision> past = later.latestEntries(day, ZoneOffset.UTC);
            assert past.size() == 2;
            assertRevision(other, past.get(0));
            assertRevision(original, past.get(1));
            assert later.history(entry, SECOND_DATE).size() == 1;
            List<Revisit> reflections = later.revisits(entry, day, ZoneOffset.UTC);
            assert reflections.size() == 1;
            assert reflections.get(0).id().equals(early.id());
            List<ChronicleDiff.Change> changes = later.chronicleDiff(day, day, ZoneOffset.UTC).changes();
            assert changes.size() == 1 && changes.get(0).entryId().equals(other.entryId());
            expect(Journal.InvalidRecordException.class, later::latestEntries);
            expect(Journal.InvalidHistoryException.class, () -> backup(later));

            // An extra misnamed file must not hide a complete sequence of versions.
            Files.copy(misnamed, file);
            assertRevision(latest, later.history(entry, day, ZoneOffset.UTC).get(2));
        });
    }

    private static void asOfWithTruncatedTimestamp() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            Journal first = journal(directory, FIRST_DATE);
            Revision original = first.save(entry, 0, "At the lake", photo(FIRST_PHOTO));
            Revisit early = first.saveRevisit(entry, 1, UUID.randomUUID(), "A quiet morning");
            Revision other = journal(directory, FIRST_DATE.plusSeconds(1))
                    .save(UUID.randomUUID(), 0, "Another entry", PhotoEdit.KEEP);
            Journal later = journal(directory, SECOND_DATE);
            later.save(entry, 1, "New photo", photo(SECOND_PHOTO));
            Revision latest = later.save(entry, 2, "New caption", PhotoEdit.KEEP);
            later.saveRevisit(entry, 3, UUID.randomUUID(), "About the new photo");

            // Keep the file signature and all but the last byte of the timestamp.
            Path file = directory.resolve("entries/" + entry + "/2.rev");
            Files.write(file, Arrays.copyOf(plainRecord(file), Integer.BYTES + Long.BYTES - 1));

            LocalDate day = LocalDate.of(2026, 1, 4);
            List<Revision> past = later.latestEntries(day, ZoneOffset.UTC);
            assert past.size() == 2;
            assertRevision(other, past.get(0));
            assertRevision(original, past.get(1));
            assert later.history(entry, SECOND_DATE).size() == 1;
            List<Revisit> reflections = later.revisits(entry, SECOND_DATE);
            assert reflections.size() == 1;
            assert reflections.get(0).id().equals(early.id());
            assertRevision(latest, later.latestEntries().get(0));
            expect(IOException.class, () -> later.history(entry));
        });
    }

    private static void asOfWithDamagedRevisionHeader(UnaryOperator<byte[]> damage) throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            Revision other = journal(directory, FIRST_DATE.minusSeconds(1))
                    .save(UUID.randomUUID(), 0, "Another entry", PhotoEdit.KEEP);
            Journal first = journal(directory, FIRST_DATE);
            Revision original = first.save(entry, 0, "At the lake", photo(FIRST_PHOTO));
            Revisit early = first.saveRevisit(entry, 1, UUID.randomUUID(), "A quiet morning");
            journal(directory, SECOND_DATE).save(entry, 1, "", photo(SECOND_PHOTO));
            LocalDate day = SECOND_DATE.atZone(ZoneOffset.UTC).toLocalDate();
            Instant nextDay = day.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
            Journal later = journal(directory, nextDay);
            Revision latest = later.save(entry, 2, "New caption", PhotoEdit.KEEP);
            later.saveRevisit(entry, 3, UUID.randomUUID(), "About the new photo");

            // Version 2 has no text, so its last byte belongs to the photo reference.
            Path file = directory.resolve("entries/" + entry + "/2.rev");
            Files.write(file, damage.apply(plainRecord(file)));

            List<Revision> past = later.latestEntries(day, ZoneOffset.UTC);
            assert past.size() == 2;
            assertRevision(original, past.get(0));
            assertRevision(other, past.get(1));
            assertRevision(original, later.latestEntries(nextDay).get(0));
            assert later.history(entry, nextDay).size() == 1;
            List<Revisit> reflections = later.revisits(entry, nextDay);
            assert reflections.size() == 1;
            assert reflections.get(0).id().equals(early.id());
            assertRevision(latest, later.latestEntries().get(0));
            expect(IOException.class, () -> later.history(entry));
            expect(IOException.class, () -> backup(later));
        });
    }

    private static void asOfWithTruncatedRevisit(String textToTruncate, String intactText) throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            journal(directory, FIRST_DATE).save(entry, 0, "At the lake", PhotoEdit.KEEP);
            Journal later = journal(directory, SECOND_DATE);
            Revisit damaged = later.saveRevisit(entry, 1, UUID.randomUUID(), textToTruncate);
            Revisit intact = later.saveRevisit(entry, 1, UUID.randomUUID(), intactText);
            LocalDate day = SECOND_DATE.atZone(ZoneOffset.UTC).toLocalDate();
            assert later.revisits(entry, day, ZoneOffset.UTC).size() == 2;

            Path file = directory.resolve("entries/" + entry + "/revisits/" + damaged.id() + ".revisit");
            byte[] truncated = removeLastByte(file);
            expect(Journal.InvalidRecordException.class, () -> later.revisits(entry));
            // Also exercise the content checks on a legacy reflection with no checksum.
            Files.write(file, Arrays.copyOfRange(truncated, JournalRecord.HEADER_BYTES, truncated.length));
            List<Revisit> past = later.revisits(entry, day, ZoneOffset.UTC);
            assert past.size() == 1 : "Expected one intact reflection but found " + past.size();
            assert past.get(0).id().equals(intact.id());
            assert past.get(0).text().equals(intact.text());
            assert later.revisits(entry, SECOND_DATE).size() == 1;
            ChronicleDiff diff = later.chronicleDiff(day, day, ZoneOffset.UTC);
            assert diff.reflections() == 1 && diff.changes().size() == 1;
            expect(Journal.InvalidHistoryException.class, () -> backup(later));
        });
    }

    private static void asOfWithDamagedRevisitHeader(UnaryOperator<byte[]> damage) throws IOException {
        asOfWithDamagedRevisitFile(file -> Files.write(file, damage.apply(plainRecord(file))));
    }

    private static void asOfWithDamagedRevisitFile(PathAction damage) throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            Journal first = journal(directory, FIRST_DATE);
            first.save(entry, 0, "At the lake", PhotoEdit.KEEP);
            Revisit early = first.saveRevisit(entry, 1, UUID.randomUUID(), "A quiet morning");
            Journal later = journal(directory, SECOND_DATE);
            Revisit damaged = later.saveRevisit(entry, 1, UUID.randomUUID(), "A second visit");
            Revisit late = later.saveRevisit(entry, 1, UUID.randomUUID(), "The lake froze over");

            Path file = directory.resolve("entries/" + entry + "/revisits/" + damaged.id() + ".revisit");
            damage.run(file);

            List<Revisit> past = later.revisits(entry, LocalDate.of(2026, 1, 4), ZoneOffset.UTC);
            assert past.size() == 1;
            assert past.get(0).id().equals(early.id());
            List<Revisit> atCutoff = later.revisits(entry, SECOND_DATE);
            assert atCutoff.size() == 2;
            assert atCutoff.get(0).id().equals(late.id());
            assert atCutoff.get(1).id().equals(early.id());
            expect(IOException.class, () -> later.revisits(entry));
            expect(IOException.class, () -> backup(later));
        });
    }

    private static void asOfLocalDay() throws IOException {
        withJournal(directory -> {
            ZoneId zone = ZoneId.of("Europe/Berlin");
            LocalDate day = LocalDate.of(2026, 3, 29);
            Instant midnight = Instant.parse("2026-03-29T22:00:00Z");
            Instant asOf = Journal.endOfDay(day, zone);
            assert asOf.equals(midnight.minusNanos(1));
            assert Journal.endOfDay(LocalDate.of(2026, 10, 25), zone)
                    .equals(Instant.parse("2026-10-25T22:59:59.999999999Z"));
            assert Journal.endOfDay(LocalDate.of(2026, 10, 31), ZoneId.of("America/Havana"))
                    .equals(Instant.parse("2026-11-01T04:00:00Z").minusNanos(1));

            UUID entry = UUID.randomUUID();
            Revision lastOfDay = journal(directory, midnight.minusMillis(1))
                    .save(entry, 0, "Kurz vor Mitternacht", PhotoEdit.KEEP);
            Journal nextDay = journal(directory, midnight);
            Revision firstOfNextDay = nextDay.save(entry, 1, "Beginn des nächsten Tages", PhotoEdit.KEEP);

            assertRevision(lastOfDay, nextDay.latestEntries(asOf).get(0));
            assert nextDay.history(entry, asOf).size() == 1;
            assertRevision(firstOfNextDay, nextDay.latestEntries(Journal.endOfDay(day.plusDays(1), zone)).get(0));
        });
    }

    private static void asOfAfterMidnightRollback() throws IOException {
        withJournal(directory -> {
            ZoneId zone = ZoneId.of("America/St_Johns");
            LocalDate day = LocalDate.of(2009, 10, 31);
            Instant firstMidnight = Instant.parse("2009-11-01T02:30:00Z");
            Instant finalMidnight = Instant.parse("2009-11-01T03:30:00Z");
            UUID entry = UUID.randomUUID();
            journal(directory, firstMidnight.minusMillis(1)).save(entry, 0, "Vor der Zeitumstellung", PhotoEdit.KEEP);
            Revision lastOfDay = journal(directory, finalMidnight.minusMillis(1))
                    .save(entry, 1, "Nach der Zeitumstellung", PhotoEdit.KEEP);
            Journal nextDay = journal(directory, finalMidnight);
            nextDay.save(entry, 2, "Beginn des nächsten Tages", PhotoEdit.KEEP);

            Instant asOf = Journal.endOfDay(day, zone);
            Revision visible = nextDay.latestEntries(asOf).get(0);
            assert visible.number() == lastOfDay.number()
                    : "Expected version " + lastOfDay.number() + " but found version " + visible.number();
            assert asOf.equals(finalMidnight.minusNanos(1));
            assert nextDay.history(entry, asOf).size() == 2;
        });
    }

    private static void asOfExcludesNextDayDuringMidnightRollback() throws IOException {
        withJournal(directory -> {
            ZoneId zone = ZoneId.of("America/St_Johns");
            LocalDate day = LocalDate.of(2009, 10, 31);
            Instant firstMidnight = Instant.parse("2009-11-01T02:30:00Z");
            Instant finalMidnight = Instant.parse("2009-11-01T03:30:00Z");
            UUID entry = UUID.randomUUID();
            UUID nextDayEntry = UUID.randomUUID();
            UUID editedNextDay = UUID.randomUUID();

            Journal beforeMidnight = journal(directory, firstMidnight.minusMillis(1));
            beforeMidnight.save(entry, 0, "Vor Mitternacht", PhotoEdit.KEEP);
            Revision beforeEdit = beforeMidnight.save(editedNextDay, 0, "Erste Fassung", PhotoEdit.KEEP);

            Journal firstMinute = journal(directory, firstMidnight.plusSeconds(30));
            firstMinute.save(nextDayEntry, 0, "Erster November", PhotoEdit.KEEP);
            firstMinute.save(editedNextDay, 1, "Fassung vom November", PhotoEdit.KEEP);
            firstMinute.saveRevisit(entry, 1, UUID.randomUUID(), "Rückblick vom November");

            Journal afterRollback = journal(directory, finalMidnight.minusMillis(1));
            Revision lastOfDay = afterRollback.save(entry, 1, "Wieder Oktober", PhotoEdit.KEEP);
            afterRollback.save(editedNextDay, 2, "Baut auf der Fassung vom November auf", PhotoEdit.KEEP);
            Revisit lastRevisit = afterRollback.saveRevisit(entry, 1, UUID.randomUUID(), "Noch vor Mitternacht");

            List<Revision> past = afterRollback.latestEntries(day, zone);
            assert past.size() == 2 : "October 31 should show two entries, but found " + past.size();
            assertRevision(lastOfDay, past.get(0));
            assertRevision(beforeEdit, past.get(1));
            assert afterRollback.history(editedNextDay, day, zone).size() == 1;
            assert afterRollback.history(entry, day, zone).size() == 2;

            List<Revisit> reflections = afterRollback.revisits(entry, day, zone);
            assert reflections.size() == 1;
            assert reflections.get(0).id().equals(lastRevisit.id());

            LocalDate nextDay = day.plusDays(1);
            assert afterRollback.latestEntries(nextDay, zone).size() == 3;
            assert afterRollback.history(editedNextDay, nextDay, zone).size() == 3;
            assert afterRollback.revisits(entry, nextDay, zone).size() == 2;
        });
    }

    private static void rejectStaleSave() throws IOException {
        withJournal(directory -> {
            UUID id = UUID.randomUUID();
            Journal first = journal(directory, FIRST_DATE);
            Journal second = journal(directory, SECOND_DATE);
            first.save(id, 0, "Entwurf", PhotoEdit.KEEP);
            second.save(id, 1, "Erste Änderung", PhotoEdit.KEEP);
            expect(Journal.ConflictException.class, () -> first.save(id, 1, "Andere Änderung", PhotoEdit.KEEP));
            assert first.history(id).size() == 2;
            assert first.latestEntries().get(0).text().equals("Erste Änderung");
        });
    }

    private static void interruptedImport() throws IOException {
        withJournal(directory -> {
            UUID id = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            journal.save(id, 0, "Erinnerung", photo(FIRST_PHOTO));
            InputStream interrupted = new InputStream() {
                private boolean readByte;

                @Override
                public int read(byte[] bytes, int offset, int length) throws IOException {
                    bytes[offset] = (byte) read();
                    return 1;
                }

                @Override
                public int read() throws IOException {
                    if (readByte) {
                        throw new IOException("Interrupted while reading");
                    }
                    readByte = true;
                    return 42;
                }
            };
            expect(IOException.class, () -> journal.save(id, 1, "Bearbeitet", PhotoEdit.replace(interrupted)));
            assert journal.history(id).size() == 1;
            assert Files.readAllBytes(journal.photoPath(journal.history(id).get(0)))[0] == FIRST_PHOTO[0];
            try (Stream<Path> files = Files.list(directory.resolve("photos"))) {
                assert files.count() == 1;
            }
        });
    }

    private static void requireContent() throws IOException {
        withJournal(directory -> {
            UUID id = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            expect(IllegalArgumentException.class, () -> journal.save(id, 0, "   \n\t\u00a0", PhotoEdit.KEEP));
            expect(IOException.class, () -> journal.save(id, 0, "", photo(new byte[0])));
            assert journal.latestEntries().isEmpty();
            assert journal.save(id, 0, "", photo(FIRST_PHOTO)).hasPhoto();
            expect(IllegalArgumentException.class, () -> journal.save(id, 1, "", PhotoEdit.REMOVE));
            assert journal.history(id).size() == 1;
        });
    }

    private static void rejectEntryWithOnlyNextLines() throws IOException {
        withJournal(directory -> {
            UUID id = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);

            expect(IllegalArgumentException.class, () -> journal.save(id, 0, "\u0085", PhotoEdit.KEEP));
            expect(IllegalArgumentException.class,
                    () -> journal.save(id, 0, " \t\u0085\n", PhotoEdit.KEEP));
            assert journal.latestEntries().isEmpty();

            String text = "First line\u0085Second line";
            journal.save(id, 0, text, PhotoEdit.KEEP);
            assert journal.history(id).get(0).text().equals(text);
            assert journal.save(UUID.randomUUID(), 0, "\u0085", photo(FIRST_PHOTO)).hasPhoto();
        });
    }

    private static void rejectUnpairedSurrogatesInEntry() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            expect(IllegalArgumentException.class, () -> journal.save(entry, 0, "Waves \uD83C", PhotoEdit.KEEP));
            assert journal.latestEntries().isEmpty();

            String text = "Waves 🌊 and a literal \uFFFD";
            Revision original = journal.save(entry, 0, text, PhotoEdit.KEEP);
            ByteArrayInputStream image = new ByteArrayInputStream(FIRST_PHOTO);
            AttachmentEdit notes = TextFileTests.attach("notes.txt", "Intact");
            expect(IllegalArgumentException.class, () -> journal.save(entry, 1, "Waves \uDF0A!",
                    PhotoEdit.replace(image), notes));
            assert image.available() == FIRST_PHOTO.length;
            for (String folder : Arrays.asList("photos", "attachments")) {
                try (Stream<Path> files = Files.list(directory.resolve(folder))) {
                    assert files.findAny().isEmpty() : "Invalid text left a file in " + folder;
                }
            }
            List<Revision> history = journal(directory, SECOND_DATE).history(entry);
            assert history.size() == 1;
            assertRevision(original, history.get(0));
        });
    }

    private static void revisitPastRevision() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            UUID otherEntry = UUID.randomUUID();
            UUID revisitId = UUID.randomUUID();
            String original = "Ich passe hier nicht rein.";
            String reflection = "Heute fühle ich mich hier zu Hause. 🌱\nDas hat Zeit gebraucht.";
            Instant reflectionDate = Instant.parse("2027-01-03T08:17:12Z");
            journal(directory, FIRST_DATE).save(entry, 0, original, photo(FIRST_PHOTO));
            Journal edited = journal(directory, SECOND_DATE);
            edited.save(entry, 1, "Mein erster Arbeitstag", photo(SECOND_PHOTO));
            journal(directory, SECOND_DATE.plusSeconds(1)).save(otherEntry, 0, "Feierabend", PhotoEdit.KEEP);
            assert edited.revisits(entry).isEmpty();

            journal(directory, reflectionDate).saveRevisit(entry, 1, revisitId, reflection);
            Journal reopened = journal(directory, reflectionDate.plusSeconds(1));
            List<Revisit> revisits = reopened.revisits(entry);
            assert revisits.size() == 1;
            Revisit revisit = revisits.get(0);
            assert revisit.id().equals(revisitId);
            assert revisit.entryId().equals(entry);
            assert revisit.revisionNumber() == 1;
            assert revisit.recordedAt().equals(reflectionDate);
            assert revisit.text().equals(reflection);
            assert reopened.revisits(otherEntry).isEmpty();

            List<Revision> revisions = reopened.history(entry);
            assert revisions.size() == 2;
            assert revisions.get(0).text().equals(original);
            assert revisions.get(0).recordedAt().equals(FIRST_DATE);
            assert Arrays.equals(Files.readAllBytes(reopened.photoPath(revisions.get(0))), FIRST_PHOTO);
            assert revisions.get(1).text().equals("Mein erster Arbeitstag");
            assert Arrays.equals(Files.readAllBytes(reopened.photoPath(revisions.get(1))), SECOND_PHOTO);
            assert reopened.latestEntries().get(0).entryId().equals(otherEntry);

            assert reopened.save(entry, 2, "Erinnerung an den ersten Arbeitstag", PhotoEdit.KEEP).number() == 3;
            assert reopened.revisits(entry).get(0).revisionNumber() == 1;
        });
    }

    private static void orderRevisits() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            UUID firstId = UUID.randomUUID();
            UUID secondId = UUID.randomUUID();
            UUID thirdId = UUID.randomUUID();
            Journal first = journal(directory, FIRST_DATE);
            first.save(entry, 0, "", photo(FIRST_PHOTO));
            first.saveRevisit(entry, 1, firstId, "Heute erinnert mich das an den Sommer.");

            Journal later = journal(directory, SECOND_DATE);
            later.save(entry, 1, "Sommer im Garten", PhotoEdit.KEEP);
            later.saveRevisit(entry, 1, secondId, "Heute erinnert mich das an den Sommer.");
            Journal latest = journal(directory, SECOND_DATE.plusSeconds(1));
            latest.saveRevisit(entry, 2, thirdId, "Ich erkenne den Garten wieder.");

            List<Revisit> revisits = latest.revisits(entry);
            assert revisits.size() == 3;
            assert revisits.get(0).id().equals(thirdId) && revisits.get(0).revisionNumber() == 2;
            assert revisits.get(1).id().equals(secondId) && revisits.get(1).revisionNumber() == 1;
            assert revisits.get(2).id().equals(firstId) && revisits.get(2).revisionNumber() == 1;
        });
    }

    private static void validateRevisit() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            UUID revisitId = UUID.randomUUID();
            String reflection = "Ich sehe das heute anders.";
            Journal first = journal(directory, FIRST_DATE);
            expect(IOException.class, () -> first.saveRevisit(entry, 1, revisitId, reflection));
            assert first.latestEntries().isEmpty();
            first.save(entry, 0, "Gedanke", PhotoEdit.KEEP);
            expect(IllegalArgumentException.class, () -> first.saveRevisit(entry, 0, revisitId, reflection));
            expect(IllegalArgumentException.class, () -> first.saveRevisit(entry, 1, revisitId, " \n\t\u00a0"));
            expect(IOException.class, () -> first.saveRevisit(entry, 2, revisitId, reflection));
            assert first.revisits(entry).isEmpty();
            first.saveRevisit(entry, 1, revisitId, reflection);

            Journal later = journal(directory, SECOND_DATE);
            later.save(entry, 1, "Zweiter Gedanke", PhotoEdit.KEEP);
            assert later.saveRevisit(entry, 1, revisitId, reflection).recordedAt().equals(FIRST_DATE);
            expect(IOException.class, () -> later.saveRevisit(entry, 2, revisitId, reflection));
            expect(IOException.class, () -> later.saveRevisit(entry, 1, revisitId, "Ein anderer Rückblick."));
            assert later.revisits(entry).size() == 1;
            assert later.revisits(entry).get(0).text().equals(reflection);
        });
    }

    private static void retryRevisitWithDamagedText() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            UUID revisitId = UUID.randomUUID();
            String text = "The sign read \uFFFD";
            Journal first = journal(directory, FIRST_DATE);
            first.save(entry, 0, "At the lake", PhotoEdit.KEEP);
            first.saveRevisit(entry, 1, revisitId, text);

            Journal reopened = journal(directory, SECOND_DATE);
            assert reopened.saveRevisit(entry, 1, revisitId, text).recordedAt().equals(FIRST_DATE);

            // A lenient decoder turns the truncated final character back into the same U+FFFD.
            Path file = directory.resolve("entries/" + entry + "/revisits/" + revisitId + ".revisit");
            Files.write(file, plainRecord(file));
            byte[] damaged = removeLastByte(file);
            expect(CharacterCodingException.class, () -> reopened.saveRevisit(entry, 1, revisitId, text));
            assert Arrays.equals(Files.readAllBytes(file), damaged) : "A retry must leave the damaged file intact.";
        });
    }

    private static void rejectUnpairedSurrogatesInRevisit() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            UUID revisitId = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            journal.save(entry, 0, "At the lake", PhotoEdit.KEEP);

            expect(IllegalArgumentException.class, () -> journal.saveRevisit(entry, 1, revisitId, "Waves \uD83C"));
            expect(IllegalArgumentException.class, () -> journal.saveRevisit(entry, 1, revisitId, "Waves \uDF0A!"));
            assert journal.revisits(entry).isEmpty();

            String reflection = "Waves 🌊!";
            journal.saveRevisit(entry, 1, revisitId, reflection);
            Journal reopened = journal(directory, SECOND_DATE);
            assert reopened.revisits(entry).get(0).text().equals(reflection);
            assert reopened.saveRevisit(entry, 1, revisitId, reflection).recordedAt().equals(FIRST_DATE);
        });
    }

    private static void rejectBlankRevisit() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            UUID revisitId = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            journal.save(entry, 0, "Gedanke", PhotoEdit.KEEP);

            expect(IllegalArgumentException.class, () -> journal.saveRevisit(entry, 1, revisitId, "\u200B"));
            expect(IllegalArgumentException.class, () -> journal.saveRevisit(entry, 1, revisitId, "\uFEFF"));
            expect(IllegalArgumentException.class,
                    () -> journal.saveRevisit(entry, 1, revisitId, " \n\u200B\uFEFF\u00A0"));
            assert journal.revisits(entry).isEmpty();

            String reflection = "Heute sehe ich das anders.\u200B\uFEFF";
            journal.saveRevisit(entry, 1, revisitId, reflection);
            assert journal.revisits(entry).get(0).text().equals(reflection);
        });
    }

    private static void rejectRevisitWithOnlyNextLines() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            UUID revisitId = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            journal.save(entry, 0, "Gedanke", PhotoEdit.KEEP);

            expect(IllegalArgumentException.class, () -> journal.saveRevisit(entry, 1, revisitId, "\u0085"));
            expect(IllegalArgumentException.class, () -> journal.saveRevisit(entry, 1, revisitId, " \t\u0085\n"));
            assert journal.revisits(entry).isEmpty();

            String reflection = "Heute sehe ich das anders.\u0085Es hat Zeit gebraucht.";
            journal.saveRevisit(entry, 1, revisitId, reflection);
            assert journal(directory, SECOND_DATE).revisits(entry).get(0).text().equals(reflection);
        });
    }

    private static void rejectRevisitWithOnlySoftHyphens() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            UUID revisitId = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            journal.save(entry, 0, "Gedanke", PhotoEdit.KEEP);

            expect(IllegalArgumentException.class, () -> journal.saveRevisit(entry, 1, revisitId, "\u00AD"));
            expect(IllegalArgumentException.class,
                    () -> journal.saveRevisit(entry, 1, revisitId, " \t\u00AD\u00AD\n"));
            assert journal.revisits(entry).isEmpty();

            String reflection = "Das Nach\u00ADdenken hat mir geholfen.";
            journal.saveRevisit(entry, 1, revisitId, reflection);
            assert journal(directory, SECOND_DATE).revisits(entry).get(0).text().equals(reflection);
        });
    }

    private static void rejectRevisitWithOnlyDirectionMarks() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            UUID revisitId = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            journal.save(entry, 0, "Gedanke", PhotoEdit.KEEP);

            String directionMarks = "\u200F\u200E\u061C\u202A\u202B\u202C\u202D\u202E\u2066\u2067\u2068\u2069";
            for (char mark : directionMarks.toCharArray()) {
                expect(IllegalArgumentException.class,
                        () -> journal.saveRevisit(entry, 1, revisitId, String.valueOf(mark)));
            }
            expect(IllegalArgumentException.class,
                    () -> journal.saveRevisit(entry, 1, revisitId, " \t" + directionMarks + "\n"));
            assert journal.revisits(entry).isEmpty();

            String reflection = "\u2067أرى ذلك بطريقة مختلفة اليوم.\u2069";
            journal.saveRevisit(entry, 1, revisitId, reflection);
            assert journal(directory, SECOND_DATE).revisits(entry).get(0).text().equals(reflection);
        });
    }

    private static void rejectBlankRevisitCharacters(String characters, String reflection) throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            UUID revisitId = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            journal.save(entry, 0, "Gedanke", PhotoEdit.KEEP);

            for (char character : characters.toCharArray()) {
                expect(IllegalArgumentException.class,
                        () -> journal.saveRevisit(entry, 1, revisitId, String.valueOf(character)));
            }
            String blank = " \t" + characters + "\n";
            assert !Journal.hasRevisitText(blank) : "The draft should count as blank.";
            expect(IllegalArgumentException.class, () -> journal.saveRevisit(entry, 1, revisitId, blank));
            assert journal.revisits(entry).isEmpty();

            journal.saveRevisit(entry, 1, revisitId, reflection);
            assert journal(directory, SECOND_DATE).revisits(entry).get(0).text().equals(reflection);
        });
    }

    private static void rejectRevisitWithOnlyVariationSelectors() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            UUID revisitId = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            journal.save(entry, 0, "Gedanke", PhotoEdit.KEEP);

            int[] selectors = {0xFE0F, 0xFE0E, 0xFE00, 0x180B, 0x180D, 0x180F, 0xE0100, 0xE01EF};
            StringBuilder blank = new StringBuilder(" \t");
            for (int selector : selectors) {
                String text = new String(Character.toChars(selector));
                expect(IllegalArgumentException.class, () -> journal.saveRevisit(entry, 1, revisitId, text));
                blank.appendCodePoint(selector);
            }
            blank.append('\n');
            expect(IllegalArgumentException.class, () -> journal.saveRevisit(entry, 1, revisitId, blank.toString()));
            assert journal.revisits(entry).isEmpty();

            String reflection = "Heute scheint wieder die Sonne. ☀\uFE0F";
            journal.saveRevisit(entry, 1, revisitId, reflection);
            assert journal(directory, SECOND_DATE).revisits(entry).get(0).text().equals(reflection);
        });
    }

    private static void rejectRevisitWithOnlyEmojiTags() throws IOException {
        withJournal(directory -> {
            UUID entry = UUID.randomUUID();
            UUID revisitId = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            journal.save(entry, 0, "A trip to Scotland", PhotoEdit.KEEP);

            String tags = SCOTLAND_FLAG.substring("🏴".length());
            expect(IllegalArgumentException.class, () -> journal.saveRevisit(entry, 1, revisitId, tags));
            expect(IllegalArgumentException.class,
                    () -> journal.saveRevisit(entry, 1, revisitId, " \t" + tags + "\n"));
            assert journal.revisits(entry).isEmpty();
            for (int tag = 0xE0020; tag <= 0xE007F; tag++) {
                assert !Journal.hasRevisitText(new String(Character.toChars(tag)))
                        : "Revisit counted an invisible emoji tag as text at U+" + Integer.toHexString(tag);
            }

            journal.saveRevisit(entry, 1, revisitId, SCOTLAND_FLAG);
            assert journal(directory, SECOND_DATE).revisits(entry).get(0).text().equals(SCOTLAND_FLAG);
        });
    }

    private static void restoreHistory() throws IOException {
        withJournal(directory -> {
            Path oldDevice = directory.resolve("old-device");
            Path newDevice = directory.resolve("new-device");
            UUID entry = UUID.randomUUID();
            UUID photoEntry = UUID.randomUUID();
            UUID firstRevisit = UUID.randomUUID();
            UUID secondRevisit = UUID.randomUUID();

            Journal source = journal(oldDevice, FIRST_DATE);
            Revision first = source.save(entry, 0, "Erster Schnee 🪶\n", photo(FIRST_PHOTO));
            Revision photoOnly = source.save(photoEntry, 0, "", photo(FIRST_PHOTO));
            source.saveRevisit(entry, 1, firstRevisit, "Damals war ich überrascht.");
            source = journal(oldDevice, SECOND_DATE);
            Revision second = source.save(entry, 1, "Später wurde es still.\n", photo(SECOND_PHOTO));
            Revision third = source.save(entry, 2, "Später wurde es still.\n", PhotoEdit.REMOVE);
            source.saveRevisit(entry, 2, secondRevisit, "Heute würde ich länger bleiben. 🌨️");

            journal(newDevice, SECOND_DATE).importHistory(new ByteArrayInputStream(backup(source)));
            Journal restored = journal(newDevice, SECOND_DATE.plusSeconds(60));
            assert restored.latestEntries().size() == 2;
            assertRevision(third, restored.latestEntries().get(0));
            List<Revision> history = restored.history(entry);
            assert history.size() == 3;
            assertRevision(first, history.get(0));
            assertRevision(second, history.get(1));
            assertRevision(third, history.get(2));
            assert Arrays.equals(Files.readAllBytes(restored.photoPath(history.get(0))), FIRST_PHOTO);
            assert Arrays.equals(Files.readAllBytes(restored.photoPath(history.get(1))), SECOND_PHOTO);
            assert restored.photoPath(history.get(2)) == null;
            Revision restoredPhotoEntry = restored.history(photoEntry).get(0);
            assertRevision(photoOnly, restoredPhotoEntry);
            assert restored.photoPath(restoredPhotoEntry).equals(restored.photoPath(history.get(0)));

            List<Revisit> reflections = restored.revisits(entry);
            assert reflections.size() == 2;
            Revisit earlier = reflections.get(1);
            assert earlier.id().equals(firstRevisit) && earlier.entryId().equals(entry);
            assert earlier.revisionNumber() == 1 && earlier.recordedAt().equals(FIRST_DATE);
            assert earlier.text().equals("Damals war ich überrascht.");
            Revisit later = reflections.get(0);
            assert later.id().equals(secondRevisit) && later.entryId().equals(entry);
            assert later.revisionNumber() == 2 && later.recordedAt().equals(SECOND_DATE);
            assert later.text().equals("Heute würde ich länger bleiben. 🌨️");
            assert restored.save(entry, 3, "Auf dem neuen Gerät", PhotoEdit.KEEP).number() == 4;
        });
    }

    private static void restoreRepackedHistory(String prefix, Charset charset, String... metadataPaths)
            throws IOException {
        withJournal(directory -> {
            Journal source = journal(directory.resolve("source"), FIRST_DATE);
            UUID entry = REPACKED_ENTRY;
            Revision original = source.save(entry, 0, "Eintrag mit Foto", photo(FIRST_PHOTO));
            Revisit reflection = source.saveRevisit(entry, 1, UUID.randomUUID(), "Mein Rückblick");

            ByteArrayOutputStream repacked = new ByteArrayOutputStream();
            try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(backup(source)));
                 ZipOutputStream output = new ZipOutputStream(repacked, charset)) {
                if (!prefix.isEmpty()) {
                    output.putNextEntry(new ZipEntry(prefix));
                    output.closeEntry();
                }
                for (String folder : Arrays.asList("entries/", "entries/" + entry + "/",
                        "entries/" + entry + "/revisits/", "photos/")) {
                    output.putNextEntry(new ZipEntry(prefix + folder));
                    output.closeEntry();
                }
                for (String metadataPath : metadataPaths) {
                    ZipEntry metadata = new ZipEntry(metadataPath);
                    output.putNextEntry(metadata);
                    if (!metadata.isDirectory()) {
                        if (metadataPath.startsWith("__MACOSX/")) {
                            // AppleDouble header with no metadata entries.
                            output.write(new byte[] {0, 5, 0x16, 7, 0, 2, 0, 0});
                            output.write(new byte[18]);
                        } else {
                            output.write(new byte[] {0, 0, 0, 1, 'B', 'u', 'd', '1'});
                        }
                    }
                    output.closeEntry();
                }
                byte[] buffer = new byte[1024];
                ZipEntry file;
                while ((file = input.getNextEntry()) != null) {
                    output.putNextEntry(new ZipEntry(prefix + file.getName()));
                    copyZipEntryContents(input, output, buffer);
                    output.closeEntry();
                }
            }

            Journal target = journal(directory.resolve("target"), SECOND_DATE);
            target.importHistory(new ByteArrayInputStream(repacked.toByteArray()));
            assertRevision(original, target.history(entry).get(0));
            assert Arrays.equals(Files.readAllBytes(target.photoPath(original)), FIRST_PHOTO);
            Revisit restored = target.revisits(entry).get(0);
            assert restored.id().equals(reflection.id());
            assert restored.revisionNumber() == original.number();
            assert restored.text().equals(reflection.text());
        });
    }

    private static void mergeHistory() throws IOException {
        withJournal(directory -> {
            Journal source = journal(directory.resolve("source"), FIRST_DATE);
            UUID shared = UUID.randomUUID();
            UUID local = UUID.randomUUID();
            UUID localReflection = UUID.randomUUID();
            UUID importedReflection = UUID.randomUUID();
            source.save(shared, 0, "Gemeinsamer Anfang", photo(FIRST_PHOTO));
            byte[] original = backup(source);

            Journal target = journal(directory.resolve("target"), SECOND_DATE);
            target.importHistory(new ByteArrayInputStream(original));
            target.saveRevisit(shared, 1, localReflection, "Auf diesem Gerät geschrieben.");
            target.save(local, 0, "Lokaler Eintrag", photo(FIRST_PHOTO));
            source.save(shared, 1, "Neue Fassung", PhotoEdit.KEEP);
            source.saveRevisit(shared, 2, importedReflection, "Auf dem alten Gerät geschrieben.");
            byte[] updated = backup(source);

            target.importHistory(new ByteArrayInputStream(updated));
            target.importHistory(new ByteArrayInputStream(updated));
            target.importHistory(new ByteArrayInputStream(original));
            assert target.latestEntries().size() == 2;
            assert target.history(local).get(0).text().equals("Lokaler Eintrag");
            assert target.history(shared).size() == 2;
            assert target.history(shared).get(1).text().equals("Neue Fassung");
            List<Revisit> reflections = target.revisits(shared);
            assert reflections.size() == 2;
            assert reflections.get(0).id().equals(localReflection);
            assert reflections.get(1).id().equals(importedReflection);
        });
    }

    private static void rejectConflictingHistory() throws IOException {
        withJournal(directory -> {
            Journal source = journal(directory.resolve("source"), FIRST_DATE);
            Journal target = journal(directory.resolve("target"), SECOND_DATE);
            UUID shared = UUID.randomUUID();
            UUID extra = UUID.randomUUID();
            source.save(shared, 0, "Gemeinsamer Anfang", PhotoEdit.KEEP);
            target.importHistory(new ByteArrayInputStream(backup(source)));
            target.save(shared, 1, "Lokale Fassung", PhotoEdit.KEEP);
            source.save(shared, 1, "Andere Fassung", PhotoEdit.KEEP);
            Revision photoEntry = source.save(extra, 0, "Weiterer Eintrag", photo(FIRST_PHOTO));
            byte[] incoming = backup(source);

            expect(Journal.HistoryConflictException.class, () -> target.importHistory(new ByteArrayInputStream(incoming)));
            assert target.latestEntries().size() == 1;
            assert target.history(shared).get(1).text().equals("Lokale Fassung");
            assert target.history(extra).isEmpty();
            assert Files.notExists(target.photoPath(photoEntry));
        });
    }

    private static void rejectInvalidBackups() throws IOException {
        withJournal(directory -> {
            Journal source = journal(directory.resolve("source"), FIRST_DATE);
            Path targetPath = directory.resolve("target");
            Journal target = journal(targetPath, SECOND_DATE);
            UUID entry = UUID.randomUUID();
            source.save(entry, 0, "Eintrag", PhotoEdit.KEEP);
            byte[] complete = backup(source);
            byte[] truncated = Arrays.copyOf(complete, complete.length - 22);
            String revisionPath = "entries/" + entry + "/1.rev";
            byte[] traversal = rewriteBackupEntry(complete, revisionPath, "../outside.rev", null);
            byte[] parentDirectory = rewriteBackupEntry(complete, revisionPath,
                    "entries/./" + entry + "/../" + entry + "/1.rev", null);
            byte[] metadataInsteadOfRevision = rewriteBackupEntry(complete, revisionPath, ".DS_Store", null);
            byte[] appleDoubleInsteadOfRevision = rewriteBackupEntry(complete, revisionPath,
                    "__MACOSX/entries/" + entry + "/._1.rev", null);
            byte[] unsupported = rewriteBackupEntry(complete, "thenfold-history", "thenfold-history",
                    new byte[] {0, 0, 0, 2, 0, 0, 0, 1});

            for (byte[] invalid : new byte[][] {
                    {1, 2, 3}, truncated, traversal, parentDirectory, metadataInsteadOfRevision,
                    appleDoubleInsteadOfRevision, unsupported}) {
                expect(IOException.class, () -> target.importHistory(new ByteArrayInputStream(invalid)));
                assert target.latestEntries().isEmpty();
            }
            assert Files.notExists(targetPath.resolve("outside.rev"));
        });
    }

    private static void rejectDamagedHistory() throws IOException {
        withJournal(directory -> {
            Journal source = journal(directory.resolve("source"), FIRST_DATE);
            Journal target = journal(directory.resolve("target"), SECOND_DATE);
            UUID entry = UUID.randomUUID();
            UUID singleVersion = UUID.randomUUID();
            UUID revisit = UUID.randomUUID();
            Revision first = source.save(entry, 0, "Mit Foto", photo(FIRST_PHOTO));
            source.save(entry, 1, "Bearbeitet", PhotoEdit.KEEP);
            source.save(singleVersion, 0, "Eine Fassung", PhotoEdit.KEEP);
            source.saveRevisit(entry, 2, revisit, "Mein Rückblick");
            byte[] complete = backup(source);
            String photoPath = "photos/" + first.photoKey();
            byte[] changedPhoto = rewriteBackupEntry(complete, photoPath, photoPath, SECOND_PHOTO);
            byte[] revisionGap = rewriteBackupEntry(complete, "entries/" + entry + "/2.rev",
                    "entries/" + entry + "/3.rev", null);
            byte[] danglingRevisit = rewriteBackupEntry(complete, "entries/" + entry + "/revisits/" + revisit + ".revisit",
                    "entries/" + singleVersion + "/revisits/" + revisit + ".revisit", null);

            for (byte[] damaged : new byte[][] {changedPhoto, revisionGap, danglingRevisit}) {
                expect(IOException.class, () -> target.importHistory(new ByteArrayInputStream(damaged)));
                assert target.latestEntries().isEmpty();
                assert Files.notExists(target.photoPath(first));
            }
        });
    }

    // Exercise the underlying record format without a local checksum masking the specific error.
    private static byte[] plainRecord(Path file) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        JournalRecord.read(file).copyTo(output);
        return output.toByteArray();
    }

    private static byte[] removeLastByte(Path file) throws IOException {
        byte[] record = Files.readAllBytes(file);
        byte[] truncated = Arrays.copyOf(record, record.length - 1);
        Files.write(file, truncated);
        return truncated;
    }

    private static void rejectBlankRevisionInBackup(String whitespace) throws IOException {
        withJournal(directory -> {
            Path sourcePath = directory.resolve("source");
            Journal source = journal(sourcePath, FIRST_DATE);
            UUID entry = UUID.randomUUID();
            source.save(entry, 0, whitespace + "A", PhotoEdit.KEEP);
            Revision latest = source.save(entry, 1, whitespace, photo(FIRST_PHOTO));
            byte[] complete = backup(source);

            // Remove the first version's only visible character, keeping any leading whitespace.
            String name = "entries/" + entry + "/1.rev";
            byte[] truncated = removeLastByte(sourcePath.resolve(name));
            expect(IOException.class, () -> backup(source));

            // Repack the same damaged version with a valid ZIP checksum.
            byte[] damaged = rewriteBackupEntry(complete, name, name, truncated);
            Journal target = journal(directory.resolve("target"), SECOND_DATE);
            expect(IOException.class, () -> target.importHistory(new ByteArrayInputStream(damaged)));
            assert target.latestEntries().isEmpty();
            assert Files.notExists(target.photoPath(latest));

            target.importHistory(new ByteArrayInputStream(complete));
            assertRevision(latest, target.history(entry).get(1));
        });
    }

    private static void rejectBlankRevisitInBackup(String whitespace) throws IOException {
        withJournal(directory -> {
            Path sourcePath = directory.resolve("source");
            Journal source = journal(sourcePath, FIRST_DATE);
            UUID entry = UUID.randomUUID();
            UUID revisit = UUID.randomUUID();
            Revision first = source.save(entry, 0, "At the lake", photo(FIRST_PHOTO));
            source.saveRevisit(entry, 1, revisit, whitespace + "A");
            byte[] complete = backup(source);

            // Remove the reflection's only visible character, keeping any leading whitespace.
            String name = "entries/" + entry + "/revisits/" + revisit + ".revisit";
            byte[] truncated = removeLastByte(sourcePath.resolve(name));
            byte[] damaged = rewriteBackupEntry(complete, name, name, truncated);
            Journal target = journal(directory.resolve("target"), SECOND_DATE);
            expect(IOException.class, () -> target.importHistory(new ByteArrayInputStream(damaged)));
            assert target.latestEntries().isEmpty();
            assert target.revisits(entry).isEmpty();
            assert Files.notExists(target.photoPath(first));

            expect(IOException.class, () -> backup(source));
        });
    }

    private static void rejectMalformedHistoryText() throws IOException {
        withJournal(directory -> {
            Path sourcePath = directory.resolve("source");
            Journal source = journal(sourcePath, FIRST_DATE);
            Journal target = journal(directory.resolve("target"), SECOND_DATE);
            UUID entry = UUID.randomUUID();
            UUID revisit = UUID.randomUUID();
            Revision first = source.save(entry, 0, "Café", photo(FIRST_PHOTO));
            Revisit reflection = source.saveRevisit(entry, 1, revisit, "A literal replacement character \uFFFD");
            byte[] complete = backup(source);

            String folder = "entries/" + entry + "/";
            for (String name : Arrays.asList(folder + "1.rev", folder + "revisits/" + revisit + ".revisit")) {
                Path file = sourcePath.resolve(name);
                byte[] record = Files.readAllBytes(file);
                // Isolate UTF-8 validation from checksum errors, with and without a local header.
                byte[] plain = plainRecord(file);
                byte[] truncated = Arrays.copyOf(plain, plain.length - 1);
                Files.write(file, truncated);
                assertMalformedTextRejected(source, entry, name.endsWith(".rev"));
                JournalRecord.write(file, output -> output.write(truncated));
                assertMalformedTextRejected(source, entry, name.endsWith(".rev"));
                Files.write(file, record);

                // Repacking gives the damaged record a valid ZIP checksum.
                byte[] damaged = rewriteBackupEntry(complete, name, name, truncated);
                expect(IOException.class, () -> target.importHistory(new ByteArrayInputStream(damaged)));
                assert target.latestEntries().isEmpty();
                assert target.revisits(entry).isEmpty();
                assert Files.notExists(target.photoPath(first));
            }

            target.importHistory(new ByteArrayInputStream(complete));
            assertRevision(first, target.history(entry).get(0));
            assert target.revisits(entry).get(0).text().equals(reflection.text());
        });
    }

    private static void assertMalformedTextRejected(Journal journal, UUID entry, boolean version) throws IOException {
        if (version) {
            assert journal.latestEntries().isEmpty();
            assert journal.history(entry).isEmpty();
            assert journal.revisits(entry, FIRST_DATE).isEmpty();
            expect(CharacterCodingException.class, () -> journal.save(entry, 1, "Edit", PhotoEdit.KEEP));
        } else {
            assert journal.latestEntries().size() == 1;
            expect(CharacterCodingException.class, () -> journal.revisits(entry));
            assert journal.revisits(entry, FIRST_DATE).isEmpty();
        }
        LocalDate day = FIRST_DATE.atZone(ZoneOffset.UTC).toLocalDate();
        assert journal.chronicleDiff(day, day, ZoneOffset.UTC).changes().size() == (version ? 0 : 1);
        expect(Journal.InvalidHistoryException.class, () -> backup(journal));
    }

    private static void rejectMalformedPhotoKey() throws IOException {
        withJournal(directory -> {
            Path sourcePath = directory.resolve("source");
            Journal source = journal(sourcePath, FIRST_DATE);
            Journal target = journal(directory.resolve("target"), SECOND_DATE);
            UUID entry = UUID.randomUUID();
            Revision original = source.save(entry, 0, "At the lake", photo(FIRST_PHOTO));
            byte[] complete = backup(source);

            String name = "entries/" + entry + "/1.rev";
            Path file = sourcePath.resolve(name);
            byte[] record = plainRecord(file);
            // After the magic and timestamp, encode the first hex digit in two bytes instead of one.
            int header = Integer.BYTES + Long.BYTES;
            int keyStart = header + Short.BYTES;
            int digit = record[keyStart];
            byte[] malformed = ByteBuffer.allocate(record.length + 1)
                    .put(record, 0, header)
                    .putShort((short) (original.photoKey().length() + 1))
                    .put((byte) (0xC0 | (digit >> 6)))
                    .put((byte) (0x80 | (digit & 0x3F)))
                    .put(record, keyStart + 1, record.length - keyStart - 1)
                    .array();

            byte[] damaged = rewriteBackupEntry(complete, name, name, malformed);
            expect(IOException.class, () -> target.importHistory(new ByteArrayInputStream(damaged)));
            assert target.latestEntries().isEmpty();
            assert Files.notExists(target.photoPath(original));

            Files.write(file, malformed);
            assert source.latestEntries().isEmpty();
            expect(CharacterCodingException.class, () -> source.save(entry, 1, "New caption", PhotoEdit.KEEP));
            expect(IOException.class, () -> backup(source));

            target.importHistory(new ByteArrayInputStream(complete));
            assertRevision(original, target.history(entry).get(0));
        });
    }

    private static void restoreLegacyText() throws IOException {
        withJournal(directory -> {
            Path oldDevice = directory.resolve("old-device");
            Journal source = journal(oldDevice, FIRST_DATE);
            UUID entry = UUID.randomUUID();
            UUID revisit = UUID.randomUUID();

            // Earlier releases accepted a lone Next Line in an entry and a soft hyphen in a reflection.
            Path folder = Files.createDirectory(oldDevice.resolve("entries/" + entry));
            Path reflections = Files.createDirectory(folder.resolve("revisits"));
            Files.write(folder.resolve("1.rev"), ByteBuffer.allocate(16)
                    .putInt(0x54464c44).putLong(FIRST_DATE.toEpochMilli()).putShort((short) 0)
                    .put("\u0085".getBytes(StandardCharsets.UTF_8)).array());
            Files.write(reflections.resolve(revisit + ".revisit"), ByteBuffer.allocate(18)
                    .putInt(0x54465256).putInt(1).putLong(FIRST_DATE.toEpochMilli())
                    .put("\u00AD".getBytes(StandardCharsets.UTF_8)).array());

            assert source.latestEntries().get(0).text().equals("\u0085");
            assert source.revisits(entry).get(0).text().equals("\u00AD");
            Journal target = journal(directory.resolve("new-device"), SECOND_DATE);
            target.importHistory(new ByteArrayInputStream(backup(source)));
            source.importHistory(new ByteArrayInputStream(backup(target)));
            assert target.history(entry).get(0).text().equals("\u0085");
            Revisit restored = target.revisits(entry).get(0);
            assert restored.id().equals(revisit) && restored.revisionNumber() == 1;
            assert restored.text().equals("\u00AD");
            assert target.revisits(entry, FIRST_DATE).get(0).text().equals("\u00AD");
        });
    }

    private static void rejectIncompleteExport() throws IOException {
        withJournal(directory -> {
            Journal source = journal(directory.resolve("source"), FIRST_DATE);
            UUID entry = UUID.randomUUID();
            Revision first = source.save(entry, 0, "Mit Foto", photo(FIRST_PHOTO));
            source.save(entry, 1, "Ohne Foto", PhotoEdit.REMOVE);
            Files.delete(source.photoPath(first));
            ByteArrayOutputStream output = new ByteArrayOutputStream();

            expect(IOException.class, () -> source.exportHistory(output));
            Journal target = journal(directory.resolve("target"), SECOND_DATE);
            expect(IOException.class, () -> target.importHistory(new ByteArrayInputStream(output.toByteArray())));
            assert target.latestEntries().isEmpty();
        });
    }

    private static void importEmptyHistory() throws IOException {
        withJournal(directory -> {
            Journal source = journal(directory.resolve("source"), FIRST_DATE);
            Journal target = journal(directory.resolve("target"), SECOND_DATE);
            UUID entry = UUID.randomUUID();
            Revision local = target.save(entry, 0, "Auf dem neuen Gerät geschrieben.", PhotoEdit.KEEP);

            target.importHistory(new ByteArrayInputStream(backup(source)));
            assert target.latestEntries().size() == 1;
            assertRevision(local, target.latestEntries().get(0));
        });
    }

    private static void assertRevision(Revision expected, Revision actual) {
        assert actual.entryId().equals(expected.entryId());
        assert actual.number() == expected.number();
        assert actual.recordedAt().equals(expected.recordedAt());
        assert actual.text().equals(expected.text());
        assert Objects.equals(actual.photoKey(), expected.photoKey());
    }

    private static byte[] backup(Journal journal) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        journal.exportHistory(output);
        return output.toByteArray();
    }

    private static byte[] rewriteBackupEntry(byte[] original, String name, String newName, byte[] replacement)
            throws IOException {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(original));
             ZipOutputStream output = new ZipOutputStream(result)) {
            byte[] buffer = new byte[1024];
            ZipEntry entry;
            while ((entry = input.getNextEntry()) != null) {
                boolean selected = entry.getName().equals(name);
                output.putNextEntry(new ZipEntry(selected ? newName : entry.getName()));
                if (selected && replacement != null) {
                    output.write(replacement);
                } else {
                    copyZipEntryContents(input, output, buffer);
                }
                output.closeEntry();
                input.closeEntry();
            }
        }
        return result.toByteArray();
    }

    private static void copyZipEntryContents(ZipInputStream input, ZipOutputStream output, byte[] buffer)
            throws IOException {
        int count;
        while ((count = input.read(buffer)) != -1) {
            output.write(buffer, 0, count);
        }
    }

    private static void wordDiff() {
        List<TextDiff.Part> diff = TextDiff.between("Ein heller Morgen.", "Ein stiller Morgen.");
        assert diff.size() == 4;
        assert diff.get(0).text().equals("Ein ");
        assert diff.get(1).kind() == TextDiff.Kind.REMOVED && diff.get(1).text().equals("heller");
        assert diff.get(2).kind() == TextDiff.Kind.ADDED && diff.get(2).text().equals("stiller");
        assert diff.get(3).text().equals(" Morgen.");
    }

    private static void exactDiff() {
        assertReconstructs("Erster Schnee ☀️\r\n\tEs ist kalt\n", "Noch Schnee 🌤️\n\tEs ist  kalt\n!");
        assertReconstructs("Früher\u0085\u2028\u2029", "");
        assertReconstructs("", "März\n");
        assertReconstructs("Unverändert", "Unverändert");
        assert TextDiff.between("", "").isEmpty();
    }

    private static void largeDiff() {
        String oldText = "Anfang: " + String.join(" ", java.util.Collections.nCopies(1_200, "alt")) + " Ende.";
        String newText = "Anfang: " + String.join(" ", java.util.Collections.nCopies(1_200, "neu")) + " Ende.";
        assertReconstructs(oldText, newText);
        List<TextDiff.Part> parts = TextDiff.between(oldText, newText);
        assert parts.size() == 4;
        assert parts.get(0).text().equals("Anfang: ");
        assert parts.get(3).text().equals(" Ende.");

        // A large insertion followed by a replacement must not duplicate the partially matched text.
        assertReconstructs(oldText + " Gestern.", newText + "\n" + oldText + " Heute.");
        // A word change after many spacing changes must also leave the fallback intact.
        assertReconstructs(oldText, oldText.replace(' ', '\n').replace("Ende.", "Heute."));
    }

    private static void preserveUnchangedTextInLargeDiff() {
        String middle = "\n\n" + String.join("\n", java.util.Collections.nCopies(80,
                "The path along the river was quiet that morning.")) + "\n\n";
        String before = "Monday morning" + middle + "Returned at dusk";
        String after = "Tuesday" + middle + "Home";

        String unchanged = TextDiff.between(before, after).stream()
                .filter(part -> part.kind() == TextDiff.Kind.UNCHANGED)
                .map(TextDiff.Part::text)
                .collect(Collectors.joining());
        assert unchanged.equals(middle) : "The unchanged middle was highlighted as an edit.";
        assertReconstructs(before, after);
    }

    private static void flagDiff() {
        assertEmojiReplacement("🇩🇪", "🇩🇰");
    }

    private static void subdivisionFlagDiff() {
        String wales = "🏴\uDB40\uDC67\uDB40\uDC62\uDB40\uDC77\uDB40\uDC6C\uDB40\uDC73\uDB40\uDC7F";
        assertEmojiReplacement(SCOTLAND_FLAG, wales);
        assertEmojiReplacement("Trip", wales, "🏴", SCOTLAND_FLAG);
    }

    private static void skinToneDiff() {
        assertEmojiReplacement("👍🏻", "👍🏽");
        assertEmojiReplacement("☝️", "☝🏽");
        assertEmojiReplacement("👩🏻‍💻", "👩🏽‍💻");
    }

    private static void horizontalHeadShakeDiff() {
        String headShake = "🙂\u200D\u2194";
        assertEmojiReplacement(headShake + "\uFE0F", "🙂");
        assertEmojiReplacement("Plan", "🙂", headShake, "Ende");
    }

    private static void keycapDiff() {
        assertEmojiReplacement("#️⃣", "*️⃣");
        assertEmojiReplacement("#\u20E3", "*\u20E3");
        assertEmojiReplacement("Plan", "1️⃣", "3️⃣", "2️⃣");
    }

    private static void shareOneVersion() throws IOException {
        withJournal(directory -> {
            UUID id = UUID.randomUUID();
            journal(directory, FIRST_DATE).save(id, 0, "", photo(FIRST_PHOTO));
            Journal journal = journal(directory, SECOND_DATE);
            journal.save(id, 1, "A later caption", PhotoEdit.KEEP);

            Revision first = journal.history(id).get(0);
            ShareCard card = ShareCard.of(first, null);
            assert card.versions().size() == 1;
            Revision shared = card.versions().get(0);
            assert shared.number() == 1;
            assert shared.recordedAt().equals(FIRST_DATE);
            assert shared.text().isEmpty();
            assert Arrays.equals(Files.readAllBytes(journal.photoPath(shared)), FIRST_PHOTO);
        });
    }

    private static void shareTwoVersions() throws IOException {
        withJournal(directory -> {
            UUID id = UUID.randomUUID();
            String earlierText = "First line\nFirst photo 🌿";
            String laterText = "Third version\nAnother photo 🌻";
            Journal first = journal(directory, FIRST_DATE);
            first.save(id, 0, earlierText, photo(FIRST_PHOTO));
            first.save(id, 1, "An unselected version", PhotoEdit.REMOVE);
            Journal journal = journal(directory, SECOND_DATE);
            journal.save(id, 2, laterText, photo(SECOND_PHOTO));

            List<Revision> history = journal.history(id);
            ShareCard card = ShareCard.of(history.get(2), history.get(0));
            assert card.versions().equals(Arrays.asList(history.get(0), history.get(2)));
            Revision earlier = card.versions().get(0);
            Revision later = card.versions().get(1);
            assert earlier.recordedAt().equals(FIRST_DATE) && earlier.text().equals(earlierText);
            assert later.recordedAt().equals(SECOND_DATE) && later.text().equals(laterText);
            assert Arrays.equals(Files.readAllBytes(journal.photoPath(earlier)), FIRST_PHOTO);
            assert Arrays.equals(Files.readAllBytes(journal.photoPath(later)), SECOND_PHOTO);
            expect(UnsupportedOperationException.class, () -> card.versions().set(0, history.get(1)));
        });
    }

    private static void shareAfterClockChange() throws IOException {
        withJournal(directory -> {
            UUID id = UUID.randomUUID();
            Revision first = journal(directory, SECOND_DATE).save(id, 0, "First version", PhotoEdit.KEEP);
            Journal journal = journal(directory, FIRST_DATE);
            Revision second = journal.save(id, 1, "Second version", PhotoEdit.KEEP);
            Revision third = journal.save(id, 2, "Third version", PhotoEdit.KEEP);

            assert first.recordedAt().isAfter(second.recordedAt());
            assert second.recordedAt().equals(third.recordedAt());
            assert ShareCard.of(second, first).versions().equals(Arrays.asList(first, second));
            assert ShareCard.of(third, second).versions().equals(Arrays.asList(second, third));
        });
    }

    private static void chooseShareVersions() throws IOException {
        withJournal(directory -> {
            UUID id = UUID.randomUUID();
            Journal first = journal(directory, FIRST_DATE);
            first.save(id, 0, "First version", PhotoEdit.KEEP);
            first.save(id, 1, "Second version", PhotoEdit.KEEP);
            first.save(id, 2, "Third version", PhotoEdit.KEEP);
            Journal journal = journal(directory, SECOND_DATE);
            journal.save(id, 3, "Future version", PhotoEdit.KEEP);

            List<Revision> visible = journal.history(id, FIRST_DATE);
            assert visible.size() == 3;
            assert ShareCard.of(visible.get(1), null).choices(visible, 0).equals(visible);
            ShareCard pair = ShareCard.of(visible.get(0), visible.get(1));
            assert pair.choices(visible, 0).equals(visible.subList(0, 1));
            assert pair.choices(visible, 1).equals(visible.subList(1, 3));
            ShareCard lastTwo = ShareCard.of(visible.get(1), visible.get(2));
            assert lastTwo.choices(visible, 0).equals(visible.subList(0, 2));
            assert lastTwo.choices(visible, 1).equals(visible.subList(2, 3));
        });
    }

    private static void keepPrimaryShareVersion() throws IOException {
        withJournal(directory -> {
            UUID id = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            Revision first = journal.save(id, 0, "First version", PhotoEdit.KEEP);
            Revision second = journal.save(id, 1, "Second version", PhotoEdit.KEEP);
            Revision third = journal.save(id, 2, "Third version", PhotoEdit.KEEP);

            ShareCard olderPrimary = ShareCard.of(first, second).withVersion(1, third);
            assert olderPrimary.versions().equals(Arrays.asList(first, third));
            assert olderPrimary.primaryVersion() == first;
            assert olderPrimary.withVersion(0, second).primaryVersion() == second;

            ShareCard newerPrimary = ShareCard.of(third, second).withVersion(0, first);
            assert newerPrimary.versions().equals(Arrays.asList(first, third));
            assert newerPrimary.primaryVersion() == third;
            assert newerPrimary.withVersion(1, second).primaryVersion() == second;
        });
    }

    private static void rejectSharePair() throws IOException {
        withJournal(directory -> {
            UUID id = UUID.randomUUID();
            Journal journal = journal(directory, FIRST_DATE);
            Revision version = journal.save(id, 0, "First entry", PhotoEdit.KEEP);
            Revision other = journal.save(UUID.randomUUID(), 0, "Another entry", PhotoEdit.KEEP);
            expect(IllegalArgumentException.class, () -> ShareCard.of(version, journal.history(id).get(0)));
            expect(IllegalArgumentException.class, () -> ShareCard.of(version, other));

            ShareCard card = ShareCard.of(version, null);
            assert card.choices(Arrays.asList(version, other), 0).equals(card.versions());
        });
    }

    private static void assertEmojiReplacement(String before, String after) {
        assertEmojiReplacement("Reise ", before, after, "🇫🇷");
    }

    private static void assertEmojiReplacement(String prefix, String before, String after, String suffix) {
        List<TextDiff.Part> diff = TextDiff.between(prefix + before + suffix, prefix + after + suffix);
        assert diff.size() == 4 : "Expected four diff parts but found " + diff.size();
        assert diff.get(0).kind() == TextDiff.Kind.UNCHANGED && diff.get(0).text().equals(prefix)
                : "Expected the text before the emoji to be unchanged.";
        assert diff.get(1).kind() == TextDiff.Kind.REMOVED && diff.get(1).text().equals(before)
                : "Expected the entire old emoji to be marked as removed.";
        assert diff.get(2).kind() == TextDiff.Kind.ADDED && diff.get(2).text().equals(after)
                : "Expected the entire new emoji to be marked as added.";
        assert diff.get(3).kind() == TextDiff.Kind.UNCHANGED && diff.get(3).text().equals(suffix)
                : "Expected the text after the emoji to be unchanged.";
    }

    private static void assertReconstructs(String before, String after) {
        StringBuilder reconstructedBefore = new StringBuilder();
        StringBuilder reconstructedAfter = new StringBuilder();
        for (TextDiff.Part part : TextDiff.between(before, after)) {
            if (part.kind() != TextDiff.Kind.ADDED) {
                reconstructedBefore.append(part.text());
            }
            if (part.kind() != TextDiff.Kind.REMOVED) {
                reconstructedAfter.append(part.text());
            }
        }
        assert reconstructedBefore.toString().equals(before);
        assert reconstructedAfter.toString().equals(after);
    }

    private static PhotoEdit photo(byte[] bytes) {
        return PhotoEdit.replace(new ByteArrayInputStream(bytes));
    }

    private static Journal journal(Path directory, Instant date) throws IOException {
        return new Journal(directory, Clock.fixed(date, ZoneOffset.UTC));
    }

    private static void run(String name, CheckedAction action) throws IOException {
        try {
            action.run();
        } catch (AssertionError | IOException failure) {
            throw new AssertionError(name, failure);
        }
        passed++;
        System.out.println("OK  " + name);
    }

    static void expect(Class<? extends Exception> type, CheckedAction action) throws IOException {
        try {
            action.run();
        } catch (IOException | RuntimeException actual) {
            if (!type.isInstance(actual)) {
                throw actual;
            }
            return;
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }

    private static void withJournal(PathAction action) throws IOException {
        Path directory = Files.createTempDirectory("thenfold-test-");
        try {
            action.run(directory);
        } finally {
            List<Path> paths;
            try (Stream<Path> files = Files.walk(directory)) {
                paths = files.sorted(Comparator.reverseOrder()).collect(Collectors.toList());
            }
            for (Path path : paths) {
                Files.delete(path);
            }
        }
    }

    interface CheckedAction {
        void run() throws IOException;
    }

    private interface PathAction {
        void run(Path path) throws IOException;
    }
}
