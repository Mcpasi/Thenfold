package de.thenfold.core;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.UUID;

final class ChronicleDiffTests {
    private static final LocalDate FROM = LocalDate.of(2026, 12, 14);
    private static final LocalDate TO = FROM.plusYears(1);
    private static final ZoneId UTC = ZoneOffset.UTC;

    static void annualOverview(Path directory) throws IOException {
        Journal earlier = on(directory, FROM.minusDays(1));
        Journal start = on(directory, FROM);
        Journal end = on(directory, TO);
        for (int i = 0; i < 49; i++) {
            UUID id = UUID.randomUUID();
            if (i < 20) {
                earlier.save(id, 0, "Before", PhotoEdit.KEEP);
            }
            String thought = i < 6 ? "A new thought" : "Another thought";
            start.save(id, i < 20 ? 1 : 0, thought, i < 30 ? photo(1) : PhotoEdit.KEEP);
            if (i < 20) {
                end.saveRevisit(id, 1, UUID.randomUUID(), "Remembered");
            }
        }

        ChronicleDiff diff = end.chronicleDiff(FROM, TO, UTC);
        assert diff.addedWords() == 124 && diff.removedWords() == 20;
        assert diff.changedEntries() == 49 && diff.thoughtChanges() == 49;
        assert diff.reflections() == 20 && diff.photoChanges() == 30;
        assert diff.changes().size() == 69;
    }

    static void countsEveryEdit(Path directory) throws IOException {
        UUID entry = UUID.randomUUID();
        Journal earlier = on(directory, FROM.minusDays(1));
        Revision first = earlier.save(entry, 0, "Clouds over the lake", PhotoEdit.KEEP);
        earlier.save(UUID.randomUUID(), 0, "An untouched entry", PhotoEdit.KEEP);
        on(directory, FROM).save(entry, 1, "Sun over the lake", PhotoEdit.KEEP);
        on(directory, FROM.plusDays(2)).save(UUID.randomUUID(), 0, "Another day", PhotoEdit.KEEP);
        Journal last = on(directory, TO);
        last.save(entry, 2, first.text(), PhotoEdit.KEEP);
        last.save(entry, 3, first.text(), PhotoEdit.KEEP);
        Journal later = on(directory, TO.plusDays(1));
        later.save(entry, 3, "Outside the period", PhotoEdit.KEEP);

        ChronicleDiff diff = later.chronicleDiff(FROM, TO, UTC);
        assert diff.changedEntries() == 2 && diff.thoughtChanges() == 3;
        assert diff.addedWords() == 4 && diff.removedWords() == 2;
        assert diff.reflections() == 0 && diff.photoChanges() == 0;
        assert diff.changes().size() == 3;
        ChronicleDiff.Change undo = diff.changes().get(0);
        assert undo.entryId().equals(entry) && undo.version() == 3;
        assert undo.entryCreatedAt().equals(first.recordedAt());
        assert text(undo, TextDiff.Kind.REMOVED).equals("Sun");
        assert text(undo, TextDiff.Kind.ADDED).equals("Clouds");
        assert text(diff.changes().get(1), TextDiff.Kind.ADDED).equals("Another day");
        ChronicleDiff.Change edit = diff.changes().get(2);
        assert edit.version() == 2;
        assert text(edit, TextDiff.Kind.REMOVED).equals("Clouds");
        assert text(edit, TextDiff.Kind.ADDED).equals("Sun");
        assert text(edit, TextDiff.Kind.UNCHANGED).equals(" over the lake");
        assert later.history(entry).size() == 4;
    }

