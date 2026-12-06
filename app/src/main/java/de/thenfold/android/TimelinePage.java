package de.thenfold.android;

import android.graphics.Color;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import de.thenfold.core.Journal;
import de.thenfold.core.Revision;

import java.util.List;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class TimelinePage extends LinearLayout {
    TimelinePage(JournalUi ui, JournalSession session) {
        super(ui.context);
        setOrientation(VERTICAL);

        TextView heading = ui.heading(ui.string(R.string.chronicle), 34);
        heading.setPadding(ui.dp(20), ui.dp(8), ui.dp(20), ui.dp(12));
        addView(heading, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        if (session.chronicle.isEmpty()) {
            if (session.ready || !session.busy) {
                addView(ui.scroll(emptyState(ui, session)), new LayoutParams(MATCH_PARENT, 0, 1));
            }
            return;
        }

        ListView list = new ListView(ui.context);
        list.setDivider(null);
        list.setSelector(ui.ripple(Color.TRANSPARENT, 18, 0x18773E49));
        list.setBackgroundColor(ui.paper);
        list.setPadding(ui.dp(20), 0, ui.dp(20), ui.dp(14));
        list.setClipToPadding(false);
        Entries adapter = new Entries(ui, session, session.chronicle);
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, position, id) -> session.openEntry(adapter.getItem(position)));
        addView(list, new LayoutParams(MATCH_PARENT, 0, 1));
    }

    private static LinearLayout emptyState(JournalUi ui, JournalSession session) {
        LinearLayout content = ui.contentColumn();
        LinearLayout card = ui.column();
        card.setBackground(ui.card(ui.surface, 22));
        card.setPadding(ui.dp(20), ui.dp(24), ui.dp(20), ui.dp(24));
        if (session.ready) {
            ImageView mark = new ImageView(ui.context);
            mark.setImageResource(R.drawable.ic_thenfold);
            mark.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            card.addView(mark, new LayoutParams(ui.dp(38), ui.dp(38)));
            ui.add(card, ui.heading(ui.string(R.string.empty_title), 25), 14);
            ui.add(card, ui.text(ui.string(R.string.empty_description), 16, ui.muted), 6);
        } else {
            ui.add(card, ui.text(ui.string(R.string.error_loading), 16, ui.ink), 0);
            LinearLayout actions = ui.row();
            ui.addCompact(actions, ui.button(R.string.retry, false, () -> session.load(null)), 0);
            ui.add(card, actions, 12);
        }
        ui.add(content, card, 0);
        return content;
    }

    private static final class Entries extends BaseAdapter {
        private final JournalUi ui;
        private final JournalSession session;
        private final List<Revision> revisions;

        Entries(JournalUi ui, JournalSession session, List<Revision> revisions) {
            this.ui = ui;
            this.session = session;
            this.revisions = revisions;
        }

        @Override
        public int getCount() {
            return revisions.size();
        }

        @Override
        public Revision getItem(int position) {
            return revisions.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View recycled, ViewGroup parent) {
            EntryRow row = recycled == null ? new EntryRow(ui) : (EntryRow) recycled;
            Revision revision = getItem(position);
            String date = ui.date(revision);
            boolean newDay = position == 0 || !date.equals(ui.date(getItem(position - 1)));
            row.date.setVisibility(newDay ? View.VISIBLE : View.GONE);
            row.date.setText(date);
            row.summary.setText(Journal.hasText(revision.text()) ? revision.text().trim() : ui.string(R.string.photo_entry));
            row.metadata.setText(ui.string(R.string.entry_summary, ui.time(revision), ui.versions(revision.number())));
            row.photo.setVisibility(revision.hasPhoto() ? View.VISIBLE : View.GONE);
            PhotoPreview.show(row.photo, session.photoOf(revision), 192, ImageView.ScaleType.CENTER_CROP);
            return row;
        }
    }

    private static final class EntryRow extends LinearLayout {
        final TextView date;
        final TextView summary;
        final TextView metadata;
        final ImageView photo;

        EntryRow(JournalUi ui) {
            super(ui.context);
            setOrientation(VERTICAL);
            setPadding(0, 0, 0, ui.dp(8));
            date = ui.label("");
            date.setAccessibilityHeading(true);
            date.setPadding(0, ui.dp(12), 0, ui.dp(8));
            ui.add(this, date, 0);

            LinearLayout card = ui.row();
            card.setMinimumHeight(ui.dp(76));
            card.setBackground(ui.card(ui.surface, 16));
            card.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));

            LinearLayout copy = ui.column();
            summary = ui.text("", 17, ui.ink);
            summary.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            summary.setMaxLines(2);
            summary.setEllipsize(TextUtils.TruncateAt.END);
            metadata = ui.text("", 13, ui.muted);
            ui.add(copy, summary, 0);
            ui.add(copy, metadata, 4);
            ui.addWeighted(card, copy, 0);

            photo = new ImageView(ui.context);
            photo.setBackground(ui.shape(ui.photoBackground, 10));
            photo.setClipToOutline(true);
            photo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            LayoutParams thumb = new LayoutParams(ui.dp(58), ui.dp(58));
            thumb.setMarginStart(ui.dp(12));
            card.addView(photo, thumb);
            ui.add(this, card, 0);
        }
    }
}
