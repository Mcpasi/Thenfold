package de.thenfold.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Arrays;
import java.util.Base64;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static de.thenfold.core.CoreTests.expect;

final class EncryptedBackupTests {
    private static final char[] PASSWORD = " Forêt en été 🌳 ".toCharArray();
    private static final int SEGMENT = 64 * 1024;
    private static final int HEADER = 32;
    private static final int TAG = 16;

    static void androidBackup(Path root) throws IOException {
        // Empty journal exported through the Android 11 document picker. Keep this fixed
        // example so a format or key derivation change cannot pass by round trip alone.
        byte[] archive = Base64.getDecoder().decode(
                "VEhFTkZPTEQBsBfPn7OBeZBciM1Gbc4SIz7iWSzIvIqEpXOeEZu4dpXB7RFey5ElPxNWPx+2G1oa89"
                + "ywnNQJgUVthSoF1MEixAr41CGlx4SB/7bbDWhMfx4DILR0KV584Zf/Z22pB7NKxivgoQGGj8VlUMaP"
                + "PiQ4b27rNZ+5Oe2Ve3aybp+VpScWwTsTjXw2Us51waxlINkwT9ZwZ4LwSjfbqDgS4DLihfIyTRvLfr"
                + "DCEMRs2KywmY7m3nddNaqyFxwQgz+UVafNpQ==");
        Journal target = new Journal(root, Clock.systemUTC());
        HistoryReport report = target.importHistory(input(archive), "ThenfoldFixture2026".toCharArray());
        assert report.status() == HistoryReport.Status.COMPLETE && report.versions() == 0;
    }

    static void roundTrip(Path root) throws IOException {
        Journal source = new Journal(root.resolve("source"), Clock.systemUTC());
        Journal target = new Journal(root.resolve("target"), Clock.systemUTC());
        UUID id = UUID.randomUUID();
        TextFile notes = TextFileTests.file("déjà.txt", "\uFEFFHello\r\nWorld 👋\n");
        byte[] photo = new byte[3 * SEGMENT + 123];
        new Random(7).nextBytes(photo);
        source.save(id, 0, "Original", PhotoEdit.replace(input(photo)), AttachmentEdit.replace(notes));
        source.saveRevisit(id, 1, UUID.randomUUID(), "Still true");
        source.save(id, 1, "Updated", PhotoEdit.KEEP);

        ByteArrayOutputStream output = new ByteArrayOutputStream() {
            @Override
            public void close() {
                throw new AssertionError("Export closed the caller's stream.");
            }
        };
        HistoryReport saved = source.exportHistory(output, PASSWORD);
        byte[] archive = output.toByteArray();
        output.reset();
        source.exportHistory(output, PASSWORD);
        assert !Arrays.equals(Arrays.copyOf(archive, HEADER), Arrays.copyOf(output.toByteArray(), HEADER))
                : "Export reused the encryption header.";
        String raw = new String(archive, StandardCharsets.ISO_8859_1);
        assert !raw.contains(id.toString()) && !raw.contains("thenfold-history") && !raw.contains("attachments/");

        InputStream shortReads = new ByteArrayInputStream(archive) {
            @Override
            public synchronized int read(byte[] bytes, int offset, int length) {
                return super.read(bytes, offset, Math.min(37, length));
            }

            @Override
            public void close() {
                throw new AssertionError("Inspection closed the caller's stream.");
            }
        };
        HistoryReport checked = target.inspectHistory(shortReads, PASSWORD);
        assert target.latestEntries().isEmpty();
        for (HistoryReport report : Arrays.asList(saved, checked, target.importHistory(input(archive), PASSWORD),
                target.importHistory(input(archive), PASSWORD))) {
            assert report.status() == HistoryReport.Status.COMPLETE;
            assert report.versions() == 2 && report.photos() == 1;
            assert report.reflections() == 1 && report.attachments() == 1;
        }
        assert target.history(id).size() == 2 && target.revisits(id).size() == 1;
        assert target.revisits(id).get(0).revisionNumber() == 1;
        Revision restored = target.history(id).get(1);
        assert restored.text().equals("Updated") && restored.attachment().name().equals("déjà.txt");
        assert Arrays.equals(photo, Files.readAllBytes(target.photoPath(restored)));
        assert Arrays.equals(notes.bytes(), target.readTextFile(restored).bytes());

        Journal conflict = new Journal(root.resolve("conflict"), Clock.systemUTC());
        conflict.save(id, 0, "Local", PhotoEdit.KEEP);
        expect(Journal.HistoryConflictException.class, () -> conflict.importHistory(input(archive), PASSWORD));
        assert conflict.history(id).size() == 1 && conflict.history(id).get(0).text().equals("Local");
        assert Files.notExists(conflict.photoPath(restored));
    }

