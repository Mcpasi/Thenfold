package de.thenfold.android;

import android.app.AlertDialog;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import de.thenfold.core.AppLock;

import java.util.Arrays;
import java.util.function.Consumer;

final class PasswordForm extends LinearLayout {
    private final EditText current;
    private final EditText password;
    private final EditText confirmation;
    private final TextView error;

    private PasswordForm(JournalUi ui, int currentHint, boolean createsPassword) {
        super(ui.context);
        setOrientation(VERTICAL);
        setSaveFromParentEnabled(false);
        setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            setImportantForContentCapture(IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        }

        current = currentHint == 0 ? null : field(ui, currentHint, !createsPassword);
        if (current != null) {
            ui.add(this, current, 0);
        }
        password = createsPassword ? field(ui, R.string.password_new, false) : null;
        confirmation = createsPassword ? field(ui, R.string.password_confirm, true) : null;
        if (createsPassword) {
            ui.add(this, ui.text(ui.string(R.string.password_requirements, AppLock.MIN_PASSWORD_LENGTH,
                    AppLock.MAX_PASSWORD_LENGTH), 14, ui.muted), current == null ? 0 : 12);
            ui.add(this, password, 8);
            ui.add(this, confirmation, 8);
        }
        error = ui.text("", 14, ui.color(R.color.removed));
        error.setAccessibilityLiveRegion(ACCESSIBILITY_LIVE_REGION_POLITE);
        error.setVisibility(GONE);
        ui.add(this, error, 8);
    }

    static View lockScreen(JournalUi ui, AppAccess access) {
        LinearLayout content = ui.contentColumn();
        content.setGravity(Gravity.CENTER);
        LinearLayout panel = ui.column();
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        int width = Math.min(380, ui.context.getResources().getConfiguration().screenWidthDp - 32);
        content.addView(panel, new LayoutParams(width > 0 ? ui.dp(width) : LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT));
        ImageView mark = new ImageView(ui.context);
        mark.setImageResource(R.drawable.ic_book);
        mark.setBackground(ui.shape(ui.accentLight, 34));
        mark.setScaleType(ImageView.ScaleType.CENTER);
        mark.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        panel.addView(mark, new LayoutParams(ui.dp(68), ui.dp(68)));
        TextView title = ui.heading(ui.string(R.string.unlock_thenfold), 26);
        title.setGravity(Gravity.CENTER);
        ui.add(panel, title, 16);
        PasswordForm form = new PasswordForm(ui, R.string.password, false);
        ui.add(panel, form, 18);
        Button submit = ui.button(R.string.unlock, true, () -> { });
        ui.add(panel, submit, 12);
        form.bind(access, AppAccess.Action.UNLOCK, submit, () -> { }, busy -> { });
        return ui.scroll(content);
    }

    static void showSettingsDialog(JournalUi ui, AppAccess access, AppAccess.Action action, int title) {
        PasswordForm form = new PasswordForm(ui, action == AppAccess.Action.ENABLE ? 0 : R.string.password_current,
                action == AppAccess.Action.ENABLE || action == AppAccess.Action.CHANGE);
        AlertDialog dialog = form.show(ui, title, 0, title);
        form.bind(access, action, dialog.getButton(AlertDialog.BUTTON_POSITIVE), dialog::dismiss, busy -> {
            dialog.setCancelable(!busy);
            dialog.setCanceledOnTouchOutside(!busy);
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(!busy);
        });
    }

    static AlertDialog showBackupDialog(JournalUi ui, boolean create, int explanation, Consumer<char[]> proceed) {
        PasswordForm form = new PasswordForm(ui, create ? 0 : R.string.backup_password, create);
        AlertDialog dialog = form.show(ui, R.string.backup_password, explanation, R.string.backup_continue);
        Button submit = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        submit.setFilterTouchesWhenObscured(true);
        submit.setOnClickListener(view -> {
            char[] value = form.backupPassword();
            if (value != null) {
                form.clearFields();
                dialog.dismiss();
                proceed.accept(value);
            }
        });
        form.bindDone(submit);
        return dialog;
    }

