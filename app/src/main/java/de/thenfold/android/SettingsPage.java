package de.thenfold.android;

import android.app.AlertDialog;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import de.thenfold.core.MemoryRecapSchedule;

import java.util.Locale;
import java.util.function.Consumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class SettingsPage extends ScrollView {
    private final Button[] actions;
    private final TextView passwordStatus;
    private final Button enablePassword;
    private final Button changePassword;
    private final Button disablePassword;
    private final MemoryRecapSettings recapSettings;
    private final HistoryBackupSettings backupSettings;

    SettingsPage(JournalUi ui, AppAccess access, AppLanguage selected, Consumer<AppLanguage> onChange,
                 MemoryRecapController recaps, Consumer<MemoryRecapSchedule.Frequency> changeRecapFrequency,
                 Runnable allowRecapNotifications, HistoryBackupSettings backupSettings, Runnable openGitHubProject) {
        super(ui.context);
        setFillViewport(true);
        LinearLayout content = ui.contentColumn();
        addView(content, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        String summary = ui.string(selected.label);
        if (selected == AppLanguage.DEVICE) {
            Locale locale = getResources().getConfiguration().getLocales().get(0);
            summary = ui.string(R.string.language_device_summary, locale.getDisplayLanguage(locale));
        }
        Button row = ui.settingRow(R.drawable.ic_language, () -> chooseLanguage(ui, selected, onChange));
        row.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        row.setBackground(ui.ripple(ui.surface, 20));
        ui.setSettingLabel(row, R.string.language, summary);
        ui.add(content, row, 0);

        recapSettings = new MemoryRecapSettings(ui, recaps, changeRecapFrequency, allowRecapNotifications);
        ui.add(content, recapSettings, 12);

        LinearLayout password = ui.column();
        ui.panel(password);
        ui.add(password, ui.section(R.string.password_protection, R.drawable.ic_lock), 0);
        passwordStatus = ui.text("", 14, ui.muted);
        ui.add(password, passwordStatus, 8);
        LinearLayout passwordActions = ui.pair();
        enablePassword = passwordAction(ui, access, AppAccess.Action.ENABLE, R.string.password_set);
        changePassword = passwordAction(ui, access, AppAccess.Action.CHANGE, R.string.password_change);
        disablePassword = passwordAction(ui, access, AppAccess.Action.DISABLE, R.string.password_disable);
        disablePassword.setTextColor(ui.color(R.color.removed));
        disablePassword.setBackground(ui.ripple(ui.color(R.color.removed_surface), 15));
        ui.addWeighted(passwordActions, enablePassword, 0);
        ui.addWeighted(passwordActions, changePassword, 0);
        ui.addWeighted(passwordActions, disablePassword, 8);
        ui.add(password, passwordActions, 14);
        ui.add(content, password, 12);

        this.backupSettings = backupSettings;
        ui.add(content, backupSettings, 12);

        LinearLayout about = ui.column();
        ui.panel(about);
        ui.add(about, ui.section(R.string.about_thenfold, R.drawable.ic_info), 0);
        ui.add(about, ui.text(ui.string(R.string.about_developer), 16, ui.ink), 8);
        ui.add(about, ui.text(ui.string(R.string.about_license), 14, ui.muted), 4);
        ui.add(about, ui.text(ui.string(R.string.about_github_description), 14, ui.muted), 4);
        Button github = ui.button(R.string.about_github_action, false, openGitHubProject);
        ui.withIcon(github, R.drawable.ic_external);
        ui.add(about, github, 14);
        ui.add(content, about, 12);
        actions = new Button[] {row, enablePassword, changePassword, disablePassword, github};
        setPasswordEnabled(access.needsSecureWindow());
    }

    void setPasswordEnabled(boolean enabled) {
        passwordStatus.setText(enabled ? R.string.password_enabled : R.string.password_disabled);
        enablePassword.setVisibility(enabled ? GONE : VISIBLE);
        changePassword.setVisibility(enabled ? VISIBLE : GONE);
        disablePassword.setVisibility(enabled ? VISIBLE : GONE);
    }

    void refresh(boolean busy, HistoryTransfer result) {
        for (Button action : actions) {
            action.setEnabled(!busy);
            action.setAlpha(busy ? .52f : 1f);
        }
        recapSettings.refresh(busy);
        backupSettings.refresh(busy, result);
    }

    private static void chooseLanguage(JournalUi ui, AppLanguage selected, Consumer<AppLanguage> onChange) {
        AppLanguage[] languages = AppLanguage.values();
        String[] labels = new String[languages.length];
        for (int i = 0; i < languages.length; i++) {
            labels[i] = ui.string(languages[i].label);
        }
        ui.showDialog(new AlertDialog.Builder(ui.context)
                .setTitle(R.string.language)
                .setSingleChoiceItems(labels, selected.ordinal(), (dialog, index) -> {
                    dialog.dismiss();
                    if (languages[index] != selected) {
                        onChange.accept(languages[index]);
                    }
                })
                .setNegativeButton(R.string.close, null)
                .create());
    }

    private static Button passwordAction(JournalUi ui, AppAccess access, AppAccess.Action action, int label) {
        return ui.button(label, false, () -> PasswordForm.showSettingsDialog(ui, access, action, label));
    }
}
