package de.thenfold.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

    static void textFileBackup(Path root) throws IOException {
        Journal source = new Journal(root.resolve("source"), CLOCK);
        Journal target = new Journal(root.resolve("target"), CLOCK);
        TextFile notes = TextFileTests.file("déjà.TXT", "\uFEFFHello\r\nWorld 👋\n");
        source.save(FIRST, 0, "Original", PhotoEdit.KEEP);
        Revision attached = source.save(FIRST, 1, "Original", PhotoEdit.replace(input(PHOTO)),
                AttachmentEdit.replace(notes));
        source.saveRevisit(FIRST, 2, UUID.randomUUID(), "Still true");
        source.save(FIRST, 2, "Updated", PhotoEdit.KEEP);
        source.save(OTHER, 0, "", PhotoEdit.KEEP, AttachmentEdit.replace(notes));
        source.save(OTHER, 1, "", PhotoEdit.KEEP, TextFileTests.attach("empty.txt", ""));
        byte[] zip = export(source);
        String path = "attachments/" + attached.attachment().fileName();
        Map<String, byte[]> files = unpack(zip);
        assert Arrays.equals(files.get(path), notes.bytes());
        assert files.size() == 10 : "The backup must store each distinct attachment once.";
        for (HistoryReport report : Arrays.asList(source.inspectExport(), target.inspectHistory(input(zip)),
                target.importHistory(input(zip)), target.importHistory(input(zip)), target.inspectExport())) {
            assert report.status() == HistoryReport.Status.COMPLETE;
            assert report.attachments() == 2 && report.photos() == 1;
            assert report.versions() == 5 && report.reflections() == 1;
        }
        assert target.history(FIRST).get(0).attachment() == null;
        Revision restored = target.history(FIRST).get(2);
        assert restored.attachment().name().equals("déjà.TXT");
        assert Arrays.equals(target.readTextFile(restored).bytes(), notes.bytes());
        assert target.readTextFile(target.history(OTHER).get(1)).text().isEmpty();
        assert target.revisits(FIRST).get(0).revisionNumber() == 2;
        Journal conflict = new Journal(root.resolve("conflict"), CLOCK);
        Files.write(root.resolve("conflict").resolve(path), new byte[] {1});
        try {
            conflict.importHistory(input(zip));
            throw new AssertionError("A conflicting TXT file was overwritten.");
        } catch (Journal.HistoryConflictException expected) {
            assert conflict.latestEntries().isEmpty();
            assert Files.notExists(conflict.photoPath(attached));
        }
    }

    static void textFileRepair(Path root) throws IOException {
        Journal source = new Journal(root.resolve("source"), CLOCK);
        Journal target = new Journal(root.resolve("target"), CLOCK);
        source.save(FIRST, 0, "", PhotoEdit.KEEP, TextFileTests.attach("notes.txt", "Intact"));
        Revision lost = source.save(FIRST, 1, "", PhotoEdit.replace(input(PHOTO)),
                TextFileTests.attach("notes.txt", "Updated"));
        source.saveRevisit(FIRST, 2, UUID.randomUUID(), "On the missing version");
        source.save(FIRST, 2, "After the gap", PhotoEdit.REMOVE, AttachmentEdit.REMOVE);
        String path = "attachments/" + lost.attachment().fileName();
        Map<String, byte[]> files = unpack(export(source));
        files.remove(path);
        byte[] missing = pack(files);
        HistoryReport incomplete = rejectedImport(target, missing);
        assert incomplete.status() == HistoryReport.Status.UNSAFE && incomplete.canRepair();
        assert incomplete.versions() == 1 && incomplete.excludedFiles() == 5;
        files.put(path, new byte[] {'a'});
        byte[] damaged = pack(files);
        HistoryReport report = rejectedImport(target, damaged);
        assert report.status() == HistoryReport.Status.DAMAGED && report.canRepair();
        assert report.attachments() == 1 && report.versions() == 1 && report.excludedFiles() == 5;
        assert report.photos() == 0 && report.reflections() == 0;
        assert target.latestEntries().isEmpty();
        target.importHistory(input(repair(target, damaged, report)));
        assert target.history(FIRST).size() == 1 && target.revisits(FIRST).isEmpty();
        assert target.readTextFile(target.history(FIRST).get(0)).text().equals("Intact");

        Files.write(root.resolve("source").resolve(path), new byte[] {'x'});
        HistoryReport local = source.inspectExport();
        assert local.canRepair() && local.attachments() == 1 && local.photos() == 0 && local.excludedFiles() == 5;
        Files.write(root.resolve("source").resolve(path), new byte[] {'y'});
        rejectExportRepair(source, local.fingerprint());
        ByteArrayOutputStream copy = new ByteArrayOutputStream();
        source.repairExport(source.inspectExport().fingerprint(), copy);
        assert target.importHistory(input(copy.toByteArray())).versions() == 1;
        assert source.history(FIRST).size() == 3;
    }

    static void truncatedTextFileExtension(Path root) throws IOException {
        for (int cut = 1; cut < TextFile.SUFFIX.length(); cut++) {
            truncatedTextFileExtension(root.resolve("cut-" + cut), cut);
        }
    }

    private static void truncatedTextFileExtension(Path root, int cut) throws IOException {
        Path journal = root.resolve("source");
        Journal source = new Journal(journal, CLOCK);
        Journal target = new Journal(root.resolve("target"), CLOCK);
        source.save(FIRST, 0, "", PhotoEdit.KEEP, TextFileTests.attach("notes.txt", "Intact"));
        Revision lost = source.save(FIRST, 1, "", PhotoEdit.KEEP, TextFileTests.attach("notes.txt", "Updated"));
        Map<String, byte[]> files = unpack(export(source));
        String path = "attachments/" + lost.attachment().fileName();
        String truncated = path.substring(0, path.length() - cut);
        files.put(truncated, files.remove(path));
        byte[] damaged = pack(files);

        HistoryReport archived = rejectedImport(target, damaged);
        Path moved = Files.move(journal.resolve(path), journal.resolve(truncated));
        HistoryReport local = rejectedExport(source);
        for (HistoryReport report : Arrays.asList(archived, local)) {
            assert report.status() == HistoryReport.Status.DAMAGED && report.canRepair()
                    : "A truncated .txt extension blocked recovery of the intact version: " + truncated;
            assert report.versions() == 1 && report.attachments() == 1;
            assert report.excludedFiles() == 2 : "Count both the misnamed TXT file and its version.";
        }
        target.importHistory(input(repair(target, damaged, archived)));
        assert target.history(FIRST).size() == 1;
        assert target.readTextFile(target.history(FIRST).get(0)).text().equals("Intact");

        Files.write(moved, new byte[] {1});
        rejectExportRepair(source, local.fingerprint());
        files.put(MANIFEST, legacyManifest(files.size() - 1));
        assertUnsafe(target, pack(files));
    }

    static void invalidTextFiles(Path root) throws IOException {
        Journal source = new Journal(root.resolve("source"), CLOCK);
        Journal target = new Journal(root.resolve("target"), CLOCK);
        source.save(FIRST, 0, "Intact", PhotoEdit.KEEP);
        Revision attached = source.save(FIRST, 1, "Edited", PhotoEdit.KEEP, TextFileTests.attach("notes.txt", "OK"));
        String path = "attachments/" + attached.attachment().fileName();
        Map<String, byte[]> files = unpack(export(source));
        byte[] original = files.remove(path);
        files.put("attachments/../outside.txt", original);
        assert !rejectedImport(target, pack(files)).canRepair();
        assert Files.notExists(root.resolve("target/outside.txt"));
        files.remove("attachments/../outside.txt");
        files.put(path, new byte[TextFile.MAX_BYTES + 1]);
        assert rejectedImport(target, pack(files)).versions() == 1;

        // Make a matching key for malformed UTF-8 so the encoding check must catch it on its own.
        byte[] invalid = {(byte) 0xc3};
        String key = Sha256.of(Files.write(root.resolve("invalid.txt"), invalid)) + ".txt";
        files.remove(path);
        files.put("attachments/" + key, invalid);
        String version = ENTRY + "2.rev";
        byte[] record = files.get(version);
        ByteBuffer fields = ByteBuffer.wrap(record);
        fields.position(Integer.BYTES + Long.BYTES + Short.BYTES); // Signature, date and empty photo key.
        int nameLength = fields.getShort();
        int nameStart = fields.position();
        fields.position(nameStart + nameLength + Short.BYTES);
        fields.put(key.getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        files.put(MANIFEST, legacyManifest(files.size() - 1));
        HistoryReport malformed = rejectedImport(target, pack(files));
        assert malformed.versions() == 1 && malformed.attachments() == 0;
        files.remove("attachments/" + key);
        files.put(path, original);
        fields.position(nameStart + nameLength + Short.BYTES);
        fields.put(attached.attachment().fileName().getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        record[nameStart] = '/';
        assert rejectedImport(target, pack(files)).versions() == 1;
        assert target.latestEntries().isEmpty();
    }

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
        for (HistoryReport report : Arrays.asList(source.inspectExport(), exported, checked, imported)) {
            assert report.status() == HistoryReport.Status.COMPLETE;
            assert report.versions() == 2 && report.reflections() == 1 && report.photos() == 1;
            assert report.excludedFiles() == 0 && !report.canRepair();
        }
        rejectExportRepair(source, source.inspectExport().fingerprint());
    }

    static void serializedHistoryException(Path root) throws IOException {
        Journal journal = twoEntries(root);
        Files.write(root.resolve("source").resolve(ENTRY + "1.rev"), new byte[] {0});
        try {
            export(journal);
            throw new AssertionError("A damaged journal was exported as complete.");
        } catch (Journal.InvalidHistoryException damaged) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
                output.writeObject(damaged);
            }
            try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
                HistoryReport copy = ((Journal.InvalidHistoryException) input.readObject()).report();
                assert copy.status() == HistoryReport.Status.DAMAGED && copy.canRepair();
                assert copy.versions() == 1 && copy.excludedFiles() == 1;
                assert copy.fingerprint().equals(damaged.report().fingerprint());
            } catch (ClassNotFoundException missing) {
                throw new AssertionError("Could not read the serialized history exception.", missing);
            }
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

    static void encryptedRepairs(Path root) throws IOException {
        char[] password = "Back up this journal".toCharArray();
        Journal source = new Journal(root.resolve("source"), CLOCK);
        Journal target = new Journal(root.resolve("target"), CLOCK);
        source.save(FIRST, 0, "Keep", PhotoEdit.KEEP);
        source.save(FIRST, 1, "Lost", PhotoEdit.KEEP);
        Map<String, byte[]> files = unpack(export(source));
        files.remove(ENTRY + "2.rev");
        byte[] incomplete = pack(files);

        ByteArrayOutputStream copy = new ByteArrayOutputStream();
        HistoryReport plain = rejectedImport(target, incomplete);
        target.repairHistory(input(incomplete), plain.fingerprint(), copy, null, password);
        CoreTests.expect(Journal.BackupPasswordException.class, () -> target.importHistory(input(copy.toByteArray())));
        assert target.inspectHistory(input(copy.toByteArray()), password).versions() == 1;

        // A valid encrypted container can still hold an incomplete ZIP. Its review must
        // identify the exact encrypted document, even if another contains the same ZIP.
        ByteArrayOutputStream wrapped = new ByteArrayOutputStream();
        EncryptedBackup.Writer writer = new EncryptedBackup.Writer(wrapped, password);
        writer.write(incomplete);
        writer.finish();
        byte[] encrypted = wrapped.toByteArray();
        HistoryReport checked = target.inspectHistory(input(encrypted), password);
        assert checked.canRepair() && checked.excludedFiles() == 1;
        assert checked.fingerprint().equals(Sha256.of(Files.write(root.resolve("source.thenfold"), encrypted)));
        copy.reset();
        CoreTests.expect(Journal.InvalidHistoryException.class, () ->
                target.repairHistory(input(encrypted), plain.fingerprint(), copy, password, password));
        CoreTests.expect(IllegalArgumentException.class, () ->
                target.repairHistory(input(encrypted), checked.fingerprint(), copy, password, null));
        assert copy.size() == 0;
        target.repairHistory(input(encrypted), checked.fingerprint(), copy, password, password);
        assert target.latestEntries().isEmpty();
        CoreTests.expect(Journal.BackupPasswordException.class, () -> target.importHistory(input(copy.toByteArray())));
        target.importHistory(input(copy.toByteArray()), password);
        assert target.history(FIRST).size() == 1 && target.history(FIRST).get(0).text().equals("Keep");

        Files.write(root.resolve("source").resolve(ENTRY + "2.rev"), new byte[0]);
        HistoryReport local = source.inspectExport();
        copy.reset();
        CoreTests.expect(Journal.InvalidHistoryException.class, () -> source.exportHistory(copy, password));
        assert copy.size() == 0;
        source.repairExport(local.fingerprint(), copy, password);
        CoreTests.expect(Journal.BackupPasswordException.class, () -> target.importHistory(input(copy.toByteArray())));
        assert target.importHistory(input(copy.toByteArray()), password).versions() == 1;
        assertClean(root.resolve("target"));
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

    static void miscapitalizedExtensions(Path root) throws IOException {
        Journal source = twoEntries(root);
        source.save(FIRST, 1, "Last edit", PhotoEdit.KEEP);
        Revisit kept = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "Still here");
        Revisit lost = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "Renamed");
        Map<String, byte[]> files = unpack(export(source));

        // Change only the extensions, both in the journal and in a repacked backup.
        Path journal = root.resolve("source");
        String reflection = ENTRY + "revisits/" + lost.id();
        Files.move(journal.resolve(ENTRY + "2.rev"), journal.resolve(ENTRY + "2.REV"));
        Files.move(journal.resolve(reflection + ".revisit"), journal.resolve(reflection + ".Revisit"));
        files.put(ENTRY + "2.REV", files.remove(ENTRY + "2.rev"));
        files.put(reflection + ".Revisit", files.remove(reflection + ".revisit"));
        byte[] damaged = pack(files);

        Journal target = new Journal(root.resolve("target"), CLOCK);
        HistoryReport local = source.inspectExport();
        HistoryReport archived = rejectedImport(target, damaged);
        assert local.canRepair() && archived.canRepair()
                : "Expected repair for both sources, got export " + local.status() + " and import " + archived.status();
        for (HistoryReport report : Arrays.asList(local, archived)) {
            assert report.status() == HistoryReport.Status.DAMAGED && report.excludedFiles() == 2;
            assert report.versions() == 2 && report.reflections() == 1;
        }

        for (byte[] copy : new byte[][] {repairedExport(source, local), repair(target, damaged, archived)}) {
            Journal restored = new Journal(Files.createTempDirectory(root, "restored-"), CLOCK);
            restored.importHistory(input(copy));
            assert restored.history(FIRST).size() == 1 && restored.history(FIRST).get(0).text().equals("One");
            assert restored.history(OTHER).size() == 1;
            assert restored.revisits(FIRST).size() == 1 && restored.revisits(FIRST).get(0).id().equals(kept.id());
        }
    }

    static void miscapitalizedRevisitsFolder(Path root) throws IOException {
        misplacedRevisitsFolder(root, ENTRY + "Revisits/");
    }

    static void misplacedRevisitsFolder(Path root, String folder) throws IOException {
        Journal source = twoEntries(root);
        Revisit lost = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "In the misplaced folder");
        Revisit kept = source.saveRevisit(OTHER, 1, UUID.randomUUID(), "Still here");
        Map<String, byte[]> files = unpack(export(source));

        Path journal = root.resolve("source");
        Path misplaced = Files.move(journal.resolve(ENTRY + "revisits"), journal.resolve(folder));
        String name = lost.id() + ".revisit";
        files.put(folder + name, files.remove(ENTRY + "revisits/" + name));

        Journal target = new Journal(root.resolve("target"), CLOCK);
        HistoryReport implicitFolder = rejectedImport(target, pack(files));
        files.put(folder, new byte[0]);
        byte[] damaged = pack(files);
        HistoryReport local = source.inspectExport();
        HistoryReport archived = rejectedImport(target, damaged);
        assert local.canRepair() && archived.canRepair()
                : "Expected repair for both sources, got export " + local.status() + " and import " + archived.status();
        for (HistoryReport report : Arrays.asList(rejectedExport(source), implicitFolder, archived)) {
            assert report.status() == HistoryReport.Status.DAMAGED && report.canRepair();
            assert report.excludedFiles() == 1;
            assert report.versions() == 2 && report.reflections() == 1;
        }

        for (byte[] copy : new byte[][] {repairedExport(source, local), repair(target, damaged, archived)}) {
            Journal restored = new Journal(Files.createTempDirectory(root, "restored-"), CLOCK);
            restored.importHistory(input(copy));
            assert restored.history(FIRST).size() == 1 && restored.revisits(FIRST).isEmpty();
            assert restored.history(OTHER).size() == 1 && restored.revisits(OTHER).size() == 1;
            assert restored.revisits(OTHER).get(0).id().equals(kept.id());
        }
        Files.write(misplaced.resolve(name), new byte[] {1});
        rejectExportRepair(source, local.fingerprint());
        files.put(MANIFEST, legacyManifest(4));
        assertUnsafe(target, pack(files));
    }

    static void misplacedReflection(Path root, String folder) throws IOException {
        Journal source = twoEntries(root);
        Revisit kept = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "Still here");
        Revisit moved = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "Misplaced");
        Map<String, byte[]> files = unpack(export(source));

        String name = moved.id() + ".revisit";
        Path entry = root.resolve("source").resolve(ENTRY);
        Path destination = Files.createDirectories(entry.resolve(folder));
        Path misplaced = Files.move(entry.resolve("revisits/" + name), destination.resolve(name));
        files.put(ENTRY + folder + name, files.remove(ENTRY + "revisits/" + name));
        byte[] damaged = pack(files);

        Journal target = new Journal(root.resolve("target"), CLOCK);
        HistoryReport local = source.inspectExport();
        HistoryReport archived = rejectedImport(target, damaged);
        assert local.canRepair() && archived.canRepair()
                : "Expected repair for both sources, got export " + local.status() + " and import " + archived.status();
        for (HistoryReport report : Arrays.asList(rejectedExport(source), archived)) {
            assert report.status() == HistoryReport.Status.DAMAGED && report.excludedFiles() == 1;
            assert report.versions() == 2 && report.reflections() == 1;
        }
        for (byte[] copy : new byte[][] {repairedExport(source, local), repair(target, damaged, archived)}) {
            Journal restored = new Journal(Files.createTempDirectory(root, "restored-"), CLOCK);
            restored.importHistory(input(copy));
            assert restored.history(FIRST).size() == 1 && restored.history(OTHER).size() == 1;
            assert restored.revisits(FIRST).size() == 1 && restored.revisits(FIRST).get(0).id().equals(kept.id());
        }
        Files.write(misplaced, new byte[] {1});
        rejectExportRepair(source, local.fingerprint());
        files.put(ENTRY + folder, new byte[0]);
        HistoryReport repacked = rejectedImport(target, pack(files));
        assert repacked.canRepair() && repacked.excludedFiles() == 1;
        files.put(MANIFEST, legacyManifest(4));
        assertUnsafe(target, pack(files));
    }

    static void misplacedVersion(Path root) throws IOException {
        Journal source = twoEntries(root);
        source.save(FIRST, 1, "Last edit", PhotoEdit.KEEP);
        Revisit kept = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "Still here");
        Map<String, byte[]> files = unpack(export(source));

        // Move the last version so no later version or reflection reveals the gap.
        Path entry = root.resolve("source").resolve(ENTRY);
        Path misplaced = Files.move(entry.resolve("2.rev"), entry.resolve("revisits/2.rev"));
        files.put(ENTRY + "revisits/2.rev", files.remove(ENTRY + "2.rev"));
        byte[] damaged = pack(files);

        Journal target = new Journal(root.resolve("target"), CLOCK);
        HistoryReport local = source.inspectExport();
        HistoryReport archived = rejectedImport(target, damaged);
        assert local.canRepair() && archived.canRepair()
                : "Expected repair for both sources, got export " + local.status() + " and import " + archived.status();
        for (HistoryReport report : Arrays.asList(rejectedExport(source), archived)) {
            assert report.status() == HistoryReport.Status.DAMAGED && report.excludedFiles() == 1;
            assert report.versions() == 2 && report.reflections() == 1;
        }
        for (byte[] copy : new byte[][] {repairedExport(source, local), repair(target, damaged, archived)}) {
            Journal restored = new Journal(Files.createTempDirectory(root, "restored-"), CLOCK);
            restored.importHistory(input(copy));
            assert restored.history(FIRST).size() == 1 && restored.history(FIRST).get(0).text().equals("One");
            assert restored.history(OTHER).size() == 1;
            assert restored.revisits(FIRST).size() == 1 && restored.revisits(FIRST).get(0).id().equals(kept.id());
        }
        Files.write(misplaced, new byte[] {1});
        rejectExportRepair(source, local.fingerprint());
        files.put(MANIFEST, legacyManifest(4));
        assertUnsafe(target, pack(files));
    }

    static void recordsInNestedPhotosFolders(Path root) throws IOException {
        for (String folder : new String[] {"photos/photos", ENTRY + "photos", ENTRY + "revisits/photos"}) {
            recordsWithoutEntryFolder(Files.createTempDirectory(root, "misplaced-"), folder);
        }
    }

    static void recordsWithoutEntryFolder(Path root, String folder) throws IOException {
        Path journal = root.resolve("source");
        Journal source = new Journal(journal, CLOCK);
        Revision first = source.save(FIRST, 0, "One", PhotoEdit.replace(input(PHOTO)));
        source.save(FIRST, 1, "Last edit", PhotoEdit.KEEP);
        source.save(OTHER, 0, "Other", PhotoEdit.KEEP);
        Revisit kept = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "Still here");
        Revisit moved = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "Misplaced");
        Map<String, byte[]> files = unpack(export(source));

        Files.createDirectories(journal.resolve(folder));
        for (String path : new String[] {ENTRY + "2.rev", ENTRY + "revisits/" + moved.id() + ".revisit"}) {
            Path file = journal.resolve(path);
            String misplaced = (folder.isEmpty() ? "" : folder + "/") + file.getFileName();
            Files.move(file, journal.resolve(misplaced));
            files.put(misplaced, files.remove(path));
        }
        byte[] damaged = pack(files);

        Journal target = new Journal(root.resolve("target"), CLOCK);
        HistoryReport local = source.inspectExport();
        HistoryReport archived = rejectedImport(target, damaged);
        assert local.canRepair() && archived.canRepair()
                : "Expected repair for records in " + folder + ", got export " + local.status()
                + " and import " + archived.status();
        for (HistoryReport report : Arrays.asList(rejectedExport(source), archived)) {
            assert report.status() == HistoryReport.Status.DAMAGED && report.excludedFiles() == 2;
            assert report.versions() == 2 && report.reflections() == 1 && report.photos() == 1;
        }
        for (byte[] copy : new byte[][] {repairedExport(source, local), repair(target, damaged, archived)}) {
            Journal restored = new Journal(Files.createTempDirectory(root, "restored-"), CLOCK);
            restored.importHistory(input(copy));
            assert restored.history(FIRST).size() == 1 && restored.history(FIRST).get(0).text().equals("One");
            assert Arrays.equals(Files.readAllBytes(restored.photoPath(first)), PHOTO);
            assert restored.history(OTHER).size() == 1;
            assert restored.revisits(FIRST).size() == 1 && restored.revisits(FIRST).get(0).id().equals(kept.id());
        }
        Files.write(journal.resolve(folder).resolve("2.rev"), new byte[] {1});
        rejectExportRepair(source, local.fingerprint());
        if (!folder.isEmpty()) {
            files.put(folder + "/", new byte[0]);
            HistoryReport repacked = rejectedImport(target, pack(files));
            assert repacked.canRepair() && repacked.excludedFiles() == 2;
            files.remove(folder + "/");
        }
        files.put(MANIFEST, legacyManifest(files.size() - 1));
        assertUnsafe(target, pack(files));
    }

    static void misplacedEntriesAfterRestart(Path root, String destination) throws IOException {
        twoEntries(root);
        Path journal = root.resolve("source");
        Files.move(journal.resolve("entries"), journal.resolve(destination));

        Journal reopened = new Journal(journal, CLOCK);
        HistoryReport report = rejectedExport(reopened);
        assert report.status() == HistoryReport.Status.UNSAFE && !report.canRepair();
        assert report.versions() == 0 && report.excludedFiles() == 2;
    }

    static void allEntriesNested(Path root) throws IOException {
        Journal source = new Journal(root, CLOCK);
        source.save(FIRST, 0, "One", PhotoEdit.KEEP);
        source.saveRevisit(FIRST, 1, UUID.randomUUID(), "Still here");
        Path nested = Files.createDirectory(root.resolve("entries/entries"));
        Files.move(root.resolve(ENTRY), nested.resolve(FIRST.toString()));

        HistoryReport report = rejectedExport(source);
        assert report.status() == HistoryReport.Status.UNSAFE && !report.canRepair();
        assert report.versions() == 0 && report.excludedFiles() == 2;
    }

    static void nestedEntryFolder(Path root) throws IOException {
        misplacedEntryFolder(root, "entries/" + OTHER + "/");
    }

    static void entryFolderInRevisits(Path root) throws IOException {
        misplacedEntryFolder(root, "entries/" + OTHER + "/revisits/");
    }

    static void entriesFolderInEntry(Path root) throws IOException {
        misplacedEntryFolder(root, "entries/" + OTHER + "/entries/");
    }

    static void entriesFolderInRevisits(Path root) throws IOException {
        misplacedEntryFolder(root, "entries/" + OTHER + "/revisits/entries/");
    }

    static void misplacedEntryFolder(Path root, String parent) throws IOException {
        Journal source = new Journal(root.resolve("source"), CLOCK);
        source.save(FIRST, 0, "One", PhotoEdit.KEEP);
        Revision other = source.save(OTHER, 0, "Other", PhotoEdit.replace(input(PHOTO)));
        Revisit lost = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "In the misplaced folder");
        Revisit kept = source.saveRevisit(OTHER, 1, UUID.randomUUID(), "Still here");
        Map<String, byte[]> files = unpack(export(source));

        Path journal = root.resolve("source");
        Path misplaced = Files.createDirectories(journal.resolve(parent)).resolve(FIRST.toString());
        Files.move(journal.resolve(ENTRY), misplaced);
        String renamed = parent + FIRST + "/";
        String reflection = "revisits/" + lost.id() + ".revisit";
        if (!parent.isEmpty()) {
            files.put(parent, new byte[0]);
        }
        files.put(renamed, new byte[0]);
        files.put(renamed + "revisits/", new byte[0]);
        files.put(renamed + "1.rev", files.remove(ENTRY + "1.rev"));
        files.put(renamed + reflection, files.remove(ENTRY + reflection));
        byte[] damaged = pack(files);

        Journal target = new Journal(root.resolve("target"), CLOCK);
        HistoryReport local = source.inspectExport();
        HistoryReport archived = rejectedImport(target, damaged);
        assert local.canRepair() && archived.canRepair()
                : "Expected repair for both sources, got export " + local.status() + " and import " + archived.status();
        files.keySet().removeIf(path -> path.endsWith("/"));
        HistoryReport implicitFolder = rejectedImport(target, pack(files));
        for (HistoryReport report : Arrays.asList(rejectedExport(source), implicitFolder, archived)) {
            assert report.status() == HistoryReport.Status.DAMAGED && report.excludedFiles() == 2;
            assert report.versions() == 1 && report.reflections() == 1 && report.photos() == 1;
        }
        for (byte[] copy : new byte[][] {repairedExport(source, local), repair(target, damaged, archived)}) {
            Journal restored = new Journal(Files.createTempDirectory(root, "restored-"), CLOCK);
            restored.importHistory(input(copy));
            assert restored.history(FIRST).isEmpty() && restored.revisits(FIRST).isEmpty();
            assert restored.history(OTHER).size() == 1 && restored.revisits(OTHER).size() == 1;
            assert Arrays.equals(Files.readAllBytes(restored.photoPath(other)), PHOTO);
            assert restored.revisits(OTHER).get(0).id().equals(kept.id());
        }
        Files.write(misplaced.resolve(reflection), new byte[] {1});
        rejectExportRepair(source, local.fingerprint());
        files.put(MANIFEST, legacyManifest(5));
        assertUnsafe(target, pack(files));
    }

    static void photosFolderInEntry(Path root) throws IOException {
        misplacedPhoto(root, ENTRY + "photos/");
    }

    static void photosFolderInRevisits(Path root) throws IOException {
        misplacedPhoto(root, ENTRY + "revisits/photos/");
    }

    static void photoWithoutFolder(Path root) throws IOException {
        for (String folder : new String[] {"", "entries/", ENTRY, ENTRY + "revisits/"}) {
            misplacedPhoto(Files.createTempDirectory(root, "misplaced-"), folder);
        }
    }

    static void misplacedPhoto(Path root, String folder) throws IOException {
        Journal source = new Journal(root.resolve("source"), CLOCK);
        source.save(FIRST, 0, "Before the photo", PhotoEdit.KEEP);
        Revision lost = source.save(FIRST, 1, "With photo", PhotoEdit.replace(input(new byte[] {8, 9})));
        source.saveRevisit(FIRST, 2, UUID.randomUUID(), "On the misplaced photo");
        Revision kept = source.save(OTHER, 0, "", PhotoEdit.replace(input(PHOTO)));
        Revisit reflection = source.saveRevisit(OTHER, 1, UUID.randomUUID(), "Still here");
        Map<String, byte[]> files = unpack(export(source));

        Path misplaced = Files.createDirectories(root.resolve("source").resolve(folder)).resolve(lost.photoKey());
        Files.move(source.photoPath(lost), misplaced);
        files.put(folder + lost.photoKey(), files.remove("photos/" + lost.photoKey()));

        Journal target = new Journal(root.resolve("target"), CLOCK);
        HistoryReport implicitFolder = rejectedImport(target, pack(files));
        if (!folder.isEmpty()) {
            files.put(folder, new byte[0]);
        }
        byte[] damaged = pack(files);
        HistoryReport local = rejectedExport(source);
        HistoryReport archived = rejectedImport(target, damaged);
        for (HistoryReport report : Arrays.asList(implicitFolder, archived, local)) {
            assert report.status() == HistoryReport.Status.DAMAGED && report.canRepair()
                    : "Expected repair for a photo at " + folder + lost.photoKey() + ", got export "
                    + local.status() + " with " + local.excludedFiles() + " exclusions and import " + archived.status() + ".";
            assert report.excludedFiles() == 3 : "Count the misplaced photo, its version and its reflection.";
            assert report.versions() == 2 && report.photos() == 1 && report.reflections() == 1;
        }
        for (byte[] copy : new byte[][] {repairedExport(source, local), repair(target, damaged, archived)}) {
            Journal restored = new Journal(Files.createTempDirectory(root, "restored-"), CLOCK);
            restored.importHistory(input(copy));
            assert restored.history(FIRST).size() == 1 && restored.revisits(FIRST).isEmpty();
            assert Files.notExists(restored.photoPath(lost));
            assert restored.history(OTHER).size() == 1;
            assert Arrays.equals(Files.readAllBytes(restored.photoPath(kept)), PHOTO);
            assert restored.revisits(OTHER).size() == 1 && restored.revisits(OTHER).get(0).id().equals(reflection.id());
        }
        Files.write(misplaced, new byte[] {9, 8});
        rejectExportRepair(source, local.fingerprint());
        files.put(MANIFEST, legacyManifest(7));
        assertUnsafe(target, pack(files));
    }

    static void renamedPhotosFolder(Path root) throws IOException {
        Journal source = twoEntries(root);
        source.save(FIRST, 1, "With photo", PhotoEdit.replace(input(PHOTO)));
        Path journal = root.resolve("source");
        Files.move(journal.resolve("photos"), journal.resolve("PHOTOS"));

        HistoryReport before = rejectedExport(source);
        assert before.canRepair() && before.versions() == 2 && before.excludedFiles() == 2;
        assert Files.notExists(journal.resolve("photos")) : "Inspection recreated the missing photos folder.";
        Journal reopened = new Journal(journal, CLOCK);
        HistoryReport after = rejectedExport(reopened);
        assert after.canRepair() && after.excludedFiles() == 2;
        assert before.fingerprint().equals(after.fingerprint());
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
        String photoKey = "a".repeat(64);
        for (String invalid : new String[] {"entries/../1.rev", "entries/broken/", "entries/broken/notes.txt",
                "entries/entries/subfolder/1.rev", "entries/entries/" + FIRST + "/notes.txt",
                "entries/photos/", "entries/photos/unrelated", "entries/photos/notes.txt",
                photoKey.substring(1), "entries/" + photoKey + "0", "unrelated/" + photoKey,
                "attachments/notes.tx", "attachments/" + photoKey + ".tmp", "attachments/../" + photoKey + ".tx",
                "revisits/", "revisits/notes.txt", "revisits/subfolder/1.rev",
                "revisits/" + FIRST + "/", "revisits/" + FIRST + "/notes.txt",
                "unrelated/1.rev", FIRST + "/notes.txt"}) {
            files.put(invalid, new byte[0]);
            assertUnsafe(target, pack(files));
            files.remove(invalid);
        }
        for (String invalid : new String[] {"../broken.rev", "subfolder/broken.rev", OTHER + "/notes.txt",
                "entries/", "entries/subfolder/1.rev", "entries/" + OTHER + "/notes.txt",
                "photos/", "photos/unrelated", "photos/notes.txt", "broken.txt"}) {
            files.put(ENTRY + invalid, new byte[0]);
            assertUnsafe(target, pack(files));
            files.remove(ENTRY + invalid);
        }
        String folder = ENTRY + "revisits/";
        for (String invalid : new String[] {"../broken.revisit", "subfolder/broken.revisit", OTHER + "/notes.txt",
                "entries/", "entries/subfolder/1.rev", "entries/" + OTHER + "/notes.txt",
                "photos/", "photos/unrelated", "photos/notes.txt", "revisits/", "revisits/notes.txt",
                "revisits/revisits/broken.revisit", "broken.txt"}) {
            files.put(folder + invalid, new byte[0]);
            assertUnsafe(target, pack(files));
            files.remove(folder + invalid);
        }
        for (String invalid : new String[] {"photos/../broken", "photos/subfolder/broken", "photos/broken.txt",
                "photos/subfolder/1.rev", "photos/" + FIRST + "/notes.txt",
                "photos/revisits/", "photos/revisits/notes.txt", "photos/revisits/subfolder/1.rev",
                "photos/photos/", "photos/photos/unrelated", "photos/photos/notes.txt", "photos/photos/photos/broken",
                "photos/entries/subfolder/1.rev", "photos/entries/" + FIRST + "/notes.txt"}) {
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
        try {
            target.repairHistory(input(original), report.fingerprint(), fullDestination());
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
        Path broken = Files.write(root.resolve("source").resolve(ENTRY + "1.rev"), new byte[] {0});
        HistoryReport report = rejectedExport(journal);
        assert report.status() == HistoryReport.Status.DAMAGED && report.canRepair();
        assert report.versions() == 1 && report.excludedFiles() == 1;
        Journal target = new Journal(root.resolve("target"), CLOCK);
        target.importHistory(input(repairedExport(journal, report)));
        assert target.history(FIRST).isEmpty() && target.history(OTHER).get(0).text().equals("Other");
        assert Arrays.equals(Files.readAllBytes(broken), new byte[] {0});
    }

    static void truncatedLocalVersion(Path root, boolean withPhoto) throws IOException {
        Journal source = twoEntries(root);
        source.save(FIRST, 1, "Day 12", withPhoto ? PhotoEdit.replace(input(PHOTO)) : PhotoEdit.KEEP);
        source.save(FIRST, 2, "Later", PhotoEdit.REMOVE);
        source.saveRevisit(FIRST, 2, UUID.randomUUID(), "During the trip");
        assert source.inspectExport().status() == HistoryReport.Status.COMPLETE;

        Path file = root.resolve("source").resolve(ENTRY + "2.rev");
        byte[] original = Files.readAllBytes(file);
        assert original[original.length - 1] == '2';
        byte[] shortened = Arrays.copyOf(original, original.length - 1); // "Day 1" is still valid UTF-8.
        Files.write(file, shortened);

        Journal reopened = new Journal(root.resolve("source"), CLOCK);
        assert reopened.history(FIRST, CLOCK.instant()).size() == 1;
        assert reopened.revisits(FIRST, CLOCK.instant()).isEmpty();
        LocalDate day = LocalDate.now(CLOCK);
        assert reopened.chronicleDiff(day, day, ZoneOffset.UTC).changes().size() == 2
                : "A broken version must stop the chain even when a later version is intact.";
        HistoryReport report = rejectedExport(reopened);
        assert report.status() == HistoryReport.Status.DAMAGED && report.canRepair();
        assert report.versions() == 2 && report.reflections() == 0 && report.photos() == 0;
        assert report.excludedFiles() == (withPhoto ? 4 : 3);
        Journal target = new Journal(root.resolve("target"), CLOCK);
        target.importHistory(input(repairedExport(reopened, report)));
        assert target.history(FIRST).size() == 1 && target.history(FIRST).get(0).text().equals("One");
        assert target.revisits(FIRST).isEmpty() && target.history(OTHER).size() == 1;
        assert Arrays.equals(Files.readAllBytes(file), shortened);
    }

    static void changedLocalReflection(Path root) throws IOException {
        Journal source = twoEntries(root);
        Revisit kept = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "Earlier");
        Revisit changed = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "At 10");
        assert source.inspectExport().status() == HistoryReport.Status.COMPLETE;

        Path file = root.resolve("source").resolve(ENTRY + "revisits/" + changed.id() + ".revisit");
        byte[] record = Files.readAllBytes(file);
        assert record[record.length - 1] == '0';
        record[record.length - 1] = '9'; // Same byte count, valid UTF-8, different time.
        Files.write(file, record);

        Journal reopened = new Journal(root.resolve("source"), CLOCK);
        CoreTests.expect(Journal.InvalidRecordException.class, () -> reopened.revisits(FIRST));
        CoreTests.expect(Journal.InvalidRecordException.class,
                () -> reopened.saveRevisit(FIRST, 1, changed.id(), "At 19"));
        List<Revisit> visible = reopened.revisits(FIRST, CLOCK.instant());
        assert visible.size() == 1 && visible.get(0).id().equals(kept.id());
        HistoryReport report = rejectedExport(reopened);
        assert report.status() == HistoryReport.Status.DAMAGED && report.canRepair();
        assert report.versions() == 2 && report.reflections() == 1 && report.excludedFiles() == 1;
        Journal target = new Journal(root.resolve("target"), CLOCK);
        target.importHistory(input(repairedExport(reopened, report)));
        assert target.revisits(FIRST).size() == 1 && target.revisits(FIRST).get(0).id().equals(kept.id());
        assert Arrays.equals(Files.readAllBytes(file), record);
    }

    static void movedLocalVersions(Path root) throws IOException {
        Journal source = twoEntries(root);
        source.save(FIRST, 1, "Two", PhotoEdit.KEEP, TextFileTests.attach("note.txt", "Intact"));
        source.save(FIRST, 2, "Three", PhotoEdit.KEEP, AttachmentEdit.REMOVE);
        source.saveRevisit(FIRST, 2, UUID.randomUUID(), "On the second version");
        source.saveRevisit(OTHER, 1, UUID.randomUUID(), "Still here");

        // Moving the whole journal is safe. Both entries still have consecutive filenames after the moves.
        Path directory = Files.move(root.resolve("source"), root.resolve("relocated"));
        Path second = directory.resolve(ENTRY + "2.rev");
        Files.move(second, directory.resolve("entries/" + OTHER + "/2.rev"));
        Files.move(directory.resolve(ENTRY + "3.rev"), second);

        Journal reopened = new Journal(directory, CLOCK);
        assert reopened.latestEntries().size() == 2;
        for (UUID id : List.of(FIRST, OTHER)) {
            assert reopened.history(id).size() == 1;
            assert reopened.history(id, CLOCK.instant()).size() == 1;
            CoreTests.expect(Journal.InvalidRecordException.class,
                    () -> reopened.save(id, 2, "Edit", PhotoEdit.KEEP));
            CoreTests.expect(Journal.InvalidRecordException.class,
                    () -> reopened.saveRevisit(id, 2, UUID.randomUUID(), "Wrong version"));
        }
        LocalDate day = LocalDate.now(CLOCK);
        assert reopened.chronicleDiff(day, day, ZoneOffset.UTC).changes().size() == 3;
        HistoryReport report = rejectedExport(reopened);
        assert report.versions() == 2 && report.reflections() == 1 && report.attachments() == 0;
        assert report.excludedFiles() == 4;
        Journal restored = new Journal(root.resolve("restored"), CLOCK);
        restored.importHistory(input(repairedExport(reopened, report)));
        assert restored.history(FIRST).size() == 1 && restored.history(OTHER).size() == 1;
        assert restored.revisits(FIRST).isEmpty() && restored.revisits(OTHER).size() == 1;
    }

    static void movedLocalReflections(Path root) throws IOException {
        Journal source = twoEntries(root);
        UUID moved = UUID.randomUUID();
        UUID renamed = UUID.randomUUID();
        UUID newId = UUID.randomUUID();
        source.saveRevisit(FIRST, 1, moved, "Moved");
        source.saveRevisit(FIRST, 1, renamed, "Renamed");
        Revisit kept = source.saveRevisit(OTHER, 1, UUID.randomUUID(), "Still here");
        Path directory = root.resolve("target");
        Journal target = new Journal(directory, CLOCK);
        target.importHistory(input(export(source)));
        Path first = directory.resolve(ENTRY + "revisits");
        Path other = directory.resolve("entries/" + OTHER + "/revisits");
        Files.move(first.resolve(moved + ".revisit"), other.resolve(moved + ".revisit"));
        Files.move(first.resolve(renamed + ".revisit"), first.resolve(newId + ".revisit"));

        CoreTests.expect(Journal.InvalidRecordException.class, () -> target.revisits(FIRST));
        CoreTests.expect(Journal.InvalidRecordException.class, () -> target.revisits(OTHER));
        CoreTests.expect(Journal.InvalidRecordException.class, () -> target.saveRevisit(OTHER, 1, moved, "Moved"));
        CoreTests.expect(Journal.InvalidRecordException.class, () -> target.saveRevisit(FIRST, 1, newId, "Renamed"));
        assert target.revisits(FIRST, CLOCK.instant()).isEmpty();
        List<Revisit> visible = target.revisits(OTHER, CLOCK.instant());
        assert visible.size() == 1 && visible.get(0).id().equals(kept.id());
        HistoryReport report = rejectedExport(target);
        assert report.versions() == 2 && report.reflections() == 1 && report.excludedFiles() == 2;
    }

    static void legacyLocalChecksums(Path root) throws IOException {
        Journal source = twoEntries(root);
        Revisit reflection = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "Older reflection");
        byte[] backup = export(source);
        Map<String, byte[]> files = unpack(backup);
        String version = ENTRY + "1.rev";
        String revisit = ENTRY + "revisits/" + reflection.id() + ".revisit";
        Path directory = root.resolve("source");
        for (String name : List.of(version, revisit)) {
            Files.write(directory.resolve(name), legacyRecord(files.get(name)));
        }

        Journal reopened = new Journal(directory, CLOCK);
        assert reopened.history(FIRST).get(0).text().equals("One");
        assert reopened.revisits(FIRST).get(0).id().equals(reflection.id());
        reopened.importHistory(input(backup));
        Map<String, byte[]> exported = unpack(export(reopened));
        for (String name : List.of(version, revisit)) {
            assert Arrays.equals(exported.get(name), files.get(name));
            Path file = directory.resolve(name);
            byte[] record = Files.readAllBytes(file);
            assert Arrays.equals(record, legacyRecord(files.get(name))) : "An existing record was rewritten.";
            record[record.length - 1] ^= 1;
            Files.write(file, record);
        }
        assert reopened.history(FIRST).isEmpty();
        CoreTests.expect(Journal.InvalidRecordException.class, () -> reopened.revisits(FIRST));
        CoreTests.expect(Journal.HistoryConflictException.class, () -> reopened.importHistory(input(backup)));
        assert rejectedExport(reopened).excludedFiles() == 2;
    }

    private static byte[] legacyRecord(byte[] payload) {
        byte[] checksum = Sha256.newDigest().digest(payload);
        return ByteBuffer.allocate(Integer.BYTES + checksum.length + payload.length)
                .putInt(0x54464331).put(checksum).put(payload).array(); // TFC1
    }

    static void damagedAfterImport(Path root) throws IOException {
        Journal source = twoEntries(root);
        Revisit reflection = source.saveRevisit(OTHER, 1, UUID.randomUUID(), "Day 12");
        String version = ENTRY + "1.rev";
        String revisit = "entries/" + OTHER + "/revisits/" + reflection.id() + ".revisit";
        byte[] backup = export(source);
        // The ZIP still contains the original version and reflection formats.
        Map<String, byte[]> files = unpack(backup);
        assert ByteBuffer.wrap(files.get(version)).getInt() == 0x54464c44;
        assert ByteBuffer.wrap(files.get(revisit)).getInt() == 0x54465256;

        Path target = root.resolve("target");
        Journal imported = new Journal(target, CLOCK);
        imported.importHistory(input(backup));
        assert imported.inspectExport().status() == HistoryReport.Status.COMPLETE;
        byte[] changed = Files.readAllBytes(target.resolve(version));
        changed[changed.length - 1] = '!';
        Files.write(target.resolve(version), changed);
        byte[] shortened = Files.readAllBytes(target.resolve(revisit));
        Files.write(target.resolve(revisit), Arrays.copyOf(shortened, shortened.length - 1));

        Journal reopened = new Journal(target, CLOCK);
        assert reopened.history(FIRST).isEmpty();
        List<Revision> latest = reopened.latestEntries();
        assert latest.size() == 1 && latest.get(0).entryId().equals(OTHER);
        CoreTests.expect(Journal.InvalidRecordException.class, () -> reopened.revisits(OTHER));
        HistoryReport report = rejectedExport(reopened);
        assert report.status() == HistoryReport.Status.DAMAGED && report.canRepair();
        assert report.versions() == 1 && report.reflections() == 0 && report.excludedFiles() == 2;
    }

    static void changedAfterInspection(Path root) throws IOException {
        Journal source = twoEntries(root);
        Path directory = root.resolve("source");
        String name = ENTRY + "1.rev";
        // An older record has no local checksum. It still must match the bytes that passed inspection.
        byte[] legacy = unpack(export(source)).get(name);
        Files.write(directory.resolve(name), legacy);
        HistoryRecords reviewed = HistoryRecords.inspect(directory);
        assert reviewed.exportReport().status() == HistoryReport.Status.COMPLETE;
        legacy[legacy.length - 1] = '!';
        Files.write(directory.resolve(name), legacy);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            HistoryBackup.write(reviewed, output);
            throw new AssertionError("A changed record received a new backup checksum.");
        } catch (Journal.InvalidRecordException expected) {
            assert !unpack(output.toByteArray()).containsKey(MANIFEST);
        }
    }

    static void repairExport(Path root) throws IOException {
        Journal source = new Journal(root.resolve("source"), CLOCK);
        Revision first = source.save(FIRST, 0, "One", PhotoEdit.replace(input(PHOTO)));
        Revisit kept = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "Still true");
        Revision lost = source.save(FIRST, 1, "Two", PhotoEdit.replace(input(new byte[] {8, 9})));
        source.save(FIRST, 2, "Three", PhotoEdit.REMOVE);
        source.saveRevisit(FIRST, 2, UUID.randomUUID(), "On the damaged photo");
        source.saveRevisit(FIRST, 3, UUID.randomUUID(), "After the gap");
        source.save(OTHER, 0, "", PhotoEdit.replace(input(PHOTO)));
        Revisit broken = source.saveRevisit(OTHER, 1, UUID.randomUUID(), "Broken");
        Path reflection = root.resolve("source/entries/" + OTHER + "/revisits/" + broken.id() + ".revisit");
        Files.write(reflection, new byte[3]);
        Files.write(source.photoPath(lost), new byte[] {9, 8});

        HistoryReport report = rejectedExport(source);
        assert report.versions() == 2 && report.reflections() == 1 && report.photos() == 1;
        assert report.excludedFiles() == 6 : "Count each omitted version, reflection and photo once.";
        byte[] copy = repairedExport(source, report);
        Map<String, byte[]> files = unpack(copy);
        assert files.size() == 5 && !files.containsKey("photos/" + lost.photoKey());
        assert ByteBuffer.wrap(files.get(MANIFEST)).getInt() == 2 : "The copy needs path-bound checksums.";
        Journal target = new Journal(root.resolve("target"), CLOCK);
        HistoryReport imported = target.importHistory(input(copy));
        assert imported.status() == HistoryReport.Status.COMPLETE && imported.excludedFiles() == 0;
        assert target.history(FIRST).size() == 1 && target.history(OTHER).size() == 1;
        assert target.history(FIRST).get(0).recordedAt().equals(first.recordedAt());
        assert Arrays.equals(PHOTO, Files.readAllBytes(target.photoPath(first)));
        assert target.revisits(FIRST).size() == 1 && target.revisits(FIRST).get(0).id().equals(kept.id());
        assert target.revisits(OTHER).isEmpty() && Files.notExists(target.photoPath(lost));
        assert source.history(FIRST).size() == 3 && source.revisits(FIRST).size() == 3;
        assert Arrays.equals(Files.readAllBytes(source.photoPath(lost)), new byte[] {9, 8});
        assert Files.size(reflection) == 3;
        assertClean(root.resolve("source"));
    }

    static void misnamedExportRecords(Path root) throws IOException {
        Journal source = twoEntries(root);
        source.save(FIRST, 1, "Two", PhotoEdit.KEEP);
        source.save(FIRST, 2, "Three", PhotoEdit.KEEP);
        Revisit lost = source.saveRevisit(FIRST, 1, UUID.randomUUID(), "Renamed");
        source.saveRevisit(OTHER, 1, UUID.randomUUID(), "In the renamed folder");
        Path folder = root.resolve("source").resolve(ENTRY);
        Files.move(folder.resolve("2.rev"), folder.resolve("02.rev"));
        Files.move(folder.resolve("revisits/" + lost.id() + ".revisit"), folder.resolve("revisits/broken.revisit"));
        Files.move(folder.resolveSibling(OTHER.toString()), folder.resolveSibling("broken"));

        HistoryReport report = rejectedExport(source);
        assert report.versions() == 1 && report.reflections() == 0 && report.excludedFiles() == 5;
        Journal target = new Journal(root.resolve("target"), CLOCK);
        target.importHistory(input(repairedExport(source, report)));
        assert target.history(FIRST).size() == 1 && target.revisits(FIRST).isEmpty();
        assert target.history(OTHER).isEmpty() && Files.exists(folder.resolve("02.rev"));
    }

    static void incompleteExport(Path root) throws IOException {
        Journal source = twoEntries(root);
        source.save(FIRST, 1, "Two", PhotoEdit.KEEP);
        source.save(FIRST, 2, "After the gap", PhotoEdit.KEEP);
        source.saveRevisit(FIRST, 3, UUID.randomUUID(), "Later");
        Revision lost = source.save(OTHER, 1, "", PhotoEdit.replace(input(PHOTO)));
        Files.delete(root.resolve("source").resolve(ENTRY + "2.rev"));
        Files.delete(source.photoPath(lost));

        HistoryReport report = rejectedExport(source);
        assert report.versions() == 2 && report.reflections() == 0 && report.photos() == 0;
        Journal target = new Journal(root.resolve("target"), CLOCK);
        target.importHistory(input(repairedExport(source, report)));
        assert target.history(FIRST).size() == 1 && target.history(OTHER).size() == 1;
        assert target.revisits(FIRST).isEmpty() && Files.notExists(target.photoPath(lost));
    }

    static void unsafeExport(Path root) throws IOException {
        Journal source = new Journal(root.resolve("source"), CLOCK);
        assert source.inspectExport().status() == HistoryReport.Status.COMPLETE;
        rejectExportRepair(source, null);
        source.save(FIRST, 0, "One", PhotoEdit.KEEP);
        Files.write(root.resolve("source").resolve(ENTRY + "1.rev"), new byte[0]);
        HistoryReport report = rejectedExport(source);
        assert report.status() == HistoryReport.Status.UNSAFE && !report.canRepair();
        rejectExportRepair(source, report.fingerprint());
    }

    static void exportFingerprint(Path root) throws IOException {
        Journal source = twoEntries(root);
        // A legacy entry can change its ID without invalidating the content checksum.
        String name = "entries/" + OTHER + "/1.rev";
        Files.write(root.resolve("source").resolve(name), legacyRecord(unpack(export(source)).get(name)));
        Revision lost = source.save(FIRST, 1, "With photo", PhotoEdit.replace(input(PHOTO)));
        Path photo = source.photoPath(lost);
        Files.write(photo, new byte[] {1, 2});
        HistoryReport reviewed = rejectedExport(source);
        assert reviewed.versions() == 2 && reviewed.photos() == 0 && reviewed.excludedFiles() == 2;

        Path entry = root.resolve("source/entries/" + OTHER);
        Path moved = Files.move(entry, entry.resolveSibling(UUID.randomUUID().toString()));
        assert source.inspectExport().versions() == reviewed.versions();
        rejectExportRepair(source, reviewed.fingerprint());
        Files.move(moved, entry);
        Files.write(photo, new byte[] {2, 1});
        assert source.inspectExport().excludedFiles() == reviewed.excludedFiles();
        rejectExportRepair(source, reviewed.fingerprint());

        // Restoring the same paths and bytes is sufficient, regardless of modification times.
        Files.write(photo, new byte[] {1, 2});
        Files.write(photo.resolveSibling("photo-extra.pending"), new byte[] {1});
        assert source.inspectExport().fingerprint().equals(reviewed.fingerprint());
        assert source.inspectHistory(input(repairedExport(source, reviewed))).versions() == 2;
    }

    static void failedExportRepair(Path root) throws IOException {
        Journal source = twoEntries(root);
        Path broken = root.resolve("source").resolve(ENTRY + "1.rev");
        byte[] original = Files.readAllBytes(broken);
        Files.write(broken, new byte[] {1});
        String fingerprint = rejectedExport(source).fingerprint();
        rejectExportRepair(source, null);
        Files.write(broken, new byte[] {2});
        rejectExportRepair(source, fingerprint);
        Files.write(broken, new byte[] {1});
        Path intact = root.resolve("source/entries/" + OTHER + "/1.rev");
        // Change the intact record without damaging it, so the reviewed counts still match.
        Journal alternate = new Journal(root.resolve("alternate"), CLOCK);
        alternate.save(OTHER, 0, "Ocean", PhotoEdit.KEEP);
        byte[] edited = Files.readAllBytes(root.resolve("alternate/entries/" + OTHER + "/1.rev"));
        Files.write(intact, edited);
        rejectExportRepair(source, fingerprint);

        HistoryReport current = source.inspectExport();
        try {
            source.repairExport(current.fingerprint(), fullDestination());
            throw new AssertionError("A failed export repair was reported as successful.");
        } catch (IOException expected) {
            assert expected.getMessage().equals("Destination full.");
        }
        assert Arrays.equals(edited, Files.readAllBytes(intact));
        assert Arrays.equals(new byte[] {1}, Files.readAllBytes(broken));
        assert source.inspectHistory(input(repairedExport(source, current))).status() == HistoryReport.Status.COMPLETE;
        Files.write(broken, original);
        rejectExportRepair(source, current.fingerprint());
        assert source.inspectExport().status() == HistoryReport.Status.COMPLETE;
    }

    private static OutputStream fullDestination() {
        return new OutputStream() {
            @Override
            public void write(int value) throws IOException {
                throw new IOException("Destination full.");
            }
        };
    }

    private static HistoryReport rejectedExport(Journal journal) throws IOException {
        HistoryReport checked = journal.inspectExport();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            journal.exportHistory(output);
            throw new AssertionError("A damaged journal was exported as complete.");
        } catch (Journal.InvalidHistoryException damaged) {
            assert output.size() == 0 : "A partial export was written.";
            assert checked.status() == damaged.report().status();
            assert Objects.equals(checked.fingerprint(), damaged.report().fingerprint());
            return damaged.report();
        }
    }

    private static void rejectExportRepair(Journal source, String fingerprint) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try {
            source.repairExport(fingerprint, output);
            throw new AssertionError("An ineligible export repair succeeded.");
        } catch (Journal.InvalidHistoryException expected) {
            assert output.size() == 0 : "An ineligible export repair wrote data.";
        }
    }

    private static byte[] repairedExport(Journal source, HistoryReport report) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        HistoryReport saved = source.repairExport(report.fingerprint(), output);
        assert report.fingerprint().equals(saved.fingerprint());
        return output.toByteArray();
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
