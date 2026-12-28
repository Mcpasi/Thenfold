package de.thenfold.core;

import java.time.Instant;
import java.util.Comparator;
import java.util.UUID;

public final class Revision {
    public static final Comparator<Revision> NEWEST_FIRST = Comparator
            .comparing(Revision::recordedAt).reversed().thenComparing(Revision::entryId);

    private final UUID entryId;
    private final int number;
    private final Instant recordedAt;
    private final String text;
    private final String photoKey;
    private final Attachment attachment;

    Revision(UUID entryId, int number, Instant recordedAt, String text, String photoKey) {
        this(entryId, number, recordedAt, text, photoKey, null);
    }

    Revision(UUID entryId, int number, Instant recordedAt, String text, String photoKey, Attachment attachment) {
        this.entryId = entryId;
        this.number = number;
        this.recordedAt = recordedAt;
        this.text = text;
        this.photoKey = photoKey;
        this.attachment = attachment;
    }

    public UUID entryId() {
        return entryId;
    }

    public int number() {
        return number;
    }

    public Instant recordedAt() {
        return recordedAt;
    }

    public String text() {
        return text;
    }

    public String photoKey() {
        return photoKey;
    }

    public boolean hasPhoto() {
        return photoKey != null;
    }

    public Attachment attachment() {
        return attachment;
    }
}
