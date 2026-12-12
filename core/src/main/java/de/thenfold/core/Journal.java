package de.thenfold.core;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.zone.ZoneOffsetTransition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;

public final class Journal {
    private static final int REVISION_MAGIC = 0x54464c44;
    private static final int REVISIT_MAGIC = 0x54465256;
    private static final String REVISIT_EXTENSION = ".revisit";
    private static final Pattern PHOTO_KEY = Pattern.compile("[0-9a-f]{64}");
    private static final Object WRITE_LOCK = new Object();

    private final Path directory;
    private final Path entries;
    private final Path photos;
    private final Path lockFile;
    private final Clock clock;

    public Journal(Path directory, Clock clock) throws IOException {
        this.directory = directory;
        this.clock = Objects.requireNonNull(clock);
        this.entries = Files.createDirectories(directory.resolve("entries"));
        this.photos = Files.createDirectories(directory.resolve("photos"));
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
        try (DirectoryStream<Path> folders = Files.newDirectoryStream(entries, Files::isDirectory)) {
            for (Path folder : folders) {
                UUID id;
                try {
                    id = UUID.fromString(folder.getFileName().toString());
                } catch (IllegalArgumentException unknownFolder) {
                    continue;
                }
                Revision revision = latest(id, folder, visible);
                if (revision != null) {
                    latest.add(revision);
                }
            }
        }
        latest.sort(Revision.NEWEST_FIRST);
        return Collections.unmodifiableList(latest);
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
                    List<Integer> numbers = numbers(folder);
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
        List<Revision> history = new ArrayList<>();
        for (int number : numbers(folder, visible)) {
            history.add(read(entryId, number, folder));
        }
        return Collections.unmodifiableList(history);
    }

    public List<Revisit> revisits(UUID entryId) throws IOException {
        return revisits(entryId, null);
    }

    /** Returns reflections recorded by the cutoff on versions visible then. Use null for all reflections. */
    public List<Revisit> revisits(UUID entryId, Instant asOf) throws IOException {
        return revisitsMatching(entryId, through(asOf), null);
    }

    /** Returns reflections recorded through a local date on visible versions. Use a null date for all reflections. */
    public List<Revisit> revisits(UUID entryId, LocalDate date, ZoneId zone) throws IOException {
        return revisitsMatching(entryId, through(date, zone), null);
    }

