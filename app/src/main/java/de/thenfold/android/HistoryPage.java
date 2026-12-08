package de.thenfold.android;

import android.app.AlertDialog;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import de.thenfold.core.Revision;
import de.thenfold.core.TextDiff;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class HistoryPage extends ScrollView {
    private final JournalUi ui;
    private final JournalSession session;

    HistoryPage(JournalUi ui, JournalSession session) {
        super(ui.context);
        this.ui = ui;
        this.session = session;
        setFillViewport(true);
        LinearLayout content = ui.contentColumn();
        addView(content, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        JournalSession.Comparison comparison = session.comparison;
        Revision before = comparison.before;
        Revision after = comparison.after;
        if (after == null) {
            ui.add(content, ui.heading(ui.string(R.string.version_number, before.number()), 24), 0);
            addVersionDetails(content, before);
            return;
        }

        LinearLayout versions = ui.row();
        versions.setGravity(Gravity.TOP);
        ui.addWeighted(versions, versionSelector(R.string.older_version, before, after), 0);
        ui.addWeighted(versions, versionSelector(R.string.newer_version, after, before), 10);
        ui.add(content, versions, 0);

        if (!comparison.textDiff.isEmpty()) {
            addTextDiff(content, comparison.textDiff);
        }
        if (before.hasPhoto() || after.hasPhoto()) {
            addPhotoDiff(content, before, after);
        }
    }

    private LinearLayout versionSelector(int label, Revision revision, Revision other) {
        LinearLayout column = ui.column();
        ui.add(column, ui.label(ui.string(label)), 0);
        Button choose = ui.button(ui.string(R.string.version_number, revision.number()) + " ▾",
                false, () -> chooseVersion(revision, other));
        choose.setContentDescription(ui.string(label) + ", " + ui.string(R.string.version_number, revision.number()));
        ui.add(column, choose, 6);
        addVersionDetails(column, revision);
        return column;
    }

    private void addVersionDetails(LinearLayout column, Revision revision) {
        ui.add(column, ui.text(ui.timestamp(revision.recordedAt()), 13, ui.muted), 4);
        if (!session.isAsOf()) {
            String prompt = ui.string(R.string.revisit_prompt);
            Button write = ui.button(prompt, false, () -> session.writeRevisit(revision));
            write.setSingleLine(false);
            write.setContentDescription(ui.string(R.string.version_label, revision.number(), prompt));
            ui.add(column, write, 8);
        }

        int count = session.revisitsOf(revision).size();
        if (count > 0) {
            String label = ui.revisitCount(count);
            Button view = ui.button(label, false, () -> session.viewRevisits(revision));
            view.setContentDescription(ui.string(R.string.version_label, revision.number(), label));
            ui.add(column, view, 4);
        }
    }

    private void chooseVersion(Revision current, Revision other) {
        if (session.busy) {
            return;
        }
        List<Revision> options = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        int checked = -1;
        for (Revision revision : session.history) {
            if (revision.number() == other.number()) {
                continue;
            }
            if (revision.number() == current.number()) {
                checked = options.size();
            }
            options.add(revision);
            labels.add(ui.versionLabel(revision));
        }
        ui.showDialog(new AlertDialog.Builder(ui.context)
                .setTitle(R.string.choose_version)
                .setSingleChoiceItems(labels.toArray(new String[0]), checked, (dialog, index) -> {
                    dialog.dismiss();
                    Revision selected = options.get(index);
                    if (selected.number() != current.number()) {
                        session.compare(selected, other);
                    }
                })
                .setNegativeButton(R.string.close, null)
                .create());
    }

    private void addTextDiff(LinearLayout content, List<TextDiff.Part> diff) {
        ui.add(content, ui.heading(ui.string(R.string.text_changes), 24), 24);
        if (diff.stream().allMatch(part -> part.kind() == TextDiff.Kind.UNCHANGED)) {
            ui.add(content, ui.text(ui.string(R.string.text_unchanged), 15, ui.muted), 6);
            return;
        }
        LinearLayout legend = ui.row();
        int removed = ui.color(R.color.removed);
        int added = ui.color(R.color.added);
        int removedBackground = ui.color(R.color.removed_surface);
        int addedBackground = ui.color(R.color.added_surface);
        if (diff.stream().anyMatch(part -> part.kind() == TextDiff.Kind.REMOVED)) {
            ui.addCompact(legend, legendChip(R.string.removed, removed, removedBackground), 0);
        }
        if (diff.stream().anyMatch(part -> part.kind() == TextDiff.Kind.ADDED)) {
            ui.addCompact(legend, legendChip(R.string.added, added, addedBackground), 6);
        }
        ui.add(content, legend, 8);

        SpannableStringBuilder shown = new SpannableStringBuilder();
        StringBuilder spoken = new StringBuilder();
        TextDiff.Kind previous = TextDiff.Kind.UNCHANGED;
        for (TextDiff.Part part : diff) {
            if (part.kind() != TextDiff.Kind.UNCHANGED && previous != TextDiff.Kind.UNCHANGED) {
                shown.append('\u2009');
            }
            int start = shown.length();
            shown.append(part.text());
            switch (part.kind()) {
                case REMOVED:
                    addSpans(shown, start, removed, removedBackground);
                    shown.setSpan(new StrikethroughSpan(), start, shown.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    spoken.append(' ').append(ui.string(R.string.diff_removed_readout, part.text())).append(' ');
                    break;
                case ADDED:
                    addSpans(shown, start, added, addedBackground);
                    spoken.append(' ').append(ui.string(R.string.diff_added_readout, part.text())).append(' ');
                    break;
                case UNCHANGED:
                    spoken.append(part.text());
                    break;
            }
            previous = part.kind();
        }
        TextView text = ui.text(shown, 17, ui.ink);
        text.setContentDescription(spoken);
        text.setBackground(ui.card(ui.surface, 16));
        text.setPadding(ui.dp(14), ui.dp(14), ui.dp(14), ui.dp(14));
        ui.add(content, text, 10);
    }

    private TextView legendChip(int label, int color, int background) {
        TextView chip = ui.text(ui.string(label), 13, color);
        chip.setPadding(ui.dp(9), ui.dp(4), ui.dp(9), ui.dp(4));
        chip.setBackground(ui.shape(background, 9));
        return chip;
    }

    private static void addSpans(SpannableStringBuilder text, int start, int color, int background) {
        text.setSpan(new ForegroundColorSpan(color), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new BackgroundColorSpan(background), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private void addPhotoDiff(LinearLayout content, Revision before, Revision after) {
        ui.add(content, ui.heading(ui.string(R.string.photo_changes), 24), 24);
        if (Objects.equals(before.photoKey(), after.photoKey())) {
            ui.add(content, ui.text(ui.string(R.string.photo_unchanged), 15, ui.muted), 6);
            return;
        }
        int caption = R.string.photo_replaced;
        if (!before.hasPhoto()) {
            caption = R.string.photo_added;
        } else if (!after.hasPhoto()) {
            caption = R.string.photo_removed;
        }
        ui.add(content, ui.text(ui.string(caption), 15, ui.muted), 6);
        LinearLayout photos = ui.row();
        photos.setGravity(Gravity.TOP);
        ui.addWeighted(photos, photoSide(R.string.before, before), 0);
        ui.addWeighted(photos, photoSide(R.string.after, after), 10);
        ui.add(content, photos, 12);
    }

    private LinearLayout photoSide(int label, Revision revision) {
        LinearLayout column = ui.column();
        ui.add(column, ui.label(ui.string(label)), 0);
        if (revision.hasPhoto()) {
            ui.addPhoto(column, session.photoOf(revision), 156, 6);
        } else {
            TextView empty = ui.text(ui.string(R.string.no_photo), 14, ui.muted);
            empty.setBackground(ui.card(ui.surface, 16));
            empty.setGravity(Gravity.CENTER);
            empty.setMinHeight(ui.dp(156));
            ui.add(column, empty, 6);
        }
        return column;
    }
}
