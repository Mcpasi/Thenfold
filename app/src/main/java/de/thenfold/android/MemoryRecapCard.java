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
        setBackground(ui.shape(ui.accentLight, 20));
        setPadding(ui.dp(14), ui.dp(4), ui.dp(8), ui.dp(12));

        LinearLayout header = ui.row();
        TextView title = ui.heading(ui.string(R.string.memory_recap), 18);
        title.setTextColor(ui.accent);
        ui.addWeighted(header, title, 0);
        ui.addCompact(header, ui.iconButton(R.drawable.ic_close, R.string.memory_recap_dismiss, dismiss), 0);
        ui.add(this, header, 0);

        LinearLayout row = ui.row();
        row.setPaddingRelative(0, 0, ui.dp(6), 0);
        LinearLayout copy = ui.column();
        ui.add(copy, ui.label(ui.versionLabel(recap.revision)), 0);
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

        revisit = ui.button(R.string.revisit_prompt, true, openRevisit);
        LayoutParams button = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        button.setMarginEnd(ui.dp(6));
        button.topMargin = ui.dp(10);
        addView(revisit, button);
    }

    void setBusy(boolean busy) {
        revisit.setEnabled(!busy);
        revisit.setAlpha(busy ? .52f : 1f);
    }
}