    static void includesReflectionsOnOlderVersions(Path directory) throws IOException {
        UUID entry = UUID.randomUUID();
        Journal old = on(directory, FROM.minusDays(1));
        old.save(entry, 0, "First", PhotoEdit.KEEP);
        old.save(entry, 1, "Second", PhotoEdit.KEEP);
        old.saveRevisit(entry, 1, UUID.randomUUID(), "Before");
        Journal start = on(directory, FROM);
        UUID reply = UUID.randomUUID();
        start.saveRevisit(entry, 1, reply, "I remember.");
        start.saveRevisit(entry, 1, reply, "I remember.");
        on(directory, TO).saveRevisit(entry, 2, UUID.randomUUID(), "Still true!");
        Journal later = on(directory, TO.plusDays(1));
        later.saveRevisit(entry, 1, UUID.randomUUID(), "After");

        ChronicleDiff diff = later.chronicleDiff(FROM, TO, UTC);
        assert diff.changedEntries() == 0 && diff.thoughtChanges() == 0;
        assert diff.reflections() == 2 && diff.changes().size() == 2;
        assert diff.addedWords() == 4 && diff.removedWords() == 0;
        assert diff.changes().get(0).version() == 2;
        ChronicleDiff.Change earlier = diff.changes().get(1);
        assert earlier.isReflection() && earlier.version() == 1 && earlier.entryId().equals(entry);
        assert text(earlier, TextDiff.Kind.ADDED).equals("I remember.");
    }

    static void tracksPhotoChanges(Path directory) throws IOException {
        Journal journal = on(directory, FROM);
        UUID entry = UUID.randomUUID();
        journal.save(entry, 0, "", photo(1));
        journal.save(entry, 1, "New caption", photo(1));
        journal.save(entry, 2, "New caption", photo(2));
        journal.save(entry, 3, "New caption", PhotoEdit.REMOVE);
        ChronicleDiff diff = journal.chronicleDiff(FROM, FROM, UTC);
        assert diff.photoChanges() == 3 && diff.changedEntries() == 1;
        assert diff.thoughtChanges() == 1 && diff.addedWords() == 2 && diff.removedWords() == 0;
        assert diff.changes().size() == 4;
        assert diff.changes().get(0).photoChange() == PhotoChange.REMOVED;
        assert diff.changes().get(1).photoChange() == PhotoChange.REPLACED;
        assert diff.changes().get(1).textDiff().isEmpty();
        assert diff.changes().get(2).photoChange() == PhotoChange.NONE;
        assert diff.changes().get(3).photoChange() == PhotoChange.ADDED;
        assert diff.changes().get(3).textDiff().isEmpty();
    }

    static void localDay(Path directory) throws IOException {
        ZoneId zone = ZoneId.of("Europe/Berlin");
        LocalDate day = LocalDate.of(2026, 3, 29);
        UUID id = UUID.randomUUID();
        at(directory, "2026-03-28T22:59:59.999Z").save(id, 0, "Before", PhotoEdit.KEEP);
        at(directory, "2026-03-28T23:00:00Z").save(id, 1, "Start", PhotoEdit.KEEP);
        at(directory, "2026-03-29T21:59:59.999Z").saveRevisit(id, 1, UUID.randomUUID(), "End");
        Journal later = at(directory, "2026-03-29T22:00:00Z");
        later.save(id, 2, "Tomorrow", PhotoEdit.KEEP);
        later.saveRevisit(id, 2, UUID.randomUUID(), "Tomorrow");
        ChronicleDiff diff = later.chronicleDiff(day, day, zone);
        assert diff.changes().size() == 2 && diff.reflections() == 1;
        assert diff.addedWords() == 2 && diff.removedWords() == 1;
        assert text(diff.changes().get(0), TextDiff.Kind.ADDED).equals("End");
        assert text(diff.changes().get(1), TextDiff.Kind.REMOVED).equals("Before");
        assert later.chronicleDiff(day, day, UTC).reflections() == 2;
    }

