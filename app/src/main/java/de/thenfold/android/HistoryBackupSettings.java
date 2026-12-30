package de.thenfold.android;

import android.graphics.Rect;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import de.thenfold.core.HistoryReport;

final class HistoryBackupSettings extends LinearLayout {
    private final JournalUi ui;
    private final Button[] actions;
    private final LinearLayout feedback;
    private final TextView message;
    private final TextView counts;
    private final TextView omissions;
    private final Button repair;
    private final Button continueImport;
    private HistoryTransfer shown;

    HistoryBackupSettings(JournalUi ui, Runnable exportHistory, Runnable importHistory, Runnable repairHistory,
                          Runnable resumeImport) {
        super(ui.context);
        this.ui = ui;
        setOrientation(VERTICAL);
        ui.panel(this);
        ui.add(this, ui.section(R.string.history_backup, R.drawable.ic_archive), 0);
        ui.add(this, ui.text(ui.string(R.string.history_backup_description), 14, ui.muted), 8);
        LinearLayout row = ui.pair();
        Button export = ui.button(R.string.export_history, false, exportHistory);
        Button importFile = ui.button(R.string.import_history, false, importHistory);
        ui.addWeighted(row, export, 0);
        ui.addWeighted(row, importFile, 8);
        ui.add(this, row, 14);

        feedback = ui.column();
        feedback.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        feedback.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        feedback.setVisibility(GONE);
        // Wait for the result to have a size, including after returning from the system picker.
        feedback.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                view.post(() -> view.requestRectangleOnScreen(new Rect(0, 0, view.getWidth(), view.getHeight()))));
        message = ui.text("", 15, ui.ink);
        counts = ui.label("");
        omissions = ui.text("", 14, ui.muted);
        repair = ui.button(R.string.repair_history, true, repairHistory);
        continueImport = ui.button(R.string.import_repaired_history, true, resumeImport);
        ui.add(feedback, message, 0);
        ui.add(feedback, counts, 6);
        ui.add(feedback, omissions, 4);
        ui.add(feedback, repair, 10);
        ui.add(feedback, continueImport, 10);
        ui.add(this, feedback, 12);
        actions = new Button[] {export, importFile, repair, continueImport};
    }

    void refresh(boolean busy, HistoryTransfer result) {
        for (Button button : actions) {
            button.setEnabled(!busy);
            button.setAlpha(busy ? .52f : 1f);
        }
        if (result == shown) {
            return;
        }
        shown = result;
        feedback.setVisibility(result == null ? GONE : VISIBLE);
        if (result == null) {
            return;
        }

        HistoryReport report = result.report;
        boolean repairable = result.repair != null;
        boolean needsAction = repairable || result.message == R.string.history_password_required;
        int surface = needsAction ? ui.accentLight
                : ui.color(report == null ? R.color.removed_surface : R.color.added_surface);
        feedback.setBackground(ui.shape(surface, 14));
        message.setText(result.message);
        counts.setVisibility(report == null ? GONE : VISIBLE);
        if (report != null) {
            String photos = getResources().getQuantityString(R.plurals.backup_photo_count, report.photos(), report.photos());
            String summary = ui.string(R.string.history_counts, ui.versions(report.versions()),
                    ui.revisitCount(report.reflections()), photos);
            if (report.attachments() > 0) {
                summary += " · " + getResources().getQuantityString(R.plurals.backup_text_file_count,
                        report.attachments(), report.attachments());
            }
            counts.setText(summary);
        }
        omissions.setVisibility(repairable ? VISIBLE : GONE);
        if (repairable) {
            omissions.setText(getResources().getQuantityString(R.plurals.history_omissions,
                    report.excludedFiles(), report.excludedFiles()));
        }
        repair.setVisibility(repairable ? VISIBLE : GONE);
        continueImport.setText(result.passwordSource == null ? R.string.import_repaired_history : R.string.unlock);
        continueImport.setVisibility(result.savedCopy != null || result.passwordSource != null ? VISIBLE : GONE);
    }
}
