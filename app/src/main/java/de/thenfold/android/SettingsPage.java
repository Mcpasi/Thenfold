package de.thenfold.android;

import android.app.AlertDialog;
import android.graphics.Color;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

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

    SettingsPage(JournalUi ui, AppAccess access, AppLanguage selected, Consumer<AppLanguage> onChange,
                 Runnable exportHistory, Runnable importHistory, Runnable openGitHubProject) {
        super(ui.context);
        setFillViewport(true);
        LinearLayout content = ui.contentColumn();
        addView(content, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        String title = ui.string(R.string.language);
        String summary = ui.string(selected.label);
        if (selected == AppLanguage.DEVICE) {
            Locale locale = getResources().getConfiguration().getLocales().get(0);
            summary = ui.string(R.string.language_device_summary, locale.getDisplayLanguage(locale));
        }
        SpannableString label = new SpannableString(title + "\n" + summary);
        int start = title.length() + 1;
        label.setSpan(new RelativeSizeSpan(.875f), start, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        label.setSpan(new ForegroundColorSpan(ui.muted), start, label.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        Button row = ui.button(label, false, () -> chooseLanguage(ui, selected, onChange));
        row.setTextSize(16);
        row.setTextColor(ui.ink);
        row.setSingleLine(false);
        row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
        row.setBackground(ui.card(ui.surface, 16));
        row.setForeground(ui.ripple(Color.TRANSPARENT, 16, 0x25773E49));
        row.setPaddingRelative(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        row.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_expand, 0);
        row.setCompoundDrawablePadding(ui.dp(12));
        ui.add(content, row, 0);

        ui.add(content, ui.heading(ui.string(R.string.password_protection), 23), 24);
        passwordStatus = ui.text("", 14, ui.muted);
        ui.add(content, passwordStatus, 4);
        LinearLayout passwordActions = ui.row();
        enablePassword = passwordAction(ui, access, AppAccess.Action.ENABLE, R.string.password_set);
        changePassword = passwordAction(ui, access, AppAccess.Action.CHANGE, R.string.password_change);
        disablePassword = passwordAction(ui, access, AppAccess.Action.DISABLE, R.string.password_disable);
        ui.addCompact(passwordActions, enablePassword, 0);
        ui.addWeighted(passwordActions, changePassword, 0);
        ui.addWeighted(passwordActions, disablePassword, 8);
        ui.add(content, passwordActions, 12);

        ui.add(content, ui.heading(ui.string(R.string.history_backup), 23), 24);
        ui.add(content, ui.text(ui.string(R.string.history_backup_description), 14, ui.muted), 4);
        LinearLayout backupActions = ui.row();
        Button export = ui.button(R.string.export_history, false, exportHistory);
        Button importFile = ui.button(R.string.import_history, false, importHistory);
        export.setSingleLine(false);
        importFile.setSingleLine(false);
        ui.addWeighted(backupActions, export, 0);
        ui.addWeighted(backupActions, importFile, 8);
        ui.add(content, backupActions, 12);

        ui.add(content, ui.heading(ui.string(R.string.about_thenfold), 23), 24);
        ui.add(content, ui.text(ui.string(R.string.about_developer), 16, ui.ink), 4);
        ui.add(content, ui.text(ui.string(R.string.about_github_description), 14, ui.muted), 4);
        LinearLayout aboutActions = ui.row();
        Button github = ui.button(R.string.about_github_action, false, openGitHubProject);
        github.setSingleLine(false);
        ui.addCompact(aboutActions, github, 0);
        ui.add(content, aboutActions, 12);
        actions = new Button[] {row, enablePassword, changePassword, disablePassword, export, importFile, github};
        setPasswordEnabled(access.needsSecureWindow());
    }

    void setPasswordEnabled(boolean enabled) {
        passwordStatus.setText(enabled ? R.string.password_enabled : R.string.password_disabled);
        enablePassword.setVisibility(enabled ? GONE : VISIBLE);
        changePassword.setVisibility(enabled ? VISIBLE : GONE);
        disablePassword.setVisibility(enabled ? VISIBLE : GONE);
    }

    void setBusy(boolean busy) {
        for (Button action : actions) {
            action.setEnabled(!busy);
            action.setAlpha(busy ? .52f : 1f);
        }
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
        Button button = ui.button(label, false, () -> PasswordForm.showSettingsDialog(ui, access, action, label));
        button.setSingleLine(false);
        return button;
    }
}
