package de.thenfold.core;

import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.regex.Pattern;
import java.util.zip.CRC32;
import java.util.zip.CheckedInputStream;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

final class HistoryBackup implements AutoCloseable {
    private static final String MANIFEST = "thenfold-history";
    private static final String FINDER_METADATA = ".DS_Store";
    private static final String APPLEDOUBLE_DIRECTORY = "__MACOSX/";
    private static final int FORMAT_VERSION = 1;
    private static final Pattern CURRENT_DIRECTORY_COMPONENTS = Pattern.compile("(^|/)(?:\\./)+");
    private static final Pattern MANIFEST_PATH = Pattern.compile("(?:(?![A-Za-z]:|\\.{1,2}/)[^/\\\\]+/)?" + MANIFEST);
    private static final String UUID_NAME = "[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}";
    private static final Pattern RECORD_NAME = Pattern.compile(
            "entries/" + UUID_NAME + "/(?:[1-9][0-9]{0,9}\\.rev|revisits/" + UUID_NAME + "\\.revisit)"
                    + "|photos/[0-9a-f]{64}");
    private static final Pattern DIRECTORY_NAME = Pattern.compile(
            "entries/(?:" + UUID_NAME + "/(?:revisits/)?)?|photos/");

    final Path directory;

    HistoryBackup(Path journalDirectory) throws IOException {
        directory = Files.createTempDirectory(journalDirectory, "history-import-");
    }

