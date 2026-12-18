package de.thenfold.desktop.io;

import de.thenfold.core.HistoryReport;
import de.thenfold.core.Journal;
import de.thenfold.core.PhotoEdit;
import de.thenfold.core.Revision;
import de.thenfold.desktop.io.DisplaySettings.Size;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static de.thenfold.desktop.DesktopTests.*;

public final class DataTests {
    public static void run(Path root) throws Exception {
        test("Linux honors absolute XDG paths and ignores relative or blank values", () -> {
            Path home = root.resolve("home");
            Path expected = home.resolve(".local/share/thenfold");
            for (String value : List.of("", " ", "relative", "bad\0path")) {
                check(DesktopData.location("Linux", home, Map.of("XDG_DATA_HOME", value)).equals(expected),
                        "An invalid XDG path changed the journal location.");
            }
            check(DesktopData.location("FreeBSD", home, Map.of()).equals(expected), "Wrong Unix fallback.");
            check(DesktopData.location("Linux", home, Map.of("XDG_DATA_HOME", root.toString()))
                    .equals(root.resolve("thenfold")), "The XDG data folder was ignored.");
        });
        test("Windows uses local app data and macOS uses Application Support", () -> {
            Path home = root.resolve("home");
            Map<String, String> env = Map.of("LOCALAPPDATA", root.toString(), "XDG_DATA_HOME", home.toString());
            check(DesktopData.location("Windows 11", home, env).equals(root.resolve("Thenfold")),
                    "The Windows data folder was ignored.");
            check(DesktopData.location("Windows 10", home, Map.of()).equals(home.resolve("AppData/Local/Thenfold")),
                    "Wrong Windows fallback.");
            for (String os : List.of("Mac OS X", "Darwin")) {
                check(DesktopData.location(os, home, env).equals(home.resolve("Library/Application Support/Thenfold")),
                        "Wrong macOS data folder.");
            }
        });
        test("Another window cannot open the same profile until it is closed", () -> {
            Path home = root.resolve("profile");
            try (DesktopData data = new DesktopData(home)) {
                check(data.journal.latestEntries().isEmpty(), "A new profile should be empty.");
                if (home.getFileSystem().supportedFileAttributeViews().contains("posix")) {
                    check(Files.getPosixFilePermissions(home).equals(PosixFilePermissions.fromString("rwx------")),
                            "The profile is accessible to other users.");
                }
                try {
                    new DesktopData(home).close();
                    throw new AssertionError("A second profile was opened.");
                } catch (DesktopData.AlreadyOpenException expected) {
                    // The original journal must still work.
                }
                data.journal.save(UUID.randomUUID(), 0, "My entry", PhotoEdit.KEEP);
            }
            try (DesktopData reopened = new DesktopData(home)) {
                check(reopened.journal.latestEntries().get(0).text().equals("My entry"), "The journal did not reopen.");
            }
        });
        test("Language and interface size persist only in the selected desktop profile", () -> {
            Path profile = root.resolve("appearance");
            try (DesktopData data = new DesktopData(profile)) {
                DisplaySettings first = DisplaySettings.read(data.display);
                check(first.language == DisplaySettings.Language.DEVICE && first.size == Size.AUTOMATIC,
                        "A new profile should follow the device language and size automatically.");
                new DisplaySettings(DisplaySettings.Language.ENGLISH, Size.EXTRA_LARGE).write(data.display);
            }
            try (DesktopData reopened = new DesktopData(profile);
                 DesktopData other = new DesktopData(root.resolve("other"))) {
                DisplaySettings saved = DisplaySettings.read(reopened.display);
                check(saved.language == DisplaySettings.Language.ENGLISH && saved.size == Size.EXTRA_LARGE,
                        "Reopening lost the display settings.");
                DisplaySettings separate = DisplaySettings.read(other.display);
                check(separate.language == DisplaySettings.Language.DEVICE && separate.size == Size.AUTOMATIC,
                        "A different profile inherited the display settings.");
                new DisplaySettings(DisplaySettings.Language.DEVICE, Size.COMPACT).write(reopened.display);
                check(DisplaySettings.read(reopened.display).language == DisplaySettings.Language.DEVICE,
                        "The device language was saved as a fixed language.");
            }
        });
        test("Invalid display preferences fall back independently without blocking the journal", () -> {
            Path file = root.resolve("invalid.properties");
            Files.writeString(file, "language=UNKNOWN\nsize=LARGE");
            DisplaySettings unknown = DisplaySettings.read(file);
            check(unknown.language == DisplaySettings.Language.DEVICE && unknown.size == Size.LARGE,
                    "An unknown language discarded a valid scale.");
            for (String invalid : List.of("0", "-100", "300", "large", "")) {
                Files.writeString(file, "language=GERMAN\nsize=" + invalid);
                DisplaySettings settings = DisplaySettings.read(file);
                check(settings.language == DisplaySettings.Language.GERMAN && settings.size == Size.AUTOMATIC,
                        "A broken scale was used or discarded a valid language.");
            }
            Files.writeString(file, "language=ENGLISH\nscale=200");
            DisplaySettings legacy = DisplaySettings.read(file);
            check(legacy.language == DisplaySettings.Language.ENGLISH && legacy.size == Size.AUTOMATIC,
                    "Older preferences should keep the language and adapt to the display.");
            Files.writeString(file, "language=\\uXYZ");
            check(DisplaySettings.read(file).language == DisplaySettings.Language.DEVICE,
                    "A malformed properties file should use the defaults.");
        });
        test("Photo drafts preserve the preview, clean up on close and keep old versions intact",
                () -> photos(root));
        test("Desktop transfers use the core ZIP format and skip identical records", () -> transfer(root));
        test("A damaged ZIP can be repaired separately without replacing its source", () -> repair(root));
        test("A failed export preserves existing files and publishes no partial backup", () -> {
            Path target = root.resolve("existing.zip");
            Files.writeString(target, "original");
            try {
                HistoryFiles.writeNew(target, output -> {
                    output.write(1);
                    return null;
                });
                throw new AssertionError("An existing file was replaced.");
            } catch (FileAlreadyExistsException expected) {
                check(Files.readString(target).equals("original"), "The original file changed.");
            }
            Path other = root.resolve("other.zip");
            try {
                HistoryFiles.writeNew(other, output -> {
                    output.write(2);
                    throw new IOException("Test interruption.");
                });
                throw new AssertionError("The simulated failure was ignored.");
            } catch (IOException expected) {
                check(Files.notExists(other), "A partial backup was published.");
            }
        });
    }

