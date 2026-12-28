package de.thenfold.core;

import java.io.EOFException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Selects complete version chains and their dependencies without modifying any records. */
final class HistoryRecords {
    private final Path directory;
    private final CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder();
    private final List<Path> candidates = new ArrayList<>();
    private final List<Path> dependencyFiles = new ArrayList<>();
    private final Set<String> photos = new LinkedHashSet<>();
    private final Set<String> badPhotos = new HashSet<>();
    private final Map<String, Attachment> attachments = new LinkedHashMap<>();
    private final Map<String, byte[]> records = new LinkedHashMap<>();
    private Path photoFolder;
    private Path attachmentFolder;
    private int versions;

    private HistoryRecords(Path directory) {
        this.directory = directory;
    }

    static HistoryRecords inspect(Path directory) throws IOException {
        HistoryRecords result = new HistoryRecords(directory);
        List<Path> entryFolders = new ArrayList<>();
        try (DirectoryStream<Path> roots = Files.newDirectoryStream(directory)) {
            for (Path child : roots) {
                String name = candidateName(child);
                if (!name.equals("entries") && !isDependencyFolder(name)) {
                    boolean isFolder = Files.isDirectory(child, LinkOption.NOFOLLOW_LINKS);
                    if (isFolder && name.equals("revisits")) {
                        result.collectMisplacedRecords(child);
                    } else if (isFolder && entryId(child) != null) {
                        // Count records in a misplaced entry folder without trusting its ID.
                        result.checkEntry(child, null);
                    } else if (!isFolder && (hasRecordExtension(name) || hasDependencyName(child))) {
                        result.candidates.add(child);
                    }
                    continue;
                }
                if (Files.isSymbolicLink(child)) {
                    throw new IOException("Unexpected link in the journal.");
                }
                if (name.equals("entries")) {
                    entryFolders.add(child);
                } else if (child.getFileName().toString().equals(name)) {
                    if (name.equals("photos")) {
                        result.photoFolder = child;
                    } else {
                        result.attachmentFolder = child;
                    }
                    result.collectDependencies(child, result.dependencyFiles);
                } else {
                    // A misplaced file cannot satisfy a version's dependency.
                    result.collectDependencies(child, result.candidates);
                }
            }
        }
        if (entryFolders.isEmpty()) {
            throw new IOException("Missing entries folder in the journal.");
        }
        for (Path entries : entryFolders) {
            result.checkEntries(entries);
        }
        return result;
    }

    private void checkEntries(Path entries) throws IOException {
        boolean canonical = entries.getFileName().toString().equals("entries");
        try (DirectoryStream<Path> children = Files.newDirectoryStream(entries)) {
            for (Path child : children) {
                if (Files.isDirectory(child)) {
                    if (Files.isSymbolicLink(child)) {
                        throw new IOException("Unexpected link in the journal.");
                    }
                    checkEntry(child, canonical ? entryId(child) : null);
                } else if (hasRecordExtension(candidateName(child)) || hasDependencyName(child)) {
                    candidates.add(child);
                }
            }
        }
    }

    private static UUID entryId(Path folder) {
        String name = folder.getFileName().toString();
        try {
            UUID id = UUID.fromString(name);
            return name.equals(id.toString()) ? id : null;
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }

    private static String candidateName(Path file) {
        // Detect case changes as damage, but only keep records at their exact paths.
        return file.getFileName().toString().toLowerCase(Locale.ROOT);
    }

    private static boolean hasRecordExtension(String name) {
        // Count misplaced versions and reflections, but only read them at their expected paths.
        return name.endsWith(".rev") || name.endsWith(Journal.REVISIT_EXTENSION);
    }

    private void checkEntry(Path folder, UUID id) throws IOException {
        List<Integer> numbers = new ArrayList<>();
        List<Path> revisitFolders = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder)) {
            for (Path file : files) {
                String name = candidateName(file);
                if (name.equals("revisits")) {
                    revisitFolders.add(file);
                    continue;
                }
                if (!hasRecordExtension(name) && !isMisplacedDependency(file, id)) {
                    checkNestedFolder(file, id);
                    continue;
                }
                candidates.add(file);
                if (name.endsWith(".rev") && id != null) {
                    try {
                        numbers.add(Journal.revisionNumber(file));
                    } catch (Journal.InvalidRecordException malformed) {
                        // Count the file, but never guess its version number.
                    }
                }
            }
        }
        Collections.sort(numbers);
        String prefix = "entries/" + id + "/";
        int last = 0;
        for (int number : numbers) {
            // Never renumber a later version or attach a reflection across a gap.
            if (number != last + 1) {
                break;
            }
            JournalRecord record;
            Revision revision;
            try {
                record = readRecord(folder.resolve(number + ".rev"));
                revision = Journal.read(id, number, record, decoder);
                if (!checkDependencies(revision)) {
                    break;
                }
            } catch (EOFException | CharacterCodingException | Journal.InvalidRecordException damaged) {
                break;
            }
            records.put(prefix + number + ".rev", record.checksum());
            last = number;
        }
        versions += last;

