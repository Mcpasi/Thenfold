package de.thenfold.android;

import android.app.AlertDialog;
import android.graphics.Color;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import de.thenfold.core.PhotoChange;
import de.thenfold.core.Revision;
import de.thenfold.core.TextDiff;

import java.util.ArrayList;
import java.util.List;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class HistoryPage extends ScrollView {
    private final JournalUi ui;
    private final JournalSession session;
    private final JournalSession.Comparison comparison;

    HistoryPage(JournalUi ui, JournalSession session) {
        super(ui.context);
        this.ui = ui;
        this.session = session;
        setFillViewport(true);
        LinearLayout content = ui.contentColumn();
        addView(content, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        comparison = session.comparison;
        if (comparison.scrollState != null) {
            onRestoreInstanceState(comparison.scrollState);
        }
        Revision before = comparison.before;
        Revision after = comparison.after;
        LinearLayout versions = ui.pair();
        ui.panel(versions);
        versions.setGravity(Gravity.TOP);
        ui.add(content, versions, 0);
        if (after == null) {
            versions.setOrientation(LinearLayout.VERTICAL);
            ui.add(versions, ui.heading(ui.string(R.string.version_number, before.number()), 24), 0);
            addVersionDetails(versions, before);
            return;
        }

        ui.addWeighted(versions, versionSelector(R.string.older_version, before, after), 0);
        ui.addWeighted(versions, versionSelector(R.string.newer_version, after, before), 12);

        if (!comparison.textDiff.isEmpty()) {
            ui.add(content, ui.section(R.string.text_changes, R.drawable.ic_compare), 22);
            addHighlights(content, comparison.textDiff);
        }
        if (before.attachment() != null || after.attachment() != null) {
            ui.add(content, ui.section(R.string.text_file_changes, R.drawable.ic_text_file), 22);
            ui.add(content, ui.text(DiffDisplay.fileCaption(ui, comparison.fileDiff), 15, ui.muted), 6);
            if (!comparison.fileDiff.parts().isEmpty()) {
                addHighlights(content, comparison.fileDiff.parts());
            }
        }
        if (before.hasPhoto() || after.hasPhoto()) {
            addPhotoDiff(content, before, after);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        // The session may already point to a different comparison when this page leaves the screen.
        if (isLaidOut()) {
            comparison.scrollState = onSaveInstanceState();
        }
        super.onDetachedFromWindow();
    }

    private LinearLayout versionSelector(int label, Revision revision, Revision other) {
        LinearLayout column = ui.column();
        ui.add(column, ui.label(ui.string(label)), 0);
        Button choose = ui.selector(ui.string(R.string.version_number, revision.number()),
                () -> chooseVersion(revision, other));
        choose.setPaddingRelative(ui.dp(10), ui.dp(8), ui.dp(6), ui.dp(8));
        choose.setContentDescription(ui.string(label) + ", " + ui.string(R.string.version_number, revision.number()));
        ui.add(column, choose, 6);
        addVersionDetails(column, revision);
        return column;
    }

    private void addVersionDetails(LinearLayout column, Revision revision) {
        ui.add(column, ui.text(ui.timestamp(revision.recordedAt()), 13, ui.muted), 8);
        if (revision.attachment() != null) {
            Button open = TextFilePreview.button(ui, revision.attachment(), () -> session.previewTextFile(revision));
            open.setContentDescription(ui.string(R.string.version_label, revision.number(), open.getContentDescription()));
            ui.add(column, open, 8);
        }
        if (!session.isAsOf()) {
            String prompt = ui.string(R.string.revisit_prompt);
            Button write = ui.button(prompt, false, () -> session.writeRevisit(revision));
            write.setBackground(ui.ripple(ui.paper, 14));
            write.setPadding(ui.dp(8), ui.dp(8), ui.dp(8), ui.dp(8));
            write.setContentDescription(ui.string(R.string.version_label, revision.number(), prompt));
            ui.add(column, write, 12);
        }

        int count = session.revisitsOf(revision).size();
        if (count > 0) {
            String label = ui.revisitCount(count);
            Button view = ui.button(label, false, () -> session.viewRevisits(revision));
            view.setBackground(ui.ripple(Color.TRANSPARENT, 14));
            view.setPadding(ui.dp(6), ui.dp(6), ui.dp(6), ui.dp(6));
            ui.withIcon(view, R.drawable.ic_reflect);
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

    private void addHighlights(LinearLayout content, List<TextDiff.Part> diff) {
        if (diff.stream().allMatch(part -> part.kind() == TextDiff.Kind.UNCHANGED)) {
            ui.add(content, ui.text(ui.string(R.string.text_unchanged), 15, ui.muted), 6);
            return;
        }
        LinearLayout legend = ui.pair();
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

        TextView text = ui.text("", 17, ui.ink);
        DiffDisplay.showText(ui, text, diff);
        text.setBackground(ui.card(ui.surface, 20));
        text.setPadding(ui.dp(16), ui.dp(16), ui.dp(16), ui.dp(16));
        text.setLineSpacing(ui.dp(5), 1f);
        ui.add(content, text, 10);
    }

    private TextView legendChip(int label, int color, int background) {
        TextView chip = ui.text(ui.string(label), 13, color);
        chip.setPadding(ui.dp(9), ui.dp(4), ui.dp(9), ui.dp(4));
        chip.setBackground(ui.shape(background, 9));
        return chip;
    }

    private void addPhotoDiff(LinearLayout content, Revision before, Revision after) {
        ui.add(content, ui.section(R.string.photo_changes, R.drawable.ic_photo), 22);
        PhotoChange change = PhotoChange.between(before, after);
        ui.add(content, ui.text(ui.string(DiffDisplay.photoCaption(change)), 15, ui.muted), 6);
        if (change == PhotoChange.NONE) {
            return;
        }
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