    static void respectsVisibleHistory(Path directory) throws IOException {
        Journal journal = on(directory, FROM);
        UUID gap = UUID.randomUUID();
        journal.save(gap, 0, "Kept", PhotoEdit.KEEP);
        journal.save(gap, 1, "Missing", PhotoEdit.KEEP);
        journal.save(gap, 2, "Hidden", PhotoEdit.KEEP);
        journal.saveRevisit(gap, 3, UUID.randomUUID(), "Hidden reflection");
        Files.delete(directory.resolve("entries").resolve(gap.toString()).resolve("2.rev"));

        UUID future = UUID.randomUUID();
        on(directory, TO.plusDays(1)).save(future, 0, "Future", PhotoEdit.KEEP);
        journal.save(future, 1, "Backdated", PhotoEdit.KEEP);
        journal.saveRevisit(future, 1, UUID.randomUUID(), "Also hidden");
        ChronicleDiff diff = journal.chronicleDiff(FROM, TO, UTC);
        assert diff.changes().size() == 1 && diff.changedEntries() == 1 && diff.reflections() == 0;
        assert text(diff.changes().get(0), TextDiff.Kind.ADDED).equals("Kept");
    }

    static void preservesText(Path directory) throws IOException {
        Journal journal = on(directory, FROM);
        UUID id = UUID.randomUUID();
        String original = "Café  e\u0301té\n2026! 👋🏾 2️⃣";
        on(directory, FROM.minusDays(1)).save(id, 0, original, photo(1));
        journal.save(id, 1, "", PhotoEdit.KEEP);
        journal.save(id, 2, "👋🏾", PhotoEdit.KEEP);
        journal.save(id, 3, "👋🏻", PhotoEdit.KEEP);
        ChronicleDiff diff = journal.chronicleDiff(FROM, TO, UTC);
        assert diff.thoughtChanges() == 3 && diff.photoChanges() == 0;
        assert diff.removedWords() == 3 && diff.addedWords() == 0;
        assert text(diff.changes().get(2), TextDiff.Kind.REMOVED).equals(original);
        assert text(diff.changes().get(0), TextDiff.Kind.REMOVED).equals("👋🏾");
        assert text(diff.changes().get(0), TextDiff.Kind.ADDED).equals("👋🏻");
    }

    static void punctuationEmoji(Path directory) throws IOException {
        UUID id = UUID.randomUUID();
        on(directory, FROM.minusDays(1)).save(id, 0, "‼️Wait", PhotoEdit.KEEP);
        Journal journal = on(directory, FROM);
        journal.save(id, 1, "Wait⁉️", PhotoEdit.KEEP);

        ChronicleDiff diff = journal.chronicleDiff(FROM, FROM, UTC);
        assert diff.thoughtChanges() == 1;
        assert diff.addedWords() == 0 && diff.removedWords() == 0
                : "Expected no word changes but got " + diff.addedWords() + " added and "
                        + diff.removedWords() + " removed.";
        ChronicleDiff.Change edit = diff.changes().get(0);
        assert text(edit, TextDiff.Kind.UNCHANGED).equals("Wait");
        assert text(edit, TextDiff.Kind.REMOVED).equals("‼️");
        assert text(edit, TextDiff.Kind.ADDED).equals("⁉️");
    }

    static void informationEmoji(Path directory) throws IOException {
        UUID id = UUID.randomUUID();
        on(directory, FROM.minusDays(1)).save(id, 0, "ℹ️Note", PhotoEdit.KEEP);
        Journal journal = on(directory, FROM);
        journal.save(id, 1, "Note", PhotoEdit.KEEP);
        journal.save(id, 2, "Noteℹ️", PhotoEdit.KEEP);

        ChronicleDiff diff = journal.chronicleDiff(FROM, FROM, UTC);
        assert diff.thoughtChanges() == 2;
        assert diff.addedWords() == 0 && diff.removedWords() == 0
                : "Expected no word changes but got " + diff.addedWords() + " added and "
                        + diff.removedWords() + " removed.";
        ChronicleDiff.Change removal = diff.changes().get(1);
        ChronicleDiff.Change addition = diff.changes().get(0);
        assert text(removal, TextDiff.Kind.UNCHANGED).equals("Note");
        assert text(removal, TextDiff.Kind.REMOVED).equals("ℹ️");
        assert text(addition, TextDiff.Kind.UNCHANGED).equals("Note");
        assert text(addition, TextDiff.Kind.ADDED).equals("ℹ️");
    }