    private char[] backupPassword() {
        if (current != null) {
            if (current.length() == 0) {
                setError(R.string.history_password_required);
                return null;
            }
            return copy(current);
        }
        char[] value = copy(password);
        char[] repeated = copy(confirmation);
        boolean matches = Arrays.equals(value, repeated);
        AppAccess.erase(repeated);
        if (!AppLock.isValidNewPassword(value)) {
            setError(R.string.password_error_invalid);
        } else if (!matches) {
            setError(R.string.password_error_mismatch);
        } else {
            return value;
        }
        AppAccess.erase(value);
        return null;
    }

    private AlertDialog show(JournalUi ui, int title, int explanation, int action) {
        LinearLayout content = ui.contentColumn();
        if (explanation != 0) {
            ui.add(content, ui.text(ui.string(explanation), 15, ui.ink), 0);
        }
        ui.add(content, this, explanation == 0 ? 0 : 10);
        AlertDialog dialog = new AlertDialog.Builder(ui.context)
                .setTitle(title)
                .setView(ui.scroll(content))
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(action, null)
                .create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        ui.showDialog(dialog);
        return dialog;
    }

    private void bind(AppAccess access, AppAccess.Action action, Button submit, Runnable success,
                      Consumer<Boolean> onBusy) {
        submit.setFilterTouchesWhenObscured(true);
        submit.setOnClickListener(view -> {
            setError(0);
            setBusy(submit, true);
            onBusy.accept(true);
            access.submit(action, copy(current), copy(password), copy(confirmation), message -> {
                if (!isAttachedToWindow()) {
                    return;
                }
                if (message == 0) {
                    success.run();
                    return;
                }
                setBusy(submit, false);
                onBusy.accept(false);
                setError(message);
            });
        });
        bindDone(submit);
    }

    private void bindDone(Button submit) {
        EditText last = confirmation == null ? current : confirmation;
        last.setOnEditorActionListener((view, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                if (submit.isEnabled()) {
                    submit.performClick();
                }
                return true;
            }
            return false;
        });
    }

    private void setBusy(Button submit, boolean busy) {
        submit.setEnabled(!busy);
        submit.setAlpha(busy ? .52f : 1f);
        if (current != null) {
            current.setEnabled(!busy);
        }
        if (password != null) {
            password.setEnabled(!busy);
            confirmation.setEnabled(!busy);
        }
    }

    private void setError(int message) {
        error.setVisibility(message == 0 ? GONE : VISIBLE);
        if (message == R.string.password_error_invalid) {
            error.setText(getResources().getString(message, AppLock.MIN_PASSWORD_LENGTH, AppLock.MAX_PASSWORD_LENGTH));
        } else {
            error.setText(message == 0 ? "" : getResources().getText(message));
        }
        if (message == R.string.password_error_incorrect && current != null) {
            clear(current);
            current.requestFocus();
        } else if (message == R.string.password_error_mismatch && confirmation != null) {
            clear(confirmation);
            confirmation.requestFocus();
        } else if (message == R.string.password_error_invalid && password != null) {
            password.requestFocus();
            password.selectAll();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        clearFields();
        super.onDetachedFromWindow();
    }

    private void clearFields() {
        clear(current);
        clear(password);
        clear(confirmation);
    }

    private static void clear(EditText field) {
        if (field != null) {
            field.getText().clear();
        }
    }

    private static char[] copy(EditText field) {
        if (field == null) {
            return null;
        }
        Editable text = field.getText();
        char[] value = new char[text.length()];
        text.getChars(0, text.length(), value, 0);
        return value;
    }

    private static EditText field(JournalUi ui, int hint, boolean last) {
        EditText field = new EditText(ui.context);
        field.setId(View.generateViewId());
        // setSingleLine installs its own text transformation. Apply password masking last.
        field.setSingleLine();
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setImeOptions((last ? EditorInfo.IME_ACTION_DONE : EditorInfo.IME_ACTION_NEXT)
                | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        field.setSaveEnabled(false);
        field.setFilterTouchesWhenObscured(true);
        field.setHint(hint);
        field.setTextSize(16);
        field.setTextColor(ui.ink);
        field.setHintTextColor(ui.muted);
        field.setMinimumHeight(ui.dp(50));
        ui.styleField(field);
        return field;
    }
}
