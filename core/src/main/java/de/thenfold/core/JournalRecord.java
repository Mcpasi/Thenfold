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
    private static final int MAGIC = 0x54464331; // TFC1
    private static final int DIGEST_BYTES = 32;
    static final int HEADER_BYTES = Integer.BYTES + DIGEST_BYTES;

    private final byte[] bytes;
    private final int offset;
    private final byte[] checksum;

    private JournalRecord(byte[] bytes, boolean verify) throws IOException {
        this.bytes = bytes;
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes));
        byte[] expected = readHeader(input);
        offset = expected == null ? 0 : HEADER_BYTES;
        if (verify) {
            MessageDigest digest = Sha256.newDigest();
            digest.update(bytes, offset, bytes.length - offset);
            checksum = digest.digest();
            if (expected != null && !MessageDigest.isEqual(expected, checksum)) {
                throw new Journal.InvalidRecordException("The saved record checksum does not match.");
            }
        } else {
            checksum = null;
        }
    }

    static JournalRecord read(Path file, boolean verify) throws IOException {
        return new JournalRecord(Files.readAllBytes(file), verify);
    }

    int size() {
        return bytes.length - offset;
    }

    // Older journals and ZIP members start directly with the version or reflection signature.
    static byte[] readHeader(DataInputStream input) throws IOException {
        input.mark(Integer.BYTES);
        if (input.readInt() != MAGIC) {
            input.reset();
            return null;
        }
        byte[] expected = new byte[DIGEST_BYTES];
        input.readFully(expected);
        return expected;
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
            MessageDigest digest = Sha256.newDigest();
            try (FileOutputStream stream = new FileOutputStream(pending.toFile());
                 DataOutputStream output = new DataOutputStream(new BufferedOutputStream(
                         new DigestOutputStream(stream, digest)))) {
                // Reserve the header so the checksum and payload become visible in one atomic move.
                stream.getChannel().position(HEADER_BYTES);
                writer.write(output);
                output.flush();
                byte[] checksum = digest.digest();
                stream.getChannel().position(0);
                output.writeInt(MAGIC);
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
