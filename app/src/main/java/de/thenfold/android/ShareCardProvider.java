package de.thenfold.android;

import android.content.ClipData;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

public final class ShareCardProvider extends ContentProvider {
    private static final String MIME_TYPE = "image/png";
    private static final String DISPLAY_NAME = "Thenfold.png";
    private static final Pattern FILE_NAME = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.png");
    private static final long CACHE_LIFETIME = Duration.ofDays(7).toMillis();

    static Uri write(Context context, Bitmap bitmap) throws IOException {
        File directory = directory(context);
        Files.createDirectories(directory.toPath());
        long cutoff = System.currentTimeMillis() - CACHE_LIFETIME;
        File[] expired = directory.listFiles((dir, name) -> FILE_NAME.matcher(name).matches());
        if (expired != null) {
            for (File file : expired) {
                if (file.lastModified() < cutoff) {
                    file.delete();
                }
            }
        }

        String name = UUID.randomUUID() + ".png";
        Path file = Files.createFile(directory.toPath().resolve(name));
        boolean written = false;
        try {
            try (OutputStream output = Files.newOutputStream(file)) {
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    throw new IOException("Could not encode the share card.");
                }
            }
            written = true;
            return new Uri.Builder().scheme("content").authority(context.getPackageName() + ".share")
                    .appendPath(name).build();
        } finally {
            if (!written) {
                Files.deleteIfExists(file);
            }
        }
    }

    static Intent chooser(Context context, Uri image) {
        Intent send = new Intent(Intent.ACTION_SEND)
                .setType(MIME_TYPE)
                .putExtra(Intent.EXTRA_STREAM, image)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        send.setClipData(ClipData.newRawUri(DISPLAY_NAME, image));
        return Intent.createChooser(send, context.getText(R.string.share_card));
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public String getType(Uri uri) {
        cardFile(uri);
        return MIME_TYPE;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        File file = cardFile(uri);
        String[] columns = projection != null ? projection
                : new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE};
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        if (file.isFile()) {
            MatrixCursor.RowBuilder row = cursor.newRow();
            for (String column : columns) {
                switch (column) {
                    case OpenableColumns.DISPLAY_NAME:
                        row.add(DISPLAY_NAME);
                        break;
                    case OpenableColumns.SIZE:
                        row.add(file.length());
                        break;
                    default:
                        row.add(null);
                        break;
                }
            }
        }
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new FileNotFoundException("Share cards are read-only.");
        }
        return ParcelFileDescriptor.open(cardFile(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException();
    }

    private File cardFile(Uri uri) {
        List<String> segments = uri.getPathSegments();
        if (segments.size() != 1 || !FILE_NAME.matcher(segments.get(0)).matches()) {
            throw new IllegalArgumentException("Invalid share card URI.");
        }
        return new File(directory(getContext()), segments.get(0));
    }

    private static File directory(Context context) {
        return new File(context.getCacheDir(), "share-cards");
    }
}
