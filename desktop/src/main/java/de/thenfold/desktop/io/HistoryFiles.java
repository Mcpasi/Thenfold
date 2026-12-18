package de.thenfold.desktop.io;

import de.thenfold.core.HistoryReport;
import de.thenfold.core.Journal;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

public final class HistoryFiles {
    private HistoryFiles() { }

    public static HistoryReport load(Journal journal, Path source) throws IOException {
        try (InputStream input = Files.newInputStream(source)) {
            return journal.importHistory(input);
        }
    }

    public static HistoryReport repair(Journal journal, Path source, String fingerprint, Path target)
            throws IOException {
        try (InputStream input = Files.newInputStream(source)) {
            return writeNew(target, output -> journal.repairHistory(input, fingerprint, output));
        }
    }

    /** Publish only complete exports. Never overwrite an existing backup or the source of a repair. */
    public static <T> T writeNew(Path target, Writer<T> writer) throws IOException {
        Path temp = Files.createTempFile(target.toAbsolutePath().getParent(), ".thenfold-", ".tmp");
        try {
            T result;
            try (OutputStream output = Files.newOutputStream(temp)) {
                result = writer.write(output);
            }
            Files.move(temp, target);
            return result;
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public interface Writer<T> {
        T write(OutputStream output) throws IOException;
    }
}
