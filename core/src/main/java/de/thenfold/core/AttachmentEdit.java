package de.thenfold.core;

import java.util.Objects;

/** The same edit determines both the draft preview and what is committed to a new version. */
public final class AttachmentEdit {
    public static final AttachmentEdit KEEP = new AttachmentEdit(true, null);
    public static final AttachmentEdit REMOVE = new AttachmentEdit(false, null);

    private final boolean keep;
    private final TextFile replacement;

    private AttachmentEdit(boolean keep, TextFile replacement) {
        this.keep = keep;
        this.replacement = replacement;
    }

    public static AttachmentEdit replace(TextFile file) {
        return new AttachmentEdit(false, Objects.requireNonNull(file));
    }

    public TextFile replacement() {
        return replacement;
    }

    public Attachment applyTo(Revision base) {
        if (replacement != null) {
            return replacement.attachment();
        }
        return keep && base != null ? base.attachment() : null;
    }
}
