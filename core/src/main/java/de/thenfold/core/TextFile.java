package de.thenfold.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;

/** A bounded UTF-8 snapshot. Revisions only carry its attachment reference until opened or compared. */
public final class TextFile {
    public static final int MAX_BYTES = 64 * 1024;
    static final String SUFFIX = ".txt";
    private final Attachment attachment;
    private final byte[] bytes;
    private final String text;

    private TextFile(String name, byte[] bytes) throws IOException {
        this.bytes = bytes;
        MessageDigest digest = Sha256.newDigest();
        digest.update(bytes);
        attachment = new Attachment(name, Sha256.hex(digest) + SUFFIX);
        String decoded = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
        if (decoded.indexOf('\0') >= 0) {
            throw new Journal.InvalidRecordException("A TXT file cannot contain NUL bytes.");
        }
        // A byte order mark belongs in the original file but not in the preview or word comparison.
        text = decoded.startsWith("\uFEFF") ? decoded.substring(1) : decoded;
    }

    /** Reads the selected file once. The caller owns the stream. */
    public static TextFile read(String name, InputStream input) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (bytes.size() + count > MAX_BYTES) {
                throw new Journal.InvalidRecordException("The TXT file is too large.");
            }
            bytes.write(buffer, 0, count);
        }
        return new TextFile(name, bytes.toByteArray());
    }

    static TextFile load(Path folder, Attachment reference) throws IOException {
        Path path = folder.resolve(reference.fileName());
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw new Journal.InvalidRecordException("The TXT attachment is missing.");
        }
        try (InputStream input = Files.newInputStream(path)) {
            TextFile file = read(reference.name(), input);
            if (!file.attachment.equals(reference)) {
                throw new Journal.InvalidRecordException("The TXT attachment checksum does not match.");
            }
            return file;
        }
    }

    public Attachment attachment() {
        return attachment;
    }

    public String text() {
        return text;
    }

    InputStream input() {
        return new ByteArrayInputStream(bytes);
    }

    public byte[] bytes() {
        return bytes.clone();
    }
}
