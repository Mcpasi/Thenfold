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
import de.thenfold.core.TextFileDiff;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

final class ChronicleDiffPage extends ListView {
    private final JournalUi ui;
    private final ChronicleDiffSelection selection;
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
        setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(16));
        setScrollBarStyle(SCROLLBARS_OUTSIDE_OVERLAY);
        setClipToPadding(false);

        selection = session.diffSelection;
        LinearLayout header = ui.column();
        LinearLayout dates = ui.pair();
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
            ui.add(header, hint, 16);
            compare = ui.button(R.string.show_changes, true, session::compareChronicle);
            ui.add(header, compare, 18);
        } else {
            compare = null;
            addSummary(header, result);
        }
        addHeaderView(header, null, false);
        setAdapter(new Changes(result == null ? Collections.emptyList() : result.changes()));
        if (selection.listState != null) {
            onRestoreInstanceState(selection.listState);
        }
        setBusy(session.busy);
    }

    @Override
    protected void onDetachedFromWindow() {
        if (getChildCount() > 0) {
            selection.listState = onSaveInstanceState();
            // ListView omits the offset when the first row (our summary) is still visible.
            selection.headerScroll = getFirstVisiblePosition() == 0 ? getListPaddingTop() - getChildAt(0).getTop() : 0;
        }
        super.onDetachedFromWindow();
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        // A single scrollListBy call moves less than one viewport, which can shrink on rotation.
        int step = getHeight() - getPaddingTop() - getPaddingBottom() - 1;
        while (selection.headerScroll > 0 && step > 0) {
            int distance = Math.min(selection.headerScroll, step);
            selection.headerScroll -= distance;
            scrollListBy(distance);
        }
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
        ui.withIcon(button, R.drawable.ic_calendar);
        button.setPaddingRelative(ui.dp(10), ui.dp(8), ui.dp(10), ui.dp(8));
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
        LinearLayout totals = ui.pair();
        totals.setGravity(Gravity.TOP);
        ui.addWeighted(totals, words(result.addedWords(), R.plurals.words_added,
                R.color.added, R.color.added_surface), 0);
        ui.addWeighted(totals, words(result.removedWords(), R.plurals.words_removed,
                R.color.removed, R.color.removed_surface), 8);
        ui.add(header, totals, 16);

        LinearLayout stats = ui.column();
        ui.panel(stats);
        addCount(stats, R.plurals.diff_entries, result.changedEntries(), R.drawable.ic_layers);
        addCount(stats, R.plurals.diff_thoughts, result.thoughtChanges(), R.drawable.ic_write);
        addCount(stats, R.plurals.diff_reflections, result.reflections(), R.drawable.ic_reflect);
        addCount(stats, R.plurals.diff_photos, result.photoChanges(), R.drawable.ic_photo);
        if (result.textFileChanges() > 0) {
            addCount(stats, R.plurals.diff_text_files, result.textFileChanges(), R.drawable.ic_text_file);
        }
        ui.add(header, stats, 10);
        if (result.changes().isEmpty()) {
            ui.add(header, ui.text(ui.string(R.string.diff_empty), 16, ui.muted), 18);
        } else {
            int heading = result.thoughtChanges() == 0 || result.textFileChanges() > 0
                    ? R.string.diff_details : R.string.diff_changed_thoughts;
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

    private void addCount(LinearLayout stats, int label, int count, int icon) {
        String text = getResources().getQuantityString(label, count, count);
        TextView row = ui.text(text, 15, ui.ink);
        row.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        row.setCompoundDrawablePadding(ui.dp(10));
        ui.add(stats, row, stats.getChildCount() == 0 ? 0 : 8);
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
        private final TextView fileCaption;
        private final TextView fileText;

        ChangeRow() {
            super(ui.context);
            setOrientation(VERTICAL);
            setPadding(0, 0, 0, ui.dp(10));
            LinearLayout card = ui.column();
            ui.panel(card);
            date = ui.label("");
            date.setTextColor(ui.accent);
            date.setAccessibilityHeading(true);
            source = ui.text("", 14, ui.muted);
            text = ui.text("", 17, ui.ink);
            text.setLineSpacing(ui.dp(5), 1f);
            photo = ui.label("");
            fileCaption = ui.label("");
            fileCaption.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_text_file, 0, 0, 0);
            fileCaption.setCompoundDrawablePadding(ui.dp(6));
            fileText = ui.text("", 17, ui.ink);
            fileText.setLineSpacing(ui.dp(5), 1f);
            ui.add(card, date, 0);
            ui.add(card, source, 3);
            ui.add(card, text, 10);
            ui.add(card, photo, 8);
            ui.add(card, fileCaption, 12);
            ui.add(card, fileText, 6);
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
            TextFileDiff file = change.textFileDiff();
            boolean showCaption = file.kind() != TextFileDiff.Kind.NONE || !file.readable();
            fileCaption.setVisibility(showCaption ? VISIBLE : GONE);
            fileCaption.setText(showCaption ? DiffDisplay.fileCaption(ui, file) : "");
            fileText.setVisibility(file.parts().isEmpty() ? GONE : VISIBLE);
            DiffDisplay.showText(ui, fileText, file.parts());
        }
    }
}
