package de.thenfold.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

final class HistoryRepairTests {
    private static final String MANIFEST = "thenfold-history";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-03-04T06:07:08Z"), ZoneOffset.UTC);
    private static final byte[] PHOTO = {1, 3, 5, 7};
    private static final UUID FIRST = UUID.randomUUID();
    private static final UUID OTHER = UUID.randomUUID();
    private static final String ENTRY = "entries/" + FIRST + "/";

    static void completeReports(Path root) throws IOException {
        Journal source = new Journal(root.resolve("source"), CLOCK);
        Journal target = new Journal(root.resolve("target"), CLOCK);
        byte[] empty = export(source);
        HistoryReport blank = target.inspectHistory(input(empty));
        assert blank.status() == HistoryReport.Status.COMPLETE && blank.versions() == 0;
        assert !blank.canRepair();

        source.save(FIRST, 0, "One", PhotoEdit.replace(input(PHOTO)));
        source.save(FIRST, 1, "Two", PhotoEdit.KEEP);
        source.saveRevisit(FIRST, 1, UUID.randomUUID(), "Still true");
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        HistoryReport exported = source.exportHistory(output);
        byte[] bytes = output.toByteArray();
        HistoryReport checked = target.inspectHistory(input(bytes));
        assert target.latestEntries().isEmpty() : "Inspection imported a record.";
        rejectRepair(target, bytes, checked.fingerprint());
        HistoryReport imported = target.importHistory(input(bytes));
        for (HistoryReport report : Arrays.asList(exported, checked, imported)) {
            assert report.status() == HistoryReport.Status.COMPLETE;
            assert report.versions() == 2 && report.reflections() == 1 && report.photos() == 1;
            assert report.excludedFiles() == 0 && !report.canRepair();
        }
    }

    static void repairVersion(Path root) throws IOException {
        Journal source = new Journal(root.resolve("source"), CLOCK);
        Journal target = new Journal(root.resolve("target"), CLOCK);
        UUID local = UUID.randomUUID();
        target.save(local, 0, "Only here", PhotoEdit.KEEP);
        Revision first = source.save(FIRST, 0, "A day away", PhotoEdit.replace(input(PHOTO)));
        Revisit kept = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "A good day");
        Revision lost = source.save(FIRST, 1, "Next", PhotoEdit.replace(input(new byte[] {8, 9})));
        source.save(FIRST, 2, "Later", PhotoEdit.REMOVE);
        source.saveRevisit(FIRST, 2, UUID.randomUUID(), "On the damaged version");
        source.saveRevisit(FIRST, 3, UUID.randomUUID(), "After the gap");
        source.save(OTHER, 0, "", PhotoEdit.replace(input(PHOTO)));

        Map<String, byte[]> files = unpack(export(source));
        // Still valid UTF-8 with a fresh ZIP checksum. Only the manifest can detect this edit.
        byte[] text = files.get(ENTRY + "2.rev");
        text[text.length - 1] = 'w';
        byte[] damaged = pack(files);
        Path original = Files.write(root.resolve("original.zip"), damaged);
        HistoryReport report = rejectedImport(target, damaged);
        assert report.status() == HistoryReport.Status.DAMAGED && report.canRepair();
        assert report.versions() == 2 && report.reflections() == 1 && report.photos() == 1;
        assert report.excludedFiles() == 5 : "The gap, its reflections and the unused photo must be omitted.";

        Path copy = root.resolve("copy.zip");
        try (ByteArrayInputStream input = input(Files.readAllBytes(original));
             OutputStream output = Files.newOutputStream(copy)) {
            target.repairHistory(input, report.fingerprint(), output);
        }
        assert Arrays.equals(damaged, Files.readAllBytes(original)) : "The source ZIP was modified.";
        assert target.latestEntries().size() == 1 && target.history(local).get(0).text().equals("Only here");
        assert Files.notExists(target.photoPath(first));
        assert source.history(FIRST).size() == 3 && source.revisits(FIRST).size() == 3;
        assertClean(root.resolve("target"));