        for (Path revisits : revisitFolders) {
            checkRevisits(revisits, id, prefix, last);
        }
    }

    private static boolean isMisplacedDependency(Path file, UUID entryId) {
        return hasDependencyName(file) && (entryId != null || isDependencyFolder(candidateName(file.getParent())));
    }

    private void checkNestedFolder(Path folder, UUID enclosingId) throws IOException {
        if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        if (enclosingId != null) {
            String name = candidateName(folder);
            if (isDependencyFolder(name)) {
                collectMisplacedRecords(folder);
            } else if (name.equals("entries") || entryId(folder) != null) {
                checkEntry(folder, null);
            }
        } else if (candidateName(folder.getParent()).equals("entries") && entryId(folder) != null) {
            // Inside a misplaced entries folder, count only its immediate entry folders.
            checkEntry(folder, null);
        }
    }

    // Count misplaced files without assigning them to an entry.
    private void collectMisplacedRecords(Path folder) throws IOException {
        String name = candidateName(folder);
        boolean topLevelRevisits = name.equals("revisits") && directory.relativize(folder).getNameCount() == 1;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder)) {
            for (Path file : files) {
                if (hasRecordExtension(candidateName(file)) || (isDependencyFolder(name) && hasDependencyName(file))) {
                    candidates.add(file);
                } else if (topLevelRevisits && Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS)
                        && entryId(file) != null) {
                    checkEntry(file, null);
                }
            }
        }
    }

    private void checkRevisits(Path folder, UUID id, String prefix, int last) throws IOException {
        if (Files.isSymbolicLink(folder)) {
            throw new IOException("Unexpected link in the journal.");
        }
        boolean canonical = folder.getFileName().toString().equals("revisits");
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder)) {
            for (Path file : files) {
                String name = candidateName(file);
                if (name.equals("revisits") && Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS)) {
                    collectMisplacedRecords(file);
                    continue;
                }
                if (!hasRecordExtension(name) && !isMisplacedDependency(file, id)) {
                    checkNestedFolder(file, id);
                    continue;
                }
                candidates.add(file);
                if (!name.endsWith(Journal.REVISIT_EXTENSION) || !canonical || last == 0) {
                    continue;
                }
                JournalRecord record;
                Revisit revisit;
                try {
                    UUID revisitId = Journal.revisitId(file);
                    record = readRecord(file);
                    revisit = Journal.readRevisit(id, revisitId, record, decoder);
                } catch (EOFException | CharacterCodingException | Journal.InvalidRecordException damaged) {
                    continue;
                }
                if (revisit.revisionNumber() > last || !Journal.hasStoredText(revisit.text())) {
                    continue;
                }
                records.put(prefix + "revisits/" + file.getFileName(), record.checksum());
            }
        }
    }

    private static JournalRecord readRecord(Path file) throws IOException {
        // A record at the ZIP size limit must still fit after import adds the local header.
        long limit = HistoryBackup.MAX_IN_MEMORY_BYTES;
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                || Files.size(file) > Math.min(Integer.MAX_VALUE - 8L, limit + JournalRecord.HEADER_BYTES)) {
            throw new Journal.InvalidRecordException("The history record cannot be read safely.");
        }
        JournalRecord record = JournalRecord.read(file, true);
        if (record.size() > limit) {
            throw new Journal.InvalidRecordException("The history record is too large.");
        }
        return record;
    }

    private boolean checkDependencies(Revision revision) throws IOException {
        Attachment attachment = revision.attachment();
        if (attachment == null && !revision.hasPhoto()) {
            return Journal.hasStoredText(revision.text());
        }
        String path = attachment == null ? null : "attachments/" + attachment.fileName();
        if (attachment != null && !attachments.containsKey(path)) {
            if (attachmentFolder == null) {
                return false;
            }
            TextFile.load(attachmentFolder, attachment);
        }
        // Only retain dependencies once all files needed by this version have passed their checks.
        if (revision.hasPhoto() && !checkPhoto(revision.photoKey())) {
            return false;
        }
        if (attachment != null) {
            attachments.put(path, attachment);
        }
        return true;
    }

    private boolean checkPhoto(String key) throws IOException {
        String name = "photos/" + key;
        if (photos.contains(name)) {
            return true;
        }
        if (photoFolder == null || badPhotos.contains(key)) {
            return false;
        }
        Path file = photoFolder.resolve(key);
        if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || Files.size(file) == 0 || !key.equals(Sha256.of(file))) {
            badPhotos.add(key);
            return false;
        }
        photos.add(name);
        return true;
    }

    List<String> files() {
        // Install dependencies before versions, and each version before its reflections.
        List<String> files = new ArrayList<>(photos);
        files.addAll(attachments.keySet());
        files.addAll(records.keySet());
        return files;
    }

    void copyTo(String name, OutputStream output) throws IOException {
        Path file = directory.resolve(name);
        if (photos.contains(name)) {
            Files.copy(file, output);
        } else if (attachments.containsKey(name)) {
            output.write(TextFile.load(attachmentFolder, attachments.get(name)).bytes());
        } else {
            verifiedRecord(name, file).copyTo(output);
        }
    }

    // Compare the bytes about to be copied with those decoded during inspection, even for legacy records.
    JournalRecord verifiedRecord(String name, Path file) throws IOException {
        JournalRecord record = readRecord(file);
        if (!MessageDigest.isEqual(records.get(name), record.checksum())) {
            throw new Journal.InvalidRecordException("The history record changed after inspection.");
        }
        return record;
    }

    HistoryReport exportReport() throws IOException {
        int omitted = candidates.size() - records.size();
        if (omitted == 0 || versions == 0) {
            return report(omitted, false, null);
        }

        // A broken version can leave files that no retained version references.
        List<Path> files = new ArrayList<>(dependencyFiles);
        files.addAll(candidates);
        omitted = files.size() - records.size() - photos.size() - attachments.size();
        return report(omitted, false, fingerprint(files));
    }

    private static boolean hasDependencyName(Path file) {
        String name = file.getFileName().toString();
        return Journal.PHOTO_KEY.matcher(name).matches() || Attachment.FILE_NAME.matcher(name).matches();
    }

    private static boolean isDependencyFolder(String name) {
        return name.equals("photos") || name.equals("attachments");
    }

    // Misplaced versions and reflections signal damage even when all referenced photos are intact.
    private void collectDependencies(Path folder, List<Path> files) throws IOException {
        try (DirectoryStream<Path> children = Files.newDirectoryStream(folder)) {
            for (Path file : children) {
                String name = candidateName(file);
                boolean isFolder = Files.isDirectory(file, LinkOption.NOFOLLOW_LINKS);
                if (isFolder && (isDependencyFolder(name) || name.equals("revisits"))) {
                    collectMisplacedRecords(file);
                } else if (isFolder && (name.equals("entries") || entryId(file) != null)) {
                    checkEntry(file, null);
                } else if (hasRecordExtension(name)
                        || (candidateName(folder).equals("photos") && Attachment.FILE_NAME.matcher(name).matches())
                        || (candidateName(folder).equals("attachments") && Journal.PHOTO_KEY.matcher(name).matches())) {
                    candidates.add(file);
                } else if (HistoryBackup.isRecordCandidate(folder.getFileName() + "/" + file.getFileName())) {
                    files.add(file);
                }
            }
        }
    }

    private String fingerprint(List<Path> files) throws IOException {
        // Include rejected records too. Directory iteration order and timestamps are not stable identifiers.
        Collections.sort(files);
        MessageDigest digest = Sha256.newDigest();
        for (Path file : files) {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Unexpected file type in the journal.");
            }
            String name = directory.relativize(file).toString();
            digest.update(name.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            // Verified photos already have their SHA-256 digest as their filename.
            String hash = photos.contains(name) ? file.getFileName().toString() : Sha256.of(file);
            digest.update(hash.getBytes(StandardCharsets.US_ASCII));
        }
        return Sha256.hex(digest);
    }

    HistoryReport importReport(int expected, int archived, String fingerprint) {
        // Count missing files when the ZIP is short and rejected extras when it is larger.
        int omitted = Math.max(expected, archived) - photos.size() - attachments.size() - records.size();
        return report(omitted, archived < expected, fingerprint);
    }

    private HistoryReport report(int omitted, boolean incomplete, String fingerprint) {
        HistoryReport.Status status = HistoryReport.Status.COMPLETE;
        if (incomplete || (omitted > 0 && versions == 0)) {
            status = HistoryReport.Status.UNSAFE;
        } else if (omitted > 0) {
            status = HistoryReport.Status.DAMAGED;
        }
        return new HistoryReport(status, versions, records.size() - versions, photos.size(), attachments.size(),
                omitted, fingerprint);
    }
}
