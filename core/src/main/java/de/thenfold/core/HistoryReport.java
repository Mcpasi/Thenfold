package de.thenfold.core;

import java.io.Serializable;

/** The result of checking a history. Counts describe only the records that can stay together. */
public final class HistoryReport implements Serializable {
    private static final long serialVersionUID = 1L;

    public enum Status { COMPLETE, DAMAGED, UNSAFE }

    private final Status status;
    private final int versions;
    private final int reflections;
    private final int photos;
    private final int attachments;
    private final int excludedFiles;
    private final String fingerprint;

    HistoryReport(Status status, int versions, int reflections, int photos, int attachments,
                  int excludedFiles, String fingerprint) {
        this.status = status;
        this.versions = versions;
        this.reflections = reflections;
        this.photos = photos;
        this.attachments = attachments;
        this.excludedFiles = excludedFiles;
        this.fingerprint = fingerprint;
    }

    static HistoryReport unsafe() {
        return new HistoryReport(Status.UNSAFE, 0, 0, 0, 0, 0, null);
    }

    public Status status() {
        return status;
    }

    public int versions() {
        return versions;
    }

    public int reflections() {
        return reflections;
    }

    public int photos() {
        return photos;
    }

    /** Distinct attachment files referenced by retained versions. */
    public int attachments() {
        return attachments;
    }

    /** Includes omitted dependencies and any files counted in the manifest but missing from the ZIP. */
    public int excludedFiles() {
        return excludedFiles;
    }

    /** A damaged journal or incomplete archive can still contain independently verifiable records. */
    public boolean canRepair() {
        return status != Status.COMPLETE && versions > 0 && fingerprint != null;
    }

    /** Identifies the exact source checked before the user chose a destination for repair. */
    public String fingerprint() {
        return fingerprint;
    }
}
