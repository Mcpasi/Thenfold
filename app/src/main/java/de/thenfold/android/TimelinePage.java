package de.thenfold.android;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import de.thenfold.core.Revision;

import java.util.List;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class TimelinePage extends LinearLayout {
    TimelinePage(JournalUi ui, JournalSession session, ChronicleBar cover, Button firstEntry) {
        super(ui.context);
        setOrientation(VERTICAL);

        if (session.chronicle.isEmpty()) {
            session.chroniclePosition = null;
            if (session.ready || !session.busy) {
                addView(ui.scroll(emptyState(ui, session, cover, firstEntry)), new LayoutParams(MATCH_PARENT, 0, 1));
            }
            return;
        }

        ListView list = new ListView(ui.context);
        list.setDivider(null);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setItemsCanFocus(true);
        list.setBackgroundColor(ui.paper);
        list.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(14));
        list.setScrollBarStyle(SCROLLBARS_OUTSIDE_OVERLAY);
        list.setClipToPadding(false);
        if (cover != null) {
            list.addHeaderView(cover, null, false);
        }
        Entries adapter = new Entries(ui, session, session.chronicle);
        list.setAdapter(adapter);
        // A save, import or change of date replaces the list and invalidates its row positions.
        ScrollPosition scroll = session.chroniclePosition;
        if (scroll == null || scroll.entries != session.chronicle) {
            session.chroniclePosition = new ScrollPosition(session.chronicle);
        } else if (scroll.row != ListView.INVALID_POSITION) {
            list.setSelectionFromTop(scroll.row, scroll.top - list.getListPaddingTop());
        }
        list.setOnScrollListener(session.chroniclePosition);
        list.setOnItemClickListener((parent, view, position, id) -> {
            Object item = parent.getItemAtPosition(position);
            if (item instanceof Revision) {
                session.openEntry((Revision) item);
            }
        });
        addView(list, new LayoutParams(MATCH_PARENT, 0, 1));
    }

    static final class ScrollPosition implements AbsListView.OnScrollListener {
        private final List<Revision> entries;
        private int row = ListView.INVALID_POSITION;
        private int top;

        ScrollPosition(List<Revision> entries) {
            this.entries = entries;
        }

        @Override
        public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
            if (visibleItemCount == 0) {
                return;
            }
            View first = view.getChildAt(0);
            if (firstVisibleItem == 0 && first.getTop() == view.getListPaddingTop()) {
                row = ListView.INVALID_POSITION;
                return;
            }
            // Outside touch mode Android skips the non-selectable cover. With no divider,
            // its bottom is the first entry's top even when that entry is still off screen.
            boolean cover = first instanceof ChronicleBar;
            row = cover ? firstVisibleItem + 1 : firstVisibleItem;
            top = cover ? first.getBottom() : first.getTop();
        }

        @Override public void onScrollStateChanged(AbsListView view, int scrollState) { }
    }

    private static LinearLayout emptyState(JournalUi ui, JournalSession session, ChronicleBar cover, Button firstEntry) {
        LinearLayout content = ui.column();
        content.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(24));
        if (cover != null) {
            ui.add(content, cover, 0);
        }
        LinearLayout card = ui.column();
        card.setGravity(Gravity.CENTER);
        card.setPadding(ui.dp(10), ui.dp(24), ui.dp(10), ui.dp(32));
        ImageView mark = new ImageView(ui.context);
        mark.setImageResource(R.drawable.journal_illustration);
        mark.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        card.addView(mark, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
        if (session.ready) {
            int label = session.isAsOf() ? R.string.empty_as_of : R.string.empty_title;
            TextView title = ui.heading(ui.string(label), 24);
            title.setGravity(Gravity.CENTER);
            ui.add(card, title, 8);
        }
        if (firstEntry != null) {
            TextView description = ui.text(ui.string(R.string.empty_description), 16, ui.muted);
            description.setGravity(Gravity.CENTER);
            description.setMaxWidth(ui.dp(320));
            description.setPadding(0, ui.dp(6), 0, 0);
            card.addView(description);
            LayoutParams action = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            action.topMargin = ui.dp(20);
            card.addView(firstEntry, action);
        } else if (!session.ready) {
            TextView error = ui.text(ui.string(R.string.error_loading), 16, ui.ink);
            error.setGravity(Gravity.CENTER);
            ui.add(card, error, 0);
            ui.add(card, ui.button(R.string.retry, false, () -> session.load(null)), 12);
        }
        content.addView(card, new LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1));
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
            row.day.setVisibility(newDay ? View.VISIBLE : View.GONE);
            row.date.setText(date);
            String preview = JournalUi.trimPreview(revision.text());
            row.summary.setText(revision.hasPhoto() && preview.isEmpty() ? ui.string(R.string.photo_entry) : preview);
            row.summary.setVisibility(row.summary.length() == 0 ? GONE : VISIBLE);
            row.file.setVisibility(revision.attachment() == null ? GONE : VISIBLE);
            row.file.setText(revision.attachment() == null ? "" : revision.attachment().name());
            row.metadata.setText(ui.string(R.string.entry_summary, ui.time(revision), ui.versions(revision.number())));
            row.photo.setVisibility(revision.hasPhoto() ? View.VISIBLE : View.GONE);
            PhotoPreview.show(row.photo, revision.hasPhoto() ? session.photoOf(revision) : null,
                    192, ImageView.ScaleType.CENTER_CROP);
            return row;
        }
    }

    private static final class EntryRow extends LinearLayout {
        final LinearLayout day;
        final TextView date;
        final TextView summary;
        final TextView metadata;
        final TextView file;
        final ImageView photo;

        EntryRow(JournalUi ui) {
            super(ui.context);
            setOrientation(VERTICAL);
            setPadding(0, 0, 0, ui.dp(10));
            day = ui.row();
            day.setPadding(0, ui.dp(14), 0, ui.dp(10));
            date = ui.label("");
            date.setAccessibilityHeading(true);
            date.setTextColor(ui.accent);
            date.setTextSize(15);
            ui.addCompact(day, date, 0);
            View rule = new View(ui.context);
            rule.setBackgroundColor(ui.border);
            LayoutParams line = new LayoutParams(0, ui.dp(1), 1);
            line.setMarginStart(ui.dp(12));
            day.addView(rule, line);
            ui.add(this, day, 0);

            LinearLayout card = ui.row();
            card.setMinimumHeight(ui.dp(82));
            card.setBackground(ui.card(ui.surface, 20));
            card.setDuplicateParentStateEnabled(true);
            card.setForeground(ui.ripple(Color.TRANSPARENT, 20));
            card.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));

            LinearLayout copy = ui.column();
            summary = ui.text("", 17, ui.ink);
            summary.setMaxLines(3);
            summary.setEllipsize(TextUtils.TruncateAt.END);
            metadata = ui.text("", 13, ui.muted);
            metadata.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_clock, 0, 0, 0);
            metadata.setCompoundDrawablePadding(ui.dp(6));
            ui.add(copy, metadata, 0);
            ui.add(copy, summary, 6);
            file = ui.label("");
            file.setMaxLines(1);
            file.setEllipsize(TextUtils.TruncateAt.END);
            file.setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_text_file, 0, 0, 0);
            file.setCompoundDrawablePadding(ui.dp(6));
            ui.add(copy, file, 6);
            ui.addWeighted(card, copy, 0);

            photo = new ImageView(ui.context);
            photo.setBackground(ui.shape(ui.photoBackground, 14));
            photo.setClipToOutline(true);
            photo.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            int side = ui.dp(ui.narrow ? 56 : 76);
            LayoutParams thumb = new LayoutParams(side, side);
            thumb.setMarginStart(ui.dp(12));
            card.addView(photo, thumb);
            ui.add(this, card, 0);
        }
    }
}
