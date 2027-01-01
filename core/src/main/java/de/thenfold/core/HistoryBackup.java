package de.thenfold.core;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestInputStream;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

final class HistoryBackup implements AutoCloseable {
    private static final String MANIFEST = "thenfold-history";
    // Both versions of the empty manifest take eight bytes, stored or deflated.
    // The local and central directory headers each include its ASCII name.
    static final int MIN_ZIP_BYTES = ZipEntry.LOCHDR + ZipEntry.CENHDR + 2 * MANIFEST.length()
            + HistoryManifest.HEADER_BYTES + ZipEntry.ENDHDR;
    private static final String FINDER_METADATA = ".DS_Store";
    private static final String APPLEDOUBLE_DIRECTORY = "__MACOSX/";
    // Text decoding and the manifest's checksum index need several times their raw size on the heap.
    // Photos are streamed and do not share this limit.
    static final long MAX_IN_MEMORY_BYTES = Math.min(Integer.MAX_VALUE - 8L,
            Runtime.getRuntime().maxMemory() / 16);
    private static final Pattern CURRENT_DIRECTORY_COMPONENTS = Pattern.compile("(^|/)(?:\\./)+");
    private static final Pattern MANIFEST_PATH = Pattern.compile("(?:(?![A-Za-z]:|\\.{1,2}/)[^/\\\\]+/)?" + MANIFEST);
    private static final String UUID_NAME = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}";
    private static final String PHOTO_NAME = Journal.PHOTO_KEY.pattern();
    private static final String ATTACHMENT_NAME = Attachment.FILE_NAME.pattern();
    private static final Pattern RECORD_NAME = Pattern.compile(
            "entries/" + UUID_NAME + "/(?:([1-9][0-9]{0,9})\\.rev|revisits/" + UUID_NAME + "\\.revisit)"
                    + "|photos/" + PHOTO_NAME + "|attachments/" + ATTACHMENT_NAME);
    private static final String NAME_PART = "[A-Za-z0-9_-]+";
    private static final String RECORD_FILE = NAME_PART + "\\.(?i:rev|revisit)";
    private static final String ENTRY_RECORD_FOLDER = UUID_NAME + "/(?i:revisits/)?";
    private static final String MISPLACED_ENTRY_RECORD = ENTRY_RECORD_FOLDER + RECORD_FILE;
    private static final String ENTRY_DIRECTORY = "entries/(?:" + UUID_NAME + "/(?:revisits/)?)?";
    private static final Pattern RECORD_CANDIDATE = Pattern.compile(
            "(?i:entries)/(?:" + NAME_PART + "/(?i:revisits/){0,2})?" + RECORD_FILE
                    + "|(?i:photos/|attachments/|revisits/|entries/entries/|(?:photos|attachments)/entries/)?"
                    + MISPLACED_ENTRY_RECORD
                    + "|entries/" + ENTRY_RECORD_FOLDER + "(?i:entries/)?" + MISPLACED_ENTRY_RECORD
                    + "|(?i:photos)/(?:" + NAME_PART + "|" + RECORD_FILE + ")"
                    + "|(?i:attachments)/(?:" + NAME_PART + "\\.(?i:txt)|" + RECORD_FILE + ")"
                    // A cut-off .txt suffix is recognizable only after a complete content hash.
                    + "|attachments/[0-9a-f]{64}\\.(?:t|tx)?"
                    + "|(?:(?i:entries|photos|attachments)/|entries/" + ENTRY_RECORD_FOLDER + ")(?i:photos|attachments)/"
                    + "(?:" + PHOTO_NAME + "|" + ATTACHMENT_NAME + "|" + RECORD_FILE + ")"
                    + "|(?:" + ENTRY_DIRECTORY + "|photos/|attachments/)?(?:" + PHOTO_NAME + "|" + ATTACHMENT_NAME + ")"
                    + "|(?i:(?:(?:photos|attachments)/)?revisits/)?" + RECORD_FILE);
    private static final Pattern DIRECTORY_NAME = Pattern.compile(ENTRY_DIRECTORY + "|photos/|attachments/");

    private final Path directory;
    private HistoryRecords records;

    HistoryBackup(Path journalDirectory) throws IOException {
        directory = Files.createTempDirectory(journalDirectory, "history-import-");
    }

    static void write(HistoryRecords records, OutputStream destination, char[] password) throws IOException {
        if (password == null) {
            write(records, destination);
            return;
        }
        EncryptedBackup.Writer encrypted = new EncryptedBackup.Writer(destination, password);
        write(records, encrypted);
        encrypted.finish();
    }

    static void write(HistoryRecords records, OutputStream destination) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(destination) {
            @Override
            public void close() throws IOException {
                flush();
            }
        })) {
            zip.setLevel(Deflater.BEST_SPEED);
            List<String> files = records.files();
            HistoryManifest manifest = new HistoryManifest(files.size());
            for (String name : files) {
                zip.putNextEntry(new ZipEntry(name));
                MessageDigest digest = HistoryManifest.startChecksum(name);
                records.copyTo(name, new DigestOutputStream(zip, digest));
                zip.closeEntry();
                manifest.add(digest.digest());
            }
            // The manifest marks the end of a complete export.
            zip.putNextEntry(new ZipEntry(MANIFEST));
            manifest.write(new DataOutputStream(zip));
            zip.closeEntry();
        }
    }

    private static long remainingBytes(InputStream source) {
        // A provider's FileInputStream subclass may expose only part of its backing file.
        // Count that stream's bytes instead of using the length of the entire file.
        if (source.getClass() == FileInputStream.class) {
            try {
                FileChannel channel = ((FileInputStream) source).getChannel();
                long size = channel.size();
                if (size > 0) {
                    return size - channel.position();
                }
            } catch (IOException | UnsupportedOperationException unavailable) {
                // Some document providers return a pipe instead of a seekable file.
            }
        }
        return -1;
    }

    HistoryReport inspect(InputStream source, char[] password) throws IOException {
        long size = password == null ? remainingBytes(source) : -1;
        BufferedInputStream buffered = new BufferedInputStream(source);
        EncryptedBackup.Detection format = EncryptedBackup.detect(buffered);
        if (format == EncryptedBackup.Detection.ENCRYPTED && password == null) {
            if (!EncryptedBackup.hasRoomForFinalTag(buffered, size)) {
                return HistoryReport.unsafe();
            }
            throw new Journal.BackupPasswordException();
        }
        Path archive = directory.resolve("backup.zip");
        MessageDigest fingerprint = Sha256.newDigest();
        // Fingerprint the selected document, including its encryption header and tags. Finish
        // authentication before letting ZipFile examine even the first record.
        DigestInputStream input = new DigestInputStream(buffered, fingerprint);
        if (format == EncryptedBackup.Detection.ENCRYPTED) {
            try (OutputStream output = Files.newOutputStream(archive)) {
                EncryptedBackup.decrypt(input, output, password);
            }
        } else {
            if (password != null) {
                // The selected document may have changed since we asked for its password.
                throw new Journal.BackupPasswordException();
            }
            if (format == EncryptedBackup.Detection.TRUNCATED) {
                return HistoryReport.unsafe();
            }
            Files.copy(input, archive);
        }
        Files.createDirectory(directory.resolve("entries"));
        Files.createDirectory(directory.resolve("photos"));

        // ZipFile checks the central directory and can read the next record even if one is damaged.
        // Preserve unmarked name bytes for matching the optional outer folder in legacy ZIPs.
        try (ZipFile zip = new ZipFile(archive.toFile(), StandardCharsets.ISO_8859_1)) {
            ZipEntry header = zip.stream()
                    .filter(entry -> MANIFEST_PATH.matcher(relativeName(entry)).matches())
                    .findFirst().orElse(null);
            if (header == null || header.getSize() > MAX_IN_MEMORY_BYTES) {
                return HistoryReport.unsafe();
            }
            String path = relativeName(header);
            String root = path.substring(0, path.length() - MANIFEST.length());
            Map<String, ZipEntry> entries = new LinkedHashMap<>();
            int archived = index(zip, root, entries);
            HistoryManifest manifest;
            try (CheckedInputStream manifestInput = checkedInput(zip, header)) {
                manifest = HistoryManifest.read(manifestInput, header);
            }
            // Only path-bound checksums can verify the remaining records after a rename or addition.
            if (!manifest.hasChecksums() && (archived > manifest.count || archived != entries.size())) {
                return HistoryReport.unsafe();
            }
            byte[] buffer = new byte[32 * 1024];
            for (Map.Entry<String, ZipEntry> record : entries.entrySet()) {
                extract(zip, record.getKey(), record.getValue(), manifest, buffer);
            }
            records = HistoryRecords.inspect(directory);
            return records.importReport(manifest.count, archived, Sha256.hex(fingerprint));
        } catch (ZipException | EOFException | IllegalArgumentException invalid) {
            // An ambiguous layout, unsupported format or unreadable manifest has no safe repair path.
            return HistoryReport.unsafe();
        }
    }

    private static int index(ZipFile zip, String root, Map<String, ZipEntry> records) throws ZipException {
        NavigableSet<String> misnamedRecords = new TreeSet<>();
        Set<String> unknownDirectories = new HashSet<>();
        boolean foundManifest = false;
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            String name = relativeName(entry);
            if (isMacMetadata(entry, name, root)) {
                continue;
            }
            if (name.startsWith(root)) {
                name = name.substring(root.length());
            } else if (!name.isEmpty()) {
                throw new ZipException("A file is outside the history backup folder.");
            }
            if (MANIFEST.equals(name) && !foundManifest) {
                foundManifest = true;
                continue;
            }
            if (entry.isDirectory() && entry.getSize() == 0) {
                if (!isBackupDirectory(name)) {
                    unknownDirectories.add(name);
                }
                continue;
            }
            if (!isValidRecordName(name)) {
                // Count misnamed records without extracting them or guessing their original names.
                if (isRecordCandidate(name) && misnamedRecords.add(name)) {
                    continue;
                }
                throw new ZipException("Unexpected or duplicate file in the history backup.");
            }
            if (records.put(name, entry) != null) {
                throw new ZipException("Unexpected or duplicate file in the history backup.");
            }
            if (name.startsWith("entries/") && entry.getSize() > MAX_IN_MEMORY_BYTES) {
                throw new ZipException("A history record is too large to read safely.");
            }
        }
        // Repacked ZIPs can list a damaged entry folder before or after its files.
        // Only allow it if a skipped record actually has that directory prefix.
        for (String folder : unknownDirectories) {
            String first = misnamedRecords.ceiling(folder);
            if (first == null || !first.startsWith(folder)) {
                throw new ZipException("Unexpected directory in the history backup.");
            }
        }
        return records.size() + misnamedRecords.size();
    }

    static boolean isRecordCandidate(String name) {
        return RECORD_CANDIDATE.matcher(name).matches();
    }

    private static boolean isValidRecordName(String name) {
        Matcher record = RECORD_NAME.matcher(name);
        if (!record.matches()) {
            return false;
        }
        // A ten-digit version number can exceed the journal's integer range.
        String number = record.group(1);
        return number == null || Long.parseLong(number) <= Integer.MAX_VALUE;
    }

    private void extract(ZipFile zip, String name, ZipEntry entry, HistoryManifest manifest, byte[] buffer)
            throws IOException {
        if (name.startsWith("attachments/") && entry.getSize() > TextFile.MAX_BYTES) {
            // Count an oversized file as damaged without extracting it or losing unrelated entries.
            return;
        }
        Path file = directory.resolve(name);
        Files.createDirectories(file.getParent());
        MessageDigest digest = HistoryManifest.startChecksum(name);
        try (CheckedInputStream input = checkedInput(zip, entry);
             OutputStream output = Files.newOutputStream(file, StandardOpenOption.CREATE_NEW)) {
            long remaining = entry.getSize();
            int read;
            while ((read = input.read(buffer)) != -1) {
                remaining -= read;
                if (remaining < 0) {
                    break;
                }
                digest.update(buffer, 0, read);
                output.write(buffer, 0, read);
            }
            if (remaining == 0 && input.getChecksum().getValue() == entry.getCrc()
                    && manifest.accepts(digest.digest())) {
                return;
            }
        } catch (ZipException | EOFException damaged) {
            // A bad member is isolated. Other I/O errors, such as a full disk, must abort the check.
        }
        Files.deleteIfExists(file);
    }

    void writeRepairedCopy(OutputStream destination, char[] password) throws IOException {
        write(records, destination, password);
    }

    private static String relativeName(ZipEntry entry) {
        // ZIP tools can preserve current-directory components anywhere in a file path.
        return CURRENT_DIRECTORY_COMPONENTS.matcher(entry.getName()).replaceAll("$1");
    }

    private static boolean isBackupDirectory(String name) {
        return name.isEmpty() || DIRECTORY_NAME.matcher(name).matches();
    }

    private static boolean isMacMetadata(ZipEntry entry, String name, String root) {
        return isFinderMetadata(name, root) || (name.startsWith(APPLEDOUBLE_DIRECTORY)
                && isAppleDoubleMetadata(entry, name.substring(APPLEDOUBLE_DIRECTORY.length()), root));
    }

    private static boolean isAppleDoubleMetadata(ZipEntry entry, String name, String root) {
        if (entry.isDirectory()) {
            return entry.getSize() == 0 && (name.isEmpty()
                    || (name.startsWith(root) && isBackupDirectory(name.substring(root.length()))));
        }

        // AppleDouble files use the original path with a ._ prefix on the filename.
        int filenameStart = name.lastIndexOf('/') + 1;
        if (!name.startsWith("._", filenameStart)) {
            return false;
        }
        String original = name.substring(0, filenameStart) + name.substring(filenameStart + 2);
        if ((original + "/").equals(root) || isFinderMetadata(original, root)) {
            return true;
        }
        if (!original.startsWith(root)) {
            return false;
        }
        String relative = original.substring(root.length());
        return MANIFEST.equals(relative) || RECORD_NAME.matcher(relative).matches()
                || DIRECTORY_NAME.matcher(relative + "/").matches();
    }

    private static boolean isFinderMetadata(String name, String root) {
        if (FINDER_METADATA.equals(name)) {
            return true;
        }
        if (!name.endsWith("/" + FINDER_METADATA) || !name.startsWith(root)) {
            return false;
        }
        String folder = name.substring(root.length(), name.length() - FINDER_METADATA.length());
        return isBackupDirectory(folder);
    }

    private static CheckedInputStream checkedInput(ZipFile zip, ZipEntry entry) throws IOException {
        InputStream input = zip.getInputStream(entry);
        if (input == null) {
            throw new ZipException("A file in the history backup is missing.");
        }
        return new CheckedInputStream(input, new CRC32());
    }

    void mergeInto(Path journalDirectory) throws IOException {
        List<String> additions = new ArrayList<>();
        for (String name : records.files()) {
            Path target = journalDirectory.resolve(name);
            if (Files.notExists(target, LinkOption.NOFOLLOW_LINKS)) {
                additions.add(name);
            } else if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)
                    || !sameContent(name, target)) {
                throw new Journal.HistoryConflictException();
            }
        }

        List<Path> installed = new ArrayList<>(additions.size());
        try {
            for (String name : additions) {
                Path source = directory.resolve(name);
                Path target = journalDirectory.resolve(name);
                Files.createDirectories(target.getParent());
                if (name.startsWith("entries/")) {
                    JournalRecord.write(target, records.verifiedRecord(name, source)::copyTo);
                } else {
                    try (FileChannel content = FileChannel.open(source, StandardOpenOption.WRITE)) {
                        content.force(true);
                    }
                    Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
                }
                installed.add(target);
            }
        } catch (IOException | RuntimeException failure) {
            for (int i = installed.size() - 1; i >= 0; i--) {
                try {
                    Files.delete(installed.get(i));
                } catch (IOException | RuntimeException cleanup) {
                    failure.addSuppressed(cleanup);
                    // Keep the remaining records and the files they depend on together.
                    break;
                }
            }
            throw failure;
        }
    }

    private boolean sameContent(String name, Path second) throws IOException {
        if (name.startsWith("entries/")) {
            // An existing version or reflection may predate the local checksum header.
            try {
                records.verifiedRecord(name, second);
                return true;
            } catch (EOFException | Journal.InvalidRecordException different) {
                return false;
            }
        }
        Path first = directory.resolve(name);
        long remaining = Files.size(first);
        if (remaining != Files.size(second)) {
            return false;
        }
        byte[] left = new byte[(int) Math.min(remaining, 32 * 1024)];
        byte[] right = new byte[left.length];
        try (DataInputStream a = new DataInputStream(Files.newInputStream(first));
             DataInputStream b = new DataInputStream(Files.newInputStream(second))) {
            while (remaining > 0) {
                int count = (int) Math.min(remaining, left.length);
                a.readFully(left, 0, count);
                b.readFully(right, 0, count);
                for (int i = 0; i < count; i++) {
                    if (left[i] != right[i]) {
                        return false;
                    }
                }
                remaining -= count;
            }
        }
        return true;
    }

    @Override
    public void close() throws IOException {
        Files.walkFileTree(directory, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path folder, IOException failure) throws IOException {
                if (failure != null) {
                    throw failure;
                }
                Files.delete(folder);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