        byte[] repaired = Files.readAllBytes(copy);
        assert target.inspectHistory(input(repaired)).status() == HistoryReport.Status.COMPLETE;
        target.importHistory(input(repaired));
        target.importHistory(input(repaired));
        assert target.history(FIRST).size() == 1 && target.history(OTHER).size() == 1;
        assert target.history(FIRST).get(0).text().equals(first.text());
        assert target.history(FIRST).get(0).recordedAt().equals(first.recordedAt());
        assert Arrays.equals(Files.readAllBytes(target.photoPath(first)), PHOTO);
        assert Files.notExists(target.photoPath(lost));
        assert target.revisits(FIRST).size() == 1;
        Revisit reflection = target.revisits(FIRST).get(0);
        assert reflection.id().equals(kept.id()) && reflection.revisionNumber() == 1;
        assert reflection.text().equals(kept.text()) && reflection.recordedAt().equals(kept.recordedAt());
        assert target.history(local).size() == 1;
    }

    static void rejectMovedRecord(Path root) throws IOException {
        Journal source = twoEntries(root);
        Journal target = new Journal(root.resolve("target"), CLOCK);
        Map<String, byte[]> files = unpack(export(source));
        UUID another = UUID.randomUUID();
        files.put("entries/" + another + "/1.rev", files.remove(ENTRY + "1.rev"));
        byte[] damaged = pack(files);
        HistoryReport report = rejectedImport(target, damaged);
        assert report.versions() == 1 && report.excludedFiles() == 1;
        target.importHistory(input(repair(target, damaged, report)));
        assert target.history(another).isEmpty() && target.history(OTHER).size() == 1;
    }

    static void extraVersion(Path root) throws IOException {
        Journal source = twoEntries(root);
        Journal target = new Journal(root.resolve("target"), CLOCK);
        Map<String, byte[]> files = unpack(export(source));
        // Repack the original backup with a valid later version that its manifest does not cover.
        source.save(FIRST, 1, "Later edit", PhotoEdit.KEEP);
        String extra = ENTRY + "2.rev";
        files.put(extra, Files.readAllBytes(root.resolve("source").resolve(extra)));
        byte[] damaged = pack(files);

        HistoryReport report = rejectedImport(target, damaged);
        assert report.canRepair() : "An extra version blocked recovery of both verified entries.";
        assert report.status() == HistoryReport.Status.DAMAGED;
        assert report.versions() == 2 && report.excludedFiles() == 1;
        byte[] repaired = repair(target, damaged, report);
        assert target.latestEntries().isEmpty();
        target.importHistory(input(repaired));
        assert target.history(FIRST).size() == 1 && target.history(FIRST).get(0).text().equals("One");
        assert target.history(OTHER).size() == 1;
    }

    static void damagedEntryFolder(Path root) throws IOException {
        Journal source = twoEntries(root);
        Journal target = new Journal(root.resolve("target"), CLOCK);
        Revisit lost = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "In the renamed folder");
        Revisit kept = source.saveRevisit(OTHER, 1, UUID.randomUUID(), "Still here");
        Map<String, byte[]> files = unpack(export(source));
        String truncated = "entries/" + FIRST.toString().substring(1) + "/";
        String reflection = "revisits/" + lost.id() + ".revisit";
        files.put(truncated + "1.rev", files.remove(ENTRY + "1.rev"));
        files.put(truncated + reflection, files.remove(ENTRY + reflection));
        byte[] damaged = pack(files);

        HistoryReport report = rejectedImport(target, damaged);
        assert report.canRepair() : "One truncated entry folder ID blocked recovery of the other entry.";
        assert report.status() == HistoryReport.Status.DAMAGED;
        assert report.versions() == 1 && report.reflections() == 1 && report.excludedFiles() == 2;
        byte[] repaired = repair(target, damaged, report);
        assert target.latestEntries().isEmpty();
        target.importHistory(input(repaired));
        assert target.history(FIRST).isEmpty() && target.revisits(FIRST).isEmpty();
        assert target.history(OTHER).size() == 1 && target.history(OTHER).get(0).text().equals("Other");
        assert target.revisits(OTHER).size() == 1 && target.revisits(OTHER).get(0).id().equals(kept.id());

        // ZIP tools may also write explicit directory entries when repacking the same files.
        files.put(truncated, new byte[0]);
        files.put(truncated + "revisits/", new byte[0]);
        HistoryReport repacked = rejectedImport(target, pack(files));
        assert repacked.canRepair() && repacked.excludedFiles() == 2;
        files.put("./" + truncated + "1.rev", files.get(truncated + "1.rev"));
        assertUnsafe(target, pack(files));
    }

    static void damagedVersionName(Path root) throws IOException {
        Journal source = twoEntries(root);
        source.save(FIRST, 1, "Second", PhotoEdit.KEEP);
        source.save(FIRST, 2, "Third", PhotoEdit.KEEP);
        source.saveRevisit(FIRST, 3, UUID.randomUUID(), "After the gap");
        Map<String, byte[]> files = unpack(export(source));
        byte[] second = files.remove(ENTRY + "2.rev");
        for (String invalid : new String[] {"02.rev", "broken.rev", "2147483648.rev"}) {
            Journal target = new Journal(root.resolve("target-" + invalid), CLOCK);
            files.put(ENTRY + invalid, second);
            byte[] damaged = pack(files);
            HistoryReport report = rejectedImport(target, damaged);
            assert report.canRepair() : invalid + " blocked recovery of verified versions.";
            assert report.status() == HistoryReport.Status.DAMAGED;
            assert report.versions() == 2 && report.reflections() == 0 && report.excludedFiles() == 3;
            byte[] repaired = repair(target, damaged, report);
            assert target.latestEntries().isEmpty();
            target.importHistory(input(repaired));
            assert target.history(FIRST).size() == 1 && target.history(FIRST).get(0).text().equals("One");
            assert target.revisits(FIRST).isEmpty() && target.history(OTHER).size() == 1;
            files.remove(ENTRY + invalid);
        }
    }

    static void damagedReflectionName(Path root) throws IOException {
        Journal source = twoEntries(root);
        Journal target = new Journal(root.resolve("target"), CLOCK);
        Revisit kept = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "Still true");
        Revisit lost = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "Renamed");
        Map<String, byte[]> files = unpack(export(source));
        String folder = ENTRY + "revisits/";
        files.put(folder + "broken.revisit", files.remove(folder + lost.id() + ".revisit"));
        byte[] damaged = pack(files);

        HistoryReport report = rejectedImport(target, damaged);
        assert report.canRepair() : "One invalid reflection filename blocked recovery of verified records.";
        assert report.versions() == 2 && report.reflections() == 1 && report.excludedFiles() == 1;
        byte[] repaired = repair(target, damaged, report);
        assert target.latestEntries().isEmpty();
        target.importHistory(input(repaired));
        assert target.history(FIRST).size() == 1 && target.history(OTHER).size() == 1;
        assert target.revisits(FIRST).size() == 1 && target.revisits(FIRST).get(0).id().equals(kept.id());

        files.put(folder + lost.id() + ".revisit", files.get(folder + "broken.revisit"));
        HistoryReport extra = rejectedImport(target, pack(files));
        assert extra.reflections() == 2 && extra.excludedFiles() == 1;
    }

    static void damagedPhotoName(Path root) throws IOException {
        Journal source = new Journal(root.resolve("source"), CLOCK);
        Journal target = new Journal(root.resolve("target"), CLOCK);
        source.save(FIRST, 0, "Before the photo", PhotoEdit.KEEP);
        Revision lost = source.save(FIRST, 1, "With photo", PhotoEdit.replace(input(new byte[] {8, 9})));
        source.saveRevisit(FIRST, 2, UUID.randomUUID(), "On the missing photo");
        source.save(FIRST, 2, "After the gap", PhotoEdit.REMOVE);
        Revision kept = source.save(OTHER, 0, "", PhotoEdit.replace(input(PHOTO)));
        Map<String, byte[]> files = unpack(export(source));
        String name = "photos/" + lost.photoKey();
        String truncated = name.substring(0, name.length() - 1);
        files.put(truncated, files.remove(name));
        byte[] damaged = pack(files);

        HistoryReport report = rejectedImport(target, damaged);
        assert report.canRepair() : "One truncated photo filename blocked recovery of verified records.";
        assert report.status() == HistoryReport.Status.DAMAGED;
        assert report.versions() == 2 && report.photos() == 1 && report.reflections() == 0;
        assert report.excludedFiles() == 4;
        byte[] repaired = repair(target, damaged, report);
        assert target.latestEntries().isEmpty();
        target.importHistory(input(repaired));
        assert target.history(FIRST).size() == 1 && target.history(FIRST).get(0).text().equals("Before the photo");
        assert target.revisits(FIRST).isEmpty() && Files.notExists(target.photoPath(lost));
        assert target.history(OTHER).size() == 1 && Arrays.equals(Files.readAllBytes(target.photoPath(kept)), PHOTO);

        files.put(name, files.get(truncated));
        HistoryReport extra = rejectedImport(target, pack(files));
        assert extra.photos() == 2 && extra.excludedFiles() == 1;
        files.put("./" + truncated, files.get(truncated));
        assertUnsafe(target, pack(files));
    }

    static void legacyReflections(Path root) throws IOException {
        Journal source = twoEntries(root);
        Journal target = new Journal(root.resolve("target"), CLOCK);
        Revisit kept = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "First");
        Revisit lost = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "Later");
        Map<String, byte[]> files = unpack(export(source));
        files.put(MANIFEST, legacyManifest(files.size() - 1));
        byte[] legacy = pack(files);
        Journal old = new Journal(root.resolve("old"), CLOCK);
        assert old.importHistory(input(legacy)).reflections() == 2;

        String name = ENTRY + "revisits/" + lost.id() + ".revisit";
        byte[] valid = files.get(name);
        byte[] utf8 = valid.clone();
        utf8[utf8.length - 1] = (byte) 0xC2;
        byte[] dangling = ByteBuffer.wrap(valid.clone()).putInt(4, 2).array();
        for (byte[] invalid : new byte[][] {new byte[16], Arrays.copyOf(valid, 15),
                Arrays.copyOf(valid, 16), utf8, dangling}) {
            files.put(name, invalid);
            byte[] damaged = pack(files);
            HistoryReport report = rejectedImport(target, damaged);
            assert report.canRepair() && report.excludedFiles() == 1 && report.reflections() == 1;
            target.importHistory(input(repair(target, damaged, report)));
            assert target.revisits(FIRST).size() == 1 && target.revisits(FIRST).get(0).id().equals(kept.id());
        }
    }

    static void sharedPhoto(Path root) throws IOException {
        Journal source = new Journal(root.resolve("source"), CLOCK);
        Journal target = new Journal(root.resolve("target"), CLOCK);
        source.save(FIRST, 0, "Before the photo", PhotoEdit.KEEP);
        Revision withPhoto = source.save(FIRST, 1, "With photo", PhotoEdit.replace(input(PHOTO)));
        source.save(OTHER, 0, "", PhotoEdit.replace(input(PHOTO)));
        source.saveRevisit(OTHER, 1, UUID.randomUUID(), "On the photo");
        Map<String, byte[]> files = unpack(export(source));
        files.put(MANIFEST, legacyManifest(files.size() - 1));
        files.put("photos/" + withPhoto.photoKey(), new byte[] {9});
        byte[] damaged = pack(files);
        HistoryReport report = rejectedImport(target, damaged);
        assert report.versions() == 1 && report.photos() == 0 && report.reflections() == 0;
        assert report.excludedFiles() == 4;
        target.importHistory(input(repair(target, damaged, report)));
        assert target.history(FIRST).size() == 1 && target.history(OTHER).isEmpty();
        assert Files.notExists(target.photoPath(withPhoto));
    }

    static void badMemberChecksum(Path root) throws IOException {
        Journal target = new Journal(root.resolve("target"), CLOCK);
        byte[] damaged = export(twoEntries(root));
        // Change just the CRC in the first central directory entry, leaving its payload and digest intact.
        int central = ByteBuffer.wrap(damaged).order(ByteOrder.LITTLE_ENDIAN).getInt(damaged.length - 6);
        damaged[central + 16] ^= 1;
        HistoryReport report = rejectedImport(target, damaged);
        assert report.status() == HistoryReport.Status.DAMAGED && report.versions() == 1;
        target.importHistory(input(repair(target, damaged, report)));
        assert target.latestEntries().size() == 1;
    }

    static void incompleteBackup(Path root) throws IOException {
        Journal source = twoEntries(root);
        source.save(FIRST, 1, "Second", PhotoEdit.KEEP);
        source.save(FIRST, 2, "Third", PhotoEdit.KEEP);
        Map<String, byte[]> files = unpack(export(source));
        files.remove(ENTRY + "2.rev");
        byte[] incomplete = pack(files);
        Journal target = new Journal(root.resolve("target"), CLOCK);
        HistoryReport report = rejectedImport(target, incomplete);
        assert report.status() == HistoryReport.Status.UNSAFE && report.canRepair();
        assert report.versions() == 2 && report.excludedFiles() == 2;
        assert target.latestEntries().isEmpty();
        target.importHistory(input(repair(target, incomplete, report)));
        assert target.history(FIRST).size() == 1 && target.history(OTHER).size() == 1;
    }

    static void unsafeBackups(Path root) throws IOException {
        Journal target = new Journal(root.resolve("target"), CLOCK);
        byte[] complete = export(twoEntries(root));
        assertUnsafe(target, new byte[] {1, 2, 3});
        assertUnsafe(target, Arrays.copyOf(complete, complete.length - 22));
        ByteBuffer oversized = ByteBuffer.wrap(complete.clone()).order(ByteOrder.LITTLE_ENDIAN);
        int central = oversized.getInt(complete.length - 6);
        oversized.putInt(central + 24, Integer.MAX_VALUE);
        assertUnsafe(target, oversized.array());
        Map<String, byte[]> files = unpack(complete);
        for (String invalid : new String[] {"entries/../1.rev", "entries/broken/", "entries/broken/notes.txt"}) {
            files.put(invalid, new byte[0]);
            assertUnsafe(target, pack(files));
            files.remove(invalid);
        }
        for (String invalid : new String[] {"../broken.rev", "subfolder/broken.rev", "broken.txt"}) {
            files.put(ENTRY + invalid, new byte[0]);
            assertUnsafe(target, pack(files));
            files.remove(ENTRY + invalid);
        }
        String folder = ENTRY + "revisits/";
        for (String invalid : new String[] {"../broken.revisit", "subfolder/broken.revisit", "broken.txt"}) {
            files.put(folder + invalid, new byte[0]);
            assertUnsafe(target, pack(files));
            files.remove(folder + invalid);
        }
        for (String invalid : new String[] {"photos/../broken", "photos/subfolder/broken", "photos/broken.txt"}) {
            files.put(invalid, new byte[0]);
            assertUnsafe(target, pack(files));
            files.remove(invalid);
        }
        byte[] header = files.remove(MANIFEST);
        assertUnsafe(target, pack(files));
        byte[] emptyManifest = unpack(export(target)).get(MANIFEST);
        for (byte[] invalid : new byte[][] {new byte[3], Arrays.copyOf(header, header.length - 1), emptyManifest,
                legacyManifest(-1), legacyManifest(1), ByteBuffer.allocate(8).putInt(99).putInt(2).array()}) {
            files.put(MANIFEST, invalid);
            assertUnsafe(target, pack(files));
        }
        files.put(MANIFEST, legacyManifest(3));
        for (String invalid : new String[] {"../outside.rev", "/outside.rev", "unrelated", "entries/broken/1.rev",
                "./" + MANIFEST, "./" + ENTRY + "1.rev", ENTRY + "2147483648.rev", folder + "broken.revisit",
                "photos/broken"}) {
            files.put(invalid, files.get(ENTRY + "1.rev"));
            assertUnsafe(target, pack(files));
            files.remove(invalid);
        }
        files.put(MANIFEST, header);
        files.remove("entries/" + OTHER + "/1.rev");
        files.put(ENTRY + "1.rev", new byte[0]);
        assertUnsafe(target, pack(files));
        assert target.latestEntries().isEmpty();
        assert Files.notExists(root.resolve("target/outside.rev"));
        assertClean(root.resolve("target"));
    }

    static void failedRepair(Path root) throws IOException {
        Journal target = new Journal(root.resolve("target"), CLOCK);
        Map<String, byte[]> files = unpack(export(twoEntries(root)));
        files.put(ENTRY + "1.rev", new byte[] {1});
        byte[] original = pack(files);
        HistoryReport report = target.inspectHistory(input(original));
        files.put(ENTRY + "1.rev", new byte[] {2});
        byte[] changed = pack(files);
        assert target.inspectHistory(input(changed)).canRepair();
        rejectRepair(target, changed, report.fingerprint());
        OutputStream failing = new OutputStream() {
            @Override
            public void write(int value) throws IOException {
                throw new IOException("Destination full.");
            }
        };
        try {
            target.repairHistory(input(original), report.fingerprint(), failing);
            throw new AssertionError("The failed repair was reported as successful.");
        } catch (IOException expected) {
            assert expected.getMessage().equals("Destination full.");
        }
        assert target.latestEntries().isEmpty();
        assertClean(root.resolve("target"));
        assert target.inspectHistory(input(repair(target, original, report))).status() == HistoryReport.Status.COMPLETE;
    }

    static void damagedExport(Path root) throws IOException {
        Journal journal = twoEntries(root);
        Files.write(root.resolve("source").resolve(ENTRY + "1.rev"), new byte[] {0});
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            journal.exportHistory(output);
            throw new AssertionError("Export accepted a broken version header.");
        } catch (Journal.InvalidHistoryException damaged) {
            assert damaged.report().status() == HistoryReport.Status.DAMAGED;
            assert damaged.report().versions() == 1 && !damaged.report().canRepair();
        }
        assert output.size() == 0 : "A partial export was written.";
    }

    private static Journal twoEntries(Path root) throws IOException {
        Journal journal = new Journal(root.resolve("source"), CLOCK);
        journal.save(FIRST, 0, "One", PhotoEdit.KEEP);
        journal.save(OTHER, 0, "Other", PhotoEdit.KEEP);
        return journal;
    }

    private static void assertUnsafe(Journal journal, byte[] bytes) throws IOException {
        HistoryReport report = rejectedImport(journal, bytes);
        assert report.status() == HistoryReport.Status.UNSAFE && !report.canRepair();
        rejectRepair(journal, bytes, report.fingerprint());
    }

    private static HistoryReport rejectedImport(Journal journal, byte[] bytes) throws IOException {
        HistoryReport checked = journal.inspectHistory(input(bytes));
        try {
            journal.importHistory(input(bytes));
            throw new AssertionError("A damaged backup was imported.");
        } catch (Journal.InvalidHistoryException invalid) {
            HistoryReport report = invalid.report();
            assert checked.status() == report.status() && checked.canRepair() == report.canRepair();
            return report;
        }
    }

    private static void rejectRepair(Journal journal, byte[] bytes, String fingerprint) throws IOException {
        ByteArrayOutputStream copy = new ByteArrayOutputStream();
        try {
            journal.repairHistory(input(bytes), fingerprint, copy);
            throw new AssertionError("An ineligible repair succeeded.");
        } catch (Journal.InvalidHistoryException expected) {
            assert copy.size() == 0 : "An ineligible repair wrote data.";
        }
    }

    private static void assertClean(Path directory) throws IOException {
        try (Stream<Path> paths = Files.list(directory)) {
            assert paths.noneMatch(path -> path.getFileName().toString().startsWith("history-import-"))
                    : "Temporary history files were left behind.";
        }
    }

    private static byte[] repair(Journal journal, byte[] bytes, HistoryReport report) throws IOException {
        ByteArrayOutputStream copy = new ByteArrayOutputStream();
        journal.repairHistory(input(bytes), report.fingerprint(), copy);
        return copy.toByteArray();
    }

    private static byte[] export(Journal journal) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        journal.exportHistory(output);
        return output.toByteArray();
    }

    private static ByteArrayInputStream input(byte[] bytes) {
        return new ByteArrayInputStream(bytes);
    }

    private static byte[] legacyManifest(int count) {
        return ByteBuffer.allocate(8).putInt(1).putInt(count).array();
    }

    private static Map<String, byte[]> unpack(byte[] archive) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(input(archive))) {
            ZipEntry entry;
            byte[] buffer = new byte[1024];
            while ((entry = zip.getNextEntry()) != null) {
                ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                int count;
                while ((count = zip.read(buffer)) != -1) {
                    bytes.write(buffer, 0, count);
                }
                entries.put(entry.getName(), bytes.toByteArray());
            }
        }
        return entries;
    }

    private static byte[] pack(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
}
