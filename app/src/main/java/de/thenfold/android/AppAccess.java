package de.thenfold.android;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import de.thenfold.core.AppLock;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntConsumer;

final class AppAccess {
    enum State { INACTIVE, CHECKING, UNAVAILABLE, LOCKED, OPEN }
    enum Action { UNLOCK, ENABLE, CHANGE, DISABLE }

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static volatile AppLock sharedLock;
    private static AppAccess foreground;

    private final Context context;
    private final Runnable changed;
    private final Handler main = new Handler(Looper.getMainLooper());
    private AppLock.Session session;
    private boolean loading;
    private boolean unavailable;

    AppAccess(Context context, Runnable changed) {
        this.context = context.getApplicationContext();
        this.changed = changed;
    }

    void enterForeground() {
        if (foreground == this) {
            return;
        }
        if (foreground != null) {
            foreground.leaveForeground();
        }
        foreground = this;
        AppLock lock = sharedLock;
        if (lock != null) {
            session = lock.openSession();
            changed.run();
        } else {
            checkPasswordFile();
        }
    }

    void leaveForeground() {
        if (foreground == this) {
            foreground = null;
            if (session != null) {
                session.close();
                session = null;
            }
            changed.run();
        }
    }

    State state() {
        if (foreground != this) {
            return State.INACTIVE;
        }
        if (session != null) {
            return session.canAccess() ? State.OPEN : State.LOCKED;
        }
        return unavailable ? State.UNAVAILABLE : State.CHECKING;
    }

    boolean needsSecureWindow() {
        AppLock lock = sharedLock;
        return lock == null || lock.isEnabled();
    }

    static Path passwordFile(Context context) {
        return context.getFilesDir().toPath().resolve("app-password");
    }

    void checkPasswordFile() {
        if (foreground != this || loading) {
            return;
        }
        loading = true;
        unavailable = false;
        changed.run();
        WORKER.execute(() -> {
            try {
                if (sharedLock == null) {
                    sharedLock = new AppLock(passwordFile(context));
                }
            } catch (IOException | RuntimeException error) {
                Log.w("Thenfold", "Could not read the app password", error);
            }
            main.post(() -> {
                loading = false;
                AppLock lock = sharedLock;
                unavailable = lock == null;
                if (foreground == this && lock != null && session == null) {
                    session = lock.openSession();
                }
                changed.run();
            });
        });
    }

    void submit(Action action, char[] current, char[] password, char[] confirmation, IntConsumer completed) {
        AppLock.Session attempt = session;
        WORKER.execute(() -> {
            int message;
            try {
                message = messageFor(attempt == null ? AppLock.Result.LOCKED
                        : perform(attempt, action, current, password, confirmation));
            } catch (IOException | RuntimeException failure) {
                Log.w("Thenfold", "App password operation failed", failure);
                message = R.string.password_error_operation;
            } finally {
                erase(current);
                erase(password);
                erase(confirmation);
            }
            int result = message;
            main.post(() -> {
                if (action == Action.ENABLE && result == 0) {
                    MemoryRecapNotifications.cancel(context);
                }
                if (foreground != null) {
                    foreground.changed.run();
                }
                if (foreground == this && session == attempt) {
                    completed.accept(result);
                }
            });
        });
    }

    private static AppLock.Result perform(AppLock.Session session, Action action,
                                          char[] current, char[] password, char[] confirmation) throws IOException {
        switch (action) {
            case UNLOCK:
                return session.unlock(current);
            case DISABLE:
                return session.disablePassword(current);
            case ENABLE:
            case CHANGE:
                return session.setPassword(current, password, confirmation);
            default:
                throw new AssertionError(action);
        }
    }

    private static int messageFor(AppLock.Result result) {
        switch (result) {
            case SUCCESS:
                return 0;
            case INCORRECT_PASSWORD:
                return R.string.password_error_incorrect;
            case INVALID_PASSWORD:
                return R.string.password_error_invalid;
            case PASSWORDS_DIFFER:
                return R.string.password_error_mismatch;
            case LOCKED:
                return R.string.password_error_operation;
            default:
                throw new AssertionError(result);
        }
    }

    private static void erase(char[] password) {
        if (password != null) {
            Arrays.fill(password, '\0');
        }
    }
}
