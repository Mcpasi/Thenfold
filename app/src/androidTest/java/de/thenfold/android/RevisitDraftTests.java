package de.thenfold.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import android.util.Log;

import java.util.UUID;

public final class RevisitDraftTests extends Instrumentation {
    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        try {
            checkDiscardPrompt(getTargetContext());
            result.putString("stream", "\nOK  Revisit asks for confirmation only when the draft has content.\n");
            finish(Activity.RESULT_OK, result);
        } catch (RuntimeException | AssertionError failure) {
            result.putString("stream", "\n" + Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    static void checkDiscardPrompt(Context context) {
        JournalSession session = new JournalSession(context);
        session.page = JournalSession.Page.REVISIT;
        session.revisitDraft = new JournalSession.RevisitDraft(UUID.randomUUID(), "I remember.\n ");
        if (!session.hasUnsavedChanges()) {
            throw new AssertionError("Revisit would discard a written reflection without asking.");
        }

        session.revisitDraft.text = "\n ";
        if (session.hasUnsavedChanges()) {
            throw new AssertionError("Revisit asked to discard just a line break and a space.");
        }
        session.revisitDraft.text = "\u200B\u00A0";
        if (session.hasUnsavedChanges()) {
            throw new AssertionError("Revisit treated invisible spacing as an unsaved reflection.");
        }
        session.revisitDraft.text = "🌱";
        if (!session.hasUnsavedChanges()) {
            throw new AssertionError("Revisit would discard an emoji without asking.");
        }
    }
}
