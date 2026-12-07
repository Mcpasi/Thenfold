package de.thenfold.core;

import java.time.Instant;
import java.util.Comparator;
import java.util.UUID;

/** A dated reflection on one saved revision. */
public final class Revisit {
    public static final Comparator<Revisit> NEWEST_FIRST = Comparator
            .comparing(Revisit::recordedAt).reversed().thenComparing(Revisit::id);

    private final UUID id;
    private final UUID entryId;
    private final int revisionNumber;
    private final Instant recordedAt;
    private final String text;

    Revisit(UUID id, UUID entryId, int revisionNumber, Instant recordedAt, String text) {
        this.id = id;
        this.entryId = entryId;
        this.revisionNumber = revisionNumber;
        this.recordedAt = recordedAt;
        this.text = text;
    }

    public UUID id() {
        return id;
    }

    public UUID entryId() {
        return entryId;
    }

    public int revisionNumber() {
        return revisionNumber;
    }

    public Instant recordedAt() {
        return recordedAt;
    }

    public String text() {
        return text;
    }
}
