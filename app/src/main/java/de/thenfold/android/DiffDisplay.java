package de.thenfold.android;

import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.widget.TextView;

import de.thenfold.core.PhotoChange;
import de.thenfold.core.TextDiff;

import java.util.List;

/** Shared visual and spoken descriptions for both comparison screens. */
final class DiffDisplay {
    private DiffDisplay() { }

    static void showText(JournalUi ui, TextView text, List<TextDiff.Part> diff) {
        int removed = ui.color(R.color.removed);
        int added = ui.color(R.color.added);
        int removedBackground = ui.color(R.color.removed_surface);
        int addedBackground = ui.color(R.color.added_surface);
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
        text.setText(shown);
        text.setContentDescription(spoken);
    }

    private static void addSpans(SpannableStringBuilder text, int start, int color, int background) {
        text.setSpan(new ForegroundColorSpan(color), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setSpan(new BackgroundColorSpan(background), start, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    static int photoCaption(PhotoChange change) {
        switch (change) {
            case ADDED:
                return R.string.photo_added;
            case REMOVED:
                return R.string.photo_removed;
            case REPLACED:
                return R.string.photo_replaced;
            default:
                return R.string.photo_unchanged;
        }
    }
}
