package de.thenfold.android;

import android.content.res.Configuration;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.time.LocalDate;

/** Navigation for the current chronicle and its read-only snapshots. */
final class ChronicleBar extends LinearLayout {
    private final JournalUi ui;
    private Button asOf;
    private Button diff;
    private Button now;

    ChronicleBar(JournalUi ui) {
        super(ui.context);
        this.ui = ui;
        setBaselineAligned(false);
    }

    void clear() {
        removeAllViews();
        setVisibility(GONE);
        asOf = null;
        diff = null;
        now = null;
    }

    void show(JournalSession session) {
        clear();
        LocalDate date = session.asOfDate();
        if (session.page == JournalSession.Page.SETTINGS
                || (date == null && session.page != JournalSession.Page.CHRONICLE)) {
            return;
        }
        setVisibility(VISIBLE);
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(ui.dp(20), ui.dp(date == null ? 8 : 0), ui.dp(20), ui.dp(8));
        if (date == null) {
            showCurrent(session);
        } else {
            asOf = ui.button(ui.string(R.string.as_of_date, ui.shortDate(date)), false, () -> chooseDate(session));
            asOf.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            ui.addWeighted(this, asOf, 0);
            now = ui.button(R.string.chronicle_now, true, () -> session.showChronicle(null));
            ui.addCompact(this, now, 8);
        }
    }

    private void showCurrent(JournalSession session) {
        TextView title = ui.heading(ui.string(R.string.chronicle), 34);
        diff = ui.button(R.string.chronicle_diff_action, false, session::openChronicleDiff);
        diff.setContentDescription(ui.string(R.string.chronicle_diff));
        asOf = ui.button(R.string.as_of, false, () -> chooseDate(session));
        Configuration config = getResources().getConfiguration();
        if (config.screenWidthDp < 310 * config.fontScale) {
            setOrientation(VERTICAL);
            ui.add(this, title, 0);
            LinearLayout actions = ui.row();
            ui.addWeighted(actions, diff, 0);
            ui.addWeighted(actions, asOf, 8);
            ui.add(this, actions, 6);
        } else {
            title.setMaxLines(1);
            title.setAutoSizeTextTypeUniformWithConfiguration(18, 34, 1, TypedValue.COMPLEX_UNIT_SP);
            ui.addWeighted(this, title, 0);
            ui.addCompact(this, diff, 8);
            ui.addCompact(this, asOf, 8);
        }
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
