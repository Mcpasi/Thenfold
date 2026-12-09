package de.thenfold.android;

import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.util.Log;
import android.widget.Toast;

import de.thenfold.core.Journal;
import de.thenfold.core.MemoryRecapSchedule;
import de.thenfold.core.Revision;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Serializes recap settings, selection, and dismissal across the activity and the system job. */
final class MemoryRecapController {
    private static final int JOB_ID = 1;
    private static final String DUE_AT = "due_at";
    private static final long RETRY_DELAY_MILLIS = 15 * 60_000L;
    private static MemoryRecapController instance;

    private final Context context;
    private final Path file;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Random random = new Random();
    private final Runnable checkWhileOpen = () -> submit(UnaryOperator.identity(), false);

    // The worker alone reads and writes the persisted schedule.
    private MemoryRecapSchedule stored;
    private Recap storedRecap;

    private MemoryRecapSchedule schedule = MemoryRecapSchedule.disabled();
    private Recap pending;
    private Runnable foreground;
    private boolean loaded;

    static MemoryRecapController get(Context context) {
        if (instance == null) {
            instance = new MemoryRecapController(context.getApplicationContext());
        }
        return instance;
    }

    private MemoryRecapController(Context context) {
        this.context = context;
        file = context.getFilesDir().toPath().resolve("memory-recaps");
    }

    void enterForeground(Runnable observer) {
        if (foreground != observer) {
            foreground = observer;
            MemoryRecapNotifications.cancel(context);
            submit(UnaryOperator.identity(), false);
        }
    }

    void leaveForeground(Runnable observer) {
        if (foreground == observer) {
            foreground = null;
            main.removeCallbacks(checkWhileOpen);
        }
    }

    MemoryRecapSchedule schedule() {
        return schedule;
    }

    Recap pending() {
        return pending;
    }

    boolean loaded() {
        return loaded;
    }

    void setFrequency(MemoryRecapSchedule.Frequency value) {
        submit(old -> old.withFrequency(value, now(), ZoneId.systemDefault(), random), true);
    }

    void setVersions(MemoryRecapSchedule.Versions value) {
        submit(old -> old.withVersions(value), true);
    }

    void dismiss(UUID id) {
        submit(old -> old.dismiss(id), true);
    }

    void dismissNotification(UUID id, Runnable completed) {
        submit(old -> old.dismiss(id), false);
        worker.execute(completed);
    }

    void checkDue(CancellationSignal stop, Consumer<Boolean> finishJob) {
        submit(UnaryOperator.identity(), stop, finishJob, false);
    }

    private void submit(UnaryOperator<MemoryRecapSchedule> change, boolean reportError) {
        submit(change, null, null, reportError);
    }

    private void submit(UnaryOperator<MemoryRecapSchedule> change, CancellationSignal stop,
                        Consumer<Boolean> finishJob, boolean reportError) {
        worker.execute(() -> {
            if (isCanceled(stop)) {
                return;
            }
            Recap generated = null;
            boolean advanced = false;
            boolean failed = false;
            try {
                if (stored == null) {
                    stored = MemoryRecapSchedule.read(file);
                }
                save(change.apply(stored));
                Instant checkedAt = now();
                if (stored.isDue(checkedAt)) {
                    Journal journal = journal();
                    Revision revision = journal.selectMemoryRecap(stored.versions(), stored.lastSource(), random);
                    if (isCanceled(stop)) {
                        return;
                    }
                    save(stored.advance(checkedAt, ZoneId.systemDefault(), random, revision));
                    advanced = true;
                    if (revision != null) {
                        generated = new Recap(stored.pendingId(), revision, journal.photoPath(revision));
                        storedRecap = generated;
                    }
                }
                readPendingRecap();
            } catch (IOException | RuntimeException error) {
                failed = true;
                Log.w("Thenfold", "Could not update memory recaps", error);
            }

            MemoryRecapSchedule snapshot = stored;
            Recap preview = storedRecap;
            boolean retry = failed;
            boolean newRecap = generated != null;
            boolean committedDelivery = advanced;
            Bitmap photo = newRecap && !isCanceled(stop) ? MemoryRecapNotifications.loadPhoto(context, preview.photo)
                    : null;
            main.post(() -> {
                boolean canceled = isCanceled(stop);
                // Once the due slot is committed, publish it and arm the next one even if the job is stopped.
                if (!canceled || committedDelivery) {
                    publish(snapshot, preview, photo, newRecap, retry, canceled ? null : finishJob, reportError);
                }
            });
        });
    }

    private static boolean isCanceled(CancellationSignal stop) {
        return stop != null && stop.isCanceled();
    }

    private void readPendingRecap() throws IOException {
        UUID id = stored.pendingId();
        if (id == null) {
            storedRecap = null;
        } else if (storedRecap == null || !id.equals(storedRecap.id)) {
            storedRecap = null;
            Journal journal = journal();
            try {
                Revision revision = journal.memoryRecapVersion(stored.lastSource());
                storedRecap = new Recap(id, revision, journal.photoPath(revision));
            } catch (NoSuchFileException missing) {
                save(stored.dismiss(id));
            }
        }
    }

