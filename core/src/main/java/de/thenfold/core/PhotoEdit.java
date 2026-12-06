package de.thenfold.core;

import java.io.InputStream;
import java.util.Objects;

public final class PhotoEdit {
    public static final PhotoEdit KEEP = new PhotoEdit(true, null);
    public static final PhotoEdit REMOVE = new PhotoEdit(false, null);

    final boolean keep;
    final InputStream replacement;

    private PhotoEdit(boolean keep, InputStream replacement) {
        this.keep = keep;
        this.replacement = replacement;
    }

    public static PhotoEdit replace(InputStream image) {
        return new PhotoEdit(false, Objects.requireNonNull(image));
    }
}
