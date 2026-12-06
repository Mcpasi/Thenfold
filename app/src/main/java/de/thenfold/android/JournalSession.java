package de.thenfold.android;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import de.thenfold.core.Journal;
import de.thenfold.core.PhotoEdit;
import de.thenfold.core.Revision;
import de.thenfold.core.TextDiff;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

final class JournalSession {
    enum Page { CHRONICLE, ENTRY, EDITOR, HISTORY, SETTINGS }

    private static final String SETTINGS_OPEN = "settings_open";
    private static final ExecutorService STORAGE = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context context;
    private Journal journal;
    private Runnable observer;
    private Uri pendingPhoto;

    Page page = Page.CHRONICLE;
    List<Revision> chronicle = Collections.emptyList();
    List<Revision> history = Collections.emptyList();
    Draft draft;
    Comparison comparison;
    boolean ready;
    boolean busy;
    int message;

    JournalSession(Context context) {
        this.context = context.getApplicationContext();
    }

    void observe(Runnable listener) {
        observer = listener;
        changed();
    }

    void detach(Runnable listener) {
        if (observer == listener) {
            observer = null;
        }
    }

    void load(Bundle state) {
        if (state != null && state.getBoolean(SETTINGS_OPEN)) {
            page = Page.SETTINGS;
        }
        String openedId = state == null ? null : state.getString("entry_id");
        work(() -> {
            List<Revision> entries = journal().latestEntries();
            List<Revision> opened = openedId == null ? Collections.emptyList()
                    : journal().history(UUID.fromString(openedId));
            return () -> {
                chronicle = entries;
                ready = true;
                if (openedId != null) {
                    restoreEditor(state, UUID.fromString(openedId), opened);
                }
                Uri result = pendingPhoto;
                pendingPhoto = null;
                if (result != null && page == Page.EDITOR) {
                    selectPhoto(result);
                }
            };
        }, Runnable::run, R.string.error_loading);
    }

    void saveState(Bundle state) {
        if (page == Page.EDITOR) {
            state.putString("entry_id", draft.id.toString());
            state.putInt("draft_base", draft.baseNumber());
            state.putString("draft_text", draft.text);
            state.putBoolean("draft_remove_photo", draft.removePhoto);
            if (draft.imported != null) {
                state.putString("draft_photo", draft.imported.getFileName().toString());
            }
        } else if (page == Page.SETTINGS) {
            state.putBoolean(SETTINGS_OPEN, true);
        } else if (page != Page.CHRONICLE) {
            state.putString("entry_id", latest().entryId().toString());
        }
    }

    private void restoreEditor(Bundle state, UUID id, List<Revision> opened) {
        history = opened;
        page = opened.isEmpty() ? Page.CHRONICLE : Page.ENTRY;
        int baseNumber = state.getInt("draft_base", -1);
        Revision base = opened.isEmpty() ? null : latest();
        if (baseNumber < 0 || baseNumber != (base == null ? 0 : base.number())) {
            return;
        }

        draft = new Draft(id, base);
        draft.text = state.getString("draft_text", "");
        draft.removePhoto = state.getBoolean("draft_remove_photo");
        String file = state.getString("draft_photo");
        if (file != null) {
            draft.imported = context.getCacheDir().toPath().resolve(file);
        }
        page = Page.EDITOR;
    }

    Revision latest() {
        return history.get(history.size() - 1);
    }

    Path photoOf(Revision revision) {
        return journal.photoPath(revision);
    }

    void openSettings() {
        if (!busy && page == Page.CHRONICLE) {
            page = Page.SETTINGS;
            changed();
        }
    }

    void openEntry(Revision revision) {
        work(() -> {
            List<Revision> entry = journal().history(revision.entryId());
            if (entry.isEmpty()) {
                throw new IOException("Entry not found");
            }
            return entry;
        }, entry -> {
            history = entry;
            page = Page.ENTRY;
        }, R.string.error_entry);
    }

    void openEditor() {
        if (busy) {
            return;
        }
        Revision base = page == Page.ENTRY ? latest() : null;
        draft = new Draft(base == null ? UUID.randomUUID() : base.entryId(), base);
        page = Page.EDITOR;
        changed();
    }

    Path draftPhoto() {
        if (draft.imported != null || draft.removePhoto || draft.base == null) {
            return draft.imported;
        }
        return photoOf(draft.base);
    }

