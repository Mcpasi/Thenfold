package de.thenfold.core;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;

/** Local versions and reflections wrap the original backup record in a checksum header. */
final class JournalRecord {
    private static final int CONTENT_MAGIC = 0x54464331; // TFC1
    private static final int PATH_MAGIC = 0x54464332; // TFC2
    private static final int DIGEST_BYTES = 32;
    static final int HEADER_BYTES = Integer.BYTES + DIGEST_BYTES;

    private final byte[] bytes;
    private final int offset;
    private final byte[] checksum;

    private JournalRecord(Path file, byte[] bytes) throws IOException {
        this.bytes = bytes;
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes));
        int magic = input.readInt();
        // Older journals and ZIP members start directly with the version or reflection signature.
        byte[] expected = null;
        if (magic == CONTENT_MAGIC || magic == PATH_MAGIC) {
            expected = new byte[DIGEST_BYTES];
            input.readFully(expected);
        }
        offset = expected == null ? 0 : HEADER_BYTES;
        // Compare local and imported records at the same path regardless of their original headers.
        checksum = digest(startChecksum(file));
        if (expected != null) {
            byte[] actual = magic == CONTENT_MAGIC ? digest(Sha256.newDigest()) : checksum;
            if (!MessageDigest.isEqual(expected, actual)) {
                throw new Journal.InvalidRecordException("The saved record checksum does not match.");
            }
        }
    }

    static JournalRecord read(Path file) throws IOException {
        return new JournalRecord(file, Files.readAllBytes(file));
    }

    int size() {
        return bytes.length - offset;
    }

    private static MessageDigest startChecksum(Path file) throws Journal.InvalidRecordException {
        // Bind entries/<id>/<number>.rev or entries/<id>/revisits/<id>.revisit, independent of the journal root.
        int end = file.getNameCount();
        int start = end - (file.getFileName().toString().endsWith(Journal.REVISIT_EXTENSION) ? 4 : 3);
        if (start < 0 || !file.getName(start).toString().equals("entries")) {
            throw new Journal.InvalidRecordException("Invalid journal record path.");
        }
        String name = file.subpath(start, end).toString();
        return Sha256.forPath(name.replace(file.getFileSystem().getSeparator(), "/"));
    }

    private byte[] digest(MessageDigest digest) {
        digest.update(bytes, offset, size());
        return digest.digest();
    }

    byte[] checksum() {
        return checksum;
    }

    DataInputStream input() {
        return new DataInputStream(new ByteArrayInputStream(bytes, offset, size()));
    }

    void copyTo(OutputStream output) throws IOException {
        output.write(bytes, offset, size());
    }

    static void write(Path file, Writer writer) throws IOException {
        Path pending = Files.createTempFile(file.getParent(), "record-", ".pending");
        try {
            MessageDigest digest = startChecksum(file);
            try (FileOutputStream stream = new FileOutputStream(pending.toFile());
                 DataOutputStream output = new DataOutputStream(new BufferedOutputStream(
                         new DigestOutputStream(stream, digest)))) {
                // Reserve the header so the checksum and payload become visible in one atomic move.
                stream.getChannel().position(HEADER_BYTES);
                writer.write(output);
                output.flush();
                byte[] checksum = digest.digest();
                stream.getChannel().position(0);
                output.writeInt(PATH_MAGIC);
                output.write(checksum);
                output.flush();
                stream.getFD().sync();
            }
            Files.move(pending, file, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    interface Writer {
        void write(DataOutputStream output) throws IOException;
    }
}