    private static void photos(Path root) throws Exception {
        Path source = root.resolve("selected.png");
        ImageIO.write(new BufferedImage(2000, 1000, BufferedImage.TYPE_INT_RGB), "png", source.toFile());
        byte[] original = Files.readAllBytes(source);
        try (DesktopData data = new DesktopData(root.resolve("photos"))) {
            Revision first;
            Path staged;
            try (EntryDraft draft = new EntryDraft(data, null)) {
                BufferedImage preview = draft.choose(source);
                check(preview.getHeight() == 180 && preview.getWidth() == 360, "Unexpected preview size.");
                staged = draft.photo();
                Files.writeString(source, "bad image");
                try {
                    draft.choose(source);
                    throw new AssertionError("Invalid photo accepted.");
                } catch (IOException expected) {
                    check(staged.equals(draft.photo()), "A failed replacement dropped the preview.");
                }
                first = draft.save("");
            }
            check(Files.notExists(staged), "The temporary image was left behind.");
            try (EntryDraft edit = new EntryDraft(data, first)) {
                check(!edit.changed(""), "The draft started dirty.");
                Revision second = edit.save("Caption");
                check(second.photoKey().equals(first.photoKey()), "Editing the caption lost the photo.");
                try (EntryDraft remove = new EntryDraft(data, second)) {
                    remove.remove();
                    check(remove.changed("Caption") && !remove.save("Caption").hasPhoto(), "Photo removal failed.");
                }
                try {
                    edit.save("Stale");
                    throw new AssertionError("A stale draft overwrote the new version.");
                } catch (Journal.ConflictException expected) {
                    check(data.journal.history(first.entryId()).size() == 3, "The conflict changed the history.");
                }
            }
            check(Arrays.equals(original, Files.readAllBytes(data.journal.photoPath(first))), "The photo changed.");
        }
    }

    private static void transfer(Path root) throws Exception {
        Journal source = new Journal(root.resolve("source"), Clock.systemUTC());
        UUID id = UUID.randomUUID();
        source.save(id, 0, "First", PhotoEdit.KEEP);
        source.save(id, 1, "Second", PhotoEdit.KEEP);
        source.saveRevisit(id, 1, UUID.randomUUID(), "Still true");
        Path archive = root.resolve("history.zip");
        HistoryFiles.writeNew(archive, source::exportHistory);
        Journal target = new Journal(root.resolve("target"), Clock.systemUTC());
        HistoryFiles.load(target, archive);
        HistoryFiles.load(target, archive);
        check(target.history(id).size() == 2 && target.revisits(id).get(0).revisionNumber() == 1,
                "The import lost or duplicated a version or reflection.");
    }

    private static void repair(Path root) throws Exception {
        Journal journal = new Journal(root.resolve("repair"), Clock.systemUTC());
        UUID entry = UUID.randomUUID();
        journal.save(entry, 0, "Original", PhotoEdit.KEEP);
        journal.save(entry, 1, "Edit", PhotoEdit.KEEP);
        Path damaged = root.resolve("damaged.zip");
        HistoryFiles.writeNew(damaged, journal::exportHistory);
        try (FileSystem zip = FileSystems.newFileSystem(damaged, (ClassLoader) null)) {
            Files.delete(zip.getPath("entries", entry.toString(), "2.rev"));
        }
        byte[] before = Files.readAllBytes(damaged);
        Journal target = new Journal(root.resolve("recovery"), Clock.systemUTC());
        HistoryReport report;
        try {
            HistoryFiles.load(target, damaged);
            throw new AssertionError("A damaged backup was imported.");
        } catch (Journal.InvalidHistoryException expected) {
            report = expected.report();
        }
        check(report.canRepair() && report.versions() == 1, "Intact data was not offered for repair.");
        try {
            HistoryFiles.repair(target, damaged, report.fingerprint(), damaged);
            throw new AssertionError("The original backup was overwritten.");
        } catch (FileAlreadyExistsException expected) {
            check(Arrays.equals(before, Files.readAllBytes(damaged)), "The damaged ZIP changed.");
        }
        Path copy = root.resolve("repaired.zip");
        HistoryFiles.repair(target, damaged, report.fingerprint(), copy);
        check(target.latestEntries().isEmpty(), "Repair modified the receiving journal.");
        HistoryFiles.load(target, copy);
        check(target.history(entry).size() == 1 && target.latestEntries().get(0).text().equals("Original"),
                "The repaired backup lost the original version.");
    }
}
