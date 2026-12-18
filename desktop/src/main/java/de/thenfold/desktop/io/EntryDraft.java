package de.thenfold.desktop.io;

import de.thenfold.core.Journal;
import de.thenfold.core.PhotoEdit;
import de.thenfold.core.Revision;

import java.awt.image.BufferedImage;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

/** Keep the exact photo the user previewed, even if the original moves before they save. */
public final class EntryDraft implements Closeable {
    private final DesktopData data;
    private final Revision base;
    private final UUID id;
    private Path replacement;
    private boolean removed;

    public EntryDraft(DesktopData data, Revision base) {
        this.data = data;
        this.base = base;
        id = base == null ? UUID.randomUUID() : base.entryId();
    }

    public Path photo() {
        return replacement != null || removed || base == null ? replacement : data.journal.photoPath(base);
    }

    public boolean changed(String text) {
        return replacement != null || removed || !text.equals(base == null ? "" : base.text());
    }

    public BufferedImage choose(Path source) throws IOException {
        Path pending = Files.createTempFile(data.directory, "draft-", ".photo");
        try {
            Files.copy(source, pending, StandardCopyOption.REPLACE_EXISTING);
            BufferedImage preview = Photos.read(pending, 560, 180);
            clearReplacement();
            replacement = pending;
            removed = false;
            return preview;
        } finally {
            if (replacement != pending) {
                Files.deleteIfExists(pending);
            }
        }
    }

    public void remove() throws IOException {
        clearReplacement();
        removed = base != null && base.hasPhoto();
    }

    public Revision save(String text) throws IOException {
        Journal journal = data.journal;
        int number = base == null ? 0 : base.number();
        if (replacement == null) {
            return journal.save(id, number, text, removed ? PhotoEdit.REMOVE : PhotoEdit.KEEP);
        }
        try (InputStream input = Files.newInputStream(replacement)) {
            return journal.save(id, number, text, PhotoEdit.replace(input));
        }
    }

    private void clearReplacement() throws IOException {
        if (replacement != null) {
            Files.deleteIfExists(replacement);
            replacement = null;
        }
    }

    @Override
    public void close() throws IOException {
        clearReplacement();
    }
}
