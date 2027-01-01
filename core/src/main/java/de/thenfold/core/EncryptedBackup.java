package de.thenfold.core;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

import javax.crypto.BadPaddingException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Encrypts the entire history ZIP, including its directory, in bounded authenticated segments. */
final class EncryptedBackup {
    private static final byte[] MAGIC = "THENFOLD".getBytes(StandardCharsets.US_ASCII);
    private static final byte VERSION = 1;
    private static final int PREFIX_BYTES = 7;
    private static final int HEADER_BYTES = MAGIC.length + 1 + 16 + PREFIX_BYTES;
    private static final int SEGMENT_BYTES = 64 * 1024;
    private static final int TAG_BYTES = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final byte[] header;
    private final SecretKeySpec key;
    private final Cipher cipher;
    private long index;

    private EncryptedBackup(byte[] header, char[] password) throws IOException {
        this.header = header;
        // Use the entire header as the PBKDF2 salt, separate from the 16-byte app credential salts.
        byte[] raw = PasswordCredential.derive(password, header);
        try {
            key = new SecretKeySpec(raw, "AES");
            cipher = Cipher.getInstance("AES/GCM/NoPadding");
        } catch (GeneralSecurityException error) {
            throw new IOException("Backup encryption is unavailable.", error);
        } finally {
            Arrays.fill(raw, (byte) 0);
        }
    }

    enum Detection { PLAIN, TRUNCATED, ENCRYPTED }

    static Detection detect(BufferedInputStream source) throws IOException {
        int minimum = HEADER_BYTES + HistoryBackup.MIN_ZIP_BYTES + TAG_BYTES;
        source.mark(minimum);
        try {
            for (byte value : MAGIC) {
                if (source.read() != value) {
                    return Detection.PLAIN;
                }
            }
            for (int i = MAGIC.length; i < minimum; i++) {
                if (source.read() == -1) {
                    return Detection.TRUNCATED;
                }
            }
            return Detection.ENCRYPTED;
        } finally {
            source.reset();
        }
    }

    private byte[] segment(int mode, byte[] bytes, int length, boolean last) throws IOException {
        if (index > 0xffff_ffffL) {
            throw new IOException("The encrypted backup is too large.");
        }
        // Bind position and finality to each tag. A full segment always needs a successor,
        // even when that means finishing with an authenticated empty segment.
        byte[] nonce = ByteBuffer.allocate(12)
                .put(header, HEADER_BYTES - PREFIX_BYTES, PREFIX_BYTES)
                .putInt((int) index++).put((byte) (last ? 1 : 0)).array();
        try {
            cipher.init(mode, key, new GCMParameterSpec(TAG_BYTES * Byte.SIZE, nonce));
            cipher.updateAAD(header);
            return cipher.doFinal(bytes, 0, length);
        } catch (BadPaddingException invalid) {
            throw new Journal.BackupPasswordException();
        } catch (GeneralSecurityException error) {
            throw new IOException("Could not process the encrypted backup.", error);
        }
    }

    private static byte[] readHeader(InputStream source) throws IOException {
        byte[] header = new byte[HEADER_BYTES];
        try {
            new DataInputStream(source).readFully(header);
        } catch (EOFException truncated) {
            throw new Journal.BackupPasswordException();
        }
        if (header[MAGIC.length] != VERSION) {
            throw new IOException("Unsupported encrypted backup version.");
        }
        return header;
    }

    static boolean hasRoomForFinalTag(InputStream source, long size) throws IOException {
        readHeader(source);
        if (size < 0) {
            // A streaming document provider may not expose the size. Count without buffering the archive.
            size = HEADER_BYTES;
            byte[] buffer = new byte[SEGMENT_BYTES];
            int read;
            while ((read = source.read(buffer)) != -1) {
                size += read;
            }
        }
        // Even an empty final segment needs its own tag after the last full segment.
        return (size - HEADER_BYTES) % (SEGMENT_BYTES + TAG_BYTES) >= TAG_BYTES;
    }

    static void decrypt(InputStream source, OutputStream zip, char[] password) throws IOException {
        byte[] header = readHeader(source);
        if (password == null || password.length == 0) {
            throw new Journal.BackupPasswordException();
        }
        EncryptedBackup backup = new EncryptedBackup(header, password);
        byte[] buffer = new byte[SEGMENT_BYTES + TAG_BYTES];
        int used = 0;
        while (true) {
            int read = source.read(buffer, used, buffer.length - used);
            if (read == -1) {
                if (used < TAG_BYTES) {
                    throw new Journal.BackupPasswordException();
                }
                zip.write(backup.segment(Cipher.DECRYPT_MODE, buffer, used, true));
                return;
            }
            used += read;
            if (used == buffer.length) {
                zip.write(backup.segment(Cipher.DECRYPT_MODE, buffer, used, false));
                used = 0;
            }
        }
    }

    static final class Writer extends OutputStream {
        private final OutputStream destination;
        private final EncryptedBackup backup;
        private final byte[] buffer = new byte[SEGMENT_BYTES];
        private int used;

        Writer(OutputStream destination, char[] password) throws IOException {
            if (!AppLock.isValidNewPassword(password)) {
                throw new IllegalArgumentException("Invalid backup password.");
            }
            this.destination = destination;
            byte[] header = new byte[HEADER_BYTES];
            RANDOM.nextBytes(header);
            System.arraycopy(MAGIC, 0, header, 0, MAGIC.length);
            header[MAGIC.length] = VERSION;
            backup = new EncryptedBackup(header, password);
            destination.write(header);
        }

        @Override
        public void write(int value) throws IOException {
            buffer[used++] = (byte) value;
            if (used == buffer.length) {
                send(false);
            }
        }

        @Override
        public void write(byte[] bytes, int offset, int length) throws IOException {
            while (length > 0) {
                int count = Math.min(buffer.length - used, length);
                System.arraycopy(bytes, offset, buffer, used, count);
                used += count;
                offset += count;
                length -= count;
                if (used == buffer.length) {
                    send(false);
                }
            }
        }

        private void send(boolean last) throws IOException {
            int size = used;
            used = 0;
            destination.write(backup.segment(Cipher.ENCRYPT_MODE, buffer, size, last));
        }

        // Only a successful ZIP export may write the authenticated end of the stream.
        void finish() throws IOException {
            send(true);
            destination.flush();
        }
    }
}
