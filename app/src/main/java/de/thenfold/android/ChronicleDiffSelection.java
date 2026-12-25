package de.thenfold.android;

import android.os.Bundle;
import android.os.Parcelable;

import de.thenfold.core.ChronicleDiff;
import de.thenfold.core.Journal;

import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;

/** Keeps the result tied to the dates and time zone used for the comparison. */
final class ChronicleDiffSelection {
    private static final String FROM = "diff_from";
    private static final String TO = "diff_to";
    static final String SHOW_RESULTS = "diff_show_results";

    final LocalDate from;
    final LocalDate to;
    final ZoneId zone;
    final ChronicleDiff result;
    Parcelable listState;
    int headerScroll;

    ChronicleDiffSelection(LocalDate from, LocalDate to) {
        this(from, to, ZoneId.systemDefault(), null);
    }

    private ChronicleDiffSelection(LocalDate from, LocalDate to, ZoneId zone, ChronicleDiff result) {
        this.from = from;
        this.to = to;
        this.zone = zone;
        this.result = result;
    }

    ChronicleDiffSelection compare(Journal journal) throws IOException {
        ZoneId current = ZoneId.systemDefault();
        return new ChronicleDiffSelection(from, to, current, journal.chronicleDiff(from, to, current));
    }

    void save(Bundle state, boolean loading) {
        state.putString(FROM, from.toString());
        state.putString(TO, to.toString());
        state.putBoolean(SHOW_RESULTS, loading || result != null);
    }

    static ChronicleDiffSelection restore(Bundle state) {
        if (state == null || !state.containsKey(FROM)) {
            return null;
        }
        return new ChronicleDiffSelection(LocalDate.parse(state.getString(FROM)), LocalDate.parse(state.getString(TO)));
    }
}
