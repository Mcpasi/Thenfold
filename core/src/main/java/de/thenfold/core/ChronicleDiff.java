package de.thenfold.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** All saved changes in a date range, including changes undone by a later edit. */
public final class ChronicleDiff {
    private final List<Change> changes;
    private final int changedEntries;
    private final int thoughtChanges;
    private final int reflections;
    private final int photoChanges;
    private final int textFileChanges;
    private final long addedWords;
    private final long removedWords;

    ChronicleDiff(List<Change> changes) {
        List<Change> ordered = new ArrayList<>(changes);
        ordered.sort(Change.NEWEST_FIRST);
        this.changes = Collections.unmodifiableList(ordered);

        Set<UUID> entries = new HashSet<>();
        int thoughts = 0;
        int replies = 0;
        int photos = 0;
        int files = 0;
        long added = 0;
        long removed = 0;
        for (Change change : changes) {
            if (change.isReflection()) {
                replies++;
            } else {
                entries.add(change.entryId());
                if (!change.textDiff().isEmpty()) {
                    thoughts++;
                }
                if (change.photoChange() != PhotoChange.NONE) {
                    photos++;
                }
                if (change.textFileDiff().kind() != TextFileDiff.Kind.NONE) {
                    files++;
                }
            }
            added += countWords(change.textDiff(), TextDiff.Kind.ADDED)
                    + countWords(change.textFileDiff().parts(), TextDiff.Kind.ADDED);
            removed += countWords(change.textDiff(), TextDiff.Kind.REMOVED)
                    + countWords(change.textFileDiff().parts(), TextDiff.Kind.REMOVED);
        }
        changedEntries = entries.size();
        thoughtChanges = thoughts;
        reflections = replies;
        photoChanges = photos;
        textFileChanges = files;
        addedWords = added;
        removedWords = removed;
    }

    private static long countWords(List<TextDiff.Part> parts, TextDiff.Kind kind) {
        long count = 0;
        for (TextDiff.Part part : parts) {
            if (part.kind() == kind) {
                count += TextDiff.wordCount(part.text());
            }
        }
        return count;
    }

    /** One change per saved version or reflection, newest first. */
    public List<Change> changes() {
        return changes;
    }

    /** Distinct entries created or edited. A reflection alone leaves its entry unchanged. */
    public int changedEntries() {
        return changedEntries;
    }

    /** Versions that added, edited or cleared a thought or caption. */
    public int thoughtChanges() {
        return thoughtChanges;
    }

    public int reflections() {
        return reflections;
    }

    public int photoChanges() {
        return photoChanges;
    }

    public int textFileChanges() {
        return textFileChanges;
    }

    public long addedWords() {
        return addedWords;
    }

    public long removedWords() {
        return removedWords;
    }

    public static final class Change {
        private static final Comparator<Change> NEWEST_FIRST = Comparator
                .comparing(Change::recordedAt).reversed().thenComparing(Change::entryId)
                .thenComparing(Comparator.comparingInt(Change::version).reversed())
                .thenComparing(change -> change.reflectionId, Comparator.nullsLast(Comparator.naturalOrder()));

        private final UUID entryId;
        private final Instant entryCreatedAt;
        private final Instant recordedAt;
        private final int version;
        private final UUID reflectionId;
        private final List<TextDiff.Part> textDiff;
        private final PhotoChange photoChange;
        private final TextFileDiff textFileDiff;

        Change(Instant entryCreatedAt, Revision previous, Revision current, TextFileDiff textFileDiff) {
            this.entryCreatedAt = entryCreatedAt;
            entryId = current.entryId();
            recordedAt = current.recordedAt();
            version = current.number();
            reflectionId = null;
            String before = previous == null ? "" : previous.text();
            textDiff = before.equals(current.text()) ? Collections.emptyList()
                    : TextDiff.between(before, current.text());
            photoChange = PhotoChange.between(previous, current);
            this.textFileDiff = textFileDiff;
        }

        Change(Instant entryCreatedAt, Revisit reflection) {
            this.entryCreatedAt = entryCreatedAt;
            entryId = reflection.entryId();
            recordedAt = reflection.recordedAt();
            version = reflection.revisionNumber();
            reflectionId = reflection.id();
            textDiff = TextDiff.between("", reflection.text());
            photoChange = PhotoChange.NONE;
            textFileDiff = TextFileDiff.NONE;
        }

        public UUID entryId() {
            return entryId;
        }

        public Instant entryCreatedAt() {
            return entryCreatedAt;
        }

        public Instant recordedAt() {
            return recordedAt;
        }

        /** The saved version, or the version a reflection refers to. */
        public int version() {
            return version;
        }

        public boolean isReflection() {
            return reflectionId != null;
        }

        /** Just the thought, caption or reflection. File contents are compared separately. */
        public List<TextDiff.Part> textDiff() {
            return textDiff;
        }

        public PhotoChange photoChange() {
            return photoChange;
        }

        public TextFileDiff textFileDiff() {
            return textFileDiff;
        }
    }
}
