package de.thenfold.android;

import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import de.thenfold.core.Attachment;
import de.thenfold.core.TextFile;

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
    private final LinearLayout files;
    private final Button chooseFile;
    private final Button removeFile;
    private Path shownPhoto;
    private Attachment shownFile;

    EntryEditor(JournalUi ui, JournalSession session, Runnable choosePhoto, Runnable chooseTextFile) {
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
        remove = removeButton(R.string.remove_photo, session::removePhoto);
        ui.addWeighted(actions, choose, 0);
        ui.addWeighted(actions, remove, 8);
        ui.add(content, actions, 12);

        ui.add(content, ui.section(R.string.text_file, R.drawable.ic_text_file), 22);
        ui.add(content, ui.text(ui.string(R.string.text_file_hint, TextFile.MAX_BYTES / 1024), 14, ui.muted), 4);
        files = ui.column();
        ui.add(content, files, 0);
        LinearLayout fileActions = ui.pair();
        chooseFile = ui.withIcon(ui.button(R.string.choose_text_file, false, chooseTextFile), R.drawable.ic_plus);
        removeFile = removeButton(R.string.remove_text_file, session::removeTextFile);
        ui.addWeighted(fileActions, chooseFile, 0);
        ui.addWeighted(fileActions, removeFile, 8);
        ui.add(content, fileActions, 12);

        draft.selection.bind(content, text);
        refresh();
    }

    private Button removeButton(int label, Runnable action) {
        Button button = ui.button(label, false, action);
        button.setVisibility(View.GONE);
        button.setTextColor(ui.color(R.color.removed));
        button.setBackground(ui.ripple(ui.color(R.color.removed_surface), 15));
        return ui.withIcon(button, R.drawable.ic_trash);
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
        Attachment currentFile = session.draft.attachment();
        if (!Objects.equals(shownFile, currentFile)) {
            files.removeAllViews();
            if (currentFile != null) {
                ui.add(files, TextFilePreview.button(ui, currentFile, session::previewDraftFile), 10);
            }
            chooseFile.setText(currentFile == null ? R.string.choose_text_file : R.string.replace_text_file);
            ui.withIcon(chooseFile, currentFile == null ? R.drawable.ic_plus : R.drawable.ic_text_file);
            removeFile.setVisibility(currentFile == null ? View.GONE : View.VISIBLE);
            shownFile = currentFile;
        }
        ui.setActionEnabled(choose, !session.busy);
        ui.setActionEnabled(remove, !session.busy);
        ui.setActionEnabled(files.getChildAt(0), !session.busy);
        ui.setActionEnabled(chooseFile, !session.busy);
        ui.setActionEnabled(removeFile, !session.busy);
        text.setEnabled(!session.busy);
    }
}
