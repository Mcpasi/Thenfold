package de.thenfold.desktop.ui;

import de.thenfold.core.Journal;

import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.util.concurrent.*;
import java.util.function.Consumer;

import static de.thenfold.desktop.ui.Ui.*;

/** Serialize disk and image work. Keep Swing responsive and prevent overlapping edits during long operations. */
final class Work {
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "thenfold-storage");
        thread.setDaemon(true);
        return thread;
    });

    private Work() { }

    interface Job<T> {
        T run() throws IOException;
    }

    static <T> void run(Component owner, Job<T> job, Consumer<T> success) {
        T result;
        try {
            result = await(owner, job);
        } catch (IOException | RuntimeException error) {
            failure(owner, error);
            return;
        }
        success.accept(result);
    }

    static <T> T await(Component owner, Job<T> job) throws IOException {
        CompletableFuture<T> task = new CompletableFuture<>();
        WORKER.execute(() -> {
            try {
                task.complete(job.run());
            } catch (Throwable error) {
                task.completeExceptionally(error);
            }
        });
        try {
            try {
                // Avoid flashing a progress dialog for routine local reads.
                return task.get(60, TimeUnit.MILLISECONDS);
            } catch (TimeoutException slow) {
                Window window = owner instanceof Window ? (Window) owner : SwingUtilities.getWindowAncestor(owner);
                JDialog progress = new JDialog(window, "Thenfold", Dialog.ModalityType.APPLICATION_MODAL);
                progress.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
                JProgressBar bar = new JProgressBar();
                bar.setIndeterminate(true);
                bar.setBorder(pad(15, 25));
                bar.setPreferredSize(new Dimension(285, 42));
                progress.add(bar);
                task.whenComplete((value, error) -> SwingUtilities.invokeLater(progress::dispose));
                showDialog(progress);
                return task.get();
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IOException(interrupted);
        } catch (ExecutionException failed) {
            Throwable error = failed.getCause();
            if (error instanceof IOException) {
                throw (IOException) error;
            }
            if (error instanceof Error) {
                throw (Error) error;
            }
            throw new IOException(error);
        }
    }

    static void failure(Component owner, Exception error) {
        String key = "operationFailed";
        if (error instanceof Journal.ConflictException) {
            key = "stale";
        } else if (error instanceof Journal.HistoryConflictException) {
            key = "conflict";
        } else if (error instanceof Journal.InvalidHistoryException) {
            key = "invalidHistory";
        } else if (error instanceof FileAlreadyExistsException) {
            key = "exists";
        }
        message(owner, t(key));
    }
}
