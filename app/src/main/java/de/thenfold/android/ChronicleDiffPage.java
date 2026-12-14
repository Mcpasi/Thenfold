package de.thenfold.android;

import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import de.thenfold.core.ChronicleDiff;
import de.thenfold.core.PhotoChange;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

final class ChronicleDiffPage extends ListView {
    private final JournalUi ui;
    private final Button from;
    private final Button to;
    private final Button compare;
    private final boolean valid;

    ChronicleDiffPage(JournalUi ui, JournalSession session) {
        super(ui.context);
        this.ui = ui;
        setDivider(null);
        setSelector(new ColorDrawable(Color.TRANSPARENT));
        setItemsCanFocus(true);
        setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(16));
        setClipToPadding(false);

        ChronicleDiffSelection selection = session.diffSelection;
        LinearLayout header = ui.column();
        LinearLayout dates = ui.row();
        dates.setGravity(Gravity.TOP);
        from = dateButton(dates, R.string.diff_from, selection.from, 0,
                value -> session.selectDiffDates(value, selection.to));
        to = dateButton(dates, R.string.diff_to, selection.to, 8,
                value -> session.selectDiffDates(selection.from, value));
        ui.add(header, dates, 0);

        valid = !selection.from.isAfter(selection.to);
        ChronicleDiff result = selection.result;
        if (result == null) {
            TextView hint = valid ? ui.text(ui.string(R.string.diff_period_hint), 15, ui.muted)
                    : ui.text(ui.string(R.string.diff_date_error), 15, ui.color(R.color.removed));
            hint.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
            ui.add(header, hint, 14);
            compare = ui.button(R.string.show_changes, true, session::compareChronicle);
            ui.add(header, compare, 14);
        } else {
            compare = null;
            addSummary(header, result);
        }
        addHeaderView(header, null, false);
        setAdapter(new Changes(result == null ? Collections.emptyList() : result.changes()));
        setBusy(session.busy);
    }

    private Button dateButton(LinearLayout dates, int label, LocalDate date, int margin,
                              Consumer<LocalDate> select) {
        LinearLayout field = ui.column();
        ui.add(field, ui.label(ui.string(label)), 0);
        Button button = ui.button(ui.shortDate(date), false, () -> ui.chooseDate(date, false, value -> {
            if (!date.equals(value)) {
                select.accept(value);
            }
        }));
        button.setSingleLine(false);
        button.setContentDescription(ui.string(label) + ", " + ui.shortDate(date));
        ui.add(field, button, 5);
        ui.addWeighted(dates, field, margin);
        return button;
    }

    void setBusy(boolean busy) {
        ui.setActionEnabled(from, !busy);
        ui.setActionEnabled(to, !busy);
        ui.setActionEnabled(compare, valid && !busy);
    }

    private void addSummary(LinearLayout header, ChronicleDiff result) {
        LinearLayout totals = ui.row();
        totals.setGravity(Gravity.TOP);
        ui.addWeighted(totals, words(result.addedWords(), R.plurals.words_added,
                R.color.added, R.color.added_surface), 0);
        ui.addWeighted(totals, words(result.removedWords(), R.plurals.words_removed,
                R.color.removed, R.color.removed_surface), 8);
        ui.add(header, totals, 16);

        LinearLayout stats = ui.column();
        stats.setBackground(ui.card(ui.surface, 16));
        stats.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        addCount(stats, R.plurals.diff_entries, result.changedEntries());
        addCount(stats, R.plurals.diff_thoughts, result.thoughtChanges());
        addCount(stats, R.plurals.diff_reflections, result.reflections());
        addCount(stats, R.plurals.diff_photos, result.photoChanges());
        ui.add(header, stats, 10);
        if (result.changes().isEmpty()) {
            ui.add(header, ui.text(ui.string(R.string.diff_empty), 16, ui.muted), 18);
        } else {
            int heading = result.thoughtChanges() == 0 ? R.string.diff_details : R.string.diff_changed_thoughts;
            TextView title = ui.heading(ui.string(heading), 23);
            title.setPadding(0, 0, 0, ui.dp(10));
            ui.add(header, title, 20);
        }
    }

    private TextView words(long count, int label, int color, int background) {
        int quantity = (int) Math.min(Integer.MAX_VALUE, count);
        SpannableString value = new SpannableString(getResources().getQuantityString(label, quantity, count));
        int end = value.toString().indexOf('\n');
        if (end > 0) {
            value.setSpan(new RelativeSizeSpan(1.7f), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            value.setSpan(new StyleSpan(Typeface.BOLD), 0, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        TextView view = ui.text(value, 14, ui.color(color));
        view.setGravity(Gravity.CENTER);
        view.setBackground(ui.shape(ui.color(background), 14));
        view.setPadding(ui.dp(6), ui.dp(10), ui.dp(6), ui.dp(10));
        return view;
    }

    private void addCount(LinearLayout stats, int label, int count) {
        String text = getResources().getQuantityString(label, count, count);
        ui.add(stats, ui.text(text, 16, ui.ink), stats.getChildCount() == 0 ? 0 : 5);
    }

    private final class Changes extends BaseAdapter {
        private final List<ChronicleDiff.Change> changes;

        Changes(List<ChronicleDiff.Change> changes) {
            this.changes = changes;
        }

        @Override public int getCount() { return changes.size(); }
        @Override public ChronicleDiff.Change getItem(int position) { return changes.get(position); }
        @Override public long getItemId(int position) { return position; }
        @Override public boolean areAllItemsEnabled() { return false; }
        @Override public boolean isEnabled(int position) { return false; }

        @Override
        public View getView(int position, View recycled, ViewGroup parent) {
            ChangeRow row = recycled == null ? new ChangeRow() : (ChangeRow) recycled;
            row.bind(getItem(position));
            return row;
        }
    }

    private final class ChangeRow extends LinearLayout {
        private final TextView date;
        private final TextView source;
        private final TextView text;
        private final TextView photo;

        ChangeRow() {
            super(ui.context);
            setOrientation(VERTICAL);
            setPadding(0, 0, 0, ui.dp(10));
            LinearLayout card = ui.column();
            card.setBackground(ui.card(ui.surface, 16));
            card.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
            date = ui.label("");
            date.setTextColor(ui.accent);
            date.setAccessibilityHeading(true);
            source = ui.text("", 14, ui.muted);
            text = ui.text("", 17, ui.ink);
            photo = ui.label("");
            ui.add(card, date, 0);
            ui.add(card, source, 3);
            ui.add(card, text, 10);
            ui.add(card, photo, 8);
            ui.add(this, card, 0);
        }

        void bind(ChronicleDiff.Change change) {
            date.setText(ui.timestamp(change.recordedAt()));
            if (change.isReflection()) {
                source.setText(ui.string(R.string.diff_reflection, change.version(),
                        ui.timestamp(change.entryCreatedAt())));
            } else if (change.version() == 1) {
                source.setText(R.string.new_entry);
            } else {
                source.setText(ui.string(R.string.diff_edit, change.version() - 1, change.version(),
                        ui.timestamp(change.entryCreatedAt())));
            }
            text.setVisibility(change.textDiff().isEmpty() ? GONE : VISIBLE);
            DiffDisplay.showText(ui, text, change.textDiff());
            photo.setVisibility(change.photoChange() == PhotoChange.NONE ? GONE : VISIBLE);
            photo.setText(DiffDisplay.photoCaption(change.photoChange()));
        }
    }
}
