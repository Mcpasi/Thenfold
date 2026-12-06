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

import java.util.Locale;
import java.util.function.Consumer;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class SettingsPage extends ScrollView {
    SettingsPage(JournalUi ui, AppLanguage selected, Consumer<AppLanguage> onChange) {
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
    }

    private static void chooseLanguage(JournalUi ui, AppLanguage selected, Consumer<AppLanguage> onChange) {
        AppLanguage[] languages = AppLanguage.values();
        String[] labels = new String[languages.length];
        for (int i = 0; i < languages.length; i++) {
            labels[i] = ui.string(languages[i].label);
        }
        new AlertDialog.Builder(ui.context)
                .setTitle(R.string.language)
                .setSingleChoiceItems(labels, selected.ordinal(), (dialog, index) -> {
                    dialog.dismiss();
                    if (languages[index] != selected) {
                        onChange.accept(languages[index]);
                    }
                })
                .setNegativeButton(R.string.close, null)
                .show();
    }
}
