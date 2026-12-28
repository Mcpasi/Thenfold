package de.thenfold.android;

import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;
import android.text.TextUtils;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import de.thenfold.core.Attachment;
import de.thenfold.core.TextFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

final class TextFilePreview {
    private TextFilePreview() { }

    static TextFile read(Context context, Uri uri) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        String name = null;
        try (Cursor metadata = resolver.query(uri, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (metadata != null && metadata.moveToFirst()) {
                int column = metadata.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (column >= 0) {
                    name = metadata.getString(column);
                }
            }
        }
        if (TextUtils.isEmpty(name)) {
            // Some document providers only expose an opaque ID and the MIME type.
            name = ContentResolver.SCHEME_FILE.equals(uri.getScheme()) ? uri.getLastPathSegment() : "attachment.txt";
        }
        try (InputStream input = resolver.openInputStream(uri)) {
            if (input == null || name == null) {
                throw new IOException("No TXT data from the picker.");
            }
            return TextFile.read(name, input);
        }
    }

    static void write(Context context, Uri destination, byte[] bytes) throws IOException {
        try (OutputStream output = context.getContentResolver().openOutputStream(destination, "wt")) {
            if (output == null) {
                throw new IOException("Could not open the TXT destination.");
            }
            output.write(bytes);
        }
    }

    static Button button(JournalUi ui, Attachment attachment, Runnable open) {
        Button button = ui.withIcon(ui.button(attachment.name(), false, open), R.drawable.ic_text_file);
        button.setMaxLines(2);
        button.setEllipsize(TextUtils.TruncateAt.END);
        button.setContentDescription(ui.string(R.string.open_text_file, attachment.name()));
        return button;
    }

    static void show(JournalUi ui, TextFile file, Runnable exportCopy) {
        LinearLayout content = ui.contentColumn();
        TextView title = ui.label(file.attachment().name());
        title.setAccessibilityHeading(true);
        ui.add(content, title, 0);
        if (file.text().isEmpty()) {
            ui.add(content, ui.text(ui.string(R.string.empty_text_file), 16, ui.muted), 12);
        } else {
            ui.add(content, ui.prose(file.text()), 12);
        }
        ui.showDialog(new AlertDialog.Builder(ui.context)
                .setView(ui.scroll(content))
                .setNeutralButton(R.string.save_text_file, (dialog, which) -> exportCopy.run())
                .setPositiveButton(R.string.close, null)
                .create());
    }
}
