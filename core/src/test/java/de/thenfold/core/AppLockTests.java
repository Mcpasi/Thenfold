package de.thenfold.core;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Arrays;
import java.util.Collections;
import java.util.UUID;

import static de.thenfold.core.AppLock.Result.INCORRECT_PASSWORD;
import static de.thenfold.core.AppLock.Result.INVALID_PASSWORD;
import static de.thenfold.core.AppLock.Result.LOCKED;
import static de.thenfold.core.AppLock.Result.PASSWORDS_DIFFER;
import static de.thenfold.core.AppLock.Result.SUCCESS;

final class AppLockTests {
    private static final char[] PASSWORD = " Abendlicht 🧶 ".toCharArray();
    private static final char[] OTHER = "Später im Garten".toCharArray();

    static void startsUnprotected(Path directory) throws IOException {
        Path file = directory.resolve("app-password");
        Journal journal = new Journal(directory.resolve("journal"), Clock.systemUTC());
        journal.save(UUID.randomUUID(), 0, "An older entry", PhotoEdit.KEEP);

        AppLock lock = new AppLock(file);
        assert !lock.isEnabled();
        assert lock.openSession().canAccess();
        assert Files.notExists(file);
        assert journal.latestEntries().size() == 1;
    }

    static void setsPasswordInNewDirectory(Path directory) throws IOException {
        Path file = directory.resolve("settings").resolve("security").resolve("app-password");
        AppLock lock = new AppLock(file);
        AppLock.Session setup = lock.openSession();
        assert setup.canAccess();
        assert Files.notExists(file.getParent());

        AppLock.Result result = setup.setPassword(null, PASSWORD, PASSWORD);
        assert result == SUCCESS : "Expected the first password to be saved, got " + result;
        setup.close();

        AppLock.Session reopened = new AppLock(file).openSession();
        assert !reopened.canAccess() : "Expected the saved password to lock the reopened session.";
        assert reopened.unlock(PASSWORD) == SUCCESS : "Could not unlock with the saved password.";
    }

    static void persistsPasswordOnZipFileSystem(Path directory) throws IOException {
        URI archive = URI.create("jar:" + directory.resolve("settings.zip").toUri());
        try (FileSystem fileSystem = FileSystems.newFileSystem(archive, Collections.singletonMap("create", "true"))) {
            AppLock.Session settings = new AppLock(fileSystem.getPath("/app-password")).openSession();
            AppLock.Result saved = settings.setPassword(null, PASSWORD, PASSWORD);
            assert saved == SUCCESS : "Could not save the first password on the ZIP file system: " + saved;
            AppLock.Result changed = settings.setPassword(PASSWORD, OTHER, OTHER);
            assert changed == SUCCESS : "Could not change the password on the ZIP file system: " + changed;
        }
        try (FileSystem fileSystem = FileSystems.newFileSystem(archive, Collections.emptyMap())) {
            AppLock.Session reopened = new AppLock(fileSystem.getPath("/app-password")).openSession();
            assert reopened.unlock(OTHER) == SUCCESS : "Could not unlock with the password saved on the ZIP file system.";
        }
    }

    static void validatesNewPassword(Path directory) throws IOException {
        Path file = directory.resolve("app-password");
        AppLock lock = new AppLock(file);
        AppLock.Session session = lock.openSession();
        for (String invalid : new String[] {"", "1234567", "        ", "\u200B\u200B\u200B\u200B\u200B\u200B\u200B\u200B",
                "password\n", "password\0", "password\uD800"}) {
            char[] password = invalid.toCharArray();
            assert session.setPassword(null, password, password) == INVALID_PASSWORD;
        }
        char[] tooLong = new char[AppLock.MAX_PASSWORD_LENGTH + 1];
        Arrays.fill(tooLong, 'a');
        assert session.setPassword(null, tooLong, tooLong) == INVALID_PASSWORD;
        assert session.setPassword(null, PASSWORD, OTHER) == PASSWORDS_DIFFER;
        assert !lock.isEnabled();
        assert session.canAccess();
        assert Files.notExists(file);
    }

    static void rejectsUnicodeLineBreaksInNewPasswords(Path directory) throws IOException {
        Path file = directory.resolve("app-password");
        AppLock.Session settings = new AppLock(file).openSession();
        for (char separator : new char[] {'\u2028', '\u2029'}) {
            char[] password = ("Autumn lake" + separator).toCharArray();
            AppLock.Result result = settings.setPassword(null, password, password);
            assert result == INVALID_PASSWORD : String.format(
                    "Expected a password with Unicode line break U+%04X to be rejected, got %s.", (int) separator, result);
        }
        assert Files.notExists(file) : "A rejected password must not be saved.";
    }

