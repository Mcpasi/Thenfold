package de.thenfold.desktop.io;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Properties;

/** Desktop preferences belong to the local profile, outside the journal. */
public final class DisplaySettings {
    public enum Language {
        DEVICE, GERMAN, ENGLISH;

        public Locale locale() {
            if (this == DEVICE) {
                Locale device = Locale.getDefault(Locale.Category.DISPLAY);
                if (device.getLanguage().equals("de") || device.getLanguage().equals("en")) {
                    return device;
                }
            }
            return this == GERMAN ? Locale.GERMAN : Locale.ENGLISH;
        }
    }

    public enum Size { AUTOMATIC, COMPACT, LARGE, EXTRA_LARGE }

    public static final DisplaySettings DEFAULTS = new DisplaySettings(Language.DEVICE, Size.AUTOMATIC);

    public final Language language;
    public final Size size;

    public DisplaySettings(Language language, Size size) {
        this.language = language;
        this.size = size;
    }

    public static DisplaySettings read(Path file) {
        Properties values = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            values.load(input);
        } catch (IOException | IllegalArgumentException unavailable) {
            // A missing or malformed preferences file must not prevent opening the journal.
            return DEFAULTS;
        }
        Language language;
        try {
            language = Language.valueOf(values.getProperty("language", Language.DEVICE.name()));
        } catch (IllegalArgumentException unknown) {
            language = Language.DEVICE;
        }
        Size size;
        try {
            size = Size.valueOf(values.getProperty("size", Size.AUTOMATIC.name()));
        } catch (IllegalArgumentException unknown) {
            size = Size.AUTOMATIC;
        }
        return new DisplaySettings(language, size);
    }

    public void write(Path file) throws IOException {
        Properties values = new Properties();
        values.setProperty("language", language.name());
        values.setProperty("size", size.name());
        Path temporary = Files.createTempFile(file.getParent(), "display-", ".tmp");
        try {
            try (OutputStream output = Files.newOutputStream(temporary)) {
                values.store(output, null);
            }
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
