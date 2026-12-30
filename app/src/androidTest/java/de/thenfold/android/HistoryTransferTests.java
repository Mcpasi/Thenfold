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

import de.thenfold.core.AttachmentEdit;
import de.thenfold.core.Journal;
import de.thenfold.core.PhotoEdit;
import de.thenfold.core.TextFile;

import java.io.ByteArrayInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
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
            result.putString("stream", "\nOK  Plain and encrypted history transfers preserve the original and verified records.\n");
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
            checkMessage(HistoryTransfer.repair(context, target, damaged.repair, original),
                    R.string.error_repair_destination);
            HistoryTransfer saved = HistoryTransfer.repair(context, target, damaged.repair, copy);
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

            Path folder = source.resolve("entries/" + id);
            Path badVersion = Files.write(folder.resolve("2.rev"), new byte[] {1});
            HistoryTransfer local = HistoryTransfer.damagedExport(journal.inspectExport());
            checkMessage(local, R.string.history_export_damaged);
            if (local.repair == null || local.repair.source != null || local.report.versions() != 1
                    || local.report.excludedFiles() != 1) {
                throw new AssertionError("The export preview did not describe the recoverable history.");
            }
            checkMessage(HistoryTransfer.exportTo(context, journal, original), R.string.history_export_damaged);
            Files.write(badVersion, new byte[] {2});
            HistoryTransfer changed = HistoryTransfer.repair(context, journal, local.repair, original);
            checkMessage(changed, R.string.error_export_changed);
            if (!Arrays.equals(before, Files.readAllBytes(archive))) {
                throw new AssertionError("A rejected export truncated the selected document.");
            }

            Uri repairedExport = Uri.fromFile(directory.resolve("repaired-export.zip").toFile());
            HistoryTransfer reviewed = HistoryTransfer.damagedExport(journal.inspectExport());
            HistoryTransfer exportedCopy = HistoryTransfer.repair(context, journal, reviewed.repair, repairedExport);
            checkMessage(exportedCopy, R.string.history_export_repaired);
            Journal restored = new Journal(directory.resolve("restored"), Clock.systemUTC());
            checkMessage(HistoryTransfer.importFrom(context, restored, repairedExport), R.string.history_imported);
            if (restored.history(id).size() != 1 || !Arrays.equals(new byte[] {2}, Files.readAllBytes(badVersion))) {
                throw new AssertionError("Export repair lost the intact version or changed the source journal.");
            }
            Files.write(folder.resolve("1.rev"), new byte[0]);
            HistoryTransfer unsafeExport = HistoryTransfer.damagedExport(journal.inspectExport());
            checkMessage(unsafeExport, R.string.error_damaged_history_export);

            byte[] note = "A quiet morning".getBytes(StandardCharsets.UTF_8);
            TextFile file = TextFile.read("morning.txt", new ByteArrayInputStream(note));
            restored.save(id, 1, "One", PhotoEdit.KEEP, AttachmentEdit.replace(file));
            Uri withFile = Uri.fromFile(directory.resolve("with-file.zip").toFile());
            HistoryTransfer fileExport = HistoryTransfer.exportTo(context, restored, withFile);
            checkMessage(fileExport, R.string.history_exported);
            HistoryTransfer fileImport = HistoryTransfer.importFrom(context, target, withFile);
            checkMessage(fileImport, R.string.history_imported);
            if (!Arrays.equals(note, target.readTextFile(target.history(id).get(1)).bytes())) {
                throw new AssertionError("The Android history transfer changed the TXT attachment.");
            }

            char[] password = "Wald und Wiesen 🌿".toCharArray();
            Journal fresh = new Journal(directory.resolve("fresh"), Clock.systemUTC());
            // Providers can rename documents. Prompt based on the content alone.
            Path encryptedFile = directory.resolve("renamed.bin");
            Uri encrypted = Uri.fromFile(encryptedFile.toFile());
            HistoryTransfer protectedCopy = HistoryTransfer.exportTo(context, restored, encrypted, password);
            checkMessage(protectedCopy, R.string.history_encrypted);
            HistoryTransfer locked = HistoryTransfer.importFrom(context, fresh, encrypted);
            checkMessage(locked, R.string.history_password_required);
            HistoryTransfer incorrect = HistoryTransfer.importFrom(context, fresh, encrypted, "Incorrect".toCharArray());
            checkMessage(incorrect, R.string.error_backup_password);
            if (!encrypted.equals(locked.passwordSource) || !encrypted.equals(incorrect.passwordSource)
                    || incorrect.repair != null || !fresh.latestEntries().isEmpty()) {
                throw new AssertionError("The password prompt lost the source or allowed an unverified import.");
            }
            byte[] intact = Files.readAllBytes(encryptedFile);
            byte[] corrupt = intact.clone();
            corrupt[corrupt.length - 1] ^= 1;
            Files.write(encryptedFile, corrupt);
            checkMessage(HistoryTransfer.importFrom(context, fresh, encrypted, password), R.string.error_backup_password);
            if (!fresh.latestEntries().isEmpty()) {
                throw new AssertionError("A damaged encrypted backup modified the journal.");
            }
            Files.write(encryptedFile, intact);
            checkMessage(HistoryTransfer.importFrom(context, fresh, incorrect.passwordSource, password),
                    R.string.history_imported);
            if (!Arrays.equals(note, fresh.readTextFile(fresh.history(id).get(1)).bytes())) {
                throw new AssertionError("An encrypted Android backup lost the TXT file.");
            }
            Uri encryptedRepair = Uri.fromFile(directory.resolve("repaired.thenfold").toFile());
            HistoryTransfer repaired = HistoryTransfer.repair(context, fresh, damaged.repair, encryptedRepair, password);
            checkMessage(repaired, R.string.history_repaired);
            checkMessage(HistoryTransfer.importFrom(context, fresh, repaired.savedCopy), R.string.history_password_required);
            checkMessage(HistoryTransfer.importFrom(context, fresh, repaired.savedCopy, password), R.string.history_imported);
            checkMessage(HistoryTransfer.repair(context, fresh, damaged.repair, original, password),
                    R.string.error_repair_destination);
            if (!Arrays.equals(before, Files.readAllBytes(archive))) {
                throw new AssertionError("An encrypted repair changed its source.");
            }

            FutureTask<Void> actions = new FutureTask<>(() -> {
                for (Locale locale : new Locale[] {Locale.ENGLISH, Locale.GERMAN, Locale.FRENCH}) {
                    Configuration config = new Configuration(context.getResources().getConfiguration());
                    config.setLocale(locale);
                    JournalUi ui = new JournalUi(context.createConfigurationContext(config));
                    HistoryBackupSettings settings = new HistoryBackupSettings(ui, () -> {}, () -> {}, () -> {}, () -> {});
                    for (HistoryTransfer result : Arrays.asList(exported, incomplete, damaged, saved, imported, blocked,
                            local, changed, exportedCopy, unsafeExport, fileExport, fileImport,
                            protectedCopy, locked, incorrect)) {
                        settings.refresh(false, result);
                        boolean repair = visible(settings, ui.string(R.string.repair_history));
                        boolean importCopy = visible(settings, ui.string(R.string.import_repaired_history));
                        if (repair != (result == damaged || result == incomplete || result == local)
                                || importCopy != (result == saved)
                                || visible(settings, ui.string(R.string.unlock)) != (result == locked || result == incorrect)
                                || !visible(settings, ui.string(result.message))) {
                            throw new AssertionError("Unexpected history feedback or action in " + locale);
                        }
                        if (result == fileExport || result == fileImport) {
                            String photos = settings.getResources().getQuantityString(R.plurals.backup_photo_count, 0, 0);
                            String files = settings.getResources().getQuantityString(R.plurals.backup_text_file_count, 1, 1);
                            String counts = ui.string(R.string.history_counts, ui.versions(2), ui.revisitCount(0), photos);
                            if (!visible(settings, counts + " · " + files)) {
                                throw new AssertionError("Missing TXT file count in " + locale);
                            }
                        }
                        if (result == local) {
                            String omitted = settings.getResources().getQuantityString(R.plurals.history_omissions, 1, 1);
                            String photos = settings.getResources().getQuantityString(R.plurals.backup_photo_count, 0, 0);
                            String counts = ui.string(R.string.history_counts, ui.versions(1), ui.revisitCount(0), photos);
                            if (!visible(settings, omitted) || !visible(settings, counts)) {
                                throw new AssertionError("Missing export repair counts in " + locale);
                            }
                            settings.refresh(true, local);
                            if (visible(settings, ui.string(R.string.repair_history))) {
                                throw new AssertionError("Repair was enabled while saving the copy.");
                            }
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