    static void movedEmoji(Path directory) throws IOException {
        UUID id = UUID.randomUUID();
        on(directory, FROM.minusDays(1)).save(id, 0, "Coffee ☕", PhotoEdit.KEEP);
        Journal journal = on(directory, FROM);
        journal.save(id, 1, "☕ Coffee", PhotoEdit.KEEP);

        ChronicleDiff diff = journal.chronicleDiff(FROM, FROM, UTC);
        assert diff.thoughtChanges() == 1;
        assert diff.addedWords() == 0 && diff.removedWords() == 0
                : "Expected no word changes but got " + diff.addedWords() + " added and "
                        + diff.removedWords() + " removed.";
        ChronicleDiff.Change edit = diff.changes().get(0);
        assert text(edit, TextDiff.Kind.UNCHANGED).equals("Coffee");
        assert text(edit, TextDiff.Kind.REMOVED).equals(" ☕");
        assert text(edit, TextDiff.Kind.ADDED).equals("☕ ");
    }

    static void blankLinesInLongEntry(Path directory) throws IOException {
        UUID id = UUID.randomUUID();
        String original = String.join("\n", Collections.nCopies(80, "We took the long way home today."));
        on(directory, FROM.minusDays(1)).save(id, 0, original, PhotoEdit.KEEP);
        Journal journal = on(directory, FROM);
        journal.save(id, 1, original.replace("\n", "\n\n"), PhotoEdit.KEEP);
        journal.save(id, 2, original, PhotoEdit.KEEP);

        ChronicleDiff diff = journal.chronicleDiff(FROM, FROM, UTC);
        assert diff.thoughtChanges() == 2;
        assert diff.addedWords() == 0 && diff.removedWords() == 0
                : "Expected no word changes but got " + diff.addedWords() + " added and "
                        + diff.removedWords() + " removed.";
        String blankLines = String.join("", Collections.nCopies(79, "\n"));
        ChronicleDiff.Change addition = diff.changes().get(1);
        assert text(addition, TextDiff.Kind.UNCHANGED).equals(original);
        assert text(addition, TextDiff.Kind.ADDED).equals(blankLines);
        assert text(addition, TextDiff.Kind.REMOVED).isEmpty();
        ChronicleDiff.Change undo = diff.changes().get(0);
        assert text(undo, TextDiff.Kind.UNCHANGED).equals(original);
        assert text(undo, TextDiff.Kind.REMOVED).equals(blankLines);
        assert text(undo, TextDiff.Kind.ADDED).isEmpty();
    }

    static void joinedLinesInLongEntry(Path directory) throws IOException {
        assertJoinedLines(directory.resolve("lines"), "\n");
        assertJoinedLines(directory.resolve("paragraphs"), "\n\n");
    }

    private static void assertJoinedLines(Path directory, String separator) throws IOException {
        UUID id = UUID.randomUUID();
        String original = String.join(separator, Collections.nCopies(80, "We saw the moon over the lake."));
        on(directory, FROM.minusDays(1)).save(id, 0, original, PhotoEdit.KEEP);
        Journal journal = on(directory, FROM);
        journal.save(id, 1, original.replace('\n', ' '), PhotoEdit.KEEP);

        ChronicleDiff diff = journal.chronicleDiff(FROM, FROM, UTC);
        assert diff.thoughtChanges() == 1;
        assert diff.addedWords() == 0 && diff.removedWords() == 0
                : "Expected no word changes but got " + diff.addedWords() + " added and "
                        + diff.removedWords() + " removed.";
        ChronicleDiff.Change edit = diff.changes().get(0);
        String breaks = String.join("", Collections.nCopies(79, separator));
        assert text(edit, TextDiff.Kind.UNCHANGED).equals(original.replace("\n", ""));
        assert text(edit, TextDiff.Kind.REMOVED).equals(breaks);
        assert text(edit, TextDiff.Kind.ADDED).equals(breaks.replace('\n', ' '));
    }