    static void interruptedExport(Path root) throws IOException {
        Journal journal = new Journal(root, Clock.systemUTC());
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        journal.exportHistory(output, PASSWORD);
        byte[] archive = output.toByteArray();

        // The ZIP headers and names need 130 bytes, then the manifest needs a version and a file count.
        for (int size = HEADER - 1; size < HEADER + TAG + 130 + 8; size++) {
            byte[] truncated = Arrays.copyOf(archive, size);
            expect(Journal.InvalidHistoryException.class, () -> journal.importHistory(input(truncated)));
            HistoryReport report = journal.inspectHistory(input(truncated));
            assert report.status() == HistoryReport.Status.UNSAFE && !report.canRepair();
        }
        // Even an empty journal has a ZIP to unlock when the export finished.
        expect(Journal.BackupPasswordException.class, () -> journal.importHistory(input(archive)));
    }

    static void interruptedSegments(Path root) throws IOException {
        Journal source = new Journal(root.resolve("source"), Clock.systemUTC());
        Journal target = new Journal(root.resolve("target"), Clock.systemUTC());
        byte[] photo = new byte[2 * SEGMENT + 123];
        new Random(9).nextBytes(photo);
        source.save(UUID.randomUUID(), 0, "Photo", PhotoEdit.replace(input(photo)));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        source.exportHistory(output, PASSWORD);
        byte[] archive = output.toByteArray();

        for (int segments = 1; segments <= 2; segments++) {
            int end = HEADER + segments * (SEGMENT + TAG);
            for (int extra = 0; extra < TAG; extra++) {
                byte[] truncated = Arrays.copyOf(archive, end + extra);
                expect(Journal.InvalidHistoryException.class, () -> target.importHistory(input(truncated)));
                HistoryReport report = target.inspectHistory(input(truncated));
                assert report.status() == HistoryReport.Status.UNSAFE && !report.canRepair();
            }
            // Either side of this gap can hold a final segment, including an empty one.
            for (int size : new int[] {end - 1, end + TAG}) {
                expect(Journal.BackupPasswordException.class,
                        () -> target.importHistory(new ByteArrayInputStream(archive, 0, size)));
            }
        }

        Path file = root.resolve("interrupted.thenfold");
        Files.write(file, Arrays.copyOf(archive, HEADER + 2 * (SEGMENT + TAG)));
        try (FileInputStream stream = new FileInputStream(file.toFile())) {
            expect(Journal.InvalidHistoryException.class, () -> target.importHistory(stream));
            assert stream.getChannel().position() < Files.size(file) : "The size check read the entire file.";
        }
        assert target.latestEntries().isEmpty();
    }

    static void boundedDocument(Path root) throws IOException {
        Journal source = new Journal(root.resolve("source"), Clock.systemUTC());
        Journal target = new Journal(root.resolve("target"), Clock.systemUTC());
        byte[] photo = new byte[SEGMENT];
        new Random(11).nextBytes(photo);
        UUID id = UUID.randomUUID();
        source.save(id, 0, "Photo", PhotoEdit.replace(input(photo)));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        source.exportHistory(output, PASSWORD);
        byte[] archive = output.toByteArray();

        // The document ends inside the second segment, but its backing file ends on a segment boundary.
        Path file = root.resolve("documents");
        Files.write(file, Arrays.copyOf(archive, HEADER + 2 * (SEGMENT + TAG)));
        try (InputStream document = document(file, archive.length)) {
            expect(Journal.BackupPasswordException.class, () -> target.importHistory(document));
        }
        try (InputStream document = document(file, archive.length)) {
            target.importHistory(document, PASSWORD);
            assert target.history(id).size() == 1;
        }

        // Conversely, bytes outside a truncated document cannot supply its missing final tag.
        Files.write(file, archive);
        try (InputStream document = document(file, HEADER + SEGMENT + TAG)) {
            expect(Journal.InvalidHistoryException.class, () -> target.importHistory(document));
        }
    }

    private static InputStream document(Path file, int length) throws IOException {
        return new FileInputStream(file.toFile()) {
            @Override
            public int read(byte[] bytes, int offset, int count) throws IOException {
                long remaining = length - getChannel().position();
                return remaining == 0 ? -1 : super.read(bytes, offset, (int) Math.min(count, remaining));
            }
        };
    }

