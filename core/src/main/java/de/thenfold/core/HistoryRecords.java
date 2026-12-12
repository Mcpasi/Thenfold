package de.thenfold.core;

import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Selects complete version chains and their dependencies without modifying any records. */
final class HistoryRecords {
    private final CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder();
    private final Set<String> photos = new LinkedHashSet<>();
    private final Set<String> badPhotos = new HashSet<>();
    private final List<String> records = new ArrayList<>();
    private int versions;
    private int excluded;

    static HistoryRecords inspect(Path directory) throws IOException {
        HistoryRecords result = new HistoryRecords();
        try (DirectoryStream<Path> folders = Files.newDirectoryStream(directory.resolve("entries"), Files::isDirectory)) {
            for (Path folder : folders) {
                String name = folder.getFileName().toString();
                UUID id;
                try {
                    id = UUID.fromString(name);
                } catch (IllegalArgumentException unknownFolder) {
                    continue;
                }
                if (name.equals(id.toString())) {
                    result.checkEntry(id, folder, directory.resolve("photos"));
                }
            }
        }
        return result;
    }

    private void checkEntry(UUID id, Path folder, Path photoDirectory) throws IOException {
        String prefix = "entries/" + id + "/";
        int last = 0;
        List<Integer> numbers = Journal.numbers(folder);
        for (int number : numbers) {
            // Never renumber a later version or attach a reflection across a gap.
            if (number != last + 1) {
                break;
            }
            Revision revision;
            try {
                revision = Journal.read(id, number, folder, decoder);
            } catch (EOFException | CharacterCodingException | Journal.InvalidRecordException damaged) {
                break;
            }
            if (revision.hasPhoto() ? !checkPhoto(photoDirectory, revision.photoKey()) : !hasText(revision.text())) {
                break;
            }
            records.add(prefix + number + ".rev");
            last = number;
        }
        versions += last;
        excluded += numbers.size() - last;

        Path folderRevisits = folder.resolve("revisits");
        if (Files.notExists(folderRevisits)) {
            return;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folderRevisits, "*" + Journal.REVISIT_EXTENSION)) {
            for (Path file : files) {
                Revisit revisit;
                try {
                    revisit = Journal.readRevisit(id, Journal.revisitId(file), file, decoder);
                } catch (EOFException | CharacterCodingException | Journal.InvalidRecordException damaged) {
                    excluded++;
                    continue;
                }
                if (revisit.revisionNumber() > last || !hasText(revisit.text())) {
                    excluded++;
                    continue;
                }
                records.add(prefix + "revisits/" + file.getFileName());
            }
        }
    }

    private boolean checkPhoto(Path folder, String key) throws IOException {
        String name = "photos/" + key;
        if (photos.contains(name)) {
            return true;
        }
        if (badPhotos.contains(key)) {
            return false;
        }
        Path file = folder.resolve(key);
        if (Files.notExists(file) || Files.size(file) == 0 || !key.equals(Sha256.of(file))) {
            badPhotos.add(key);
            return false;
        }
        photos.add(name);
        return true;
    }

    private static boolean hasText(String text) {
        // Early releases allowed NEXT LINE on its own and used the same text check for reflections.
        return Journal.hasText(text) || text.indexOf('\u0085') >= 0;
    }

    List<String> files() {
        // Install photos before versions, and each version before its reflections.
        List<String> files = new ArrayList<>(photos);
        files.addAll(records);
        return files;
    }

    HistoryReport exportReport() {
        return report(excluded, false, null);
    }

    HistoryReport importReport(int expected, int archived, String fingerprint) {
        // Count missing files when the ZIP is short and rejected extras when it is larger.
        int omitted = Math.max(expected, archived) - photos.size() - records.size();
        return report(omitted, archived < expected, fingerprint);
    }

    private HistoryReport report(int omitted, boolean incomplete, String fingerprint) {
        HistoryReport.Status status = HistoryReport.Status.COMPLETE;
        if (incomplete || (omitted > 0 && versions == 0)) {
            status = HistoryReport.Status.UNSAFE;
        } else if (omitted > 0) {
            status = HistoryReport.Status.DAMAGED;
        }
        return new HistoryReport(status, versions, records.size() - versions, photos.size(), omitted, fingerprint);
    }
}
