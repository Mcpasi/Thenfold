package de.thenfold.desktop.ui;

import de.thenfold.core.HistoryReport;
import de.thenfold.core.Journal;
import de.thenfold.desktop.io.HistoryFiles;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.Component;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Locale;

import static de.thenfold.desktop.ui.Ui.*;

final class Backups {
    private Backups() { }

    static void export(Component owner, Journal journal) {
        Work.run(owner, journal::inspectExport, report -> {
            if (report.status() != HistoryReport.Status.COMPLETE) {
                repair(owner, journal, report, null, null);
                return;
            }
            Path target = destination(owner, "history", "zip");
            if (target != null) {
                Work.run(owner, () -> HistoryFiles.writeNew(target, journal::exportHistory),
                        saved -> message(owner, t("exported") + "\n" + counts(saved)));
            }
        });
    }

    static void load(Component owner, Journal journal, Runnable imported) {
        JFileChooser picker = new JFileChooser();
        picker.setFileFilter(new FileNameExtensionFilter("ZIP", "zip"));
        if (picker.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION) {
            load(owner, journal, picker.getSelectedFile().toPath(), imported);
        }
    }

    private static void load(Component owner, Journal journal, Path source, Runnable imported) {
        try {
            HistoryReport report = Work.await(owner, () -> HistoryFiles.load(journal, source));
            message(owner, t("imported") + "\n" + counts(report));
            imported.run();
        } catch (Journal.InvalidHistoryException damaged) {
            repair(owner, journal, damaged.report(), source, imported);
        } catch (IOException error) {
            Work.failure(owner, error);
        }
    }

    private static void repair(Component owner, Journal journal, HistoryReport report, Path source, Runnable imported) {
        if (!report.canRepair()) {
            message(owner, t("invalidHistory"));
            return;
        }
        String review = t("damaged", report.excludedFiles()) + "\n" + counts(report);
        if (!confirm(owner, review, "repair")) {
            return;
        }
        Path target = destination(owner, "repaired", "zip");
        if (target == null) {
            return;
        }
        Work.run(owner, () -> source == null
                ? HistoryFiles.writeNew(target, out -> journal.repairExport(report.fingerprint(), out))
                : HistoryFiles.repair(journal, source, report.fingerprint(), target), saved -> {
            if (source == null) {
                message(owner, t("repaired") + "\n" + counts(saved));
            } else if (confirm(owner, t("repaired") + "\n" + counts(saved), "importCopy")) {
                load(owner, journal, target, imported);
            }
        });
    }

    private static String counts(HistoryReport report) {
        return t("backupCounts", report.versions(), report.reflections(), report.photos());
    }

    static Path destination(Component owner, String name, String extension) {
        JFileChooser picker = new JFileChooser();
        picker.setFileFilter(new FileNameExtensionFilter(extension.toUpperCase(Locale.ROOT), extension));
        picker.setSelectedFile(new File("thenfold-" + name + "-" + LocalDate.now() + "." + extension));
        while (picker.showSaveDialog(owner) == JFileChooser.APPROVE_OPTION) {
            Path path = picker.getSelectedFile().toPath();
            String filename = path.getFileName().toString();
            if (!filename.toLowerCase(Locale.ROOT).endsWith("." + extension)) {
                path = path.resolveSibling(filename + "." + extension);
            }
            if (!Files.exists(path)) {
                return path;
            }
            message(owner, t("exists"));
        }
        return null;
    }
}