    static void write(Path journalDirectory, List<String> files, OutputStream destination) throws IOException {
        try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(destination) {
            @Override
            public void close() throws IOException {
                flush();
            }
        })) {
            zip.setLevel(Deflater.BEST_SPEED);
            for (String name : files) {
                zip.putNextEntry(new ZipEntry(name));
                Files.copy(journalDirectory.resolve(name), zip);
                zip.closeEntry();
            }
            // The manifest marks the end of a complete export.
            zip.putNextEntry(new ZipEntry(MANIFEST));
            DataOutputStream manifest = new DataOutputStream(zip);
            manifest.writeInt(FORMAT_VERSION);
            manifest.writeInt(files.size());
            zip.closeEntry();
        }
    }

    int unpack(InputStream source) throws IOException {
        Path archive = directory.resolve("backup.zip");
        Files.copy(source, archive);

        int records = 0;
        // Opening the ZIP from disk also checks for its central directory at the end of the file.
        // Backup paths are ASCII. Preserve unmarked name bytes for matching the optional outer folder.
        // ZipFile honors the UTF-8 flag when it is present.
        try (ZipFile zip = new ZipFile(archive.toFile(), StandardCharsets.ISO_8859_1)) {
            ZipEntry manifest = zip.stream()
                    .filter(entry -> MANIFEST_PATH.matcher(relativeName(entry)).matches())
                    .findFirst().orElse(null);
            if (manifest == null || manifest.getSize() != 2 * Integer.BYTES) {
                throw new IOException("The Thenfold history backup manifest is missing or invalid.");
            }
            String manifestPath = relativeName(manifest);
            String root = manifestPath.substring(0, manifestPath.length() - MANIFEST.length());
            int expected = readManifest(zip, manifest, root);

            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = relativeName(entry);
                if (isMacMetadata(entry, name, root)) {
                    continue;
                }
                if (name.startsWith(root)) {
                    name = name.substring(root.length());
                } else if (!name.isEmpty()) {
                    throw new IOException("A file is outside the history backup folder.");
                }
                if (MANIFEST.equals(name)) {
                    continue;
                }
                if (entry.isDirectory() && entry.getSize() == 0 && isBackupDirectory(name)) {
                    continue;
                }
                if (!RECORD_NAME.matcher(name).matches()) {
                    throw new IOException("Unexpected file in the history backup.");
                }
                Path file = directory.resolve(name);
                Files.createDirectories(file.getParent());
                try (CheckedInputStream input = checkedInput(zip, entry)) {
                    if (Files.copy(input, file) != entry.getSize()
                            || input.getChecksum().getValue() != entry.getCrc()) {
                        throw new IOException("A file in the history backup is damaged.");
                    }
                }
                records++;
            }
            if (records != expected) {
                throw new IOException("The history backup has an unexpected number of files.");
            }
        }
        Files.delete(archive);
        return records;
    }

    private static String relativeName(ZipEntry entry) {
        // ZIP tools can preserve current-directory components anywhere in a file path.
        return CURRENT_DIRECTORY_COMPONENTS.matcher(entry.getName()).replaceAll("$1");
    }

    private static boolean isBackupDirectory(String name) {
        return name.isEmpty() || DIRECTORY_NAME.matcher(name).matches();
    }

    private static boolean isMacMetadata(ZipEntry entry, String name, String root) {
        return isFinderMetadata(name, root) || (name.startsWith(APPLEDOUBLE_DIRECTORY)
                && isAppleDoubleMetadata(entry, name.substring(APPLEDOUBLE_DIRECTORY.length()), root));
    }

    private static boolean isAppleDoubleMetadata(ZipEntry entry, String name, String root) {
        if (entry.isDirectory()) {
            return entry.getSize() == 0 && (name.isEmpty()
                    || (name.startsWith(root) && isBackupDirectory(name.substring(root.length()))));
        }

        // AppleDouble files use the original path with a ._ prefix on the filename.
        int filenameStart = name.lastIndexOf('/') + 1;
        if (!name.startsWith("._", filenameStart)) {
            return false;
        }
        String original = name.substring(0, filenameStart) + name.substring(filenameStart + 2);
        if ((original + "/").equals(root) || isFinderMetadata(original, root)) {
            return true;
        }
        if (!original.startsWith(root)) {
            return false;
        }
        String relative = original.substring(root.length());
        return MANIFEST.equals(relative) || RECORD_NAME.matcher(relative).matches()
                || DIRECTORY_NAME.matcher(relative + "/").matches();
    }

    private static boolean isFinderMetadata(String name, String root) {
        if (FINDER_METADATA.equals(name)) {
            return true;
        }
        if (!name.endsWith("/" + FINDER_METADATA) || !name.startsWith(root)) {
            return false;
        }
        String folder = name.substring(root.length(), name.length() - FINDER_METADATA.length());
        return isBackupDirectory(folder);
    }

    private static int readManifest(ZipFile zip, ZipEntry entry, String root) throws IOException {
        try (CheckedInputStream checked = checkedInput(zip, entry)) {
            DataInputStream input = new DataInputStream(checked);
            if (input.readInt() != FORMAT_VERSION) {
                throw new IOException("Unsupported history backup version.");
            }
            int count = input.readInt();
            long files = zip.stream()
                    .filter(file -> !file.isDirectory() && !isMacMetadata(file, relativeName(file), root))
                    .count();
            if (count != files - 1 || input.read() != -1 || checked.getChecksum().getValue() != entry.getCrc()) {
                throw new IOException("The history backup manifest is damaged.");
            }
            return count;
        }
    }

    private static CheckedInputStream checkedInput(ZipFile zip, ZipEntry entry) throws IOException {
        InputStream input = zip.getInputStream(entry);
        if (input == null) {
            throw new IOException("A file in the history backup is missing.");
        }
        return new CheckedInputStream(input, new CRC32());
    }

    void mergeInto(Path journalDirectory, List<String> files) throws IOException {
        List<String> additions = new ArrayList<>();
        for (String name : files) {
            Path target = journalDirectory.resolve(name);
            if (Files.notExists(target, LinkOption.NOFOLLOW_LINKS)) {
                additions.add(name);
            } else if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)
                    || !sameContent(directory.resolve(name), target)) {
                throw new Journal.HistoryConflictException();
            }
        }

        List<Path> installed = new ArrayList<>(additions.size());
        try {
            for (String name : additions) {
                Path source = directory.resolve(name);
                Path target = journalDirectory.resolve(name);
                Files.createDirectories(target.getParent());
                try (FileChannel content = FileChannel.open(source, StandardOpenOption.WRITE)) {
                    content.force(true);
                }
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
                installed.add(target);
            }
        } catch (IOException | RuntimeException failure) {
            for (int i = installed.size() - 1; i >= 0; i--) {
                try {
                    Files.delete(installed.get(i));
                } catch (IOException | RuntimeException cleanup) {
                    failure.addSuppressed(cleanup);
                    // Keep the remaining records and the files they depend on together.
                    break;
                }
            }
            throw failure;
        }
    }

    private static boolean sameContent(Path first, Path second) throws IOException {
        long remaining = Files.size(first);
        if (remaining != Files.size(second)) {
            return false;
        }
        byte[] left = new byte[(int) Math.min(remaining, 32 * 1024)];
        byte[] right = new byte[left.length];
        try (DataInputStream a = new DataInputStream(Files.newInputStream(first));
             DataInputStream b = new DataInputStream(Files.newInputStream(second))) {
            while (remaining > 0) {
                int count = (int) Math.min(remaining, left.length);
                a.readFully(left, 0, count);
                b.readFully(right, 0, count);
                for (int i = 0; i < count; i++) {
                    if (left[i] != right[i]) {
                        return false;
                    }
                }
                remaining -= count;
            }
        }
        return true;
    }

    @Override
    public void close() throws IOException {
        Files.walkFileTree(directory, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path folder, IOException failure) throws IOException {
                if (failure != null) {
                    throw failure;
                }
                Files.delete(folder);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
