package de.thenfold.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

final class Sha256 {
    private Sha256() { }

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
