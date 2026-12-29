package de.thenfold.core;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/** Compares the attachment slot across two versions, even when the file was renamed. */
public final class TextFileDiff {
    public enum Kind { NONE, ADDED, REMOVED, UPDATED, RENAMED }

    static final TextFileDiff NONE = new TextFileDiff(Kind.NONE, null, null, Collections.emptyList(), true);

    private final Kind kind;
    private final Attachment before;
    private final Attachment after;
    private final List<TextDiff.Part> parts;
    private final boolean readable;

    private TextFileDiff(Kind kind, Attachment before, Attachment after, List<TextDiff.Part> parts, boolean readable) {
        this.kind = kind;
        this.before = before;
        this.after = after;
        this.parts = parts;
        this.readable = readable;
    }

    /** A null earlier version represents a new entry. */
    public static TextFileDiff between(Journal journal, Revision earlier, Revision later) {
        Attachment before = earlier == null ? null : earlier.attachment();
        Attachment after = later.attachment();
        if (before == null && after == null) {
            return NONE;
        }
        Kind kind;
        if (before == null) {
            kind = Kind.ADDED;
        } else if (after == null) {
            kind = Kind.REMOVED;
        } else if (before.fileName().equals(after.fileName())) {
            kind = before.name().equals(after.name()) ? Kind.NONE : Kind.RENAMED;
        } else {
            kind = Kind.UPDATED;
        }
        try {
            if (kind == Kind.NONE || kind == Kind.RENAMED) {
                // Both versions point to the same stored copy. Verify it once.
                journal.readTextFile(later);
                return kind == Kind.NONE ? NONE : new TextFileDiff(kind, before, after, Collections.emptyList(), true);
            }
            String oldText = before == null ? "" : journal.readTextFile(earlier).text();
            String newText = after == null ? "" : journal.readTextFile(later).text();
            return new TextFileDiff(kind, before, after, TextDiff.between(oldText, newText), true);
        } catch (IOException damaged) {
            // Do not mistake a missing or damaged file for a deletion, or hide other changes.
            return new TextFileDiff(kind, before, after, Collections.emptyList(), false);
        }
    }

    public Kind kind() {
        return kind;
    }

    public Attachment before() {
        return before;
    }

    public Attachment after() {
        return after;
    }

    public List<TextDiff.Part> parts() {
        return parts;
    }

    public boolean readable() {
        return readable;
    }
}
