package de.thenfold.android;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;

import de.thenfold.core.Journal;
import de.thenfold.core.Revision;
import de.thenfold.core.ShareCard;

import java.io.IOException;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

final class ShareCardRenderer {
    private static final int WIDTH = 1080;
    private static final int MAX_HEIGHT = 4000;
    private static final int MARGIN = 42;
    private static final int HEADER_HEIGHT = 154;
    private static final int PANEL_GAP = 24;
    private static final int PANEL_PADDING = 34;
    private static final int CONTENT_WIDTH = WIDTH - 2 * (MARGIN + PANEL_PADDING);
    private static final int CONTENT_GAP = 22;
    private static final int DATE_GAP = 4;
    private static final int MAX_PHOTO_HEIGHT = 680;
    private static final int BODY_SIZE = 38;
    private static final int MAX_TEXT_LENGTH = 16_000;

    private final Context context;
    private final DateTimeFormatter timestamp;
    private final TextPaint versionPaint;
    private final TextPaint datePaint;
    private final TextPaint bodyPaint;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private ShareCardRenderer(Context context, ZoneId zone, Locale locale) {
        Configuration configuration = new Configuration();
        configuration.setLocale(locale);
        this.context = context.createConfigurationContext(configuration);
        timestamp = new DateTimeFormatterBuilder()
                .appendLocalized(FormatStyle.MEDIUM, FormatStyle.MEDIUM)
                .appendLiteral(" · UTC")
                .appendOffset("+HH:MM", "")
                .toFormatter(locale).withZone(zone);
        versionPaint = textPaint(42, R.color.brand, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        datePaint = textPaint(32, R.color.card_muted, Typeface.DEFAULT);
        bodyPaint = textPaint(BODY_SIZE, R.color.card_ink, Typeface.DEFAULT);
    }

    static Preview render(Context context, ZoneId zone, Locale locale, ShareCard card,
                          Function<Revision, Path> photoOf) throws IOException {
        return new ShareCardRenderer(context, zone, locale).render(card, photoOf);
    }

    private Preview render(ShareCard card, Function<Revision, Path> photoOf) throws IOException {
        List<Panel> panels = new ArrayList<>();
        int height = HEADER_HEIGHT + 2 * MARGIN;
        int count = card.versions().size();
        int panelLimit = (MAX_HEIGHT - height - (count - 1) * PANEL_GAP) / count;
        boolean shortened = false;
        for (Revision revision : card.versions()) {
            Panel panel = layoutPanel(revision, photoOf.apply(revision), panelLimit);
            panels.add(panel);
            height += panel.height;
            shortened |= panel.shortened;
        }
        height += (count - 1) * PANEL_GAP;

        Bitmap image = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.ARGB_8888);
        image.setHasAlpha(false);
        Canvas canvas = new Canvas(image);
        canvas.drawColor(context.getColor(R.color.card_paper));
        drawHeader(canvas);
        int top = HEADER_HEIGHT + MARGIN;
        for (Panel panel : panels) {
            drawPanel(canvas, panel, top);
            top += panel.height + PANEL_GAP;
        }
        return new Preview(image, shortened);
    }

    private Panel layoutPanel(Revision revision, Path photoPath, int limit) throws IOException {
        StaticLayout version = layout(context.getString(R.string.version_number, revision.number()), versionPaint, 2);
        StaticLayout date = layout(timestamp.format(revision.recordedAt()), datePaint, 2);
        int height = 2 * PANEL_PADDING + version.getHeight() + DATE_GAP + date.getHeight();
        Bitmap photo = photoPath == null ? null : PhotoPreview.decode(photoPath, CONTENT_WIDTH);
        int photoWidth = 0;
        int photoHeight = 0;
        if (photo != null) {
            float scale = Math.min((float) CONTENT_WIDTH / photo.getWidth(),
                    (float) MAX_PHOTO_HEIGHT / photo.getHeight());
            photoWidth = Math.max(1, Math.round(photo.getWidth() * scale));
            photoHeight = Math.max(1, Math.round(photo.getHeight() * scale));
            height += CONTENT_GAP + photoHeight;
        }

        StaticLayout body = null;
        boolean shortened = false;
        if (Journal.hasText(revision.text())) {
            String text = revision.text();
            int start = firstNonBlankLine(text);
            if (text.length() - start > MAX_TEXT_LENGTH) {
                int end = start + MAX_TEXT_LENGTH;
                if (Character.isHighSurrogate(text.charAt(end - 1))) {
                    end--;
                }
                text = text.substring(start, end) + "…";
                shortened = true;
            } else {
                text = text.substring(start);
            }
            int available = limit - height - CONTENT_GAP;
            body = layout(text, bodyPaint, Math.max(1, available / BODY_SIZE));
            if (body.getHeight() > available) {
                body = layout(text, bodyPaint, Math.max(1, body.getLineForVertical(available)));
            }
            int lastLine = body.getLineCount() - 1;
            shortened |= body.getLineEnd(lastLine) < text.length() || body.getEllipsisCount(lastLine) > 0;
            height += CONTENT_GAP + body.getHeight();
        }
        return new Panel(version, date, photo, photoWidth, photoHeight, body, height, shortened);
    }

