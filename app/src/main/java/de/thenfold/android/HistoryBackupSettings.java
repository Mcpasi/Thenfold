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
    private final Button importCopy;
    private HistoryTransfer shown;

    HistoryBackupSettings(JournalUi ui, Runnable exportHistory, Runnable importHistory, Runnable repairHistory,
                          Runnable importRepairedCopy) {
        super(ui.context);
        this.ui = ui;
        setOrientation(VERTICAL);
        ui.add(this, ui.heading(ui.string(R.string.history_backup), 23), 0);
        ui.add(this, ui.text(ui.string(R.string.history_backup_description), 14, ui.muted), 4);
        LinearLayout row = ui.row();
        Button export = ui.button(R.string.export_history, false, exportHistory);
        Button importFile = ui.button(R.string.import_history, false, importHistory);
        ui.addWeighted(row, export, 0);
        ui.addWeighted(row, importFile, 8);
        ui.add(this, row, 12);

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
        importCopy = ui.button(R.string.import_repaired_history, true, importRepairedCopy);
        ui.add(feedback, message, 0);
        ui.add(feedback, counts, 6);
        ui.add(feedback, omissions, 4);
        ui.add(feedback, repair, 10);
        ui.add(feedback, importCopy, 10);
        ui.add(this, feedback, 12);
        actions = new Button[] {export, importFile, repair, importCopy};
        for (Button button : actions) {
            button.setSingleLine(false);
        }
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
        boolean repairable = result.repairSource != null;
        int surface = report == null ? ui.color(R.color.removed_surface)
                : repairable ? ui.accentLight : ui.color(R.color.added_surface);
        feedback.setBackground(ui.shape(surface, 14));
        message.setText(result.message);
        counts.setVisibility(report == null ? GONE : VISIBLE);
        if (report != null) {
            String photos = getResources().getQuantityString(R.plurals.backup_photo_count, report.photos(), report.photos());
            counts.setText(ui.string(R.string.history_counts, ui.versions(report.versions()),
                    ui.revisitCount(report.reflections()), photos));
        }
        omissions.setVisibility(repairable ? VISIBLE : GONE);
        if (repairable) {
            omissions.setText(getResources().getQuantityString(R.plurals.history_omissions,
                    report.excludedFiles(), report.excludedFiles()));
        }
        repair.setVisibility(repairable ? VISIBLE : GONE);
        importCopy.setVisibility(result.savedCopy == null ? GONE : VISIBLE);
    }
}
