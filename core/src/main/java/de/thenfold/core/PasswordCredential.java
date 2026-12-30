package de.thenfold.core;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class PasswordCredential {
    private static final int FORMAT = 0x54465001;
    private static final int SALT_BYTES = 16;
    private static final int HASH_BYTES = 32;
    private static final int ITERATIONS = 600_000;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final byte[] salt;
    private final byte[] hash;

    private PasswordCredential(byte[] salt, byte[] hash) {
        this.salt = salt;
        this.hash = hash;
    }

    static PasswordCredential create(char[] password) throws IOException {
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        return new PasswordCredential(salt, derive(password, salt));
    }

    static PasswordCredential read(Path file) throws IOException {
        InputStream input;
        try {
            input = Files.newInputStream(file);
        } catch (NoSuchFileException missing) {
            return null;
        }
        try (DataInputStream record = new DataInputStream(input)) {
            if (record.readInt() != FORMAT) {
                throw new IOException("Unknown app password format.");
            }
            byte[] salt = new byte[SALT_BYTES];
            byte[] hash = new byte[HASH_BYTES];
            record.readFully(salt);
            record.readFully(hash);
            if (record.read() != -1) {
                throw new IOException("Unexpected data in the app password record.");
            }
            return new PasswordCredential(salt, hash);
        }
    }

    void write(Path file) throws IOException {
        Path directory = file.getParent();
        if (Files.notExists(directory)) {
            Files.createDirectories(directory);
        }
        Path pending = Files.createTempFile(directory, "app-password-", ".pending");
        boolean replaced = false;
        try {
            try (FileChannel channel = FileChannel.open(pending, StandardOpenOption.WRITE,
                         StandardOpenOption.TRUNCATE_EXISTING);
                 DataOutputStream record = new DataOutputStream(Channels.newOutputStream(channel))) {
                record.writeInt(FORMAT);
                record.write(salt);
                record.write(hash);
                record.flush();
                channel.force(true);
            }
            Files.move(pending, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            replaced = true;
        } finally {
            if (!replaced) {
                Files.deleteIfExists(pending);
            }
        }
    }

    boolean matches(char[] password) throws IOException {
        byte[] candidate = derive(password, salt);
        try {
            return MessageDigest.isEqual(hash, candidate);
        } finally {
            Arrays.fill(candidate, (byte) 0);
        }
    }

    /** Both the app credential and encrypted backup v1 use PBKDF2-HMAC-SHA256 with 600,000 iterations. */
    static byte[] derive(char[] password, byte[] salt) throws IOException {
        PBEKeySpec specification = new PBEKeySpec(password, salt, ITERATIONS, HASH_BYTES * Byte.SIZE);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(specification).getEncoded();
        } catch (GeneralSecurityException error) {
            throw new IOException("Could not derive a key from the password.", error);
        } finally {
            specification.clearPassword();
        }
    }
}
