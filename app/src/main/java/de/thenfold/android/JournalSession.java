package de.thenfold.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.util.Log;

import de.thenfold.core.Attachment;
import de.thenfold.core.AttachmentEdit;
import de.thenfold.core.HistoryReport;
import de.thenfold.core.Journal;
import de.thenfold.core.PhotoEdit;
import de.thenfold.core.Revisit;
import de.thenfold.core.Revision;
import de.thenfold.core.ShareCard;
import de.thenfold.core.TextDiff;
import de.thenfold.core.TextFile;
import de.thenfold.core.TextFileDiff;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.stream.Collectors;

final class JournalSession {
    enum Page { CHRONICLE, CHRONICLE_DIFF, ENTRY, EDITOR, HISTORY, REVISIT, SETTINGS, SHARE }

    private static final String SETTINGS_OPEN = "settings_open";
    private static final String AS_OF_DATE = "as_of_date";
    private static final String AS_OF_ZONE = "as_of_zone";
    private static final String SHARE_FIRST = "share_first";
    private static final String SHARE_SECOND = "share_second";
    private static final String SHARE_KEEP_OLDER = "share_keep_older";
    private static final ExecutorService STORAGE = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Context context;
    private Journal journal;
    private Runnable observer;
    private Runnable pendingSelection;
    private Runnable pendingHistoryTransfer;
    private List<Revisit> revisits = Collections.emptyList();
    private LocalDate asOfDate;
    private ZoneId asOfZone;
    private Page shareReturnPage;
    private ZoneId shareZone;
    private Locale shareLocale;

