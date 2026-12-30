package de.thenfold.core;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.UTFDataFormatException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.zone.ZoneOffsetTransition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;

public final class Journal {
    private static final int REVISION_MAGIC = 0x54464c44;
    private static final int ATTACHED_REVISION_MAGIC = 0x54465632; // TFV2
    private static final int REVISIT_MAGIC = 0x54465256;
    static final String REVISIT_EXTENSION = ".revisit";
    static final Pattern PHOTO_KEY = Pattern.compile("[0-9a-f]{64}");
    private static final Object WRITE_LOCK = new Object();

    private final Path directory;
    private final Path entries;
    private final Path photos;
    private final Path attachments;
    private final Path lockFile;
    private final Clock clock;

    public Journal(Path directory, Clock clock) throws IOException {
        this.directory = directory;
        this.clock = Objects.requireNonNull(clock);
        this.entries = Files.createDirectories(directory.resolve("entries"));
        this.photos = Files.createDirectories(directory.resolve("photos"));
        this.attachments = Files.createDirectories(directory.resolve("attachments"));
        this.lockFile = directory.resolve("write.lock");
    }

    public List<Revision> latestEntries() throws IOException {
        return latestEntries(null);
    }

    /** Returns the latest visible revision of each entry. The cutoff is inclusive. Use null for the present. */
    public List<Revision> latestEntries(Instant asOf) throws IOException {
        return latestEntriesMatching(through(asOf));
    }

    /** Returns the latest visible revision of each entry through a local date. Use a null date for the present. */
    public List<Revision> latestEntries(LocalDate date, ZoneId zone) throws IOException {
        return latestEntriesMatching(through(date, zone));
    }

    private List<Revision> latestEntriesMatching(Predicate<Instant> visible) throws IOException {
        List<Revision> latest = new ArrayList<>();
        forEachEntry((id, folder) -> {
            Revision revision = latestReadable(id, folder, numbers(folder, visible));
            if (revision != null) {
                latest.add(revision);
            }
        });
        latest.sort(Revision.NEWEST_FIRST);
        return Collections.unmodifiableList(latest);
    }

    private void forEachEntry(EntryReader reader) throws IOException {
        try (DirectoryStream<Path> folders = Files.newDirectoryStream(entries, Files::isDirectory)) {
            for (Path folder : folders) {
                UUID id;
                try {
                    id = UUID.fromString(folder.getFileName().toString());
                } catch (IllegalArgumentException unknownFolder) {
                    continue;
                }
                reader.read(id, folder);
            }
        }
    }