    static void acceptsPreviouslySavedPasswordsWithUnicodeLineBreaks(Path directory) throws IOException {
        for (char separator : new char[] {'\u2028', '\u2029'}) {
            Path file = directory.resolve("app-password-" + (int) separator);
            char[] previous = ("Autumn lake" + separator).toCharArray();
            PasswordCredential.create(previous).write(file);

            AppLock.Session settings = new AppLock(file).openSession();
            assert settings.unlock(previous) == SUCCESS : "Could not unlock with the previously saved password.";
            assert settings.setPassword(previous, previous, previous) == INVALID_PASSWORD
                    : "A replacement password with a Unicode line break must be rejected.";
            assert settings.setPassword(previous, PASSWORD, PASSWORD) == SUCCESS
                    : "Could not change the previously saved password.";
            assert new AppLock(file).openSession().unlock(PASSWORD) == SUCCESS
                    : "Could not unlock with the replacement password.";
        }
    }

    static void rejectsInvisibleVariationSelectors(Path directory) throws IOException {
        Path file = directory.resolve("app-password");
        AppLock lock = new AppLock(file);
        AppLock.Session session = lock.openSession();
        for (int selector : new int[] {0xFE0F, 0x180B, 0x180F, 0xE0100}) {
            char[] password = new StringBuilder("    \u200B   ").appendCodePoint(selector).toString().toCharArray();
            AppLock.Result result = session.setPassword(null, password, password);
            assert result == INVALID_PASSWORD : "Expected INVALID_PASSWORD for a password without visible characters, got "
                    + result;
        }
        assert !lock.isEnabled();
        assert Files.notExists(file);
    }

    static void acceptsPreviouslySavedVariationSelectors(Path directory) throws IOException {
        Path file = directory.resolve("app-password");
        char[] previous = "    \uFE0F   ".toCharArray();
        PasswordCredential.create(previous).write(file);

        AppLock.Session session = new AppLock(file).openSession();
        assert session.unlock(previous) == SUCCESS;
        assert session.setPassword(previous, previous, previous) == INVALID_PASSWORD;

        char[] replacement = "Sunrise ☀\uFE0F".toCharArray();
        assert session.setPassword(previous, replacement, replacement) == SUCCESS;
        assert new AppLock(file).openSession().unlock(replacement) == SUCCESS;
    }

    static void locksOnReturnAndRestart(Path directory) throws IOException {
        Path file = directory.resolve("app-password");
        AppLock lock = new AppLock(file);
        AppLock.Session original = lock.openSession();
        AppLock.Session inactive = lock.openSession();
        assert original.setPassword(null, PASSWORD, PASSWORD) == SUCCESS;
        assert original.canAccess();
        assert !inactive.canAccess();

        original.close();
        assert !original.canAccess();
        assert original.unlock(PASSWORD) == LOCKED;
        assert !lock.openSession().canAccess();

        AppLock reopened = new AppLock(file);
        AppLock.Session prompting = reopened.openSession();
        assert reopened.isEnabled();
        assert !prompting.canAccess();
        assert prompting.unlock(OTHER) == INCORRECT_PASSWORD;
        assert prompting.unlock("Abendlicht 🧶".toCharArray()) == INCORRECT_PASSWORD;
        assert !prompting.canAccess();
        assert prompting.unlock(PASSWORD) == SUCCESS;
        assert prompting.canAccess();
        assert !reopened.openSession().canAccess();
    }

    static void changesOnlyWithCurrentPassword(Path directory) throws IOException {
        Path file = directory.resolve("app-password");
        AppLock lock = new AppLock(file);
        AppLock.Session original = lock.openSession();
        assert original.setPassword(null, PASSWORD, PASSWORD) == SUCCESS;
        AppLock.Session otherSession = lock.openSession();
        assert otherSession.setPassword(PASSWORD, OTHER, OTHER) == LOCKED;
        assert otherSession.unlock(PASSWORD) == SUCCESS;

        assert original.setPassword(null, OTHER, OTHER) == INCORRECT_PASSWORD;
        assert original.setPassword(OTHER, OTHER, OTHER) == INCORRECT_PASSWORD;
        assert original.setPassword(PASSWORD, OTHER, PASSWORD) == PASSWORDS_DIFFER;
        assert otherSession.canAccess();
        assert new AppLock(file).openSession().unlock(PASSWORD) == SUCCESS;
        assert original.setPassword(PASSWORD, OTHER, OTHER) == SUCCESS;
        assert original.canAccess();
        assert !otherSession.canAccess();

        AppLock.Session reopened = new AppLock(file).openSession();
        assert reopened.unlock(PASSWORD) == INCORRECT_PASSWORD;
        assert !reopened.canAccess();
        assert reopened.unlock(OTHER) == SUCCESS;
    }

