package de.thenfold.core;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.CheckedInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;

/** Version 1 recorded just the file count. Version 2 also binds each file to its relative path. */
final class HistoryManifest {
    static final int HEADER_BYTES = 2 * Integer.BYTES; // Version and file count.
    private static final int VERSION = 2;
    private static final int DIGEST_BYTES = 32;

    final int count;
    private final Set<ByteBuffer> checksums = new HashSet<>();

    HistoryManifest(int count) {
        this.count = count;
    }

    static MessageDigest startChecksum(String name) {
        MessageDigest checksum = Sha256.newDigest();
        checksum.update(name.getBytes(StandardCharsets.US_ASCII));
        checksum.update((byte) 0);
        return checksum;
    }

    void add(byte[] checksum) throws ZipException {
        if (!checksums.add(ByteBuffer.wrap(checksum))) {
            throw new ZipException("Duplicate history checksum.");
        }
    }

    boolean hasChecksums() {
        return !checksums.isEmpty();
    }

    boolean accepts(byte[] checksum) {
        return !hasChecksums() || checksums.contains(ByteBuffer.wrap(checksum));
    }

    void write(DataOutputStream output) throws IOException {
        output.writeInt(VERSION);
        output.writeInt(count);
        for (ByteBuffer checksum : checksums) {
            output.write(checksum.array());
        }
    }

    static HistoryManifest read(CheckedInputStream checked, ZipEntry entry) throws IOException {
        DataInputStream input = new DataInputStream(checked);
        int version = input.readInt();
        int count = input.readInt();
        if (version != 1 && version != VERSION) {
            throw new ZipException("Unsupported history backup version.");
        }
        long size = HEADER_BYTES + (version == VERSION ? (long) count * DIGEST_BYTES : 0);
        if (count < 0 || entry.getSize() != size) {
            throw new ZipException("Invalid history backup manifest size.");
        }

        HistoryManifest manifest = new HistoryManifest(count);
        if (version == VERSION) {
            for (int i = 0; i < count; i++) {
                byte[] checksum = new byte[DIGEST_BYTES];
                input.readFully(checksum);
                manifest.add(checksum);
            }
        }
        if (input.read() != -1 || checked.getChecksum().getValue() != entry.getCrc()) {
            throw new ZipException("The history backup manifest is damaged.");
        }
        return manifest;
    }
}