    private List<Revisit> revisitsMatching(UUID entryId, Predicate<Instant> visible, CharsetDecoder strictDecoder)
            throws IOException {
        Path entry = entries.resolve(entryId.toString());
        Path folder = entry.resolve("revisits");
        if (Files.notExists(folder)) {
            return Collections.emptyList();
        }

        List<Integer> visibleVersions = visible == null ? null : numbers(entry, visible);
        if (visibleVersions != null && visibleVersions.isEmpty()) {
            return Collections.emptyList();
        }

        List<Revisit> revisits = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*" + REVISIT_EXTENSION)) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                UUID revisitId;
                try {
                    revisitId = UUID.fromString(name.substring(0, name.length() - REVISIT_EXTENSION.length()));
                    if (!name.equals(revisitId + REVISIT_EXTENSION)) {
                        throw new IllegalArgumentException(name);
                    }
                } catch (IllegalArgumentException invalid) {
                    if (visible == null) {
                        throw new IOException("Invalid revisit name: " + name, invalid);
                    }
                    continue;
                }
                Revisit revisit;
                try {
                    revisit = readRevisit(entryId, revisitId, file, strictDecoder);
                } catch (EOFException | InvalidRevisitHeaderException invalidHeader) {
                    if (visible == null) {
                        throw invalidHeader;
                    }
                    // A damaged header makes the reflection's version or timestamp unreliable.
                    continue;
                }
                if (visible == null || (visible.test(revisit.recordedAt())
                        && Collections.binarySearch(visibleVersions, revisit.revisionNumber()) >= 0)) {
                    revisits.add(revisit);
                }
            }
        }
        revisits.sort(Revisit.NEWEST_FIRST);
        return Collections.unmodifiableList(revisits);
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

    /** Writes all saved revisions, revisits, and their photos. The caller owns the stream. */
    public void exportHistory(OutputStream destination) throws IOException {
        withWriteLock(() -> {
            HistoryBackup.write(directory, backupFiles(), destination);
            return null;
        });
    }

    /** Adds missing records from a backup. A conflicting record aborts the import. The caller owns the stream. */
    public void importHistory(InputStream source) throws IOException {
        try (HistoryBackup backup = new HistoryBackup(directory)) {
            int archivedFiles = backup.unpack(source);
            List<String> files = new Journal(backup.directory, clock).backupFiles();
            if (files.size() != archivedFiles) {
                throw new IOException("The backup contains unreferenced files.");
            }
            withWriteLock(() -> {
                backup.mergeInto(directory, files);
                return null;
            });
        }
    }

    private List<String> backupFiles() throws IOException {
        // Backups must reject malformed bytes even if the journal can display the text with replacements.
        CharsetDecoder strictDecoder = StandardCharsets.UTF_8.newDecoder();
        Set<String> photoKeys = new LinkedHashSet<>();
        List<String> records = new ArrayList<>();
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

                String prefix = "entries/" + name + "/";
                int lastNumber = 0;
                for (int number : numbers(folder)) {
                    if (number != ++lastNumber) {
                        throw new IOException("An entry is missing a revision.");
                    }
                    Revision revision = read(id, number, folder, strictDecoder);
                    if (revision.hasPhoto()) {
                        photoKeys.add(revision.photoKey());
                    } else if (!hasBackupText(revision.text())) {
                        throw new IOException("A revision has neither text nor a photo.");
                    }
                    records.add(prefix + number + ".rev");
                }
                for (Revisit revisit : revisitsMatching(id, null, strictDecoder)) {
                    if (revisit.revisionNumber() > lastNumber) {
                        throw new IOException("A revisit refers to a missing revision.");
                    }
                    if (!hasBackupText(revisit.text())) {
                        throw new IOException("A revisit has no text.");
                    }
                    records.add(prefix + "revisits/" + revisit.id() + REVISIT_EXTENSION);
                }
            }
        }

        // Install photos before any revision that uses them. Within each entry, install revisions before revisits.
        List<String> files = new ArrayList<>();
        for (String key : photoKeys) {
            verifyPhoto(key);
            files.add("photos/" + key);
        }
        files.addAll(records);
        return files;
    }

    private static boolean hasBackupText(String text) {
        // Early releases allowed NEXT LINE on its own and used the same text check for reflections.
        return hasText(text) || text.indexOf('\u0085') >= 0;
    }

    public static boolean hasText(String text) {
        return text.codePoints().anyMatch(Journal::isNonWhitespace);
    }

    /**
     * Checks for content beyond whitespace, soft hyphens, zero-width spaces, joiners,
     * bidi controls, and variation selectors.
     */
    public static boolean hasRevisitText(String text) {
        return text.codePoints().anyMatch(codePoint -> isNonWhitespace(codePoint)
                && codePoint != '\u00AD'
                && !(codePoint >= '\u200B' && codePoint <= '\u200D')
                && codePoint != '\u2060' && codePoint != '\uFEFF' && !isBidiControl(codePoint)
                && !UnicodeCharacters.isVariationSelector(codePoint));
    }

    private static boolean isNonWhitespace(int codePoint) {
        // Java's whitespace checks omit the Unicode NEXT LINE character.
        return codePoint != '\u0085' && !Character.isWhitespace(codePoint) && !Character.isSpaceChar(codePoint);
    }

    private static boolean isBidiControl(int codePoint) {
        return codePoint == '\u061C' || codePoint == '\u200E' || codePoint == '\u200F'
                || (codePoint >= '\u202A' && codePoint <= '\u202E')
                || (codePoint >= '\u2066' && codePoint <= '\u2069');
    }

    /** Saves against the caller's known revision, using zero for a new entry. */
    public Revision save(UUID entryId, int baseNumber, String text, PhotoEdit edit) throws IOException {
        Objects.requireNonNull(text);
        Objects.requireNonNull(edit);
        Path folder = entries.resolve(entryId.toString());
        return withWriteLock(() -> {
            Revision base = latest(entryId, folder, null);
            int currentNumber = base == null ? 0 : base.number();
            if (baseNumber != currentNumber) {
                throw new ConflictException();
            }

            String photoKey = edit.keep && base != null ? base.photoKey() : null;
            if (edit.replacement != null) {
                photoKey = storePhoto(edit.replacement);
            }
            if (photoKey == null && !hasText(text)) {
                throw new IllegalArgumentException("An entry needs text or a photo.");
            }
            if (base != null && text.equals(base.text()) && Objects.equals(photoKey, base.photoKey())) {
                return base;
            }

            Revision revision = new Revision(entryId, Math.addExact(currentNumber, 1),
                    Instant.ofEpochMilli(clock.millis()), text, photoKey);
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
        Path entry = entries.resolve(entryId.toString());
        return withWriteLock(() -> {
            read(entryId, revisionNumber, entry);
            Path folder = Files.createDirectories(entry.resolve("revisits"));
            Path file = folder.resolve(revisitId + REVISIT_EXTENSION);
            if (!Files.notExists(file)) {
                Revisit saved = readRevisit(entryId, revisitId, file, null);
                if (saved.revisionNumber() != revisionNumber || !saved.text().equals(text)) {
                    throw new IOException("The revisit ID is already in use.");
                }
                return saved;
            }

            Revisit revisit = new Revisit(revisitId, entryId, revisionNumber,
                    Instant.ofEpochMilli(clock.millis()), text);
            writeRecord(file, output -> {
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
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                 FileLock ignored = lockChannel.lock()) {
                return operation.run();
            }
        }
    }

    private static Revision latest(UUID id, Path folder, Predicate<Instant> visible) throws IOException {
        List<Integer> numbers = numbers(folder, visible);
        return numbers.isEmpty() ? null : read(id, numbers.get(numbers.size() - 1), folder);
    }

    private static List<Integer> numbers(Path folder, Predicate<Instant> visible) throws IOException {
        List<Integer> numbers = numbers(folder);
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
            try (DataInputStream input = new DataInputStream(Files.newInputStream(file))) {
                if (!visible.test(readRevisionDate(input))) {
                    return numbers.subList(0, index);
                }
                // Validate the photo reference without reading the entry text.
                int photoKeyLength = input.readUnsignedShort();
                if (photoKeyLength > 0) {
                    String photoKey = readText(input, photoKeyLength, null);
                    if (!PHOTO_KEY.matcher(photoKey).matches()) {
                        return numbers.subList(0, index);
                    }
                }
            } catch (EOFException | InvalidRevisionSignatureException invalidHeader) {
                // Treat a damaged revision header like a missing revision.
                return numbers.subList(0, index);
            }
        }
        return numbers;
    }

    private static List<Integer> numbers(Path folder) throws IOException {
        List<Integer> numbers = new ArrayList<>();
        if (Files.notExists(folder)) {
            return numbers;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.rev")) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                try {
                    int number = Integer.parseInt(name.substring(0, name.length() - 4));
                    if (number <= 0 || !name.equals(number + ".rev")) {
                        throw new NumberFormatException(name);
                    }
                    numbers.add(number);
                } catch (NumberFormatException invalid) {
                    throw new IOException("Invalid revision name: " + name, invalid);
                }
            }
        }
        Collections.sort(numbers);
        return numbers;
    }

    private static Revision read(UUID id, int number, Path folder) throws IOException {
        return read(id, number, folder, null);
    }

    private static Revision read(UUID id, int number, Path folder, CharsetDecoder strictDecoder) throws IOException {
        byte[] record = Files.readAllBytes(folder.resolve(number + ".rev"));
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(record))) {
            Instant date = readRevisionDate(input);
            // Photo keys are ASCII. For backups, reject overlong encodings that readUTF accepts.
            String photo = strictDecoder == null ? input.readUTF()
                    : readText(input, input.readUnsignedShort(), strictDecoder);
            if (!photo.isEmpty() && !PHOTO_KEY.matcher(photo).matches()) {
                throw new IOException("Invalid photo key.");
            }
            return new Revision(id, number, date, readText(input, input.available(), strictDecoder),
                    photo.isEmpty() ? null : photo);
        }
    }

    private static Instant readRevisionDate(DataInputStream input) throws IOException {
        if (input.readInt() != REVISION_MAGIC) {
            throw new InvalidRevisionSignatureException();
        }
        return Instant.ofEpochMilli(input.readLong());
    }

    private static Revisit readRevisit(UUID entryId, UUID revisitId, Path file, CharsetDecoder strictDecoder)
            throws IOException {
        byte[] record = Files.readAllBytes(file);
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(record))) {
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
        writeRecord(folder.resolve(revision.number() + ".rev"), output -> {
            output.writeInt(REVISION_MAGIC);
            output.writeLong(revision.recordedAt().toEpochMilli());
            output.writeUTF(revision.hasPhoto() ? revision.photoKey() : "");
            output.write(revision.text().getBytes(StandardCharsets.UTF_8));
        });
    }

    private static void writeRecord(Path file, RecordWriter writer) throws IOException {
        Path pending = Files.createTempFile(file.getParent(), "record-", ".pending");
        try {
            try (FileOutputStream stream = new FileOutputStream(pending.toFile());
                 DataOutputStream output = new DataOutputStream(new BufferedOutputStream(stream))) {
                writer.write(output);
                output.flush();
                stream.getFD().sync();
            }
            Files.move(pending, file, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private String storePhoto(InputStream input) throws IOException {
        MessageDigest digest = sha256();
        Path pending = Files.createTempFile(photos, "photo-", ".pending");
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
            if (Files.size(pending) == 0) {
                throw new IOException("The photo is empty.");
            }
            String key = photoKey(digest);
            Path photo = photos.resolve(key);
            if (Files.notExists(photo) || !key.equals(storedPhotoKey(photo))) {
                Files.move(pending, photo, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            }
            return key;
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private void verifyPhoto(String key) throws IOException {
        Path photo = photos.resolve(key);
        if (Files.size(photo) == 0) {
            throw new IOException("A photo is empty.");
        }
        if (!key.equals(storedPhotoKey(photo))) {
            throw new IOException("A photo does not match its stored key.");
        }
    }

    private static String storedPhotoKey(Path photo) throws IOException {
        MessageDigest digest = sha256();
        try (DigestInputStream input = new DigestInputStream(Files.newInputStream(photo), digest)) {
            byte[] buffer = new byte[64 * 1024];
            while (input.read(buffer) != -1) {
                // Reading the bytes updates the digest.
            }
        }
        return photoKey(digest);
    }

    private static String photoKey(MessageDigest digest) {
        StringBuilder key = new StringBuilder(64);
        for (byte value : digest.digest()) {
            key.append(Character.forDigit((value & 0xf0) >>> 4, 16));
            key.append(Character.forDigit(value & 0x0f, 16));
        }
        return key.toString();
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    private interface WriteOperation<T> {
        T run() throws IOException;
    }

    private interface RecordWriter {
        void write(DataOutputStream output) throws IOException;
    }

    private static final class InvalidRevisionSignatureException extends IOException {
        private InvalidRevisionSignatureException() {
            super("Invalid revision format.");
        }
    }

    private static final class InvalidRevisitHeaderException extends IOException {
        private InvalidRevisitHeaderException() {
            super("Invalid revisit format.");
        }
    }

    public static final class ConflictException extends IOException {
        private ConflictException() {
            super("The entry was changed after this revision.");
        }
    }

    public static final class HistoryConflictException extends IOException {
        HistoryConflictException() {
            super("The backup and the journal contain different data for the same record.");
        }
    }
}