    static void smallestBackup(Path root) throws IOException {
        // Store just the empty manifest without a ZIP data descriptor or extra fields.
        byte[] manifest = {0, 0, 0, 2, 0, 0, 0, 0};
        CRC32 crc = new CRC32();
        crc.update(manifest);
        ZipEntry entry = new ZipEntry("thenfold-history");
        entry.setMethod(ZipEntry.STORED);
        entry.setSize(manifest.length);
        entry.setCrc(crc.getValue());
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        EncryptedBackup.Writer encrypted = new EncryptedBackup.Writer(output, PASSWORD);
        try (ZipOutputStream zip = new ZipOutputStream(encrypted)) {
            zip.putNextEntry(entry);
            zip.write(manifest);
        }
        encrypted.finish();
        byte[] archive = output.toByteArray();
        assert archive.length == HEADER + TAG + 130 + manifest.length;

        Journal journal = new Journal(root, Clock.systemUTC());
        expect(Journal.BackupPasswordException.class, () -> journal.importHistory(input(archive)));
        HistoryReport report = journal.importHistory(input(archive), PASSWORD);
        assert report.status() == HistoryReport.Status.COMPLETE && report.versions() == 0;
    }

    static void rejectInvalid(Path root) throws IOException {
        Journal source = new Journal(root.resolve("source"), Clock.systemUTC());
        Journal target = new Journal(root.resolve("target"), Clock.systemUTC());
        UUID local = UUID.randomUUID();
        target.save(local, 0, "Only here", PhotoEdit.KEEP);
        byte[] photo = new byte[SEGMENT * 2 + 20];
        new Random(5).nextBytes(photo);
        Revision incoming = source.save(UUID.randomUUID(), 0, "Incoming", PhotoEdit.replace(input(photo)));
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        for (String invalid : new String[] {"", "short", "        ", "line\nbreak", "bad text\uD800"}) {
            expect(IllegalArgumentException.class, () -> source.exportHistory(output, invalid.toCharArray()));
            assert output.size() == 0 : "An invalid password wrote a backup.";
        }
        source.exportHistory(output, PASSWORD);
        byte[] archive = output.toByteArray();
        expect(Journal.BackupPasswordException.class, () -> target.importHistory(input(archive)));
        expect(Journal.BackupPasswordException.class,
                () -> target.importHistory(input(archive), "Another password".toCharArray()));
        for (int offset : new int[] {10, HEADER + 23, archive.length - 1}) {
            byte[] altered = archive.clone();
            altered[offset] ^= 1;
            expect(Journal.BackupPasswordException.class, () -> target.importHistory(input(altered), PASSWORD));
        }
        for (int size : new int[] {HEADER - 1, HEADER + SEGMENT + TAG, archive.length - 1, archive.length + 1}) {
            byte[] resized = Arrays.copyOf(archive, size);
            expect(Journal.BackupPasswordException.class, () -> target.importHistory(input(resized), PASSWORD));
        }
        byte[] reordered = archive.clone();
        System.arraycopy(archive, HEADER + SEGMENT + TAG, reordered, HEADER, SEGMENT + TAG);
        System.arraycopy(archive, HEADER, reordered, HEADER + SEGMENT + TAG, SEGMENT + TAG);
        expect(Journal.BackupPasswordException.class, () -> target.importHistory(input(reordered), PASSWORD));
        output.reset();
        source.exportHistory(output);
        expect(Journal.BackupPasswordException.class, () -> target.importHistory(input(output.toByteArray()), PASSWORD));
        assert target.latestEntries().size() == 1 && target.history(local).get(0).text().equals("Only here");
        assert Files.notExists(target.photoPath(incoming));
        try (Stream<Path> files = Files.list(root.resolve("target"))) {
            assert files.noneMatch(path -> path.getFileName().toString().startsWith("history-import-"))
                    : "A failed import left decrypted files behind.";
        }
    }

    static void segmentBoundary() throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        EncryptedBackup.Writer writer = new EncryptedBackup.Writer(output, PASSWORD);
        writer.write(42);
        writer.write(new byte[SEGMENT - 1]);
        byte[] interrupted = output.toByteArray();
        assert interrupted.length == HEADER + SEGMENT + TAG;
        writer.finish();
        assert output.size() == interrupted.length + TAG;
        ByteArrayOutputStream plain = new ByteArrayOutputStream();
        EncryptedBackup.decrypt(input(output.toByteArray()), plain, PASSWORD);
        assert plain.size() == SEGMENT && plain.toByteArray()[0] == 42;
        expect(Journal.BackupPasswordException.class, () -> EncryptedBackup.decrypt(input(interrupted), plain, PASSWORD));
    }

    private static ByteArrayInputStream input(byte[] bytes) {
        return new ByteArrayInputStream(bytes);
    }
}
