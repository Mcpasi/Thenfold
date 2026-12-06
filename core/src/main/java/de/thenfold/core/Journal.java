package de.thenfold.core;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

public final class Journal {
    private static final int MAGIC = 0x54464c44;
    private static final Pattern PHOTO_KEY = Pattern.compile("[0-9a-f]{64}");
    private static final Object WRITE_LOCK = new Object();

    private final Path entries;
    private final Path photos;
    private final Path lockFile;
    private final Clock clock;

    public Journal(Path directory, Clock clock) throws IOException {
        this.clock = Objects.requireNonNull(clock);
        this.entries = Files.createDirectories(directory.resolve("entries"));
        this.photos = Files.createDirectories(directory.resolve("photos"));
        this.lockFile = directory.resolve("write.lock");
    }

    public List<Revision> latestEntries() throws IOException {
        List<Revision> latest = new ArrayList<>();
        try (DirectoryStream<Path> folders = Files.newDirectoryStream(entries, Files::isDirectory)) {
            for (Path folder : folders) {
                UUID id;
                try {
                    id = UUID.fromString(folder.getFileName().toString());
                } catch (IllegalArgumentException unknownFolder) {
                    continue;
                }
                Revision revision = latest(id, folder);
                if (revision != null) {
                    latest.add(revision);
                }
            }
        }
        latest.sort(Revision.NEWEST_FIRST);
        return Collections.unmodifiableList(latest);
    }

    public List<Revision> history(UUID entryId) throws IOException {
        Path folder = entries.resolve(entryId.toString());
        List<Revision> history = new ArrayList<>();
        for (int number : numbers(folder)) {
            history.add(read(entryId, number, folder));
        }
        return Collections.unmodifiableList(history);
    }

    public Path photoPath(Revision revision) {
        return revision.hasPhoto() ? photos.resolve(revision.photoKey()) : null;
    }

    public static boolean hasText(String text) {
        return text.codePoints().anyMatch(codePoint -> !Character.isWhitespace(codePoint)
                && !Character.isSpaceChar(codePoint));
    }

    /** Saves against the caller's known revision, using zero for a new entry. */
    public Revision save(UUID entryId, int baseNumber, String text, PhotoEdit edit) throws IOException {
        Objects.requireNonNull(text);
        Objects.requireNonNull(edit);
        Path folder = entries.resolve(entryId.toString());
        synchronized (WRITE_LOCK) {
            try (FileChannel lockChannel = FileChannel.open(lockFile,
                    StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                 FileLock ignored = lockChannel.lock()) {
                Revision base = latest(entryId, folder);
                int currentNumber = base == null ? 0 : base.number();
                if (baseNumber != currentNumber) {
                    throw new ConflictException();
                }

                String photoKey = edit.keep && base != null ? base.photoKey() : null;
                if (edit.replacement != null) {
                    photoKey = storePhoto(edit.replacement);
                }
                if (photoKey == null && !hasText(text)) {
                    throw new IllegalArgumentException("An entry needs text or a photo.");
                }
                if (base != null && text.equals(base.text()) && Objects.equals(photoKey, base.photoKey())) {
                    return base;
                }

                Revision revision = new Revision(entryId, Math.addExact(currentNumber, 1),
                        Instant.ofEpochMilli(clock.millis()), text, photoKey);
                write(Files.createDirectories(folder), revision);
                return revision;
            }
        }
    }

    private Revision latest(UUID id, Path folder) throws IOException {
        List<Integer> numbers = numbers(folder);
        return numbers.isEmpty() ? null : read(id, numbers.get(numbers.size() - 1), folder);
    }

    private static List<Integer> numbers(Path folder) throws IOException {
        List<Integer> numbers = new ArrayList<>();
        if (Files.notExists(folder)) {
            return numbers;
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.rev")) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                try {
                    int number = Integer.parseInt(name.substring(0, name.length() - 4));
                    if (number <= 0 || !name.equals(number + ".rev")) {
                        throw new NumberFormatException(name);
                    }
                    numbers.add(number);
                } catch (NumberFormatException invalid) {
                    throw new IOException("Invalid revision name: " + name, invalid);
                }
            }
        }
        Collections.sort(numbers);
        return numbers;
    }

    private static Revision read(UUID id, int number, Path folder) throws IOException {
        byte[] record = Files.readAllBytes(folder.resolve(number + ".rev"));
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(record))) {
            if (input.readInt() != MAGIC) {
                throw new IOException("Invalid revision format.");
            }
            Instant date = Instant.ofEpochMilli(input.readLong());
            String photo = input.readUTF();
            if (!photo.isEmpty() && !PHOTO_KEY.matcher(photo).matches()) {
                throw new IOException("Invalid photo key.");
            }
            byte[] text = new byte[input.available()];
            input.readFully(text);
            return new Revision(id, number, date, new String(text, StandardCharsets.UTF_8),
                    photo.isEmpty() ? null : photo);
        }
    }

    private static void write(Path folder, Revision revision) throws IOException {
        Path pending = Files.createTempFile(folder, "revision-", ".pending");
        try {
            try (FileOutputStream stream = new FileOutputStream(pending.toFile());
                 DataOutputStream output = new DataOutputStream(new BufferedOutputStream(stream))) {
                output.writeInt(MAGIC);
                output.writeLong(revision.recordedAt().toEpochMilli());
                output.writeUTF(revision.hasPhoto() ? revision.photoKey() : "");
                output.write(revision.text().getBytes(StandardCharsets.UTF_8));
                output.flush();
                stream.getFD().sync();
            }
            Files.move(pending, folder.resolve(revision.number() + ".rev"), StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private String storePhoto(InputStream input) throws IOException {
        MessageDigest digest = sha256();
        Path pending = Files.createTempFile(photos, "photo-", ".pending");
        try {
            try (FileOutputStream output = new FileOutputStream(pending.toFile())) {
                // The caller owns the source stream.
                DigestInputStream source = new DigestInputStream(input, digest);
                byte[] buffer = new byte[64 * 1024];
                int count;
                while ((count = source.read(buffer)) != -1) {
                    output.write(buffer, 0, count);
                }
                output.getFD().sync();
            }
            if (Files.size(pending) == 0) {
                throw new IOException("The photo is empty.");
            }
            StringBuilder key = new StringBuilder(64);
            for (byte value : digest.digest()) {
                key.append(Character.forDigit((value & 0xf0) >>> 4, 16));
                key.append(Character.forDigit(value & 0x0f, 16));
            }
            Path photo = photos.resolve(key.toString());
            if (Files.notExists(photo)) {
                Files.move(pending, photo, StandardCopyOption.ATOMIC_MOVE);
            }
            return key.toString();
        } finally {
            Files.deleteIfExists(pending);
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException unavailable) {
            throw new IllegalStateException(unavailable);
        }
    }

    public static final class ConflictException extends IOException {
        private ConflictException() {
            super("The entry was changed after this revision.");
        }
    }
}
