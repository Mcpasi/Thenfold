package de.thenfold.core;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/** Owns the password for one app installation. Share this instance across its foreground sessions. */
public final class AppLock {
    public static final int MIN_PASSWORD_LENGTH = 8;
    public static final int MAX_PASSWORD_LENGTH = 256;

    public enum Result { SUCCESS, LOCKED, INCORRECT_PASSWORD, INVALID_PASSWORD, PASSWORDS_DIFFER }

    private final Path file;
    private volatile PasswordCredential credential;

    public AppLock(Path file) throws IOException {
        this.file = file.toAbsolutePath();
        credential = PasswordCredential.read(this.file);
    }

    public boolean isEnabled() {
        return credential != null;
    }

    public Session openSession() {
        return new Session();
    }

    public final class Session {
        private volatile PasswordCredential authorized;
        private volatile boolean closed;

        private Session() { }

        public boolean canAccess() {
            PasswordCredential active = credential;
            return !closed && (active == null || active == authorized);
        }

        public Result unlock(char[] password) throws IOException {
            PasswordCredential active = credential;
            if (closed || active == null) {
                return Result.LOCKED;
            }
            if (!matches(active, password)) {
                return Result.INCORRECT_PASSWORD;
            }
            authorized = active;
            return canAccess() ? Result.SUCCESS : Result.LOCKED;
        }

        public Result setPassword(char[] current, char[] password, char[] confirmation) throws IOException {
            synchronized (AppLock.this) {
                if (!canAccess()) {
                    return Result.LOCKED;
                }
                PasswordCredential active = credential;
                if (active != null && !matches(active, current)) {
                    return Result.INCORRECT_PASSWORD;
                }
                if (!isValidNewPassword(password)) {
                    return Result.INVALID_PASSWORD;
                }
                if (!Arrays.equals(password, confirmation)) {
                    return Result.PASSWORDS_DIFFER;
                }
                PasswordCredential replacement = PasswordCredential.create(password);
                if (closed) {
                    return Result.LOCKED;
                }
                replacement.write(file);
                authorized = replacement;
                credential = replacement;
                return Result.SUCCESS;
            }
        }

        public Result disablePassword(char[] current) throws IOException {
            synchronized (AppLock.this) {
                PasswordCredential active = credential;
                if (!canAccess() || active == null) {
                    return Result.LOCKED;
                }
                if (!matches(active, current)) {
                    return Result.INCORRECT_PASSWORD;
                }
                if (closed) {
                    return Result.LOCKED;
                }
                Files.delete(file);
                credential = null;
                authorized = null;
                return Result.SUCCESS;
            }
        }

        public void close() {
            closed = true;
            authorized = null;
        }
    }

    private static boolean matches(PasswordCredential credential, char[] password) throws IOException {
        // Verify existing passwords using the earlier visibility and line break rules.
        return validPassword(password, true) && credential.matches(password);
    }

    /** New app and backup passwords follow the same input rules. */
    public static boolean isValidNewPassword(char[] password) {
        return validPassword(password, false);
    }

    private static boolean validPassword(char[] password, boolean existingPassword) {
        if (password == null || password.length < MIN_PASSWORD_LENGTH || password.length > MAX_PASSWORD_LENGTH * 2) {
            return false;
        }
        boolean hasVisibleCharacter = false;
        int length = 0;
        for (int i = 0; i < password.length; length++) {
            int character = Character.codePointAt(password, i);
            int type = Character.getType(character);
            boolean lineSeparator = type == Character.LINE_SEPARATOR || type == Character.PARAGRAPH_SEPARATOR;
            if (Character.isISOControl(character) || type == Character.SURROGATE
                    || (!existingPassword && lineSeparator)) {
                return false;
            }
            hasVisibleCharacter |= !Character.isWhitespace(character) && !Character.isSpaceChar(character)
                    && type != Character.FORMAT
                    && (existingPassword || !UnicodeCharacters.isVariationSelector(character));
            i += Character.charCount(character);
        }
        return hasVisibleCharacter && length >= MIN_PASSWORD_LENGTH && length <= MAX_PASSWORD_LENGTH;
    }
}