    private static int firstNonBlankLine(String text) {
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            if (character == '\n') {
                start = i + 1;
            } else if (character != '\u0085' && character != '\u200B'
                    && !Character.isWhitespace(character) && !Character.isSpaceChar(character)) {
                break;
            }
        }
        return start;
    }

    private void drawHeader(Canvas canvas) {
        fill.setColor(context.getColor(R.color.brand));
        canvas.drawRect(0, 0, WIDTH, HEADER_HEIGHT, fill);
        TextPaint name = textPaint(72, R.color.card_surface, Typeface.create("serif", Typeface.NORMAL));
        float baseline = (HEADER_HEIGHT - name.ascent() - name.descent()) / 2;
        canvas.drawText(context.getString(R.string.app_name), MARGIN, baseline, name);
    }

    private void drawPanel(Canvas canvas, Panel panel, int top) {
        fill.setColor(context.getColor(R.color.card_surface));
        canvas.drawRoundRect(MARGIN, top, WIDTH - MARGIN, top + panel.height, 30, 30, fill);
        int left = MARGIN + PANEL_PADDING;
        int y = top + PANEL_PADDING;
        drawText(canvas, panel.version, left, y);
        y += panel.version.getHeight() + DATE_GAP;
        drawText(canvas, panel.date, left, y);
        y += panel.date.getHeight();
        if (panel.photo != null) {
            y += CONTENT_GAP;
            float photoLeft = (WIDTH - panel.photoWidth) / 2f;
            RectF bounds = new RectF(photoLeft, y, photoLeft + panel.photoWidth, y + panel.photoHeight);
            android.graphics.Path outline = new android.graphics.Path();
            outline.addRoundRect(bounds, 18, 18, android.graphics.Path.Direction.CW);
            canvas.save();
            canvas.clipPath(outline);
            canvas.drawBitmap(panel.photo, null, bounds, fill);
            canvas.restore();
            y += panel.photoHeight;
        }
        if (panel.body != null) {
            drawText(canvas, panel.body, left, y + CONTENT_GAP);
        }
    }

    private TextPaint textPaint(int size, int color, Typeface typeface) {
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(size);
        paint.setColor(context.getColor(color));
        paint.setTypeface(typeface);
        return paint;
    }

    private static StaticLayout layout(String text, TextPaint paint, int maxLines) {
        return StaticLayout.Builder.obtain(text, 0, text.length(), paint, CONTENT_WIDTH)
                .setLineSpacing(4, 1)
                .setUseLineSpacingFromFallbacks(true)
                .setEllipsize(TextUtils.TruncateAt.END)
                .setMaxLines(maxLines)
                .build();
    }

    private static void drawText(Canvas canvas, Layout layout, int left, int top) {
        canvas.save();
        canvas.translate(left, top);
        layout.draw(canvas);
        canvas.restore();
    }

    static final class Preview {
        final Bitmap image;
        final boolean shortened;

        Preview(Bitmap image, boolean shortened) {
            this.image = image;
            this.shortened = shortened;
        }
    }

    private static final class Panel {
        final Layout version;
        final Layout date;
        final Bitmap photo;
        final int photoWidth;
        final int photoHeight;
        final Layout body;
        final int height;
        final boolean shortened;

        Panel(Layout version, Layout date, Bitmap photo, int photoWidth, int photoHeight, Layout body,
              int height, boolean shortened) {
            this.version = version;
            this.date = date;
            this.photo = photo;
            this.photoWidth = photoWidth;
            this.photoHeight = photoHeight;
            this.body = body;
            this.height = height;
            this.shortened = shortened;
        }
    }
}
