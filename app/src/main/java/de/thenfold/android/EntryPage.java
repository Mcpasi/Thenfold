package de.thenfold.android;

import android.os.Parcelable;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import de.thenfold.core.Journal;
import de.thenfold.core.Revision;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class EntryPage extends ScrollView {
    private final ScrollPosition position;

    EntryPage(JournalUi ui, JournalSession session) {
        super(ui.context);
        setFillViewport(true);
        Revision first = session.history.get(0);
        Revision latest = session.latest();
        LinearLayout content = ui.contentColumn();
        ui.add(content, ui.heading(ui.date(first), 26), 0);
        TextView details = ui.label(ui.string(R.string.entry_date, ui.time(first)) + " · " + ui.versions(latest.number()));
        details.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_clock, 0, 0, 0);
        details.setCompoundDrawablePadding(ui.dp(6));
        ui.add(content, details, 8);
        if (latest.number() > 1) {
            ui.add(content, ui.text(ui.string(R.string.entry_edited, ui.shortDate(latest), ui.time(latest)), 14, ui.muted), 2);
        }

        LinearLayout versions = ui.pair();
        ui.addWeighted(versions, ui.withIcon(ui.button(R.string.history, false, session::openHistory),
                R.drawable.ic_history), 0);
        ui.addWeighted(versions, ui.withIcon(ui.button(R.string.share_action, false, session::openShare),
                R.drawable.ic_share), 8);
        ui.add(content, versions, 16);
        if (latest.hasPhoto()) {
            ui.addPhoto(content, session.photoOf(latest), 245, 16);
        }
        if (Journal.hasText(latest.text())) {
            TextView text = ui.prose(latest.text());
            text.setBackground(ui.card(ui.surface, 20));
            text.setPadding(ui.dp(18), ui.dp(16), ui.dp(18), ui.dp(16));
            ui.add(content, text, 16);
        }
        if (latest.attachment() != null) {
            ui.add(content, TextFilePreview.button(ui, latest.attachment(), () -> session.previewTextFile(latest)), 16);
        }
        addView(content, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        // Reopening an entry or saving a new version replaces the revision object.
        if (session.entryPosition == null || session.entryPosition.revision != latest) {
            session.entryPosition = new ScrollPosition(latest);
        }
        position = session.entryPosition;
        if (position.state != null) {
            onRestoreInstanceState(position.state);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (isLaidOut()) {
            position.state = onSaveInstanceState();
        }
        super.onDetachedFromWindow();
    }

    static final class ScrollPosition {
        private final Revision revision;
        private Parcelable state;

        ScrollPosition(Revision revision) {
            this.revision = revision;
        }
    }
}