    static void repeatedWordEditsInLongEntry(Path directory) throws IOException {
        String original = String.join("\n", Collections.nCopies(80, "We took the long way home today."));
        ChronicleDiff.Change edit = assertEdit(directory, original, original.replace("long", "short"), 80, 80);
        assert text(edit, TextDiff.Kind.UNCHANGED).equals(original.replace("long", ""));
        assert text(edit, TextDiff.Kind.REMOVED).equals("long".repeat(80));
        assert text(edit, TextDiff.Kind.ADDED).equals("short".repeat(80));
    }

    static void punctuationInLongEntry(Path directory) throws IOException {
        String original = String.join("\n", Collections.nCopies(80, "We took the long way home today."));
        ChronicleDiff.Change edit = assertEdit(directory, original, original.replace('.', '!'), 0, 0);
        assert text(edit, TextDiff.Kind.UNCHANGED).equals(original.replace(".", ""));
        assert text(edit, TextDiff.Kind.REMOVED).equals(".".repeat(80));
        assert text(edit, TextDiff.Kind.ADDED).equals("!".repeat(80));
    }

    static void reorderedWordsInLongEntry(Path directory) throws IOException {
        String original = String.join("\n", Collections.nCopies(80, "We saw red birds and blue butterflies."));
        String edited = String.join("\n", Collections.nCopies(80, "We saw blue birds and two red butterflies."));
        ChronicleDiff.Change edit = assertEdit(directory, original, edited, 240, 160);
        assert text(edit, TextDiff.Kind.UNCHANGED).equals(original.replace("red", "").replace("blue", ""));
        assert text(edit, TextDiff.Kind.REMOVED).equals("redblue".repeat(80));
        assert text(edit, TextDiff.Kind.ADDED).equals("bluetwo red".repeat(80));
    }

    private static ChronicleDiff.Change assertEdit(Path directory, String before, String after,
                                                   int added, int removed) throws IOException {
        UUID id = UUID.randomUUID();
        on(directory, FROM.minusDays(1)).save(id, 0, before, PhotoEdit.KEEP);
        Journal journal = on(directory, FROM);
        journal.save(id, 1, after, PhotoEdit.KEEP);

        ChronicleDiff diff = journal.chronicleDiff(FROM, FROM, UTC);
        assert diff.thoughtChanges() == 1;
        assert diff.addedWords() == added && diff.removedWords() == removed
                : "Expected " + added + " words added and " + removed + " removed but got "
                        + diff.addedWords() + " added and " + diff.removedWords() + " removed.";
        return diff.changes().get(0);
    }

    static void emptyAndInvalidDates(Path directory) throws IOException {
        Journal journal = on(directory, FROM);
        ChronicleDiff empty = journal.chronicleDiff(FROM, TO, UTC);
        assert empty.changes().isEmpty() && empty.addedWords() == 0 && empty.removedWords() == 0;
        assert empty.changedEntries() == 0 && empty.thoughtChanges() == 0;
        assert empty.photoChanges() == 0 && empty.reflections() == 0;
        journal.save(UUID.randomUUID(), 0, "Today", PhotoEdit.KEEP);
        assert journal.chronicleDiff(TO, TO, UTC).changes().isEmpty();
        try {
            journal.chronicleDiff(TO, FROM, UTC);
            throw new AssertionError("A reversed date range must be rejected.");
        } catch (IllegalArgumentException expected) {
            // The start date cannot follow the end date.
        }
    }

    private static String text(ChronicleDiff.Change change, TextDiff.Kind kind) {
        StringBuilder text = new StringBuilder();
        for (TextDiff.Part part : change.textDiff()) {
            if (part.kind() == kind) {
                text.append(part.text());
            }
        }
        return text.toString();
    }

    private static PhotoEdit photo(int value) {
        return PhotoEdit.replace(new ByteArrayInputStream(new byte[] {(byte) value}));
    }

    private static Journal on(Path directory, LocalDate date) throws IOException {
        return new Journal(directory, Clock.fixed(date.atStartOfDay(UTC).toInstant(), UTC));
    }

    private static Journal at(Path directory, String instant) throws IOException {
        return new Journal(directory, Clock.fixed(Instant.parse(instant), UTC));
    }
}
