package de.thenfold.core;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

final class TextFileTests {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 14);

    static void versions(Path root) throws IOException {
        UUID entry = UUID.randomUUID();
        Journal journal = on(root, DAY);
        TextFile notes = file("Café.TXT", "\uFEFFGrüße 👋\r\nNext line\n");
        Revision first = journal.save(entry, 0, "", PhotoEdit.KEEP, AttachmentEdit.replace(notes));
        assert first.attachment().name().equals("Café.TXT");
        assert journal.save(entry, 1, "", PhotoEdit.KEEP, AttachmentEdit.replace(notes)).number() == 1;
        try {
            journal.save(entry, 1, " ", PhotoEdit.KEEP, AttachmentEdit.REMOVE);
            throw new AssertionError("Removing the only content saved an empty version.");
        } catch (IllegalArgumentException expected) {
            assert journal.history(entry).size() == 1;
        }
        Journal reopened = on(root, DAY.plusDays(1));
        Revision second = reopened.save(entry, 1, "Photo", PhotoEdit.replace(new ByteArrayInputStream(new byte[] {1})));
        assert second.attachment().equals(first.attachment()) && second.hasPhoto();
        Revision third = reopened.save(entry, 2, "Photo", PhotoEdit.KEEP, attach("notes.txt", "New text"));
        assert third.number() == 3 && third.hasPhoto();
        assert reopened.save(entry, 3, "Photo", PhotoEdit.KEEP, AttachmentEdit.REMOVE).number() == 4;
        List<Revision> history = reopened.history(entry);
        assert history.size() == 4 && reopened.readTextFile(history.get(3)) == null;
        assert reopened.readTextFile(history.get(2)).text().equals("New text");
        assert reopened.readTextFile(history.get(1)).text().equals("Grüße 👋\r\nNext line\n");
        Revision asOf = reopened.latestEntries(DAY, ZoneOffset.UTC).get(0);
        assert asOf.number() == 1 && Arrays.equals(reopened.readTextFile(asOf).bytes(), notes.bytes());
        assert reopened.history(entry, DAY, ZoneOffset.UTC).size() == 1;
        try {
            reopened.save(entry, 3, "Stale", PhotoEdit.KEEP, AttachmentEdit.replace(notes));
            throw new AssertionError("An outdated attachment edit was accepted.");
        } catch (Journal.ConflictException expected) {
            assert reopened.latestEntries().get(0).attachment() == null;
        }
    }

    static void comparisons(Path root) throws IOException {
        UUID entry = UUID.randomUUID();
        Journal before = on(root, DAY.minusDays(1));
        Revision first = before.save(entry, 0, "Thought", PhotoEdit.KEEP, attach("notes.txt", "Quiet morning"));
        Journal journal = on(root, DAY);
        Revision second = journal.save(entry, 1, "Thought", PhotoEdit.KEEP, attach("notes.txt", "Bright morning!"));
        Revision third = journal.save(entry, 2, "Thought", PhotoEdit.KEEP, attach("today.txt", "Bright morning!"));
        journal.save(entry, 3, "Another thought", PhotoEdit.KEEP);
        journal.save(entry, 4, "Another thought", PhotoEdit.KEEP, AttachmentEdit.REMOVE);
        journal.saveRevisit(entry, 1, UUID.randomUUID(), "Still true");

        TextFileDiff selected = TextFileDiff.between(journal, first, third);
        assert selected.kind() == TextFileDiff.Kind.UPDATED;
        assert selected.before().name().equals("notes.txt") && selected.after().name().equals("today.txt");
        assert text(selected, TextDiff.Kind.REMOVED).equals("Quiet");
        assert text(selected, TextDiff.Kind.UNCHANGED).equals(" morning");
        assert text(selected, TextDiff.Kind.ADDED).equals("Bright!");
        assert TextFileDiff.between(journal, second, third).kind() == TextFileDiff.Kind.RENAMED;

        ChronicleDiff diff = journal.chronicleDiff(DAY, DAY, ZoneOffset.UTC);
        assert diff.changedEntries() == 1 && diff.thoughtChanges() == 1 && diff.textFileChanges() == 3;
        assert diff.reflections() == 1 && diff.photoChanges() == 0;
        assert diff.addedWords() == 5 && diff.removedWords() == 4;
        assert diff.changes().get(0).textFileDiff().kind() == TextFileDiff.Kind.REMOVED;
        assert diff.changes().get(1).textFileDiff().kind() == TextFileDiff.Kind.NONE;
        assert diff.changes().get(2).textFileDiff().kind() == TextFileDiff.Kind.RENAMED;
        ChronicleDiff.Change edit = diff.changes().get(3);
        assert edit.version() == 2 && edit.textDiff().isEmpty();
        assert text(edit.textFileDiff(), TextDiff.Kind.REMOVED).equals("Quiet");
        assert text(edit.textFileDiff(), TextDiff.Kind.ADDED).equals("Bright!");
        assert diff.changes().get(4).isReflection();
        assert diff.changes().get(4).textFileDiff().kind() == TextFileDiff.Kind.NONE;
        ChronicleDiff original = journal.chronicleDiff(DAY.minusDays(1), DAY.minusDays(1), ZoneOffset.UTC);
        assert original.addedWords() == 3 && original.textFileChanges() == 1;
        assert original.changes().get(0).textFileDiff().kind() == TextFileDiff.Kind.ADDED;
    }

    static void movedDivider(Path root) throws IOException {
        // The extra newline keeps the long body inside the comparison instead of a common suffix.
        checkMovedDivider(root, "", "\n", 0);
    }

    static void movedDividerWithWordEdit(Path root) throws IOException {
        checkMovedDivider(root, "Cloudy", "Sunny", 1);
    }

    private static void checkMovedDivider(Path root, String oldEnding, String newEnding, int replacements)
            throws IOException {
        UUID entry = UUID.randomUUID();
        String heading = "Saturday\n";
        String divider = "--------\n";
        String body = "We took the long way home today.\n".repeat(80);
        on(root, DAY.minusDays(1)).save(entry, 0, "", PhotoEdit.KEEP,
                attach("notes.txt", heading + divider + body + oldEnding));
        Journal journal = on(root, DAY);
        journal.save(entry, 1, "", PhotoEdit.KEEP, attach("notes.txt", divider + heading + body + newEnding));

        ChronicleDiff diff = journal.chronicleDiff(DAY, DAY, ZoneOffset.UTC);
        assert diff.textFileChanges() == 1 && diff.thoughtChanges() == 0;
        assert diff.addedWords() == replacements && diff.removedWords() == replacements
                : "Expected +" + replacements + " and -" + replacements + ", got +" + diff.addedWords()
                        + " and -" + diff.removedWords() + ".";
        TextFileDiff file = diff.changes().get(0).textFileDiff();
        assert text(file, TextDiff.Kind.UNCHANGED).equals(heading + body);
        assert text(file, TextDiff.Kind.REMOVED).equals(divider + oldEnding);
        assert text(file, TextDiff.Kind.ADDED).equals(divider + newEnding);
    }

    static void unreadableRenamedFile(Path root) throws IOException {
        UUID entry = UUID.randomUUID();
        Journal before = on(root, DAY.minusDays(1));
        Revision first = before.save(entry, 0, "", PhotoEdit.KEEP, attach("notes.txt", "Quiet morning"));
        Journal journal = on(root, DAY);
        Revision renamed = journal.save(entry, 1, "", PhotoEdit.KEEP, attach("today.txt", "Quiet morning"));
        TextFileDiff intact = TextFileDiff.between(journal, first, renamed);
        assert intact.kind() == TextFileDiff.Kind.RENAMED && intact.readable() && intact.parts().isEmpty();

        Path attachment = root.resolve("attachments").resolve(renamed.attachment().fileName());
        Files.write(attachment, "Sunny morning".getBytes(StandardCharsets.UTF_8));
        TextFileDiff damaged = TextFileDiff.between(journal, first, renamed);
        assert damaged.kind() == TextFileDiff.Kind.RENAMED;
        assert !damaged.readable() : "History treated a damaged renamed TXT file as readable.";
        assert damaged.parts().isEmpty();

        Files.delete(attachment);
        ChronicleDiff diff = journal.chronicleDiff(DAY, DAY, ZoneOffset.UTC);
        TextFileDiff missing = diff.changes().get(0).textFileDiff();
        assert missing.kind() == TextFileDiff.Kind.RENAMED;
        assert !missing.readable() : "Chronicle Diff treated a missing renamed TXT file as readable.";
        assert diff.textFileChanges() == 1 && diff.addedWords() == 0 && diff.removedWords() == 0;
    }

    static void unreadableKeptFile(Path root) throws IOException {
        UUID entry = UUID.randomUUID();
        Journal before = on(root, DAY.minusDays(1));
        Revision first = before.save(entry, 0, "Quiet morning", PhotoEdit.KEEP, attach("notes.txt", "Saved notes"));
        Journal journal = on(root, DAY);
        Revision edited = journal.save(entry, 1, "Bright morning", PhotoEdit.KEEP);
        TextFileDiff intact = TextFileDiff.between(journal, first, edited);
        assert intact.kind() == TextFileDiff.Kind.NONE && intact.readable() && intact.parts().isEmpty();

        Path attachment = root.resolve("attachments").resolve(first.attachment().fileName());
        Files.write(attachment, "Other notes".getBytes(StandardCharsets.UTF_8));
        TextFileDiff damaged = TextFileDiff.between(journal, first, edited);
        assert !damaged.readable() : "History treated a damaged TXT file as readable after a thought edit.";
        assert damaged.kind() == TextFileDiff.Kind.NONE && damaged.parts().isEmpty();

        Files.delete(attachment);
        ChronicleDiff diff = journal.chronicleDiff(DAY, DAY, ZoneOffset.UTC);
        TextFileDiff missing = diff.changes().get(0).textFileDiff();
        assert !missing.readable() : "Chronicle Diff treated a missing TXT file as readable after a thought edit.";
        assert missing.kind() == TextFileDiff.Kind.NONE && missing.parts().isEmpty();
        assert diff.textFileChanges() == 0 && diff.thoughtChanges() == 1;
        assert diff.addedWords() == 1 && diff.removedWords() == 1;
    }

    static void validation(Path root) throws IOException {
        byte[] limit = new byte[TextFile.MAX_BYTES];
        Arrays.fill(limit, (byte) 'a');
        TextFile valid = TextFile.read("max.txt", new ByteArrayInputStream(limit));
        valid.bytes()[0] = 'b';
        assert Arrays.equals(valid.bytes(), limit);
        for (String invalid : new String[] {"data.csv", "../../note.txt", "a\\b.txt", "a\nb.txt",
                "\uD800.txt", "\u202Etxt.exe.txt"}) {
            reject(invalid, limit);
        }
        reject("notes.txt", new byte[] {(byte) 0xc3});
        reject("notes.txt", new byte[] {65, 0, 66, 0});
        reject("notes.txt", Arrays.copyOf(limit, limit.length + 1));
        Journal journal = on(root, DAY);
        Revision empty = journal.save(UUID.randomUUID(), 0, "", PhotoEdit.KEEP, attach("empty.txt", ""));
        assert journal.readTextFile(empty).text().isEmpty();
        assert journal.chronicleDiff(DAY, DAY, ZoneOffset.UTC).textFileChanges() == 1;
    }

    static void damagedFile(Path root) throws IOException {
        Journal journal = on(root, DAY);
        UUID id = UUID.randomUUID();
        TextFile notes = file("notes.txt", "Quiet morning");
        Revision first = journal.save(id, 0, "Caption", PhotoEdit.KEEP, AttachmentEdit.replace(notes));
        Path attachment = root.resolve("attachments").resolve(first.attachment().fileName());
        Files.write(attachment, "Different".getBytes(StandardCharsets.UTF_8));
        ChronicleDiff diff = journal.chronicleDiff(DAY, DAY, ZoneOffset.UTC);
        assert !diff.changes().get(0).textFileDiff().readable();
        assert diff.addedWords() == 1 && diff.textFileChanges() == 1;
        assert journal.inspectExport().status() == HistoryReport.Status.UNSAFE;
        try {
            journal.save(id, 1, "New caption", PhotoEdit.KEEP);
            throw new AssertionError("A new version reused a damaged file.");
        } catch (Journal.InvalidRecordException expected) {
            assert journal.history(id).size() == 1;
        }
        assert journal.save(id, 1, "Caption", PhotoEdit.KEEP, AttachmentEdit.replace(notes)).number() == 1;
        assert journal.readTextFile(first).text().equals("Quiet morning");
        assert journal.inspectExport().status() == HistoryReport.Status.COMPLETE;
    }

    private static void reject(String name, byte[] bytes) throws IOException {
        try {
            TextFile.read(name, new ByteArrayInputStream(bytes));
            throw new AssertionError("Invalid TXT input was accepted.");
        } catch (Journal.InvalidRecordException | java.nio.charset.CharacterCodingException expected) {
            // Invalid metadata, size and encoding must all be rejected before saving.
        }
    }

    private static Journal on(Path root, LocalDate day) throws IOException {
        return new Journal(root, Clock.fixed(day.atStartOfDay().toInstant(ZoneOffset.UTC), ZoneOffset.UTC));
    }

    static AttachmentEdit attach(String name, String content) throws IOException {
        return AttachmentEdit.replace(file(name, content));
    }

    static TextFile file(String name, String content) throws IOException {
        return TextFile.read(name, new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)));
    }

    private static String text(TextFileDiff diff, TextDiff.Kind kind) {
        return diff.parts().stream().filter(part -> part.kind() == kind).map(TextDiff.Part::text)
                .collect(Collectors.joining());
    }
}
