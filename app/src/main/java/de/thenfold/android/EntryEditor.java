package de.thenfold.android;

import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.nio.file.Path;
import java.util.Objects;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

final class EntryEditor extends ScrollView {
    private final JournalUi ui;
    private final JournalSession session;
    private final LinearLayout images;
    private final EditText text;
    private final Button choose;
    private final Button remove;
    private Path shownPhoto;

    EntryEditor(JournalUi ui, JournalSession session, Runnable choosePhoto) {
        super(ui.context);
        this.ui = ui;
        this.session = session;
        setFillViewport(true);
        LinearLayout content = ui.contentColumn();
        addView(content, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        JournalSession.Draft draft = session.draft;
        text = new EditText(ui.context);
        text.setId(View.generateViewId());
        text.setText(draft.text);
        text.setTextColor(ui.ink);
        text.setTextSize(17);
        text.setHint(R.string.thought_hint);
        text.setHintTextColor(ui.muted);
        text.setHighlightColor(ui.accentLight);
        text.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        text.setGravity(Gravity.TOP | Gravity.START);
        text.setMinLines(5);
        text.setBackgroundTintList(null);
        text.setBackground(ui.card(ui.surface, 16));
        text.setPadding(ui.dp(14), ui.dp(12), ui.dp(14), ui.dp(12));
        text.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence value, int start, int count, int after) { }

            @Override
            public void onTextChanged(CharSequence value, int start, int before, int count) {
                draft.text = value.toString();
            }

            @Override
            public void afterTextChanged(Editable value) { }
        });
        TextView fieldLabel = ui.label(ui.string(R.string.thought_or_caption));
        fieldLabel.setLabelFor(text.getId());
        ui.add(content, fieldLabel, 0);
        ui.add(content, text, 8);

        ui.add(content, ui.heading(ui.string(R.string.photo), 23), 22);
        images = ui.column();
        ui.add(content, images, 0);
        LinearLayout actions = ui.row();
        choose = ui.button(R.string.choose_photo, false, choosePhoto);
        remove = ui.button(R.string.remove_photo, false, session::removePhoto);
        ui.addCompact(actions, choose, 0);
        ui.addCompact(actions, remove, 8);
        ui.add(content, actions, 8);

        content.setFocusableInTouchMode(true);
        content.requestFocus();
        refresh();
    }

    void refresh() {
        Path currentPhoto = session.draftPhoto();
        if (!Objects.equals(shownPhoto, currentPhoto)) {
            images.removeAllViews();
            if (currentPhoto != null) {
                ui.addPhoto(images, currentPhoto, 190, 8);
            }
            shownPhoto = currentPhoto;
        }
        choose.setText(currentPhoto == null ? R.string.choose_photo : R.string.replace_photo);
        remove.setVisibility(currentPhoto == null ? View.GONE : View.VISIBLE);
        choose.setEnabled(!session.busy);
        remove.setEnabled(!session.busy);
        text.setEnabled(!session.busy);
    }
}