    Page page = Page.CHRONICLE;
    List<Revision> chronicle = Collections.emptyList();
    TimelinePage.ScrollPosition chroniclePosition;
    ChronicleDiffSelection diffSelection;
    List<Revision> history = Collections.emptyList();
    EntryPage.ScrollPosition entryPosition;
    Draft draft;
    TextFile textFilePreview;
    Comparison comparison;
    Revision revisitSource;
    RevisitDraft revisitDraft;
    ShareCard shareCard;
    ShareCardRenderer.Preview sharePreview;
    Uri sharedImage;
    HistoryTransfer historyTransfer;
    boolean chooseExportFile;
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
        String savedDate = state == null ? null : state.getString(AS_OF_DATE);
        if (savedDate != null) {
            asOfDate = LocalDate.parse(savedDate);
            String savedZone = state.getString(AS_OF_ZONE);
            asOfZone = savedZone == null ? ZoneId.systemDefault() : ZoneId.of(savedZone);
        }
        String savedEntry = state == null ? null : state.getString("entry_id");
        UUID openedId = savedEntry == null ? null : UUID.fromString(savedEntry);
        ChronicleDiffSelection savedDiff = ChronicleDiffSelection.restore(state);
        LocalDate date = asOfDate;
        ZoneId zone = asOfZone;
        work(() -> {
            List<Revision> entries = journal().latestEntries(date, zone);
            List<Revision> opened = openedId == null ? Collections.emptyList()
                    : journal().history(openedId, date, zone);
            Comparison restored = openedId == null ? null : restoreComparison(state, opened);
            List<Revisit> responses = restored == null ? Collections.emptyList()
                    : journal().revisits(openedId, date, zone);
            return () -> {
                chronicle = entries;
                ready = true;
                history = opened;
                revisits = responses;
                if (openedId != null) {
                    if (restored == null) {
                        restoreEditor(state, openedId);
                    } else {
                        restoreHistory(state, restored);
                    }
                    restoreShare(state);
                } else if (savedDiff != null) {
                    diffSelection = savedDiff;
                    page = Page.CHRONICLE_DIFF;
                    if (state.getBoolean(ChronicleDiffSelection.SHOW_RESULTS)) {
                        compareChronicle();
                    }
                }
                Runnable result = pendingSelection;
                pendingSelection = null;
                if (result != null && page == Page.EDITOR) {
                    result.run();
                }
            };
        }, Runnable::run, R.string.error_loading);
    }

    void saveState(Bundle state) {
        if (asOfDate != null) {
            state.putString(AS_OF_DATE, asOfDate.toString());
            state.putString(AS_OF_ZONE, asOfZone.getId());
        }
        if (page == Page.EDITOR) {
            state.putString("entry_id", draft.id.toString());
            state.putInt("draft_base", draft.baseNumber());
            state.putString("draft_text", draft.text);
            state.putBoolean("draft_remove_photo", draft.removePhoto);
            if (draft.imported != null) {
                state.putString("draft_photo", draft.imported.getFileName().toString());
            }
            state.putBoolean("draft_remove_attachment", draft.fileEdit == AttachmentEdit.REMOVE);
            TextFile selected = draft.fileEdit.replacement();
            if (selected != null) {
                state.putString("draft_file_name", selected.attachment().name());
                state.putByteArray("draft_file_bytes", selected.bytes());
            }
        } else if (page == Page.SETTINGS) {
            state.putBoolean(SETTINGS_OPEN, true);
        } else if (page == Page.CHRONICLE_DIFF) {
            diffSelection.save(state, busy);
        } else if (page != Page.CHRONICLE) {
            state.putString("entry_id", latest().entryId().toString());
        }
        if (page == Page.HISTORY || page == Page.REVISIT || (page == Page.SHARE && shareReturnPage == Page.HISTORY)) {
            state.putInt("history_before", comparison.before.number());
            if (comparison.after != null) {
                state.putInt("history_after", comparison.after.number());
            }
        }
        if (page == Page.REVISIT) {
            state.putInt("revisit_source", revisitSource.number());
            if (revisitDraft != null) {
                state.putString("revisit_id", revisitDraft.id.toString());
                state.putString("revisit_text", revisitDraft.text);
            }
        }
        if (page == Page.SHARE) {
            List<Revision> versions = shareCard.versions();
            state.putInt(SHARE_FIRST, versions.get(0).number());
            if (versions.size() == 2) {
                state.putInt(SHARE_SECOND, versions.get(1).number());
                state.putBoolean(SHARE_KEEP_OLDER, shareCard.primaryVersion() == versions.get(0));
            }
        }
    }

    private void restoreEditor(Bundle state, UUID id) {
        page = history.isEmpty() ? Page.CHRONICLE : Page.ENTRY;
        if (isAsOf()) {
            return;
        }
        int baseNumber = state.getInt("draft_base", -1);
        Revision base = history.isEmpty() ? null : latest();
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
        if (state.getBoolean("draft_remove_attachment")) {
            draft.fileEdit = AttachmentEdit.REMOVE;
        }
        byte[] bytes = state.getByteArray("draft_file_bytes");
        if (bytes != null) {
            try {
                TextFile selected = TextFile.read(state.getString("draft_file_name", ""), new ByteArrayInputStream(bytes));
                draft.fileEdit = AttachmentEdit.replace(selected);
            } catch (IOException invalid) {
                message = R.string.error_text_file;
            }
        }
        page = Page.EDITOR;
    }

    private Comparison restoreComparison(Bundle state, List<Revision> opened) {
        Revision before = revisionWithNumber(opened, state.getInt("history_before"));
        int afterNumber = state.getInt("history_after");
        Revision after = revisionWithNumber(opened, afterNumber);
        if (before == null || (afterNumber != 0 && after == null)) {
            return null;
        }
        return Comparison.between(journal, before, after);
    }

    private void restoreHistory(Bundle state, Comparison restored) {
        comparison = restored;
        page = Page.HISTORY;

        Revision source = revisionWithNumber(history, state.getInt("revisit_source"));
        if (source == null || (isAsOf() && revisitsOf(source).isEmpty())) {
            return;
        }
        revisitSource = source;
        page = Page.REVISIT;
        String draftId = state.getString("revisit_id");
        if (draftId != null && !isAsOf()) {
            UUID id = UUID.fromString(draftId);
            // A save may have finished after the activity captured the draft.
            if (revisits.stream().noneMatch(revisit -> revisit.id().equals(id))) {
                revisitDraft = new RevisitDraft(id, state.getString("revisit_text", ""));
            }
        }
    }

    private void restoreShare(Bundle state) {
        int firstNumber = state.getInt(SHARE_FIRST);
        if (firstNumber == 0 || (page != Page.ENTRY && page != Page.HISTORY)) {
            return;
        }
        int secondNumber = state.getInt(SHARE_SECOND);
        if (secondNumber == firstNumber) {
            return;
        }
        Revision first = revisionWithNumber(history, firstNumber);
        Revision second = revisionWithNumber(history, secondNumber);
        if (first != null && (secondNumber == 0 || second != null)) {
            boolean keepNewer = second != null && !state.getBoolean(SHARE_KEEP_OLDER);
            openShare(keepNewer ? ShareCard.of(second, first) : ShareCard.of(first, second));
        }
    }

    private static Revision revisionWithNumber(List<Revision> revisions, int number) {
        return revisions.stream().filter(revision -> revision.number() == number).findFirst().orElse(null);
    }

    boolean isAsOf() {
        return asOfDate != null;
    }

    LocalDate asOfDate() {
        return asOfDate;
    }

    ZoneId displayZone() {
        if (page == Page.CHRONICLE_DIFF) {
            return diffSelection.zone;
        }
        return asOfZone == null ? ZoneId.systemDefault() : asOfZone;
    }

    private Locale displayLocale() {
        return AppLanguage.load(context).resolve(context.getResources().getConfiguration().getLocales());
    }

    void showChronicle(LocalDate date) {
        ZoneId zone = date == null ? null : ZoneId.systemDefault();
        if (page == Page.EDITOR || revisitDraft != null
                || (page == Page.CHRONICLE && ready
                        && Objects.equals(date, asOfDate) && Objects.equals(zone, asOfZone))) {
            return;
        }
        work(() -> journal().latestEntries(date, zone), entries -> {
            asOfDate = date;
            asOfZone = zone;
            chronicle = entries;
            ready = true;
            history = Collections.emptyList();
            revisits = Collections.emptyList();
            comparison = null;
            revisitSource = null;
            clearShare();
            page = Page.CHRONICLE;
        }, R.string.error_loading);
    }

    Revision latest() {
        return history.get(history.size() - 1);
    }

    void openChronicleDiff() {
        if (page == Page.CHRONICLE && ready && !busy && !isAsOf()) {
            LocalDate today = LocalDate.now();
            page = Page.CHRONICLE_DIFF;
            selectDiffDates(today.minusDays(29), today);
        }
    }

    void selectDiffDates(LocalDate from, LocalDate to) {
        if (!busy && page == Page.CHRONICLE_DIFF) {
            diffSelection = new ChronicleDiffSelection(from, to);
            changed();
        }
    }

    void compareChronicle() {
        ChronicleDiffSelection selection = diffSelection;
        if (page == Page.CHRONICLE_DIFF && !selection.from.isAfter(selection.to)) {
            work(() -> selection.compare(journal()), result -> diffSelection = result, R.string.error_chronicle_diff);
        }
    }

    Path photoOf(Revision revision) {
        return journal.photoPath(revision);
    }

    void openSettings() {
        if (!busy && page == Page.CHRONICLE) {
            historyTransfer = null;
            page = Page.SETTINGS;
            changed();
        }
    }

    void checkExport() {
        if (busy || page != Page.SETTINGS) {
            return;
        }
        historyTransfer = null;
        work(() -> journal().inspectExport(), report -> {
            if (report.status() == HistoryReport.Status.COMPLETE) {
                chooseExportFile = true;
            } else {
                historyTransfer = HistoryTransfer.damagedExport(report);
            }
        }, () -> historyTransfer = HistoryTransfer.failure(R.string.error_check_history));
    }

    void exportHistory(Uri uri, char[] password) {
        historyWork(() -> HistoryTransfer.exportTo(context, journal(), uri, password), password,
                R.string.error_export_history);
    }

    void importHistory(Uri uri) {
        importHistory(uri, null);
    }

    void importHistory(Uri uri, char[] password) {
        historyWork(() -> HistoryTransfer.importFrom(context, journal(), uri, password), password,
                R.string.error_import_history);
    }

    void repairHistory(HistoryTransfer.Repair request, Uri destination, char[] password) {
        historyWork(() -> HistoryTransfer.repair(context, journal(), request, destination, password), password,
                request.source == null ? R.string.error_repair_export : R.string.error_repair_history);
    }

    private void historyWork(JournalWork<HistoryTransfer> task, char[] password, int errorMessage) {
        if (page != Page.SETTINGS) {
            AppAccess.erase(password);
            return;
        }
        if (!ready && busy) {
            // The picker can return while a recreated activity is loading the chronicle.
            pendingHistoryTransfer = () -> historyWork(task, password, errorMessage);
            return;
        }
        if (busy) {
            AppAccess.erase(password);
            return;
        }
        historyTransfer = null;
        LocalDate date = asOfDate;
        ZoneId zone = asOfZone;
        work(() -> {
            HistoryTransfer result;
            try {
                result = task.run();
            } finally {
                AppAccess.erase(password);
            }
            if (result.message != R.string.history_imported) {
                return () -> historyTransfer = result;
            }
            List<Revision> entries;
            try {
                entries = journal().latestEntries(date, zone);
            } catch (IOException | RuntimeException error) {
                // A display error after a committed import must not be reported as a failed import.
                Log.w("Thenfold", "Could not reload the chronicle after import", error);
                return () -> {
                    historyTransfer = result;
                    ready = false;
                    message = R.string.error_loading;
                };
            }
            return () -> {
                historyTransfer = result;
                chronicle = entries;
                ready = true;
            };
        }, Runnable::run, () -> historyTransfer = HistoryTransfer.failure(errorMessage));
    }

    void openEntry(Revision revision) {
        LocalDate date = asOfDate;
        ZoneId zone = asOfZone;
        work(() -> {
            List<Revision> entry = journal().history(revision.entryId(), date, zone);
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
        if (busy || isAsOf()) {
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
            pendingSelection = () -> selectPhoto(uri);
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

    void selectTextFile(Uri uri) {
        if (!ready && busy) {
            pendingSelection = () -> selectTextFile(uri);
            return;
        }
        if (page == Page.EDITOR) {
            work(() -> TextFilePreview.read(context, uri), file -> draft.fileEdit = AttachmentEdit.replace(file),
                    R.string.error_text_file);
        }
    }

    void removeTextFile() {
        if (!busy && page == Page.EDITOR) {
            draft.fileEdit = AttachmentEdit.REMOVE;
            changed();
        }
    }

    void previewDraftFile() {
        if (draft.fileEdit.replacement() != null) {
            textFilePreview = draft.fileEdit.replacement();
            changed();
        } else {
            previewTextFile(draft.base);
        }
    }

    void previewTextFile(Revision revision) {
        work(() -> journal().readTextFile(revision), file -> textFilePreview = file, R.string.error_text_file_preview);
    }

    void exportTextFile(Uri destination, byte[] copy) {
        work(() -> {
            TextFilePreview.write(context, destination, copy);
            return R.string.text_file_saved;
        }, result -> message = result, R.string.error_text_file_export);
    }

    void save() {
        if (busy || isAsOf()) {
            return;
        }
        if (draftPhoto() == null && draft.attachment() == null && !Journal.hasText(draft.text)) {
            message = R.string.error_empty;
            changed();
            return;
        }
        Draft saving = draft;
        String text = saving.text;
        work(() -> {
            try (InputStream input = saving.imported == null ? null : Files.newInputStream(saving.imported)) {
                PhotoEdit photo = input != null ? PhotoEdit.replace(input)
                        : saving.removePhoto ? PhotoEdit.REMOVE : PhotoEdit.KEEP;
                return journal().save(saving.id, saving.baseNumber(), text, photo, saving.fileEdit);
            }
        }, result -> {
            // The chronicle keeps its scroll position as long as the list stays the same.
            if (result.number() > saving.baseNumber()) {
                List<Revision> revisions = saving.base == null ? new ArrayList<>() : new ArrayList<>(history);
                revisions.add(result);
                history = revisions;

                List<Revision> entries = new ArrayList<>(chronicle);
                entries.removeIf(entry -> entry.entryId().equals(result.entryId()));
                entries.add(result);
                entries.sort(Revision.NEWEST_FIRST);
                chronicle = entries;
            }
            removeDraftFile(saving.imported);
            draft = null;
            page = Page.ENTRY;
        }, R.string.error_save);
    }

    void openHistory() {
        Revision latest = latest();
        Revision previous = history.size() > 1 ? history.get(history.size() - 2) : null;
        LocalDate date = asOfDate;
        ZoneId zone = asOfZone;
        work(() -> {
            List<Revisit> responses = journal().revisits(latest.entryId(), date, zone);
            Comparison selected = Comparison.between(journal, latest, previous);
            return () -> {
                revisits = responses;
                comparison = selected;
                page = Page.HISTORY;
            };
        }, Runnable::run, R.string.error_history);
    }

    void compare(Revision first, Revision second) {
        work(() -> Comparison.between(journal(), first, second), result -> {
            comparison = result;
            page = Page.HISTORY;
        }, R.string.error_compare);
    }

    void openShare() {
        if (busy) {
            return;
        }
        if (page == Page.HISTORY) {
            Revision before = comparison.before;
            Revision after = comparison.after;
            openShare(after == null ? ShareCard.of(before, null) : ShareCard.of(after, before));
        } else if (page == Page.ENTRY) {
            openShare(ShareCard.of(latest(), null));
        }
    }

    private void openShare(ShareCard card) {
        shareReturnPage = page;
        page = Page.SHARE;
        selectShare(card);
    }

    void selectShare(ShareCard card) {
        selectShare(card, false);
    }

    private void selectShare(ShareCard card, boolean shareWhenReady) {
        if (busy || page != Page.SHARE) {
            return;
        }
        shareCard = card;
        sharePreview = null;
        sharedImage = null;
        ZoneId zone = displayZone();
        Locale locale = displayLocale();
        shareZone = zone;
        shareLocale = locale;
        work(() -> ShareCardRenderer.render(context, zone, locale, card, this::photoOf), result -> {
            sharePreview = result;
            if (shareWhenReady) {
                prepareShare();
            }
        }, R.string.error_share_card);
    }

    boolean refreshShareForDisplayChange() {
        return refreshShareForDisplayChange(sharedImage != null);
    }

    private boolean refreshShareForDisplayChange(boolean shareWhenReady) {
        if (page != Page.SHARE || busy
                || (displayZone().equals(shareZone) && displayLocale().equals(shareLocale))) {
            return false;
        }
        selectShare(shareCard, shareWhenReady);
        return true;
    }

    void prepareShare() {
        if (page != Page.SHARE || busy || refreshShareForDisplayChange(true) || sharePreview == null) {
            return;
        }
        Bitmap image = sharePreview.image;
        work(() -> ShareCardProvider.write(context, image), uri -> sharedImage = uri, R.string.error_share_card);
    }

    private void clearShare() {
        shareCard = null;
        sharePreview = null;
        sharedImage = null;
        shareReturnPage = null;
        shareZone = null;
        shareLocale = null;
    }

    List<Revisit> revisitsOf(Revision source) {
        return revisits.stream()
                .filter(revisit -> revisit.revisionNumber() == source.number()
                        && revisit.entryId().equals(source.entryId()))
                .collect(Collectors.toList());
    }

    void writeRevisit(Revision source) {
        if (!isAsOf()) {
            openRevisit(source, new RevisitDraft(UUID.randomUUID(), ""));
        }
    }

    void viewRevisits(Revision source) {
        openRevisit(source, null);
    }

    void writeRecapRevisit(Revision recap, Runnable opened) {
        UUID entry = recap.entryId();
        boolean historical = isAsOf();
        List<Revision> currentChronicle = chronicle;
        Path draftPhoto = draft == null ? null : draft.imported;
        work(() -> {
            List<Revision> revisions = journal().history(entry);
            Revision source = revisionWithNumber(revisions, recap.number());
            if (source == null) {
                throw new IOException("The memory recap version is missing.");
            }
            List<Revision> entries = historical ? journal().latestEntries() : currentChronicle;
            List<Revisit> responses = journal().revisits(entry);
            Revision latest = revisions.get(revisions.size() - 1);
            Revision other = latest != source ? latest
                    : revisions.size() > 1 ? revisions.get(revisions.size() - 2) : null;
            Comparison selected = Comparison.between(journal, source, other);
            return () -> {
                removeDraftFile(draftPhoto);
                draft = null;
                diffSelection = null;
                clearShare();
                asOfDate = null;
                asOfZone = null;
                chronicle = entries;
                history = revisions;
                revisits = responses;
                comparison = selected;
                setRevisit(source, new RevisitDraft(UUID.randomUUID(), ""));
                opened.run();
            };
        }, Runnable::run, R.string.error_memory_recap_unavailable);
    }

    private void openRevisit(Revision source, RevisitDraft draft) {
        if (busy || page != Page.HISTORY) {
            return;
        }
        setRevisit(source, draft);
        changed();
    }

    private void setRevisit(Revision source, RevisitDraft draft) {
        revisitSource = source;
        revisitDraft = draft;
        page = Page.REVISIT;
    }

    void saveRevisit() {
        if (busy || isAsOf() || revisitDraft == null) {
            return;
        }
        Revision source = revisitSource;
        UUID id = revisitDraft.id;
        String text = revisitDraft.text;
        if (!Journal.hasRevisitText(text)) {
            message = R.string.error_empty_revisit;
            changed();
            return;
        }
        work(() -> journal().saveRevisit(source.entryId(), source.number(), id, text), result -> {
            List<Revisit> updated = new ArrayList<>(revisits);
            updated.removeIf(revisit -> revisit.id().equals(result.id()));
            updated.add(result);
            updated.sort(Revisit.NEWEST_FIRST);
            revisits = updated;
            revisitDraft = null;
        }, R.string.error_save_revisit);
    }

    boolean hasUnsavedChanges() {
        if (page == Page.EDITOR) {
            return draft.isDirty();
        }
        return page == Page.REVISIT && revisitDraft != null && Journal.hasRevisitText(revisitDraft.text);
    }

    void back() {
        if (busy) {
            return;
        }
        switch (page) {
            case CHRONICLE_DIFF:
                diffSelection = null;
                page = Page.CHRONICLE;
                break;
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
            case REVISIT:
                revisitSource = null;
                revisitDraft = null;
                page = Page.HISTORY;
                break;
            case SHARE:
                page = shareReturnPage;
                clearShare();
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
        work(task, success, () -> message = errorMessage);
    }

    private <T> void work(JournalWork<T> task, Consumer<T> success, Runnable failure) {
        if (busy) {
            return;
        }
        busy = true;
        changed();
        STORAGE.execute(() -> {
            try {
                T result = task.run();
                main.post(() -> finishWork(() -> success.accept(result)));
            } catch (IOException | RuntimeException error) {
                Log.w("Thenfold", "Journal operation failed", error);
                main.post(() -> finishWork(() -> {
                    if (error instanceof Journal.ConflictException) {
                        message = R.string.error_conflict;
                    } else {
                        failure.run();
                    }
                }));
            }
        });
    }

    private void finishWork(Runnable update) {
        busy = false;
        update.run();
        Runnable transfer = pendingHistoryTransfer;
        pendingHistoryTransfer = null;
        if (transfer == null) {
            changed();
        } else {
            transfer.run();
        }
    }

    private void changed() {
        if (observer != null) {
            observer.run();
        }
    }

    static final class Draft {
        final UUID id;
        final Revision base;
        final JournalUi.EditorSelection selection = new JournalUi.EditorSelection();
        String text;
        Path imported;
        boolean removePhoto;
        AttachmentEdit fileEdit = AttachmentEdit.KEEP;

        Draft(UUID id, Revision base) {
            this.id = id;
            this.base = base;
            text = base == null ? "" : base.text();
        }

        int baseNumber() {
            return base == null ? 0 : base.number();
        }

        Attachment attachment() {
            return fileEdit.applyTo(base);
        }

        boolean isDirty() {
            if (imported != null || removePhoto
                    || !Objects.equals(attachment(), base == null ? null : base.attachment())) {
                return true;
            }
            return base == null ? Journal.hasText(text) : !text.equals(base.text());
        }
    }

    static final class RevisitDraft {
        final UUID id;
        final JournalUi.EditorSelection selection = new JournalUi.EditorSelection();
        String text;

        RevisitDraft(UUID id, String text) {
            this.id = id;
            this.text = text;
        }
    }

    static final class Comparison {
        final Revision before;
        final Revision after;
        final List<TextDiff.Part> textDiff;
        final TextFileDiff fileDiff;
        Parcelable scrollState;

        private Comparison(Journal journal, Revision before, Revision after) {
            this.before = before;
            this.after = after;
            textDiff = after == null ? Collections.emptyList() : TextDiff.between(before.text(), after.text());
            fileDiff = after == null ? null : TextFileDiff.between(journal, before, after);
        }

        static Comparison between(Journal journal, Revision first, Revision second) {
            if (second == null) {
                return new Comparison(journal, first, null);
            }
            boolean firstIsOlder = first.number() < second.number();
            Revision before = firstIsOlder ? first : second;
            Revision after = firstIsOlder ? second : first;
            return new Comparison(journal, before, after);
        }
    }

    private interface JournalWork<T> {
        T run() throws IOException;
    }
}
