package de.thenfold.android;

import android.content.ContentResolver;
import android.content.Context;
import android.net.Uri;
import android.provider.DocumentsContract;

import de.thenfold.core.HistoryReport;
import de.thenfold.core.Journal;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Objects;

/** Handles document access on the storage worker. No open streams or extracted records survive the operation. */
final class HistoryTransfer {
    final int message;
    final HistoryReport report;
    final Repair repair;
    final Uri savedCopy;
    final Uri passwordSource;

    static final class Repair {
        // A local export reads the journal directly, without a source document.
        final Uri source;
        final String fingerprint;
        final boolean encrypted;

        Repair(Uri source, String fingerprint, boolean encrypted) {
            this.source = source;
            this.fingerprint = fingerprint;
            this.encrypted = encrypted;
        }
    }

    private HistoryTransfer(int message, HistoryReport report, Repair repair, Uri savedCopy) {
        this(message, report, repair, savedCopy, null);
    }

    private HistoryTransfer(int message, HistoryReport report, Repair repair, Uri savedCopy, Uri passwordSource) {
        this.message = message;
        this.report = report;
        this.repair = repair;
        this.savedCopy = savedCopy;
        this.passwordSource = passwordSource;
    }

    static HistoryTransfer failure(int message) {
        return new HistoryTransfer(message, null, null, null);
    }

    static HistoryTransfer damagedExport(HistoryReport report) {
        if (!report.canRepair()) {
            return failure(R.string.error_damaged_history_export);
        }
        return new HistoryTransfer(R.string.history_export_damaged, report,
                new Repair(null, report.fingerprint(), false), null);
    }

    static HistoryTransfer exportTo(Context context, Journal journal, Uri destination) throws IOException {
        return exportTo(context, journal, destination, null);
    }

    static HistoryTransfer exportTo(Context context, Journal journal, Uri destination, char[] password)
            throws IOException {
        try (OutputStream output = openOutput(context.getContentResolver(), destination)) {
            int message = password == null ? R.string.history_exported : R.string.history_encrypted;
            return new HistoryTransfer(message, journal.exportHistory(output, password), null, null);
        } catch (Journal.InvalidHistoryException damaged) {
            return damagedExport(damaged.report());
        }
    }

    static HistoryTransfer importFrom(Context context, Journal journal, Uri source) throws IOException {
        return importFrom(context, journal, source, null);
    }

    static HistoryTransfer importFrom(Context context, Journal journal, Uri source, char[] password) throws IOException {
        try (InputStream input = openInput(context.getContentResolver(), source)) {
            return new HistoryTransfer(R.string.history_imported, journal.importHistory(input, password), null, null);
        } catch (Journal.BackupPasswordException locked) {
            int message = password == null ? R.string.history_password_required : R.string.error_backup_password;
            return new HistoryTransfer(message, null, null, null, source);
        } catch (Journal.InvalidHistoryException invalid) {
            HistoryReport report = invalid.report();
            if (!report.canRepair()) {
                return failure(R.string.history_unsafe);
            }
            int message = report.status() == HistoryReport.Status.DAMAGED
                    ? R.string.history_damaged : R.string.history_incomplete;
            return new HistoryTransfer(message, report, new Repair(source, report.fingerprint(), password != null), null);
        } catch (Journal.HistoryConflictException conflict) {
            return failure(R.string.error_history_conflict);
        }
    }

    static HistoryTransfer repair(Context context, Journal journal, Repair request, Uri destination)
            throws IOException {
        return repair(context, journal, request, destination, null);
    }

    static HistoryTransfer repair(Context context, Journal journal, Repair request, Uri destination, char[] password)
            throws IOException {
        // Reject aliases of the original document before ever opening an output stream.
        if (request == null || request.fingerprint == null
                || (request.source != null && sameDocument(context, request.source, destination))) {
            return failure(R.string.error_repair_destination);
        }
        ContentResolver resolver = context.getContentResolver();
        try (OutputStream output = openOutput(resolver, destination)) {
            if (request.source == null) {
                HistoryReport report = journal.repairExport(request.fingerprint, output, password);
                return new HistoryTransfer(R.string.history_export_repaired, report, null, null);
            }
            try (InputStream input = openInput(resolver, request.source)) {
                HistoryReport report = journal.repairHistory(input, request.fingerprint, output,
                        request.encrypted ? password : null, password);
                return new HistoryTransfer(R.string.history_repaired, report, null, destination);
            }
        } catch (Journal.BackupPasswordException invalid) {
            return failure(R.string.error_backup_password);
        } catch (Journal.InvalidHistoryException changed) {
            return failure(request.source == null ? R.string.error_export_changed : R.string.error_repair_changed);
        }
    }

    private static boolean sameDocument(Context context, Uri first, Uri second) {
        return first.equals(second) || (Objects.equals(first.getAuthority(), second.getAuthority())
                && DocumentsContract.isDocumentUri(context, first) && DocumentsContract.isDocumentUri(context, second)
                && DocumentsContract.getDocumentId(first).equals(DocumentsContract.getDocumentId(second)));
    }

    private static InputStream openInput(ContentResolver resolver, Uri source) throws IOException {
        InputStream input = resolver.openInputStream(source);
        if (input == null) {
            throw new IOException("Could not open the backup file.");
        }
        return input;
    }

    private static OutputStream openOutput(ContentResolver resolver, Uri destination) {
        // Opening a document can truncate it. Wait until the core has rechecked the source.
        return new OutputStream() {
            private OutputStream output;

            private OutputStream stream() throws IOException {
                if (output == null) {
                    output = resolver.openOutputStream(destination);
                    if (output == null) {
                        throw new IOException("Could not open the backup destination.");
                    }
                }
                return output;
            }

            @Override
            public void write(int value) throws IOException {
                stream().write(value);
            }

            @Override
            public void write(byte[] bytes, int offset, int length) throws IOException {
                stream().write(bytes, offset, length);
            }

            @Override
            public void close() throws IOException {
                if (output != null) {
                    output.close();
                }
            }
        };
    }
}