    static void disablesOnlyWithCurrentPassword(Path directory) throws IOException {
        Path file = directory.resolve("app-password");
        AppLock lock = new AppLock(file);
        AppLock.Session session = lock.openSession();
        assert session.setPassword(null, PASSWORD, PASSWORD) == SUCCESS;
        assert session.disablePassword(null) == INCORRECT_PASSWORD;
        assert session.disablePassword(OTHER) == INCORRECT_PASSWORD;

        AppLock protectedAgain = new AppLock(file);
        AppLock.Session reopened = protectedAgain.openSession();
        assert reopened.disablePassword(PASSWORD) == LOCKED;
        assert !reopened.canAccess();
        assert reopened.unlock(PASSWORD) == SUCCESS;
        assert reopened.disablePassword(PASSWORD) == SUCCESS;
        assert reopened.canAccess();
        assert Files.notExists(file);
        AppLock unprotectedAgain = new AppLock(file);
        assert !unprotectedAgain.isEnabled();
        assert unprotectedAgain.openSession().canAccess();
    }

    static void usesIndependentSalts(Path directory) throws IOException {
        Path first = directory.resolve("first");
        Path second = directory.resolve("second");
        assert new AppLock(first).openSession().setPassword(null, PASSWORD, PASSWORD) == SUCCESS;
        assert new AppLock(second).openSession().setPassword(null, PASSWORD, PASSWORD) == SUCCESS;
        byte[] firstRecord = Files.readAllBytes(first);
        byte[] secondRecord = Files.readAllBytes(second);
        assert !Arrays.equals(firstRecord, secondRecord);
        assert !new String(firstRecord, StandardCharsets.UTF_8).contains(new String(PASSWORD));
        assert new AppLock(first).openSession().unlock(PASSWORD) == SUCCESS;
        assert new AppLock(second).openSession().unlock(PASSWORD) == SUCCESS;
    }

    static void rejectsDamagedConfiguration(Path directory) throws IOException {
        Path file = directory.resolve("app-password");
        assert new AppLock(file).openSession().setPassword(null, PASSWORD, PASSWORD) == SUCCESS;
        byte[] valid = Files.readAllBytes(file);
        byte[] unknownVersion = valid.clone();
        unknownVersion[3]++;
        for (byte[] broken : new byte[][] {new byte[0], Arrays.copyOf(valid, 10), unknownVersion,
                Arrays.copyOf(valid, valid.length + 1)}) {
            Files.write(file, broken);
            try {
                new AppLock(file);
                throw new AssertionError("A damaged password record must block access.");
            } catch (IOException expected) {
                assert Arrays.equals(broken, Files.readAllBytes(file));
            }
        }
    }

    static void keepsActivePasswordOnWriteFailure(Path directory) throws IOException {
        Path file = directory.resolve("app-password");
        AppLock lock = new AppLock(file);
        AppLock.Session session = lock.openSession();
        assert session.setPassword(null, PASSWORD, PASSWORD) == SUCCESS;
        Path saved = Files.move(file, directory.resolve("saved-password"));
        Files.createDirectory(file);
        try {
            session.setPassword(PASSWORD, OTHER, OTHER);
            throw new AssertionError("Replacing a directory with a password file must fail.");
        } catch (IOException expected) {
            assert lock.isEnabled();
            assert session.canAccess();
            assert lock.openSession().unlock(OTHER) == INCORRECT_PASSWORD;
            assert lock.openSession().unlock(PASSWORD) == SUCCESS;
        }
        Files.delete(file);
        Files.move(saved, file);
        assert new AppLock(file).openSession().unlock(PASSWORD) == SUCCESS;
    }

    static void keepsProtectionLocalWhenMovingHistory(Path directory) throws IOException {
        Path sourceDevice = directory.resolve("source");
        Journal source = new Journal(sourceDevice.resolve("journal"), Clock.systemUTC());
        source.save(UUID.randomUUID(), 0, "A memory to keep", PhotoEdit.KEEP);
        assert new AppLock(sourceDevice.resolve("app-password")).openSession()
                .setPassword(null, PASSWORD, PASSWORD) == SUCCESS;
        ByteArrayOutputStream backup = new ByteArrayOutputStream();
        source.exportHistory(backup);

        Path targetDevice = directory.resolve("target");
        Journal target = new Journal(targetDevice.resolve("journal"), Clock.systemUTC());
        Path targetPassword = targetDevice.resolve("app-password");
        assert new AppLock(targetPassword).openSession().setPassword(null, OTHER, OTHER) == SUCCESS;
        target.importHistory(new ByteArrayInputStream(backup.toByteArray()));
        assert target.latestEntries().get(0).text().equals("A memory to keep");
        AppLock.Session targetSession = new AppLock(targetPassword).openSession();
        assert !targetSession.canAccess();
        assert targetSession.unlock(PASSWORD) == INCORRECT_PASSWORD;
        assert targetSession.unlock(OTHER) == SUCCESS;
    }
}
