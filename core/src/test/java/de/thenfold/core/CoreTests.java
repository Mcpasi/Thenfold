package de.thenfold.core;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class CoreTests {
    private static final Instant FIRST_DATE = Instant.parse("2026-01-03T08:17:12Z");
    private static final Instant SECOND_DATE = Instant.parse("2026-01-05T13:22:05Z");
    private static final byte[] FIRST_PHOTO = {11, 12, 13, 14};
    private static final byte[] SECOND_PHOTO = {21, 22, 23, 24};

    public static void main(String[] args) throws Exception {
        run("Text, Datum und Revisionen überstehen einen Neustart", CoreTests::reopenJournal);
        run("Importierte Bilder bleiben in ihren Revisionen verfügbar", CoreTests::preservePhotos);
        run("Unveränderte Einträge erhalten keine zusätzliche Revision", CoreTests::skipUnchanged);
        run("Die Chronik zeigt den zuletzt gespeicherten Stand zuerst", CoreTests::orderChronicle);
        run("Veraltete Bearbeitungen überschreiben keine Revision", CoreTests::rejectStaleSave);
        run("Fehlgeschlagener Import legt keine Revision an", CoreTests::interruptedImport);
        run("Einträge brauchen einen Gedanken oder ein Bild", CoreTests::requireContent);
        run("Der Diff markiert hinzugefügte und entfernte Wörter", CoreTests::wordDiff);
        run("Diff erhält Zeilenumbrüche, Leerraum und Unicode", CoreTests::exactDiff);
        run("Der Diff verarbeitet auch große Änderungen", CoreTests::largeDiff);
        run("Der Diff markiert geänderte Länderflaggen vollständig", CoreTests::flagDiff);
        System.out.println("11 Tests bestanden.");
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
    }

    private static void flagDiff() {
        List<TextDiff.Part> diff = TextDiff.between("Reise 🇩🇪🇫🇷", "Reise 🇩🇰🇫🇷");
        assert diff.size() == 4;
        assert diff.get(0).kind() == TextDiff.Kind.UNCHANGED && diff.get(0).text().equals("Reise ")
                : "Unveränderter Anfang ist „" + diff.get(0).text() + "“";
        assert diff.get(1).kind() == TextDiff.Kind.REMOVED && diff.get(1).text().equals("🇩🇪");
        assert diff.get(2).kind() == TextDiff.Kind.ADDED && diff.get(2).text().equals("🇩🇰");
        assert diff.get(3).kind() == TextDiff.Kind.UNCHANGED && diff.get(3).text().equals("🇫🇷");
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
        System.out.println("OK  " + name);
    }

    private static void expect(Class<? extends Exception> type, CheckedAction action) throws IOException {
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

    private static void withJournal(JournalAction action) throws IOException {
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

    private interface CheckedAction {
        void run() throws IOException;
    }

    private interface JournalAction {
        void run(Path directory) throws IOException;
    }
}
