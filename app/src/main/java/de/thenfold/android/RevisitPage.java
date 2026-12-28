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
        TextView version = ui.label(ui.versionLabel(source));
        version.setTextColor(ui.accent);
        ui.add(content, version, 0);
        if (draft == null) {
            editor = null;
        } else {
            editor = ui.textEditor(draft.text, R.string.revisit_hint, value -> draft.text = value);
            editor.setMinLines(4);
            TextView label = ui.section(R.string.revisit_field, R.drawable.ic_write);
            label.setLabelFor(editor.getId());
            ui.add(content, label, 16);
            ui.add(content, editor, 8);
            draft.selection.bind(content, editor);
        }

        ui.add(content, ui.section(R.string.revisit_then, R.drawable.ic_history), 20);
        LinearLayout original = card(ui.surface);
        if (Journal.hasText(source.text())) {
            addText(original, source.text(), 0);
        }
        if (source.hasPhoto()) {
            ui.addPhoto(original, session.photoOf(source), 156, original.getChildCount() == 0 ? 0 : 10);
        }
        if (source.attachment() != null) {
            ui.add(original, TextFilePreview.button(ui, source.attachment(), () -> session.previewTextFile(source)),
                    original.getChildCount() == 0 ? 0 : 10);
        }
        ui.add(content, original, 8);

        if (draft == null) {
            ui.add(content, ui.section(R.string.revisit_responses, R.drawable.ic_reflect), 20);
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
        card.setBackground(ui.card(color, 20));
        card.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        return card;
    }

    private void addText(LinearLayout card, String value, int margin) {
        ui.add(card, ui.prose(value), margin);
    }
}
