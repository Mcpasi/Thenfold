package de.thenfold.android;

import android.text.TextUtils;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

final class MemoryRecapCard extends LinearLayout {
    private final Button revisit;

    MemoryRecapCard(JournalUi ui, MemoryRecapController.Recap recap, Runnable openRevisit, Runnable dismiss) {
        super(ui.context);
        setOrientation(VERTICAL);
        setBackground(ui.card(ui.surface, 16));
        setPadding(ui.dp(12), ui.dp(8), ui.dp(12), ui.dp(8));

        LinearLayout row = ui.row();
        LinearLayout copy = ui.column();
        ui.add(copy, ui.heading(ui.string(R.string.memory_recap), 18), 0);
        ui.add(copy, ui.label(ui.versionLabel(recap.revision)), 1);
        if (!recap.excerpt.isEmpty()) {
            TextView excerpt = ui.text(recap.excerpt, 14, ui.ink);
            excerpt.setMaxLines(2);
            excerpt.setEllipsize(TextUtils.TruncateAt.END);
            ui.add(copy, excerpt, 2);
        }
        ui.addWeighted(row, copy, 0);
        if (recap.photo != null) {
            LayoutParams size = new LayoutParams(ui.dp(52), ui.dp(52));
            size.setMarginStart(ui.dp(10));
            row.addView(ui.photo(recap.photo, 160, ImageView.ScaleType.CENTER_CROP, false), size);
        }
        ui.add(this, row, 0);

        LinearLayout actions = ui.row();
        revisit = ui.button(R.string.revisit_prompt, true, openRevisit);
        revisit.setSingleLine(false);
        ui.addWeighted(actions, revisit, 0);
        Button close = ui.button(R.string.memory_recap_dismiss, false, dismiss);
        close.setSingleLine(false);
        ui.addCompact(actions, close, 8);
        ui.add(this, actions, 6);
    }

    void setBusy(boolean busy) {
        revisit.setEnabled(!busy);
        revisit.setAlpha(busy ? .52f : 1f);
    }
}
