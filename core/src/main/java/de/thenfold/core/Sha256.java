package de.thenfold.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

final class Sha256 {
    private Sha256() { }

    // Local TFC2 records and ZIP manifest v2 use the same path, NUL separator and file bytes.
    static MessageDigest forPath(String name) {
        MessageDigest digest = newDigest();
        digest.update(name.getBytes(StandardCharsets.US_ASCII));
        digest.update((byte) 0);
        return digest;
    }

    static String of(Path file) throws IOException {
        MessageDigest digest = newDigest();
        try (DigestInputStream input = new DigestInputStream(Files.newInputStream(file), digest)) {
            byte[] buffer = new byte[64 * 1024];
            while (input.read(buffer) != -1) {
                // Reading the bytes updates the digest.
            }
        }
        return hex(digest);
    }

    static String hex(MessageDigest digest) {
        StringBuilder key = new StringBuilder(64);
        for (byte value : digest.digest()) {
            key.append(Character.forDigit((value & 0xf0) >>> 4, 16));
            key.append(Character.forDigit(value & 0x0f, 16));
        }
        return key.toString();
    }

    static MessageDigest newDigest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }
}
