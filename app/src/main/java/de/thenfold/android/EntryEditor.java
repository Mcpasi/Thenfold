package de.thenfold.android;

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
        text = ui.textEditor(draft.text, R.string.thought_hint, value -> draft.text = value);
        text.setMinLines(getResources().getConfiguration().screenHeightDp < 540 ? 4 : 7);
        TextView fieldLabel = ui.section(R.string.thought_or_caption, R.drawable.ic_write);
        fieldLabel.setLabelFor(text.getId());
        ui.add(content, fieldLabel, 0);
        ui.add(content, text, 12);

        ui.add(content, ui.section(R.string.photo, R.drawable.ic_photo), 22);
        images = ui.column();
        ui.add(content, images, 0);
        LinearLayout actions = ui.pair();
        choose = ui.withIcon(ui.button(R.string.choose_photo, false, choosePhoto), R.drawable.ic_plus);
        remove = ui.button(R.string.remove_photo, false, session::removePhoto);
        remove.setVisibility(View.GONE);
        remove.setTextColor(ui.color(R.color.removed));
        remove.setBackground(ui.ripple(ui.color(R.color.removed_surface), 15));
        ui.withIcon(remove, R.drawable.ic_trash);
        ui.addWeighted(actions, choose, 0);
        ui.addWeighted(actions, remove, 8);
        ui.add(content, actions, 12);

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
            choose.setText(currentPhoto == null ? R.string.choose_photo : R.string.replace_photo);
            ui.withIcon(choose, currentPhoto == null ? R.drawable.ic_plus : R.drawable.ic_photo);
            remove.setVisibility(currentPhoto == null ? View.GONE : View.VISIBLE);
            shownPhoto = currentPhoto;
        }
        ui.setActionEnabled(choose, !session.busy);
        ui.setActionEnabled(remove, !session.busy);
        text.setEnabled(!session.busy);
    }
}
