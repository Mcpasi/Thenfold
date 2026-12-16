package de.thenfold.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import java.util.concurrent.FutureTask;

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
            result.putString("stream", "\nOK  Thenfold starts and can display the password screen.\n");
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
        if (screen.getFocusables(View.FOCUS_FORWARD).stream().noneMatch(view -> view instanceof EditText)) {
            throw new AssertionError("The lock screen did not provide a password field.");
        }
    }
}
