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
    final Uri repairSource;
    final Uri savedCopy;

    private HistoryTransfer(int message, HistoryReport report, Uri repairSource, Uri savedCopy) {
        this.message = message;
        this.report = report;
        this.repairSource = repairSource;
        this.savedCopy = savedCopy;
    }

    static HistoryTransfer failure(int message) {
        return new HistoryTransfer(message, null, null, null);
    }

    static HistoryTransfer exportTo(Context context, Journal journal, Uri destination) throws IOException {
        try (OutputStream output = openOutput(context.getContentResolver(), destination)) {
            return new HistoryTransfer(R.string.history_exported, journal.exportHistory(output), null, null);
        } catch (Journal.InvalidHistoryException damaged) {
            return failure(R.string.error_damaged_history_export);
        }
    }

    static HistoryTransfer importFrom(Context context, Journal journal, Uri source) throws IOException {
        try (InputStream input = openInput(context.getContentResolver(), source)) {
            return new HistoryTransfer(R.string.history_imported, journal.importHistory(input), null, null);
        } catch (Journal.InvalidHistoryException invalid) {
            HistoryReport report = invalid.report();
            if (!report.canRepair()) {
                return failure(R.string.history_unsafe);
            }
            int message = report.status() == HistoryReport.Status.DAMAGED
                    ? R.string.history_damaged : R.string.history_incomplete;
            return new HistoryTransfer(message, report, source, null);
        } catch (Journal.HistoryConflictException conflict) {
            return failure(R.string.error_history_conflict);
        }
    }

    static HistoryTransfer repair(Context context, Journal journal, Uri source, String fingerprint, Uri destination)
            throws IOException {
        // Reject aliases of the original document before ever opening an output stream.
        if (source == null || fingerprint == null || sameDocument(context, source, destination)) {
            return failure(R.string.error_repair_destination);
        }
        ContentResolver resolver = context.getContentResolver();
        try (InputStream input = openInput(resolver, source);
             OutputStream output = openOutput(resolver, destination)) {
            HistoryReport report = journal.repairHistory(input, fingerprint, output);
            return new HistoryTransfer(R.string.history_repaired, report, null, destination);
        } catch (Journal.InvalidHistoryException changed) {
            return failure(R.string.error_repair_changed);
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

    private static OutputStream openOutput(ContentResolver resolver, Uri destination) throws IOException {
        OutputStream output = resolver.openOutputStream(destination);
        if (output == null) {
            throw new IOException("Could not open the backup destination.");
        }
        return output;
    }
}
