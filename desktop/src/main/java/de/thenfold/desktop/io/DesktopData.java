package de.thenfold.desktop.io;

import de.thenfold.core.AppLock;
import de.thenfold.core.Journal;

import java.io.Closeable;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.util.Locale;
import java.util.Map;

/** Device-local settings and one core journal per desktop user. */
public final class DesktopData implements Closeable {
    public final Path directory;
    public final Path display;
    public final Path recaps;
    public final AppLock lock;
    public final Journal journal;
    private final FileChannel instance;

    public static Path location() {
        return location(System.getProperty("os.name"), Path.of(System.getProperty("user.home")), System.getenv());
    }

    public static Path displayFile(Path directory) {
        return directory.resolve("display.properties");
    }

    static Path location(String os, Path home, Map<String, String> environment) {
        String name = os.toLowerCase(Locale.ROOT);
        if (name.startsWith("windows")) {
            return base(environment.get("LOCALAPPDATA"), home.resolve("AppData/Local")).resolve("Thenfold");
        }
        if (name.startsWith("mac") || name.startsWith("darwin")) {
            return home.resolve("Library/Application Support/Thenfold");
        }
        return base(environment.get("XDG_DATA_HOME"), home.resolve(".local/share")).resolve("thenfold");
    }

    private static Path base(String value, Path fallback) {
        if (value != null && !value.isBlank()) {
            try {
                Path path = Path.of(value);
                if (path.isAbsolute()) {
                    return path;
                }
            } catch (InvalidPathException invalid) {
                // A malformed environment variable must not redirect the journal into the working directory.
            }
        }
        return fallback;
    }

    public DesktopData(Path directory) throws IOException {
        this.directory = directory;
        if (directory.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.createDirectories(directory, PosixFilePermissions.asFileAttribute(
                    PosixFilePermissions.fromString("rwx------")));
        } else {
            Files.createDirectories(directory);
        }
        // AppLock and recap settings are held in memory. Give only one window ownership of this profile.
        instance = FileChannel.open(directory.resolve("desktop.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            if (instance.tryLock() == null) {
                throw new AlreadyOpenException();
            }
            lock = new AppLock(directory.resolve("password"));
            display = displayFile(directory);
            recaps = directory.resolve("recaps.properties");
            journal = new Journal(directory.resolve("journal"), Clock.systemUTC());
        } catch (OverlappingFileLockException busy) {
            instance.close();
            throw new AlreadyOpenException();
        } catch (IOException | RuntimeException error) {
            instance.close();
            throw error;
        }
    }

    @Override
    public void close() throws IOException {
        instance.close();
    }

    public static final class AlreadyOpenException extends IOException {
        private static final long serialVersionUID = 1L;
    }
}
