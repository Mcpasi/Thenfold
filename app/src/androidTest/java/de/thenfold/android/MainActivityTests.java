package de.thenfold.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.method.PasswordTransformationMethod;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

public final class MainActivityTests extends Instrumentation {
    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        try {
            checkStartup(this);
            result.putString("stream", "\nOK  Thenfold starts and protects the app and backup password fields.\n");
            finish(Activity.RESULT_OK, result);
        } catch (Exception | AssertionError | LinkageError failure) {
            result.putString("stream", "\n" + Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    static void checkStartup(Instrumentation runner) throws Exception {
        Intent launch = new Intent(runner.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Activity activity = runner.startActivitySync(launch);
        try {
            FutureTask<Void> check = new FutureTask<>(() -> {
                ViewGroup content = activity.findViewById(android.R.id.content);
                if (activity.isFinishing() || content == null || content.getChildCount() == 0) {
                    throw new AssertionError("The main activity did not display its content.");
                }
                checkLockScreen(activity);
                checkBackupPassword(activity);
                return null;
            });
            runner.runOnMainSync(check);
            check.get();
        } finally {
            runner.runOnMainSync(activity::finish);
        }
    }

    static void checkLockScreen(Context context) {
        // Exercise the password form even on a test device without a journal password.
        View screen = PasswordForm.lockScreen(new JournalUi(context), new AppAccess(context, () -> { }));
        if (passwordFields(screen).size() != 1) {
            throw new AssertionError("The lock screen did not provide a single password field.");
        }
    }

    private static List<EditText> passwordFields(View view) {
        List<EditText> fields = view.getFocusables(View.FOCUS_FORWARD).stream()
                .filter(EditText.class::isInstance).map(EditText.class::cast).collect(Collectors.toList());
        for (EditText field : fields) {
            if (field.isSaveEnabled() || !(field.getTransformationMethod() instanceof PasswordTransformationMethod)
                    || !field.createAccessibilityNodeInfo().isPassword()) {
                throw new AssertionError("A password field could reveal or save its contents.");
            }
        }
        return fields;
    }

    private static void checkBackupPassword(Activity activity) {
        JournalUi ui = new JournalUi(activity);
        AtomicReference<char[]> submitted = new AtomicReference<>();
        String password = "Forest at dawn";
        for (boolean create : new boolean[] {true, false}) {
            AlertDialog dialog = PasswordForm.showBackupDialog(ui, create,
                    create ? R.string.backup_password_hint : R.string.history_password_required, submitted::set);
            try {
                List<EditText> fields = passwordFields(dialog.getWindow().getDecorView());
                if (fields.size() != (create ? 2 : 1)
                        || (dialog.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) == 0) {
                    throw new AssertionError("Unexpected or unprotected backup password fields.");
                }
                Button submit = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
                submit.performClick();
                if (submitted.get() != null || !dialog.isShowing()) {
                    throw new AssertionError("An empty backup password was accepted.");
                }
                fields.get(0).setText(password);
                if (create) {
                    fields.get(1).setText("Different");
                    submit.performClick();
                    if (submitted.get() != null || !dialog.isShowing()) {
                        throw new AssertionError("Mismatched backup passwords were accepted.");
                    }
                    fields.forEach(field -> field.setText(password));
                }
                submit.performClick();
                if (!Arrays.equals(submitted.get(), password.toCharArray())) {
                    throw new AssertionError("The backup form did not submit the exact password.");
                }
                if (dialog.isShowing()) {
                    throw new AssertionError("The backup form stayed open after confirmation.");
                }
                if (fields.stream().anyMatch(field -> field.length() != 0)) {
                    throw new AssertionError("The backup form retained text after submission.");
                }
            } finally {
                AppAccess.erase(submitted.getAndSet(null));
                dialog.dismiss();
            }
        }
    }
}
