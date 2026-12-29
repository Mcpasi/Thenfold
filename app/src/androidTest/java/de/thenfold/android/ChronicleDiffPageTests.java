package de.thenfold.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import de.thenfold.core.Journal;
import de.thenfold.core.PhotoEdit;
import de.thenfold.core.Revision;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Stream;

public final class ChronicleDiffPageTests extends Instrumentation {
    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        try {
            Activity activity = startActivitySync(new Intent(getTargetContext(), MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                checkPages(activity);
            } finally {
                runOnMainSync(activity::finish);
            }
            result.putString("stream", "\nOK  The chronicle, entries, Chronicle Diff and History keep their scroll positions."
                    + " TXT drafts and exports preserve the selected files."
                    + " File comparisons work in all three languages.\n");
            finish(Activity.RESULT_OK, result);
        } catch (Exception | AssertionError failure) {
            result.putString("stream", "\n" + Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private void checkPages(Activity activity) throws Exception {
        Context context = activity.getApplicationContext();
        Path directory = Files.createTempDirectory(context.getCacheDir().toPath(), "chronicle-diff-test-");
        try {
            UUID id = UUID.randomUUID();
            LocalDate day = LocalDate.of(2026, 12, 14);
            ZoneId zone = ZoneId.systemDefault();
            Clock clock = Clock.fixed(day.atStartOfDay(zone).toInstant(), zone);
            Journal before = new Journal(directory, Clock.offset(clock, Duration.ofHours(-1)));
            Revision first = before.save(id, 0, "Quiet morning", PhotoEdit.KEEP);
            Journal journal = new Journal(directory, clock);
            Revision second = journal.save(id, 1, "Bright morning", PhotoEdit.KEEP);
            journal.saveRevisit(id, 2, UUID.randomUUID(), "Still true");
            ChronicleDiffSelection selection = new ChronicleDiffSelection(day, day).compare(journal);
            ChronicleDiffSelection empty = new ChronicleDiffSelection(day.plusDays(1), day.plusDays(2)).compare(journal);
            String note = "Morning walk\nSun over the hills.";
            Revision padded = journal.save(UUID.randomUUID(), 0, "\u00A0\n\n\n" + note, PhotoEdit.KEEP);
            for (int i = 0; i < 12; i++) {
                before.save(UUID.randomUUID(), 0, "Change " + i, PhotoEdit.KEEP);
            }
            ChronicleDiffSelection manyChanges = new ChronicleDiffSelection(day.minusDays(1), day).compare(journal);

            FutureTask<Void> actions = new FutureTask<>(() -> {
                checkDiffScrollPosition(activity, manyChanges, selection);
                checkEntryScrollPosition(activity, first, second);
                checkHistoryScrollPosition(activity, journal, first, second);
                for (Locale locale : new Locale[] {Locale.ENGLISH, Locale.GERMAN}) {
                    Configuration config = new Configuration(context.getResources().getConfiguration());
                    config.setLocale(locale);
                    JournalUi ui = new JournalUi(context.createConfigurationContext(config));
                    checkScrollPosition(ui, padded);
                    checkDraftSelection(ui, padded);
                    JournalSession session = new JournalSession(context);
                    session.ready = true;
                    session.chronicle = Collections.singletonList(padded);
                    ChronicleBar bar = new ChronicleBar(ui, session);
                    bar.refresh(session);
                    TimelinePage timeline = new TimelinePage(ui, session, bar, null);
                    ListView entries = (ListView) timeline.getChildAt(0);
                    if (entries.getHeaderViewsCount() != 1 || entries.getItemAtPosition(1) != padded) {
                        throw new AssertionError("The chronicle header displaced the first entry.");
                    }
                    require(bar, locale.equals(Locale.GERMAN) ? "1 Eintrag" : "1 entry");
                    if (find(entries.getAdapter().getView(1, null, entries), note) == null) {
                        throw new AssertionError("Leading blank lines hid the text in the chronicle preview.");
                    }
                    require(bar, ui.string(R.string.chronicle_diff_action)).performClick();
                    if (session.page != JournalSession.Page.CHRONICLE_DIFF) {
                        throw new AssertionError("The Diff button did not open the date selection.");
                    }
                    session.selectDiffDates(day.plusDays(1), day);
                    View invalid = header(new ChronicleDiffPage(ui, session));
                    require(invalid, ui.string(R.string.diff_date_error));
                    if (require(invalid, ui.string(R.string.show_changes)).isEnabled()) {
                        throw new AssertionError("A reversed range enabled the comparison.");
                    }

                    session.diffSelection = selection;
                    ChronicleDiffPage page = new ChronicleDiffPage(ui, session);
                    View summary = header(page);
                    boolean german = locale.equals(Locale.GERMAN);
                    require(summary, german ? "Von" : "From");
                    require(summary, german ? "Bis" : "To");
                    TextView added = require(summary, german ? "+3\nWörter hinzugefügt" : "+3\nwords added");
                    TextView removed = require(summary, german ? "−1\nWort entfernt" : "−1\nword removed");
                    if (added.getCurrentTextColor() != ui.color(R.color.added)
                            || removed.getCurrentTextColor() != ui.color(R.color.removed)) {
                        throw new AssertionError("The totals used the wrong colors.");
                    }
                    require(summary, german ? "1 neuer Rückblick" : "1 new reflection");
                    View row = page.getAdapter().getView(2, null, page);
                    checkHighlights(ui, row);
                    View recycled = page.getAdapter().getView(1, row, page);
                    require(recycled, "Still true");
                    if (find(recycled, "Quiet\u2009Bright morning") != null) {
                        throw new AssertionError("A recycled reflection still showed an earlier text edit.");
                    }

                    Bundle state = new Bundle();
                    session.saveState(state);
                    ChronicleDiffSelection restored = ChronicleDiffSelection.restore(state);
                    if (!state.getBoolean(ChronicleDiffSelection.SHOW_RESULTS)
                            || !restored.from.equals(day) || !restored.to.equals(day)) {
                        throw new AssertionError("Chronicle Diff lost the selected dates.");
                    }
                    session.diffSelection = empty;
                    require(header(new ChronicleDiffPage(ui, session)), ui.string(R.string.diff_empty));
                    session.back();
                    if (session.page != JournalSession.Page.CHRONICLE || session.diffSelection != null) {
                        throw new AssertionError("Back did not return to the chronicle.");
                    }
                    session.comparison = JournalSession.Comparison.between(journal, second, first);
                    checkHighlights(ui, new HistoryPage(ui, session));
                }
                return null;
            });
            runOnMainSync(actions);
            actions.get();
            checkUnchangedSave(context, directory);
            checkTextFiles(context, Files.createDirectory(directory.resolve("txt")));
        } finally {
            try (Stream<Path> files = Files.walk(directory)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) {
                    Files.delete(file);
                }
            }
        }
    }

    private static void checkDiffScrollPosition(Activity activity, ChronicleDiffSelection results,
                                                ChronicleDiffSelection freshResults) {
        JournalUi ui = new JournalUi(activity);
        JournalSession session = new JournalSession(activity);
        session.diffSelection = results;
        ViewGroup content = activity.findViewById(android.R.id.content);
        ChronicleDiffPage page = new ChronicleDiffPage(ui, session);
        content.addView(page);
        layout(ui, page);
        page.scrollListBy(ui.dp(120));
        int summaryTop = page.getChildAt(0).getTop();
        content.removeView(page);

        page = new ChronicleDiffPage(ui, session);
        content.addView(page);
        layout(ui, page);
        if (summaryTop >= 0 || page.getFirstVisiblePosition() != 0 || page.getChildAt(0).getTop() != summaryTop) {
            throw new AssertionError("Rebuilding Chronicle Diff moved the partially visible summary.");
        }
        for (int i = 0; i < 10 && page.getFirstVisiblePosition() < 2; i++) {
            page.scrollListBy(ui.dp(160));
        }
        int row = page.getFirstVisiblePosition();
        int top = page.getChildAt(0).getTop();
        content.removeView(page);
        if (row < 2) {
            throw new AssertionError("Could not scroll past the comparison summary and first change.");
        }

        ChronicleDiffPage restored = new ChronicleDiffPage(ui, session);
        layout(ui, restored);
        if (restored.getFirstVisiblePosition() != row || restored.getChildAt(0).getTop() != top) {
            throw new AssertionError("Rebuilding Chronicle Diff lost the current change or its scroll offset.");
        }
        session.diffSelection = freshResults;
        ChronicleDiffPage fresh = new ChronicleDiffPage(ui, session);
        layout(ui, fresh);
        if (fresh.getFirstVisiblePosition() != 0 || fresh.getChildAt(0).getTop() != fresh.getListPaddingTop()) {
            throw new AssertionError("A new comparison did not start at the summary.");
        }
    }

    static void checkEntryScrollPosition(Activity activity, Revision first, Revision second) {
        JournalUi ui = new JournalUi(activity);
        JournalSession session = new JournalSession(activity);
        session.page = JournalSession.Page.ENTRY;
        session.history = Collections.singletonList(first);
        ViewGroup content = activity.findViewById(android.R.id.content);
        EntryPage page = new EntryPage(ui, session);
        content.addView(page);
        layout(ui, page, 120);
        page.scrollTo(0, ui.dp(72));
        int offset = page.getScrollY();
        session.openEditor();
        content.removeView(page);
        session.back();

        EntryPage restored = new EntryPage(ui, session);
        layout(ui, restored, 120);
        if (offset <= 0 || restored.getScrollY() != offset) {
            throw new AssertionError("Returning from the editor moved the entry from " + offset
                    + " to " + restored.getScrollY() + " px.");
        }

        session.history = Arrays.asList(first, second);
        EntryPage updated = new EntryPage(ui, session);
        layout(ui, updated, 120);
        if (updated.getScrollY() != 0) {
            throw new AssertionError("A new version inherited the previous entry scroll position.");
        }
    }

    static void checkHistoryScrollPosition(Activity activity, Journal journal, Revision first, Revision second) {
        JournalUi ui = new JournalUi(activity);
        JournalSession session = new JournalSession(activity);
        session.comparison = JournalSession.Comparison.between(journal, first, second);
        ViewGroup content = activity.findViewById(android.R.id.content);
        HistoryPage page = new HistoryPage(ui, session);
        content.addView(page);
        layout(ui, page, 120);
        page.scrollTo(0, ui.dp(72));
        int offset = page.getScrollY();
        content.removeView(page);

        // Returning from the share card rebuilds History with the same comparison.
        HistoryPage restored = new HistoryPage(ui, session);
        content.addView(restored);
        layout(ui, restored, 120);
        if (offset <= 0 || restored.getScrollY() != offset) {
            throw new AssertionError("Rebuilding History moved the comparison from " + offset
                    + " to " + restored.getScrollY() + " px.");
        }

        session.comparison = JournalSession.Comparison.between(journal, second, null);
        content.removeView(restored);
        HistoryPage fresh = new HistoryPage(ui, session);
        layout(ui, fresh, 120);
        if (fresh.getScrollY() != 0) {
            throw new AssertionError("A new comparison inherited the previous History scroll position.");
        }
    }

    static void checkDraftSelection(JournalUi ui, Revision source) {
        JournalSession session = new JournalSession(ui.context);
        session.openEditor();
        checkSelection(() -> new EntryEditor(ui, session, () -> { }, () -> { }), 6, 6);
        session.back();
        session.page = JournalSession.Page.HISTORY;
        session.writeRevisit(source);
        checkSelection(() -> new RevisitPage(ui, session), 6, 10);
    }

    private static void checkSelection(Supplier<View> page, int start, int end) {
        EditText field = draftField(page.get());
        if (field.isFocused() || !field.requestFocus()) {
            throw new AssertionError("A new draft should wait for the user to focus the text field.");
        }
        field.setText("Quiet walk home");
        field.setSelection(start, end);
        field.clearFocus();

        EditText restored = draftField(page.get());
        if (!restored.isFocused() || restored.getSelectionStart() != start || restored.getSelectionEnd() != end
                || !"Quiet walk home".contentEquals(restored.getText())) {
            throw new AssertionError("Rebuilding the editor lost the draft text, focus or selection.");
        }
    }

    private static EditText draftField(View page) {
        return page.getFocusables(View.FOCUS_FORWARD).stream().filter(EditText.class::isInstance)
                .map(EditText.class::cast).findFirst().orElseThrow(() -> new AssertionError("Missing draft field."));
    }

    private void checkUnchangedSave(Context context, Path directory) throws Exception {
        // Keep the session's saves in the temporary journal.
        JournalSession session = new JournalSession(new ContextWrapper(context) {
            @Override public Context getApplicationContext() { return this; }
            @Override public File getFilesDir() { return directory.toFile(); }
        });
        Journal journal = new Journal(directory.resolve("journal"), Clock.systemUTC());
        for (int i = 0; i < 20; i++) {
            journal.save(UUID.randomUUID(), 0, "Entry " + i, PhotoEdit.KEEP);
        }
        session.chronicle = journal.latestEntries();
        session.ready = true;

        int top = runAndWait(session, () -> {
            JournalUi ui = new JournalUi(context);
            ListView list = chronicleList(ui, session);
            list.setSelectionFromTop(12, -ui.dp(16));
            layout(ui, list);
            session.openEntry((Revision) list.getItemAtPosition(13));
            return list.getChildAt(0).getTop();
        });
        runAndWait(session, () -> {
            session.openEditor();
            session.save();
            return null;
        });
        runAndWait(session, () -> {
            if (session.page != JournalSession.Page.ENTRY || session.history.size() != 1) {
                throw new AssertionError("Saving an unchanged entry did not return to the original version.");
            }
            session.back();
            ListView list = chronicleList(new JournalUi(context), session);
            if (list.getFirstVisiblePosition() != 12 || list.getChildAt(0).getTop() != top) {
                throw new AssertionError("Saving an unchanged entry lost the chronicle's scroll position.");
            }
            return null;
        });
    }

    private void checkTextFiles(Context context, Path directory) throws Exception {
        Context isolated = new ContextWrapper(context) {
            @Override public Context getApplicationContext() { return this; }
            @Override public File getFilesDir() { return directory.toFile(); }
        };
        byte[] original = "\uFEFFQuiet morning".getBytes(StandardCharsets.UTF_8);
        Path file = Files.write(directory.resolve("notes.txt"), original);
        Uri selected = Uri.fromFile(file.toFile());
        JournalSession initial = new JournalSession(isolated);
        runAndWait(initial, () -> {
            initial.ready = true;
            initial.openEditor();
            JournalUi ui = new JournalUi(context);
            EntryEditor editor = new EntryEditor(ui, initial, () -> { }, () -> initial.selectTextFile(selected));
            require(editor, ui.string(R.string.choose_text_file)).performClick();
            return null;
        });
        Bundle state = runAndWait(initial, () -> {
            if (!initial.hasUnsavedChanges()) {
                throw new AssertionError("A TXT-only draft did not trigger discard protection.");
            }
            Bundle saved = new Bundle();
            initial.saveState(saved);
            return saved;
        });
        Files.write(file, "Bright morning".getBytes(StandardCharsets.UTF_8));
        JournalSession session = new JournalSession(isolated);
        runAndWait(session, () -> {
            session.load(state);
            return null;
        });
        runAndWait(session, () -> {
            EntryEditor editor = new EntryEditor(new JournalUi(context), session, () -> { }, () -> { });
            require(editor, "notes.txt").performClick();
            if (!session.textFilePreview.text().equals("Quiet morning")) {
                throw new AssertionError("The restored draft reread the modified source file.");
            }
            session.textFilePreview = null;
            session.save();
            return null;
        });
        runAndWait(session, () -> {
            require(new EntryPage(new JournalUi(context), session), "notes.txt").performClick();
            return null;
        });
        Path copy = directory.resolve("copy.txt");
        runAndWait(session, () -> {
            if (!session.textFilePreview.text().equals("Quiet morning")) {
                throw new AssertionError("The entry did not open its saved TXT copy.");
            }
            session.exportTextFile(Uri.fromFile(copy.toFile()), session.textFilePreview.bytes());
            session.textFilePreview = null;
            return null;
        }, R.string.text_file_saved);
        if (!Arrays.equals(original, Files.readAllBytes(copy))) {
            throw new AssertionError("Saving a TXT copy changed the original bytes.");
        }
        runAndWait(session, () -> {
            session.message = 0;
            session.openEditor();
            JournalUi ui = new JournalUi(context);
            EntryEditor editor = new EntryEditor(ui, session, () -> { }, () -> session.selectTextFile(selected));
            require(editor, ui.string(R.string.remove_text_file)).performClick();
            if (!session.hasUnsavedChanges() || session.draft.attachment() != null) {
                throw new AssertionError("Removing the TXT attachment left the draft unchanged.");
            }
            session.back();
            session.openEditor();
            require(new EntryEditor(ui, session, () -> { }, () -> session.selectTextFile(selected)),
                    ui.string(R.string.replace_text_file)).performClick();
            return null;
        });
        runAndWait(session, () -> {
            session.save();
            return null;
        });
        runAndWait(session, () -> {
            session.openHistory();
            return null;
        });
        LocalDate day = session.latest().recordedAt().atZone(ZoneId.systemDefault()).toLocalDate();
        Journal journal = new Journal(directory.resolve("journal"), Clock.systemUTC());
        ChronicleDiffSelection changes = new ChronicleDiffSelection(day.minusDays(1), day).compare(journal);
        runAndWait(session, () -> {
            for (Locale locale : new Locale[] {Locale.ENGLISH, Locale.GERMAN, Locale.FRENCH}) {
                Configuration config = new Configuration(context.getResources().getConfiguration());
                config.setLocale(locale);
                JournalUi ui = new JournalUi(context.createConfigurationContext(config));
                HistoryPage history = new HistoryPage(ui, session);
                require(history, ui.string(R.string.text_file_changes));
                checkHighlights(ui, history);
                session.diffSelection = changes;
                ChronicleDiffPage page = new ChronicleDiffPage(ui, session);
                require(header(page), page.getResources().getQuantityString(R.plurals.diff_text_files, 2, 2));
                View row = page.getAdapter().getView(1, null, page);
                require(row, ui.string(R.string.text_file_updated, "notes.txt"));
                checkHighlights(ui, row);
                require(page.getAdapter().getView(2, row, page), ui.string(R.string.text_file_added, "notes.txt"));
            }
            return null;
        });

        Revision previous = session.latest();
        Revision edited = journal.save(previous.entryId(), previous.number(), "A thought", PhotoEdit.KEEP);
        Files.move(directory.resolve("journal/attachments"), directory.resolve("missing"));
        JournalSession.Comparison comparison = JournalSession.Comparison.between(journal, previous, edited);
        LocalDate editDay = edited.recordedAt().atZone(ZoneId.systemDefault()).toLocalDate();
        ChronicleDiffSelection missing = new ChronicleDiffSelection(editDay, editDay).compare(journal);
        runAndWait(session, () -> {
            JournalUi ui = new JournalUi(context);
            String warning = ui.string(R.string.error_text_file_compare);
            session.comparison = comparison;
            require(new HistoryPage(ui, session), warning);
            session.diffSelection = missing;
            ChronicleDiffPage page = new ChronicleDiffPage(ui, session);
            require(page.getAdapter().getView(1, null, page), warning);
            return null;
        });
    }

    private <T> T runAndWait(JournalSession session, Callable<T> action) throws Exception {
        return runAndWait(session, action, 0);
    }

    private <T> T runAndWait(JournalSession session, Callable<T> action, int expectedMessage) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        CountDownLatch done = new CountDownLatch(1);
        runOnMainSync(() -> {
            task.run();
            session.observe(() -> {
                if (!session.busy) {
                    done.countDown();
                }
            });
        });
        T result = task.get();
        if (!done.await(10, TimeUnit.SECONDS) || session.message != expectedMessage) {
            throw new AssertionError("The journal action timed out or failed.");
        }
        return result;
    }

    static void checkScrollPosition(JournalUi ui, Revision entry) {
        JournalSession session = new JournalSession(ui.context);
        session.ready = true;
        session.chronicle = Collections.nCopies(30, entry);
        ListView list = chronicleList(ui, session);
        list.scrollListBy(ui.dp(16));
        int coverTop = list.getChildAt(0).getTop();
        list = chronicleList(ui, session);
        if (list.getFirstVisiblePosition() != 0 || list.getChildAt(0).getTop() != coverTop) {
            throw new AssertionError("The chronicle lost the partially visible cover.");
        }

        list.setSelectionFromTop(12, -ui.dp(16));
        layout(ui, list);
        int top = list.getChildAt(0).getTop();
        if (list.getFirstVisiblePosition() != 12 || top >= 0) {
            throw new AssertionError("Expected a partially visible entry at position 12, got "
                    + list.getFirstVisiblePosition() + " at " + top + " px.");
        }

        session.history = Collections.singletonList(entry);
        session.page = JournalSession.Page.ENTRY;
        session.back();
        ListView restored = chronicleList(ui, session);
        if (restored.getFirstVisiblePosition() != 12 || restored.getChildAt(0).getTop() != top) {
            throw new AssertionError("Back from an entry lost the chronicle's scroll position.");
        }

        session.chronicle = Collections.nCopies(31, entry);
        if (chronicleList(ui, session).getFirstVisiblePosition() != 0) {
            throw new AssertionError("A changed chronicle reused the previous list's scroll position.");
        }

        ListView small = chronicleList(ui, session, 120);
        small.scrollListBy(ui.dp(16));
        int smallTop = small.getChildAt(0).getTop();
        if (small.getChildCount() != 1 || !(small.getChildAt(0) instanceof ChronicleBar) || smallTop >= 0) {
            throw new AssertionError("Expected only the partially scrolled cover in the short window.");
        }
        session.openSettings();
        session.back();
        ListView returned = chronicleList(ui, session, 120);
        if (returned.getFirstVisiblePosition() != 0 || returned.getChildAt(0).getTop() != smallTop) {
            throw new AssertionError("Returning from Settings skipped the cover or moved it in a short window.");
        }
    }

    private static ListView chronicleList(JournalUi ui, JournalSession session) {
        return chronicleList(ui, session, 480);
    }

    private static ListView chronicleList(JournalUi ui, JournalSession session, int heightDp) {
        TimelinePage page = new TimelinePage(ui, session, new ChronicleBar(ui, session), null);
        layout(ui, page, heightDp);
        return (ListView) page.getChildAt(0);
    }

    private static void layout(JournalUi ui, View page) {
        layout(ui, page, 480);
    }

    private static void layout(JournalUi ui, View page, int heightDp) {
        int width = ui.dp(360);
        int height = ui.dp(heightDp);
        page.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        page.layout(0, 0, width, height);
    }

    private static View header(ChronicleDiffPage page) {
        return page.getAdapter().getView(0, null, page);
    }

    private static void checkHighlights(JournalUi ui, View view) {
        TextView text = require(view, "Quiet\u2009Bright morning");
        Spanned shown = (Spanned) text.getText();
        String spoken = text.getContentDescription().toString();
        if (shown.getSpans(0, 5, StrikethroughSpan.class).length != 1
                || shown.getSpans(0, 5, ForegroundColorSpan.class)[0].getForegroundColor() != ui.color(R.color.removed)
                || shown.getSpans(6, 12, ForegroundColorSpan.class)[0].getForegroundColor() != ui.color(R.color.added)
                || !spoken.contains(ui.string(R.string.diff_removed_readout, "Quiet"))
                || !spoken.contains(ui.string(R.string.diff_added_readout, "Bright"))) {
            throw new AssertionError("Text highlights or their spoken descriptions were missing.");
        }
    }

    private static TextView require(View view, String text) {
        TextView match = find(view, text);
        if (match == null) {
            throw new AssertionError("Missing or incorrect comparison text.");
        }
        return match;
    }

    private static TextView find(View view, String text) {
        if (view.getVisibility() != View.VISIBLE) {
            return null;
        }
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) {
            return (TextView) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView match = find(group.getChildAt(i), text);
                if (match != null) {
                    return match;
                }
            }
        }
        return null;
    }
}
