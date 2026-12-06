package de.thenfold.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

final class PhotoPreview {
    private static final ExecutorService DECODER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(12 * 1024 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap bitmap) {
            return bitmap.getAllocationByteCount();
        }
    };

    private PhotoPreview() { }

    static Path importPhoto(Context context, Uri uri) throws IOException {
        Path file = Files.createTempFile(context.getCacheDir().toPath(), "draft-photo-", ".image");
        boolean valid = false;
        try {
            try (InputStream source = context.getContentResolver().openInputStream(uri)) {
                if (source == null) {
                    throw new IOException("No photo data from the picker.");
                }
                Files.copy(source, file, StandardCopyOption.REPLACE_EXISTING);
            }
            decode(file, 160);
            valid = true;
        } finally {
            if (!valid) {
                Files.deleteIfExists(file);
            }
        }
        return file;
    }

    static void show(ImageView view, Path path, int maxSide, ImageView.ScaleType scale) {
        if (view.getTag() instanceof Request) {
            Request previous = (Request) view.getTag();
            previous.job.cancel(false);
        }
        view.setTag(null);
        view.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        view.setImageResource(R.drawable.ic_photo);
        if (path == null) {
            return;
        }

        String key = path + "@" + maxSide;
        Bitmap cached = CACHE.get(key);
        if (cached != null) {
            setPhoto(view, cached, scale);
            return;
        }
        Request request = new Request();
        view.setTag(request);
        request.job = DECODER.submit(() -> {
            Bitmap bitmap;
            try {
                bitmap = decode(path, maxSide);
                CACHE.put(key, bitmap);
            } catch (IOException | RuntimeException error) {
                MAIN.post(() -> {
                    if (view.getTag() == request) {
                        view.setContentDescription(view.getResources().getText(R.string.error_photo_preview));
                    }
                });
                return;
            }
            MAIN.post(() -> {
                if (view.getTag() == request) {
                    setPhoto(view, bitmap, scale);
                }
            });
        });
    }

    private static Bitmap decode(Path path, int maxSide) throws IOException {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(path.toFile()), (decoder, info, source) -> {
            int width = info.getSize().getWidth();
            int height = info.getSize().getHeight();
            double scale = (double) maxSide / Math.max(width, height);
            if (scale < 1) {
                decoder.setTargetSize(Math.max(1, (int) (width * scale)), Math.max(1, (int) (height * scale)));
            }
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
    }

    private static void setPhoto(ImageView view, Bitmap bitmap, ImageView.ScaleType scale) {
        view.setScaleType(scale);
        view.setImageBitmap(bitmap);
    }

    private static final class Request {
        Future<?> job;
    }
}
