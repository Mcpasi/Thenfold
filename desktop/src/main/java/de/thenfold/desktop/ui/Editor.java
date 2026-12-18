package de.thenfold.desktop.ui;

import de.thenfold.core.Journal;
import de.thenfold.core.Revision;
import de.thenfold.desktop.io.DesktopData;
import de.thenfold.desktop.io.EntryDraft;
import de.thenfold.desktop.io.Photos;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

import static de.thenfold.desktop.ui.Ui.*;
import static javax.swing.BorderFactory.*;

final class Editor {
    private final JDialog dialog;
    private final JTextArea text = new JTextArea(8, 36);
    private final JPanel content = panel(14);
    private final JPanel actions = panel(12);
    private JButton removePhoto;

    private Editor(Component owner, String title, String prompt) {
        dialog = dialog(owner, title);
        text.setLineWrap(true);
        text.setWrapStyleWord(true);
        text.setFont(scaled(BODY.deriveFont(17f)));
        text.setForeground(INK);
        text.setBorder(pad(13, 14));
        text.getAccessibleContext().setAccessibleName(prompt);
        JLabel label = label(prompt, STRONG, INK);
        label.setLabelFor(text);
        dialog.add(label, BorderLayout.NORTH);
        JScrollPane input = scroll(text);
        input.setBorder(createLineBorder(BORDER));
        content.add(input);
        dialog.add(content);
        dialog.add(actions, BorderLayout.SOUTH);
    }

    private void open(BooleanSupplier dirty, Runnable save) {
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        Runnable cancel = () -> {
            if (!dirty.getAsBoolean() || confirm(dialog, t("discardQuestion"), "discard")) {
                dialog.dispose();
            }
        };
        dialog.addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent event) {
                cancel.run();
            }
        });
        actions.add(row(button("cancel", cancel), button("save", null, true, save)), BorderLayout.EAST);
        bind(content, shortcut(KeyEvent.VK_S), save);
        SwingUtilities.invokeLater(text::requestFocusInWindow);
        showDialog(dialog);
    }

    static void entry(Chronicle owner, DesktopData data, Revision base, Consumer<Revision> saved) {
        Editor editor = new Editor(owner, base == null ? "new" : "edit", t("thought"));
        try (EntryDraft draft = new EntryDraft(data, base)) {
            if (base != null) {
                editor.text.setText(base.text());
                editor.text.setCaretPosition(editor.text.getDocument().getLength());
            }
            editor.attachPhoto(draft);
            editor.open(() -> draft.changed(editor.text.getText()), () -> {
                String text = editor.text.getText();
                if (draft.photo() == null && !Journal.hasText(text)) {
                    message(editor.dialog, t("emptyEntry"));
                    return;
                }
                Work.run(editor.dialog, () -> draft.save(text), revision -> {
                    editor.dialog.dispose();
                    saved.accept(revision);
                });
            });
        } catch (IOException error) {
            Work.failure(owner, error);
        }
    }

    private void attachPhoto(EntryDraft draft) {
        JButton preview = PhotoViewer.preview(() -> PhotoViewer.open(dialog, draft.photo()));
        content.add(preview, BorderLayout.SOUTH);
        removePhoto = button("remove", () -> {
            try {
                draft.remove();
                preview.setIcon(null);
                preview.setText("");
                preview.setVisible(false);
                removePhoto.setVisible(false);
                fitDialog(dialog);
            } catch (IOException error) {
                Work.failure(dialog, error);
            }
        });
        JButton choose = button("photo", Artwork.PHOTO, false, () -> {
            JFileChooser picker = new JFileChooser();
            picker.setFileFilter(new FileNameExtensionFilter(t("images"), "jpg", "jpeg", "png", "gif", "bmp"));
            if (picker.showOpenDialog(dialog) == JFileChooser.APPROVE_OPTION) {
                Path file = picker.getSelectedFile().toPath();
                try {
                    BufferedImage image = Work.await(dialog, () -> draft.choose(file));
                    preview.setIcon(new ImageIcon(image));
                    preview.setText("");
                    preview.setEnabled(true);
                    preview.setVisible(true);
                    removePhoto.setVisible(true);
                    fitDialog(dialog);
                } catch (IOException error) {
                    message(dialog, t("invalidPhoto"));
                }
            }
        });
        actions.add(row(choose, removePhoto), BorderLayout.WEST);
        removePhoto.setVisible(draft.photo() != null);
        preview.setVisible(draft.photo() != null);
        if (draft.photo() != null) {
            try {
                preview.setIcon(new ImageIcon(Work.await(dialog, () -> Photos.read(draft.photo(), 560, 180))));
            } catch (IOException error) {
                preview.setText(t("unavailablePhoto"));
                preview.setEnabled(false);
            }
        }
    }

    static void reflection(Chronicle owner, DesktopData data, Revision source) {
        Editor editor = new Editor(owner, "reflect", t("reflectionPrompt", source.number()));
        UUID id = UUID.randomUUID();
        editor.open(() -> !editor.text.getText().isEmpty(), () -> {
            String text = editor.text.getText();
            if (!Journal.hasRevisitText(text)) {
                message(editor.dialog, t("emptyReflection"));
                return;
            }
            Work.run(editor.dialog, () -> data.journal.saveRevisit(source.entryId(), source.number(), id, text),
                    reply -> {
                        editor.dialog.dispose();
                        owner.reload(null, reply.entryId(), reply.revisionNumber());
                    });
        });
    }
}
