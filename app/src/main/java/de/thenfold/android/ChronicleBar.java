package de.thenfold.android;

import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.TouchDelegate;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.LocalDate;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/** A scrolling cover for the current chronicle, or persistent controls for a snapshot. */
final class ChronicleBar extends LinearLayout {
    private final JournalUi ui;
    private Button asOf;
    private Button diff;
    private Button now;

    ChronicleBar(JournalUi ui, JournalSession session) {
        super(ui.context);
        this.ui = ui;
        setBaselineAligned(false);
        LocalDate date = session.asOfDate();
        if (date == null) {
            showCurrent(session);
        } else {
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(8));
            asOf = ui.button(ui.string(R.string.as_of_date, ui.shortDate(date)), false, () -> chooseDate(session));
            asOf.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            if (!ui.narrow) {
                ui.withIcon(asOf, R.drawable.ic_calendar);
            }
            ui.addWeighted(this, asOf, 0);
            now = ui.button(R.string.chronicle_now, true, () -> session.showChronicle(null));
            ui.addCompact(this, now, 8);
        }
    }

    private void showCurrent(JournalSession session) {
        setOrientation(VERTICAL);
        setBackground(ui.shape(ui.surface, 22));
        setClipToOutline(true);

        FrameLayout cover = new FrameLayout(ui.context);
        GradientDrawable sky = ui.shape(ui.color(R.color.sky), 0);
        float radius = ui.dp(22);
        sky.setCornerRadii(new float[] {radius, radius, radius, radius, 0, 0, 0, 0});
        cover.setBackground(sky);
        ImageView landscape = new ImageView(ui.context);
        landscape.setImageResource(R.drawable.chronicle_landscape);
        landscape.setScaleType(ImageView.ScaleType.FIT_END);
        landscape.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        cover.addView(landscape, new FrameLayout.LayoutParams(MATCH_PARENT, ui.dp(108), Gravity.BOTTOM));

        LinearLayout title = ui.column();
        title.setMinimumHeight(ui.dp(108));
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding(ui.dp(18), ui.dp(12), ui.dp(12), ui.dp(ui.narrow ? 84 : 16));
        ui.add(title, ui.heading(ui.string(R.string.chronicle), 32), 0);
        int count = session.chronicle.size();
        if (count > 0) {
            TextView total = ui.label(getResources().getQuantityString(R.plurals.entry_count, count, count));
            total.setTextColor(ui.accent);
            ui.add(title, total, 2);
        }
        cover.addView(title, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        ui.add(this, cover, 0);

        LinearLayout actions = ui.row();
        actions.setGravity(Gravity.CENTER);
        actions.setPadding(0, ui.dp(2), 0, ui.dp(2));
        diff = ui.button(R.string.chronicle_diff_action, false, session::openChronicleDiff);
        diff.setContentDescription(ui.string(R.string.chronicle_diff));
        asOf = ui.button(R.string.as_of, false, () -> chooseDate(session));
        if (!ui.narrow) {
            ui.withIcon(diff, R.drawable.ic_compare);
            ui.withIcon(asOf, R.drawable.ic_calendar);
        }
        addAction(actions, diff);
        View divider = new View(ui.context);
        divider.setBackgroundColor(ui.border);
        actions.addView(divider, new LayoutParams(ui.dp(1), ui.dp(22)));
        addAction(actions, asOf);
        ui.add(this, actions, 0);
    }

    private void addAction(LinearLayout actions, Button button) {
        button.setBackground(ui.ripple(Color.TRANSPARENT, 15));
        FrameLayout slot = new FrameLayout(ui.context);
        slot.addView(button, new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.CENTER));
        // Center the icon and label together, but let the entire half of the strip respond.
        slot.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                view.setTouchDelegate(new TouchDelegate(new Rect(0, 0, right - left, bottom - top), button)));
        ui.addWeighted(actions, slot, 0);
    }

    void refresh(JournalSession session) {
        ui.setActionEnabled(asOf, !session.busy);
        ui.setActionEnabled(diff, session.ready && !session.busy);
        ui.setActionEnabled(now, !session.busy);
    }

    private void chooseDate(JournalSession session) {
        if (!session.busy) {
            LocalDate today = LocalDate.now();
            LocalDate date = session.asOfDate();
            LocalDate initial = date == null || date.isAfter(today) ? today : date;
            ui.chooseDate(initial, true, session::showChronicle);
        }
    }
}