    private Journal journal() throws IOException {
        return new Journal(context.getFilesDir().toPath().resolve("journal"), Clock.systemUTC());
    }

    private void save(MemoryRecapSchedule updated) throws IOException {
        if (updated != stored) {
            updated.write(file);
            stored = updated;
        }
    }

    private void publish(MemoryRecapSchedule snapshot, Recap preview, Bitmap photo, boolean newRecap,
                         boolean failed, Consumer<Boolean> finishJob, boolean reportError) {
        loaded = true;
        if (snapshot != null) {
            UUID oldId = schedule.pendingId();
            schedule = snapshot;
            pending = preview != null && preview.id.equals(snapshot.pendingId()) ? preview : null;
            if (!Objects.equals(oldId, schedule.pendingId()) && (oldId != null || newRecap)) {
                MemoryRecapNotifications.cancel(context);
            }
            if (newRecap && pending != null && foreground == null) {
                MemoryRecapNotifications.show(context, pending, photo);
            }
        }
        if (finishJob != null) {
            finishJob.accept(failed);
        }
        if (snapshot != null && (!failed || finishJob == null)) {
            boolean scheduled = scheduleJob(finishJob != null, failed);
            failed |= !scheduled;
        }
        if (foreground != null) {
            main.removeCallbacks(checkWhileOpen);
            if (schedule.nextDue() != null) {
                main.postDelayed(checkWhileOpen, delayUntil(schedule.nextDue(), failed));
            }
            if (failed && reportError) {
                Toast.makeText(MemoryRecapNotifications.localized(context), R.string.error_memory_recap_settings,
                        Toast.LENGTH_LONG).show();
            }
            foreground.run();
        }
    }

    private boolean scheduleJob(boolean replace, boolean retry) {
        JobScheduler jobs = context.getSystemService(JobScheduler.class);
        Instant next = schedule.nextDue();
        if (next == null) {
            if (jobs.getPendingJob(JOB_ID) != null) {
                jobs.cancel(JOB_ID);
            }
            return true;
        }

        long due = next.toEpochMilli();
        JobInfo existing = jobs.getPendingJob(JOB_ID);
        if (!replace && existing != null && existing.getExtras().getLong(DUE_AT) == due) {
            return true;
        }
        PersistableBundle extras = new PersistableBundle();
        extras.putLong(DUE_AT, due);
        try {
            JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, MemoryRecapJob.class))
                    .setMinimumLatency(delayUntil(next, retry))
                    .setPersisted(true)
                    .setExtras(extras)
                    .build();
            if (jobs.schedule(job) == JobScheduler.RESULT_SUCCESS) {
                return true;
            }
        } catch (IllegalStateException | IllegalArgumentException | SecurityException error) {
            Log.w("Thenfold", "Could not schedule the next memory recap", error);
            return false;
        }
        Log.w("Thenfold", "Could not schedule the next memory recap");
        return false;
    }

    private static long delayUntil(Instant due, boolean retry) {
        return Math.max(retry ? RETRY_DELAY_MILLIS : 1L, due.toEpochMilli() - System.currentTimeMillis());
    }

    private static Instant now() {
        return Instant.ofEpochMilli(System.currentTimeMillis());
    }

    static final class Recap {
        private static final int MAX_EXCERPT_CODE_POINTS = 280;
        private static final Pattern GRAPHEME = Pattern.compile("\\X");

        final UUID id;
        final Revision revision;
        final Path photo;
        final String excerpt;

        Recap(UUID id, Revision revision, Path photo) {
            this.id = id;
            this.revision = revision;
            this.photo = photo;
            String text = revision.text();
            int start = 0;
            int end = text.length();
            while (start < end && isPreviewWhitespace(text.charAt(start))) {
                start++;
            }
            while (start < end && isPreviewWhitespace(text.charAt(end - 1))) {
                end--;
            }
            if (text.codePointCount(start, end) > MAX_EXCERPT_CODE_POINTS) {
                int limit = text.offsetByCodePoints(start, MAX_EXCERPT_CODE_POINTS);
                Matcher graphemes = GRAPHEME.matcher(text).region(start, end);
                int excerptEnd = start;
                while (graphemes.find() && graphemes.end() <= limit) {
                    excerptEnd = graphemes.end();
                }
                excerpt = text.substring(start, excerptEnd) + "…";
            } else {
                excerpt = text.substring(start, end);
            }
        }

        private static boolean isPreviewWhitespace(char character) {
            // Next Line and zero-width spaces also count as whitespace at the edges of a preview.
            return character <= ' ' || character == '\u0085' || character == '\u200B'
                    || Character.isSpaceChar(character);
        }
    }
}
