package de.thenfold.android;

import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import de.thenfold.core.Journal;
import de.thenfold.core.Revisit;
import de.thenfold.core.Revision;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class RevisitPage extends ScrollView {
    private final JournalUi ui;
    private final EditText editor;

    RevisitPage(JournalUi ui, JournalSession session) {
        super(ui.context);
        this.ui = ui;
        setFillViewport(true);
        LinearLayout content = ui.contentColumn();
        addView(content, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        Revision source = session.revisitSource;
        JournalSession.RevisitDraft draft = session.revisitDraft;
        ui.add(content, ui.label(ui.versionLabel(source)), 0);
        if (draft == null) {
            editor = null;
        } else {
            editor = ui.textEditor(draft.text, R.string.revisit_hint, value -> draft.text = value);
            editor.setMinLines(4);
            TextView label = ui.label(ui.string(R.string.revisit_field));
            label.setLabelFor(editor.getId());
            ui.add(content, label, 16);
            ui.add(content, editor, 8);
            content.setFocusableInTouchMode(true);
            content.requestFocus();
        }

        ui.add(content, ui.heading(ui.string(R.string.revisit_then), 23), 20);
        LinearLayout original = card(ui.surface);
        if (Journal.hasText(source.text())) {
            addText(original, source.text(), 0);
        }
        if (source.hasPhoto()) {
            ui.addPhoto(original, session.photoOf(source), 156, original.getChildCount() == 0 ? 0 : 10);
        }
        ui.add(content, original, 8);

        if (draft == null) {
            ui.add(content, ui.heading(ui.string(R.string.revisit_responses), 23), 20);
            for (Revisit revisit : session.revisitsOf(source)) {
                LinearLayout response = card(ui.accentLight);
                ui.add(response, ui.label(ui.timestamp(revisit.recordedAt())), 0);
                addText(response, revisit.text(), 6);
                ui.add(content, response, 8);
            }
        }
    }

    void setSaving(boolean saving) {
        if (editor != null) {
            editor.setEnabled(!saving);
        }
    }

    private LinearLayout card(int color) {
        LinearLayout card = ui.column();
        card.setBackground(ui.card(color, 16));
        card.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        return card;
    }

    private void addText(LinearLayout card, String value, int margin) {
        TextView text = ui.text(value, 17, ui.ink);
        text.setTextIsSelectable(true);
        ui.add(card, text, margin);
    }
}