    void selectPhoto(Uri uri) {
        if (!ready && busy) {
            pendingPhoto = uri;
            return;
        }
        if (page != Page.EDITOR) {
            return;
        }
        work(() -> PhotoPreview.importPhoto(context, uri), path -> {
            removeDraftFile(draft.imported);
            draft.imported = path;
            draft.removePhoto = false;
        }, R.string.error_photo);
    }

    void removePhoto() {
        if (busy) {
            return;
        }
        removeDraftFile(draft.imported);
        draft.imported = null;
        draft.removePhoto = draft.base != null && draft.base.hasPhoto();
        changed();
    }

    void save() {
        if (busy) {
            return;
        }
        if (draftPhoto() == null && !Journal.hasText(draft.text)) {
            message = R.string.error_empty;
            changed();
            return;
        }
        Draft saving = draft;
        String text = saving.text;
        work(() -> {
            if (saving.imported != null) {
                try (InputStream input = Files.newInputStream(saving.imported)) {
                    return journal().save(saving.id, saving.baseNumber(), text, PhotoEdit.replace(input));
                }
            }
            return journal().save(saving.id, saving.baseNumber(), text,
                    saving.removePhoto ? PhotoEdit.REMOVE : PhotoEdit.KEEP);
        }, result -> {
            List<Revision> revisions = saving.base == null ? new ArrayList<>() : new ArrayList<>(history);
            if (result.number() > saving.baseNumber()) {
                revisions.add(result);
            }
            history = revisions;

            List<Revision> entries = new ArrayList<>(chronicle);
            entries.removeIf(entry -> entry.entryId().equals(result.entryId()));
            entries.add(result);
            entries.sort(Revision.NEWEST_FIRST);
            chronicle = entries;
            removeDraftFile(saving.imported);
            draft = null;
            page = Page.ENTRY;
        }, R.string.error_save);
    }

    void compare(Revision first, Revision second) {
        Revision before = first.number() < second.number() ? first : second;
        Revision after = first.number() < second.number() ? second : first;
        work(() -> new Comparison(before, after, TextDiff.between(before.text(), after.text())), result -> {
            comparison = result;
            page = Page.HISTORY;
        }, R.string.error_compare);
    }

    void back() {
        if (busy) {
            return;
        }
        switch (page) {
            case ENTRY:
            case SETTINGS:
                page = Page.CHRONICLE;
                break;
            case EDITOR:
                removeDraftFile(draft.imported);
                page = draft.base == null ? Page.CHRONICLE : Page.ENTRY;
                draft = null;
                break;
            case HISTORY:
                page = Page.ENTRY;
                break;
            case CHRONICLE:
                return;
        }
        changed();
    }

    private Journal journal() throws IOException {
        if (journal == null) {
            journal = new Journal(context.getFilesDir().toPath().resolve("journal"), Clock.systemUTC());
        }
        return journal;
    }

    private void removeDraftFile(Path path) {
        if (path != null) {
            STORAGE.execute(() -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException error) {
                    Log.w("Thenfold", "Could not remove cached photo", error);
                }
            });
        }
    }

    private <T> void work(JournalWork<T> task, Consumer<T> success, int errorMessage) {
        if (busy) {
            return;
        }
        busy = true;
        changed();
        STORAGE.execute(() -> {
            try {
                T result = task.run();
                main.post(() -> {
                    busy = false;
                    success.accept(result);
                    changed();
                });
            } catch (IOException | RuntimeException error) {
                Log.w("Thenfold", "Journal operation failed", error);
                main.post(() -> {
                    busy = false;
                    message = error instanceof Journal.ConflictException ? R.string.error_conflict : errorMessage;
                    changed();
                });
            }
        });
    }

    private void changed() {
        if (observer != null) {
            observer.run();
        }
    }

    static final class Draft {
        final UUID id;
        final Revision base;
        String text;
        Path imported;
        boolean removePhoto;

        Draft(UUID id, Revision base) {
            this.id = id;
            this.base = base;
            text = base == null ? "" : base.text();
        }

        int baseNumber() {
            return base == null ? 0 : base.number();
        }

        boolean isDirty() {
            return imported != null || removePhoto || !text.equals(base == null ? "" : base.text());
        }
    }

    static final class Comparison {
        final Revision before;
        final Revision after;
        final List<TextDiff.Part> textDiff;

        Comparison(Revision before, Revision after, List<TextDiff.Part> textDiff) {
            this.before = before;
            this.after = after;
            this.textDiff = textDiff;
        }
    }

    private interface JournalWork<T> {
        T run() throws IOException;
    }
}
