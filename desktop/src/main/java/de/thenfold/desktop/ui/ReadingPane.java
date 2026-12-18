package de.thenfold.desktop.ui;

import de.thenfold.core.TextDiff;

import javax.swing.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.List;

import static de.thenfold.desktop.ui.Ui.*;

/** Entries and comparisons are selectable plain text, including when a journal contains HTML. */
final class ReadingPane extends JTextPane {
    private static final long serialVersionUID = 1L;
    private static final Font PROSE = BODY.deriveFont(18f);

    ReadingPane() {
        setEditable(false);
        setBackground(SURFACE);
        setSelectionColor(SELECTED);
        setBorder(pad(6, 4));
        setFont(PROSE);
        ((DefaultCaret) getCaret()).setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
    }

    @Override public boolean getScrollableTracksViewportWidth() {
        return true;
    }

    void heading(String value) {
        append(value + "\n", STRONG, ACCENT, null, false);
    }

    void note(String value) {
        append(value + "\n", BODY, MUTED, null, false);
    }

    void prose(String value) {
        append(value + "\n", PROSE, INK, null, false);
    }

    void image(BufferedImage photo) {
        SimpleAttributeSet style = new SimpleAttributeSet();
        StyleConstants.setIcon(style, new ImageIcon(photo) {
            @Override public void paintIcon(Component owner, Graphics g, int x, int y) {
                int width = Math.min(getIconWidth(), Math.max(1, owner.getWidth() - x - 4));
                int height = getIconHeight() * width / getIconWidth();
                g.drawImage(photo, x, y + (getIconHeight() - height) / 2, width, height, owner);
            }
        });
        insert(" ", style);
    }

    void diff(List<TextDiff.Part> parts) {
        TextDiff.Kind last = TextDiff.Kind.UNCHANGED;
        for (TextDiff.Part part : parts) {
            if (part.kind() != TextDiff.Kind.UNCHANGED && last != TextDiff.Kind.UNCHANGED) {
                append("\u2009", PROSE, INK, null, false);
            }
            switch (part.kind()) {
                case REMOVED:
                    append(part.text(), PROSE, RED, new Color(0xF5DFDB), true);
                    break;
                case ADDED:
                    append(part.text(), PROSE, GREEN, new Color(0xE0EDD9), false);
                    break;
                case UNCHANGED:
                    append(part.text(), PROSE, INK, null, false);
                    break;
            }
            last = part.kind();
        }
        prose("");
    }

    private void append(String value, Font font, Color ink, Color background, boolean removed) {
        SimpleAttributeSet style = new SimpleAttributeSet();
        StyleConstants.setFontFamily(style, font.getFamily());
        StyleConstants.setFontSize(style, font.getSize());
        StyleConstants.setBold(style, font.isBold());
        StyleConstants.setForeground(style, ink);
        if (background != null) {
            StyleConstants.setBackground(style, background);
        }
        StyleConstants.setStrikeThrough(style, removed);
        insert(value, style);
    }

    private void insert(String value, AttributeSet style) {
        StyledDocument document = getStyledDocument();
        try {
            document.insertString(document.getLength(), value, style);
        } catch (BadLocationException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
