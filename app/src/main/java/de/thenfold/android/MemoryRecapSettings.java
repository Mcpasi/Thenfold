package de.thenfold.android;

import android.app.AlertDialog;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import de.thenfold.core.MemoryRecapSchedule;
import de.thenfold.core.MemoryRecapSchedule.Frequency;
import de.thenfold.core.MemoryRecapSchedule.Versions;

import java.util.function.Consumer;

final class MemoryRecapSettings extends LinearLayout {
    private static final int[] FREQUENCY_LABELS = {R.string.memory_recap_off, R.string.memory_recap_daily,
            R.string.memory_recap_weekly, R.string.memory_recap_monthly, R.string.memory_recap_random};
    private static final int[] VERSION_LABELS = {R.string.memory_recap_any_version,
            R.string.memory_recap_earlier_versions, R.string.memory_recap_latest_versions};

    private final JournalUi ui;
    private final MemoryRecapController recaps;
    private final Button frequency;
    private final Button versions;
    private final TextView randomHint;
    private final TextView earlierHint;
    private final TextView notificationHint;
    private final Button notificationSettings;

    MemoryRecapSettings(JournalUi ui, MemoryRecapController recaps, Consumer<Frequency> changeFrequency,
                        Runnable allowNotifications) {
        super(ui.context);
        this.ui = ui;
        this.recaps = recaps;
        setOrientation(VERTICAL);
        ui.panel(this);

        ui.add(this, ui.section(R.string.memory_recaps, R.drawable.ic_history), 0);
        frequency = ui.settingRow(0, () -> choose(R.string.memory_recap_frequency, recaps.schedule().frequency(),
                Frequency.values(), FREQUENCY_LABELS, changeFrequency));
        ui.add(this, frequency, 4);
        randomHint = ui.text(ui.string(R.string.memory_recap_random_hint), 14, ui.muted);
        randomHint.setPadding(0, 0, 0, ui.dp(12));
        ui.add(this, randomHint, 0);
        ui.divider(this);
        versions = ui.settingRow(0, () -> choose(R.string.memory_recap_versions, recaps.schedule().versions(),
                Versions.values(), VERSION_LABELS, recaps::setVersions));
        ui.add(this, versions, 0);
        earlierHint = ui.text(ui.string(R.string.memory_recap_earlier_hint), 14, ui.muted);
        ui.add(this, earlierHint, 0);

        notificationHint = ui.text(ui.string(R.string.memory_recap_notifications_off), 14, ui.muted);
        ui.add(this, notificationHint, 8);
        notificationSettings = ui.button(R.string.memory_recap_notification_settings, false, allowNotifications);
        ui.add(this, notificationSettings, 4);
    }

    void refresh(boolean busy) {
        MemoryRecapSchedule schedule = recaps.schedule();
        Frequency cadence = schedule.frequency();
        Versions pool = schedule.versions();
        ui.setSettingLabel(frequency, R.string.memory_recap_frequency, ui.string(FREQUENCY_LABELS[cadence.ordinal()]));
        ui.setSettingLabel(versions, R.string.memory_recap_versions, ui.string(VERSION_LABELS[pool.ordinal()]));
        randomHint.setVisibility(cadence == Frequency.RANDOM ? VISIBLE : GONE);
        earlierHint.setVisibility(pool == Versions.EARLIER ? VISIBLE : GONE);
        boolean needsNotifications = cadence != Frequency.OFF && !MemoryRecapNotifications.allowed(ui.context);
        notificationHint.setVisibility(needsNotifications ? VISIBLE : GONE);
        notificationSettings.setVisibility(needsNotifications ? VISIBLE : GONE);
        boolean enabled = recaps.loaded() && !busy;
        for (Button button : new Button[] {frequency, versions, notificationSettings}) {
            button.setEnabled(enabled);
            button.setAlpha(enabled ? 1f : .52f);
        }
    }

    private <T extends Enum<T>> void choose(int title, T selected, T[] choices, int[] labels, Consumer<T> apply) {
        String[] options = new String[labels.length];
        for (int i = 0; i < options.length; i++) {
            options[i] = ui.string(labels[i]);
        }
        ui.showDialog(new AlertDialog.Builder(ui.context)
                .setTitle(title)
                .setSingleChoiceItems(options, selected.ordinal(), (dialog, index) -> {
                    dialog.dismiss();
                    // The displayed selection can lag behind a choice that is still being saved.
                    apply.accept(choices[index]);
                })
                .setNegativeButton(R.string.close, null)
                .create());
    }
}