    /** Compares each save with its predecessor, including both local calendar dates. */
    public ChronicleDiff chronicleDiff(LocalDate from, LocalDate to, ZoneId zone) throws IOException {
        Objects.requireNonNull(zone);
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("The start date must be on or before the end date.");
        }
        Predicate<Instant> visible = through(to, zone);
        Predicate<Instant> fromStart = date -> !date.atZone(zone).toLocalDate().isBefore(from);
        Predicate<Instant> inRange = visible.and(fromStart);
        List<ChronicleDiff.Change> changes = new ArrayList<>();
        forEachEntry((id, folder) -> {
            List<Instant> dates = new ArrayList<>();
            List<Integer> versions = numbers(folder, visible, dates);
            if (versions.isEmpty()) {
                return;
            }
            // Only load the full text of versions in range and their immediate predecessors.
            Revision previous = null;
            for (int number : versions) {
                if (!fromStart.test(dates.get(number - 1))) {
                    previous = null;
                    continue;
                }
                if (previous == null && number > 1) {
                    previous = read(id, number - 1, folder);
                }
                Revision current = read(id, number, folder);
                changes.add(new ChronicleDiff.Change(dates.get(0), previous, current,
                        TextFileDiff.between(this, previous, current)));
                previous = current;
            }
            for (Revisit revisit : readRevisits(id, folder, inRange, versions)) {
                changes.add(new ChronicleDiff.Change(dates.get(0), revisit));
            }
        });
        return new ChronicleDiff(changes);
    }

    /** Picks a random eligible version, skipping the previous recap when there is another choice. */
    public Revision selectMemoryRecap(MemoryRecapSchedule.Versions versions, MemoryRecapSchedule.Source previous,
                                      Random random) throws IOException {
        return withWriteLock(() -> {
            MemoryRecapSchedule.Source selected = null;
            boolean previousIsEligible = false;
            int candidates = 0;
            try (DirectoryStream<Path> folders = Files.newDirectoryStream(entries, Files::isDirectory)) {
                for (Path folder : folders) {
                    String name = folder.getFileName().toString();
                    UUID id;
                    try {
                        id = UUID.fromString(name);
                    } catch (IllegalArgumentException unknownFolder) {
                        continue;
                    }
                    if (!name.equals(id.toString())) {
                        continue;
                    }
                    List<Integer> numbers = numbers(folder, null);
                    for (int i = 0; i < numbers.size(); i++) {
                        if (!versions.includes(i == numbers.size() - 1)) {
                            continue;
                        }
                        int number = numbers.get(i);
                        if (previous != null && previous.matches(id, number)) {
                            previousIsEligible = true;
                        } else if (random.nextInt(++candidates) == 0) {
                            // Sample from the version numbers without loading every entry's text or photos.
                            selected = new MemoryRecapSchedule.Source(id, number);
                        }
                    }
                }
            }
            if (selected == null && previousIsEligible) {
                selected = previous;
            }
            return selected == null ? null : memoryRecapVersion(selected);
        });
    }

    public Revision memoryRecapVersion(MemoryRecapSchedule.Source source) throws IOException {
        return read(source.entryId(), source.version(), entries.resolve(source.entryId().toString()));
    }

    public List<Revision> history(UUID entryId) throws IOException {
        return history(entryId, null);
    }

    /** Returns the entry's revisions through the inclusive cutoff. Use null for the complete history. */
    public List<Revision> history(UUID entryId, Instant asOf) throws IOException {
        return historyMatching(entryId, through(asOf));
    }

    /** Returns the entry's revisions through a local date. Use a null date for the complete history. */
    public List<Revision> history(UUID entryId, LocalDate date, ZoneId zone) throws IOException {
        return historyMatching(entryId, through(date, zone));
    }

    private List<Revision> historyMatching(UUID entryId, Predicate<Instant> visible) throws IOException {
        Path folder = entries.resolve(entryId.toString());
        List<Integer> versions = numbers(folder, visible);
        Revision latest = latestReadable(entryId, folder, versions);
        if (latest == null) {
            return Collections.emptyList();
        }
        List<Revision> history = new ArrayList<>();
        for (int number : versions) {
            if (number == latest.number()) {
                break;
            }
            history.add(read(entryId, number, folder));
        }
        history.add(latest);
        return Collections.unmodifiableList(history);
    }

    public List<Revisit> revisits(UUID entryId) throws IOException {
        return revisits(entryId, null);
    }

    /** Returns reflections recorded by the cutoff on versions visible then. Use null for all reflections. */
    public List<Revisit> revisits(UUID entryId, Instant asOf) throws IOException {
        return revisitsMatching(entryId, through(asOf));
    }

    /** Returns reflections recorded through a local date on visible versions. Use a null date for all reflections. */
    public List<Revisit> revisits(UUID entryId, LocalDate date, ZoneId zone) throws IOException {
        return revisitsMatching(entryId, through(date, zone));
    }

    private List<Revisit> revisitsMatching(UUID entryId, Predicate<Instant> visible) throws IOException {
        return readRevisits(entryId, entries.resolve(entryId.toString()), visible, null);
    }

    private static List<Revisit> readRevisits(UUID entryId, Path entry, Predicate<Instant> visible,
                                               List<Integer> visibleVersions) throws IOException {
        Path folder = entry.resolve("revisits");
        if (Files.notExists(folder)) {
            return Collections.emptyList();
        }

        if (visible != null && visibleVersions == null) {
            visibleVersions = numbers(entry, visible);
        }
        if (visibleVersions != null && visibleVersions.isEmpty()) {
            return Collections.emptyList();
        }

        // Historical views skip damaged reflections. Keep the current journal readable even with malformed text.
        CharsetDecoder decoder = visible == null ? null : StandardCharsets.UTF_8.newDecoder();
        List<Revisit> revisits = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*" + REVISIT_EXTENSION)) {
            for (Path file : files) {
                Revisit revisit;
                try {
                    revisit = readRevisit(entryId, revisitId(file), JournalRecord.read(file, visible != null), decoder);
                } catch (EOFException | CharacterCodingException | InvalidRecordException invalid) {
                    if (visible == null) {
                        throw invalid;
                    }
                    continue;
                }
                if (visible == null || (visible.test(revisit.recordedAt())
                        && Collections.binarySearch(visibleVersions, revisit.revisionNumber()) >= 0
                        && hasStoredText(revisit.text()))) {
                    revisits.add(revisit);
                }
            }
        }
        revisits.sort(Revisit.NEWEST_FIRST);
        return Collections.unmodifiableList(revisits);
    }

    static UUID revisitId(Path file) throws InvalidRecordException {
        String name = file.getFileName().toString();
        try {
            UUID id = UUID.fromString(name.substring(0, name.length() - REVISIT_EXTENSION.length()));
            if (name.equals(id + REVISIT_EXTENSION)) {
                return id;
            }
        } catch (IllegalArgumentException malformed) {
            // Reject malformed and noncanonical names alike.
        }
        throw new InvalidRecordException("Invalid revisit name: " + name);
    }

    private static Predicate<Instant> through(Instant asOf) {
        return asOf == null ? null : recordedAt -> !recordedAt.isAfter(asOf);
    }

    private static Predicate<Instant> through(LocalDate date, ZoneId zone) {
        // A rollback across midnight can put part of the next date before the selected day's final midnight.
        return date == null ? null : recordedAt -> !recordedAt.atZone(zone).toLocalDate().isAfter(date);
    }

    /** Returns the inclusive cutoff for a whole calendar day in the given time zone. */
    public static Instant endOfDay(LocalDate date, ZoneId zone) {
        LocalDate nextDay = date.plusDays(1);
        ZonedDateTime start = nextDay.atStartOfDay(zone);
        ZoneOffsetTransition transition = zone.getRules().getTransition(nextDay.atStartOfDay());
        if (transition != null && transition.isOverlap()
                && transition.getDateTimeAfter().toLocalDate().isBefore(nextDay)) {
            // The clock returned to the selected day after the first midnight.
            start = start.withLaterOffsetAtOverlap();
        }
        return start.toInstant().minusNanos(1);
    }

    public Path photoPath(Revision revision) {
        return revision.hasPhoto() ? photos.resolve(revision.photoKey()) : null;
    }

    /** Loads and verifies the selected version's TXT file, or returns null if none was attached. */
    public TextFile readTextFile(Revision revision) throws IOException {
        return revision.attachment() == null ? null : TextFile.load(attachments, revision.attachment());
    }

    /** Checks the journal before the user chooses a destination for a full or repaired backup. */
    public HistoryReport inspectExport() throws IOException {
        return withWriteLock(() -> HistoryRecords.inspect(directory).exportReport());
    }

    /** Writes the complete history only after checking all dependencies. The caller owns the stream. */
    public HistoryReport exportHistory(OutputStream destination) throws IOException {
        return exportHistory(destination, null);
    }

    /** A null password selects the original ZIP format. The caller owns and clears the password. */
    public HistoryReport exportHistory(OutputStream destination, char[] password) throws IOException {
        return writeHistory(destination, null, false, password);
    }

    /** Saves the verified part of the reviewed journal without changing any local records. */
    public HistoryReport repairExport(String fingerprint, OutputStream destination) throws IOException {
        return repairExport(fingerprint, destination, null);
    }

    public HistoryReport repairExport(String fingerprint, OutputStream destination, char[] password) throws IOException {
        return writeHistory(destination, fingerprint, true, password);
    }

    private HistoryReport writeHistory(OutputStream destination, String fingerprint, boolean repair,
                                       char[] password) throws IOException {
        return withWriteLock(() -> {
            HistoryRecords records = HistoryRecords.inspect(directory);
            HistoryReport report = records.exportReport();
            if (repair) {
                requireRepairable(report, fingerprint);
            } else {
                requireComplete(report);
            }
            HistoryBackup.write(records, destination, password);
            return report;
        });
    }

    /** Checks a private copy without merging anything. The caller owns the stream. */
    public HistoryReport inspectHistory(InputStream source) throws IOException {
        return inspectHistory(source, null);
    }

    public HistoryReport inspectHistory(InputStream source, char[] password) throws IOException {
        try (HistoryBackup backup = new HistoryBackup(directory)) {
            return backup.inspect(source, password);
        }
    }

    /** Adds missing records from a complete backup. A conflict aborts the import. */
    public HistoryReport importHistory(InputStream source) throws IOException {
        return importHistory(source, null);
    }

    public HistoryReport importHistory(InputStream source, char[] password) throws IOException {
        try (HistoryBackup backup = new HistoryBackup(directory)) {
            HistoryReport report = backup.inspect(source, password);
            requireComplete(report);
            withWriteLock(() -> {
                backup.mergeInto(directory);
                return null;
            });
            return report;
        }
    }

    /** Rechecks the selected backup and writes only its intact records to a new, separate stream. */
    public HistoryReport repairHistory(InputStream source, String fingerprint, OutputStream destination)
            throws IOException {
        return repairHistory(source, fingerprint, destination, null, null);
    }

    /** A plain ZIP may be repaired into an encrypted copy. Never silently remove encryption. */
    public HistoryReport repairHistory(InputStream source, String fingerprint, OutputStream destination,
                                       char[] sourcePassword, char[] copyPassword) throws IOException {
        if (sourcePassword != null && copyPassword == null) {
            throw new IllegalArgumentException("An encrypted backup requires an encrypted repair.");
        }
        try (HistoryBackup backup = new HistoryBackup(directory)) {
            HistoryReport report = backup.inspect(source, sourcePassword);
            requireRepairable(report, fingerprint);
            backup.writeRepairedCopy(destination, copyPassword);
            return report;
        }
    }

    private static void requireRepairable(HistoryReport report, String fingerprint) throws InvalidHistoryException {
        if (!report.canRepair() || !report.fingerprint().equals(fingerprint)) {
            throw new InvalidHistoryException(report);
        }
    }

    private static void requireComplete(HistoryReport report) throws InvalidHistoryException {
        if (report.status() != HistoryReport.Status.COMPLETE) {
            throw new InvalidHistoryException(report);
        }
    }

    public static boolean hasText(String text) {
        return text.codePoints().anyMatch(Journal::isNonWhitespace);
    }

    static boolean hasStoredText(String text) {
        return text.codePoints().anyMatch(Journal::isStoredTextCharacter);
    }

    private static boolean isStoredTextCharacter(int codePoint) {
        // Early releases allowed NEXT LINE on its own and used the same text check for reflections.
        return codePoint == '\u0085' || isNonWhitespace(codePoint);
    }

    private static boolean hasStoredText(InputStream input) throws IOException {
        // Stop at the first character that counts as text when scanning historical versions.
        InputStreamReader reader = new InputStreamReader(input, StandardCharsets.UTF_8);
        int character;
        while ((character = reader.read()) != -1) {
            if (isStoredTextCharacter(character)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks for content beyond whitespace, ISO control characters, soft hyphens,
     * zero-width spaces, joiners, bidi controls, emoji tags, and variation selectors.
     */
    public static boolean hasRevisitText(String text) {
        return text.codePoints().anyMatch(codePoint -> isNonWhitespace(codePoint)
                && !Character.isISOControl(codePoint)
                && codePoint != '\u00AD' && codePoint != '\u034F'
                && !(codePoint >= '\u200B' && codePoint <= '\u200D')
                && codePoint != '\u2060' && codePoint != '\uFEFF' && !isBidiControl(codePoint)
                && !(codePoint >= 0xE0020 && codePoint <= 0xE007F)
                && !UnicodeCharacters.isVariationSelector(codePoint));
    }

    private static boolean isNonWhitespace(int codePoint) {
        // Java's whitespace checks omit the Unicode NEXT LINE character.
        return codePoint != '\u0085' && !Character.isWhitespace(codePoint) && !Character.isSpaceChar(codePoint);
    }

    static boolean isBidiControl(int codePoint) {
        return codePoint == '\u061C' || codePoint == '\u200E' || codePoint == '\u200F'
                || (codePoint >= '\u202A' && codePoint <= '\u202E')
                || (codePoint >= '\u2066' && codePoint <= '\u2069');
    }

    /** Saves against the caller's known revision, keeping any existing attachment. */
    public Revision save(UUID entryId, int baseNumber, String text, PhotoEdit edit) throws IOException {
        return save(entryId, baseNumber, text, edit, AttachmentEdit.KEEP);
    }

    /** Saves against the caller's known revision, using zero for a new entry. */
    public Revision save(UUID entryId, int baseNumber, String text, PhotoEdit edit,
                         AttachmentEdit attachmentEdit) throws IOException {
        Objects.requireNonNull(text);
        Objects.requireNonNull(edit);
        Objects.requireNonNull(attachmentEdit);
        Path folder = entries.resolve(entryId.toString());
        return withWriteLock(() -> {
            // Saving from a display fallback could overwrite a damaged version.
            List<Integer> versions = listRevisionNumbers(folder, false);
            Revision base = versions.isEmpty() ? null : read(entryId, versions.get(versions.size() - 1), folder);
            int currentNumber = base == null ? 0 : base.number();
            if (baseNumber != currentNumber) {
                throw new ConflictException();
            }

            Attachment attachment = attachmentEdit.applyTo(base);
            TextFile file = attachmentEdit.replacement();
            if (attachment != null && file == null) {
                // Never carry a missing or corrupted attachment forward into another version.
                readTextFile(base);
            }
            String photoKey = edit.keep && base != null ? base.photoKey() : null;
            if (edit.replacement != null) {
                photoKey = storeFile(photos, edit.replacement, "");
            }
            if (file != null) {
                storeFile(attachments, file.input(), TextFile.SUFFIX);
            }
            if (photoKey == null && attachment == null && !hasText(text)) {
                throw new IllegalArgumentException("An entry needs text, a photo or an attachment.");
            }
            if (base != null && text.equals(base.text()) && Objects.equals(photoKey, base.photoKey())
                    && Objects.equals(attachment, base.attachment())) {
                return base;
            }

            Revision revision = new Revision(entryId, Math.addExact(currentNumber, 1),
                    Instant.ofEpochMilli(clock.millis()), text, photoKey, attachment);
            writeRevision(Files.createDirectories(folder), revision);
            return revision;
        });
    }

    /** Saves a reflection on an existing revision. Reuse the ID to retry the same save. */
    public Revisit saveRevisit(UUID entryId, int revisionNumber, UUID revisitId, String text) throws IOException {
        Objects.requireNonNull(revisitId);
        if (revisionNumber <= 0 || !hasRevisitText(text)) {
            throw new IllegalArgumentException("A revisit needs a saved version and some text.");
        }
        // String.getBytes would silently replace unpaired surrogates and change the saved text.
        if (text.codePoints().anyMatch(codePoint -> Character.getType(codePoint) == Character.SURROGATE)) {
            throw new IllegalArgumentException("A reflection cannot contain unpaired surrogates.");
        }
        Path entry = entries.resolve(entryId.toString());
        return withWriteLock(() -> {
            read(entryId, revisionNumber, entry);
            Path folder = Files.createDirectories(entry.resolve("revisits"));
            Path file = folder.resolve(revisitId + REVISIT_EXTENSION);
            if (!Files.notExists(file)) {
                // Replacing malformed bytes with U+FFFD could falsely confirm a retry.
                Revisit saved = readRevisit(entryId, revisitId, JournalRecord.read(file, true),
                        StandardCharsets.UTF_8.newDecoder());
                if (saved.revisionNumber() != revisionNumber || !saved.text().equals(text)) {
                    throw new IOException("The revisit ID is already in use.");
                }
                return saved;
            }

            Revisit revisit = new Revisit(revisitId, entryId, revisionNumber,
                    Instant.ofEpochMilli(clock.millis()), text);
            JournalRecord.write(file, output -> {
                output.writeInt(REVISIT_MAGIC);
                output.writeInt(revisit.revisionNumber());
                output.writeLong(revisit.recordedAt().toEpochMilli());
                output.write(revisit.text().getBytes(StandardCharsets.UTF_8));
            });
            return revisit;
        });
    }

    private <T> T withWriteLock(WriteOperation<T> operation) throws IOException {
        synchronized (WRITE_LOCK) {
            try (FileChannel lockChannel = FileChannel.open(lockFile,
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
                // Closing this dedicated channel releases the lock even if the operation fails.
                lockChannel.lock();
                return operation.run();
            }
        }
    }

    private static Revision latestReadable(UUID id, Path folder, List<Integer> versions) throws IOException {
        for (int index = versions.size() - 1; index >= 0; index--) {
            try {
                return read(id, versions.get(index), folder);
            } catch (EOFException | UTFDataFormatException | CharacterCodingException | InvalidRecordException damaged) {
                // Skip unreadable trailing records in the chronicle and when opening the same entry.
            }
        }
        return null;
    }

    private static List<Integer> numbers(Path folder, Predicate<Instant> visible) throws IOException {
        return numbers(folder, visible, null);
    }

    private static List<Integer> numbers(Path folder, Predicate<Instant> visible, List<Instant> dates)
            throws IOException {
        List<Integer> numbers = listRevisionNumbers(folder, visible != null);
        if (visible == null) {
            return numbers;
        }
        // Every earlier revision must be present and visible, even if the device clock went backward.
        for (int index = 0; index < numbers.size(); index++) {
            int number = numbers.get(index);
            if (number != index + 1) {
                return numbers.subList(0, index);
            }
            Path file = folder.resolve(number + ".rev");
            try (DataInputStream input = new DataInputStream(new BufferedInputStream(Files.newInputStream(file)))) {
                JournalRecord.readHeader(input);
                boolean attached = readRevisionSignature(input);
                Instant date = Instant.ofEpochMilli(input.readLong());
                if (!visible.test(date)) {
                    return numbers.subList(0, index);
                }
                int photoKeyLength = input.readUnsignedShort();
                if (photoKeyLength > 0) {
                    String photoKey = readText(input, photoKeyLength, null);
                    if (!PHOTO_KEY.matcher(photoKey).matches()) {
                        return numbers.subList(0, index);
                    }
                }
                if (attached) {
                    Attachment.read(input);
                } else if (photoKeyLength == 0 && !hasStoredText(input)) {
                    return numbers.subList(0, index);
                }
                if (dates != null) {
                    dates.add(date);
                }
            } catch (EOFException | CharacterCodingException | InvalidRecordException invalidHeader) {
                // Treat a damaged revision header like a missing revision.
                return numbers.subList(0, index);
            }
        }
        return numbers;
    }

    private static List<Integer> listRevisionNumbers(Path folder, boolean skipInvalidNames) throws IOException {
        List<Integer> numbers = new ArrayList<>();
        if (Files.notExists(folder)) {
            return numbers;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.rev")) {
            for (Path file : files) {
                try {
                    numbers.add(revisionNumber(file));
                } catch (InvalidRecordException invalid) {
                    if (!skipInvalidNames) {
                        throw invalid;
                    }
                    // Historical views stop at the first gap in the correctly named versions.
                }
            }
        }
        Collections.sort(numbers);
        return numbers;
    }

    static int revisionNumber(Path file) throws InvalidRecordException {
        String name = file.getFileName().toString();
        try {
            int number = Integer.parseInt(name.substring(0, name.length() - 4));
            if (number > 0 && name.equals(number + ".rev")) {
                return number;
            }
        } catch (NumberFormatException malformed) {
            // Reject malformed and noncanonical names alike.
        }
        throw new InvalidRecordException("Invalid revision name: " + name);
    }

    private static Revision read(UUID id, int number, Path folder) throws IOException {
        return read(id, number, JournalRecord.read(folder.resolve(number + ".rev"), false), null);
    }

    static Revision read(UUID id, int number, JournalRecord record, CharsetDecoder strictDecoder) throws IOException {
        try (DataInputStream input = record.input()) {
            boolean attached = readRevisionSignature(input);
            Instant date = Instant.ofEpochMilli(input.readLong());
            // Photo keys are ASCII. For backups, reject overlong encodings that readUTF accepts.
            String photo = strictDecoder == null ? input.readUTF()
                    : readText(input, input.readUnsignedShort(), strictDecoder);
            if (!photo.isEmpty() && !PHOTO_KEY.matcher(photo).matches()) {
                throw new InvalidRecordException("Invalid photo key.");
            }
            Attachment attachment = attached ? Attachment.read(input) : null;
            return new Revision(id, number, date, readText(input, input.available(), strictDecoder),
                    photo.isEmpty() ? null : photo, attachment);
        }
    }

    private static boolean readRevisionSignature(DataInputStream input) throws IOException {
        int magic = input.readInt();
        if (magic != REVISION_MAGIC && magic != ATTACHED_REVISION_MAGIC) {
            throw new InvalidRevisionSignatureException();
        }
        return magic == ATTACHED_REVISION_MAGIC;
    }

    static Revisit readRevisit(UUID entryId, UUID revisitId, JournalRecord record, CharsetDecoder strictDecoder)
            throws IOException {
        try (DataInputStream input = record.input()) {
            int magic = input.readInt();
            int number = input.readInt();
            if (magic != REVISIT_MAGIC || number <= 0) {
                throw new InvalidRevisitHeaderException();
            }
            Instant date = Instant.ofEpochMilli(input.readLong());
            return new Revisit(revisitId, entryId, number, date, readText(input, input.available(), strictDecoder));
        }
    }

    private static String readText(DataInputStream input, int length, CharsetDecoder strictDecoder) throws IOException {
        byte[] text = new byte[length];
        input.readFully(text);
        return strictDecoder == null ? new String(text, StandardCharsets.UTF_8)
                : strictDecoder.decode(ByteBuffer.wrap(text)).toString();
    }

    private static void writeRevision(Path folder, Revision revision) throws IOException {
        JournalRecord.write(folder.resolve(revision.number() + ".rev"), output -> {
            // Keep the original format for versions without an attachment, including removals.
            output.writeInt(revision.attachment() == null ? REVISION_MAGIC : ATTACHED_REVISION_MAGIC);
            output.writeLong(revision.recordedAt().toEpochMilli());
            output.writeUTF(revision.hasPhoto() ? revision.photoKey() : "");
            if (revision.attachment() != null) {
                revision.attachment().write(output);
            }
            output.write(revision.text().getBytes(StandardCharsets.UTF_8));
        });
    }

    private String storeFile(Path folder, InputStream input, String suffix) throws IOException {
        MessageDigest digest = Sha256.newDigest();
        Path pending = Files.createTempFile(folder, "file-", ".pending");
        try {
            try (FileOutputStream output = new FileOutputStream(pending.toFile())) {
                // The caller owns the source stream.
                DigestInputStream source = new DigestInputStream(input, digest);
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = source.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                }
                output.getFD().sync();
            }
            if (folder.equals(photos) && Files.size(pending) == 0) {
                throw new IOException("The photo is empty.");
            }
            String key = Sha256.hex(digest);
            Path file = folder.resolve(key + suffix);
            if (Files.notExists(file) || !key.equals(Sha256.of(file))) {
                Files.move(pending, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            return key;
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private interface WriteOperation<T> {
        T run() throws IOException;
    }

    private interface EntryReader {
        void read(UUID id, Path folder) throws IOException;
    }

    static class InvalidRecordException extends IOException {
        private static final long serialVersionUID = 3823468450941721866L;

        InvalidRecordException(String message) {
            super(message);
        }
    }

    private static final class InvalidRevisionSignatureException extends InvalidRecordException {
        private static final long serialVersionUID = -7651606071145120567L;

        private InvalidRevisionSignatureException() {
            super("Invalid revision format.");
        }
    }

    private static final class InvalidRevisitHeaderException extends InvalidRecordException {
        private static final long serialVersionUID = -6400451607159124359L;

        private InvalidRevisitHeaderException() {
            super("Invalid revisit format.");
        }
    }

    public static final class ConflictException extends IOException {
        private static final long serialVersionUID = 4489248958235784197L;

        private ConflictException() {
            super("The entry was changed after this revision.");
        }
    }

    public static final class BackupPasswordException extends IOException {
        private static final long serialVersionUID = 1L;

        BackupPasswordException() {
            super("A backup password is required, the password is incorrect or the backup is damaged.");
        }
    }

    public static final class InvalidHistoryException extends IOException {
        private static final long serialVersionUID = -339612963588917602L;

        private final HistoryReport report;

        private InvalidHistoryException(HistoryReport report) {
            super("The history did not pass validation.");
            this.report = report;
        }

        public HistoryReport report() {
            return report;
        }
    }

    public static final class HistoryConflictException extends IOException {
        private static final long serialVersionUID = -7339481308272336205L;

        HistoryConflictException() {
            super("The backup and the journal contain different data for the same record.");
        }
    }
}
