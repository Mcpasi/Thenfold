package de.thenfold.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.res.Configuration;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;

import de.thenfold.core.Journal;
import de.thenfold.core.PhotoEdit;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class HistoryTransferTests extends Instrumentation {
    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        try {
            checkHistoryActions(getTargetContext());
            result.putString("stream", "\nOK  History actions preserve the original and match the check result.\n");
            finish(Activity.RESULT_OK, result);
        } catch (Exception | AssertionError failure) {
            result.putString("stream", "\n" + Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    private void checkHistoryActions(Context context) throws Exception {
        Path directory = Files.createTempDirectory(context.getCacheDir().toPath(), "history-test-");
        try {
            Path source = directory.resolve("source");
            Journal journal = new Journal(source, Clock.systemUTC());
            UUID id = UUID.randomUUID();
            journal.save(id, 0, "One", PhotoEdit.KEEP);
            Journal target = new Journal(directory.resolve("target"), Clock.systemUTC());
            Path archive = directory.resolve("history.zip");
            Uri original = Uri.fromFile(archive.toFile());
            Uri copy = Uri.fromFile(directory.resolve("copy.zip").toFile());
            HistoryTransfer exported = HistoryTransfer.exportTo(context, journal, original);
            checkMessage(exported, R.string.history_exported);

            writeBackup(source, id, archive, false);
            HistoryTransfer incomplete = HistoryTransfer.importFrom(context, target, original);
            checkMessage(incomplete, R.string.history_incomplete);
            writeBackup(source, id, archive, true);
            byte[] before = Files.readAllBytes(archive);
            HistoryTransfer damaged = HistoryTransfer.importFrom(context, target, original);
            checkMessage(damaged, R.string.history_damaged);
            String fingerprint = damaged.report.fingerprint();
            checkMessage(HistoryTransfer.repair(context, target, original, fingerprint, original),
                    R.string.error_repair_destination);
            HistoryTransfer saved = HistoryTransfer.repair(context, target, original, fingerprint, copy);
            checkMessage(saved, R.string.history_repaired);
            if (!Arrays.equals(before, Files.readAllBytes(archive)) || !target.latestEntries().isEmpty()) {
                throw new AssertionError("Repair changed the original backup or the local journal.");
            }
            HistoryTransfer imported = HistoryTransfer.importFrom(context, target, saved.savedCopy);
            checkMessage(imported, R.string.history_imported);
            if (target.history(id).size() != 1) {
                throw new AssertionError("The intact version was not imported.");
            }
            Uri unreadable = Uri.fromFile(Files.write(directory.resolve("bad.zip"), new byte[3]).toFile());
            HistoryTransfer blocked = HistoryTransfer.importFrom(context, target, unreadable);
            checkMessage(blocked, R.string.history_unsafe);

            FutureTask<Void> actions = new FutureTask<>(() -> {
                for (Locale locale : new Locale[] {Locale.ENGLISH, Locale.GERMAN}) {
                    Configuration config = new Configuration(context.getResources().getConfiguration());
                    config.setLocale(locale);
                    JournalUi ui = new JournalUi(context.createConfigurationContext(config));
                    HistoryBackupSettings settings = new HistoryBackupSettings(ui, () -> {}, () -> {}, () -> {}, () -> {});
                    for (HistoryTransfer result : Arrays.asList(exported, incomplete, damaged, saved, imported, blocked)) {
                        settings.refresh(false, result);
                        boolean repair = visible(settings, ui.string(R.string.repair_history));
                        boolean importCopy = visible(settings, ui.string(R.string.import_repaired_history));
                        if (repair != (result == damaged || result == incomplete) || importCopy != (result == saved)
                                || !visible(settings, ui.string(result.message))) {
                            throw new AssertionError("Unexpected history feedback or action in " + locale);
                        }
                    }
                }
                return null;
            });
            runOnMainSync(actions);
            actions.get();
        } finally {
            try (Stream<Path> files = Files.walk(directory)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) {
                    Files.delete(file);
                }
            }
        }
    }

    private static void writeBackup(Path source, UUID id, Path archive, boolean damaged) throws IOException {
        String prefix = "entries/" + id + "/";
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry(prefix + "1.rev"));
            Files.copy(source.resolve(prefix + "1.rev"), zip);
            if (damaged) {
                zip.putNextEntry(new ZipEntry(prefix + "2.rev"));
                zip.write(0);
            }
            zip.putNextEntry(new ZipEntry("thenfold-history"));
            DataOutputStream manifest = new DataOutputStream(zip);
            manifest.writeInt(1);
            manifest.writeInt(2);
        }
    }

    private static void checkMessage(HistoryTransfer transfer, int expected) {
        if (transfer.message != expected) {
            throw new AssertionError("Unexpected history transfer status.");
        }
    }

    private static boolean visible(View view, String text) {
        if (view.getVisibility() != View.VISIBLE) {
            return false;
        }
        if (view instanceof TextView) {
            return text.contentEquals(((TextView) view).getText()) && (!(view instanceof Button) || view.isEnabled());
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                if (visible(group.getChildAt(i), text)) {
                    return true;
                }
            }
        }
        return false;
    }
}
