package de.thenfold.desktop.ui;

import de.thenfold.core.TextDiff;

import javax.swing.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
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
        setFont(scaled(PROSE));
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

    void image(BufferedImage photo, Runnable open) {
        Rectangle bounds = new Rectangle();
        double preview = Math.max(1, Math.min((double) scale(240) / photo.getWidth(),
                (double) scale(160) / photo.getHeight()));
        SimpleAttributeSet style = new SimpleAttributeSet();
        StyleConstants.setIcon(style, new ImageIcon(photo) {
            @Override public int getIconWidth() { return (int) Math.round(photo.getWidth() * preview); }
            @Override public int getIconHeight() { return (int) Math.round(photo.getHeight() * preview); }

            @Override public void paintIcon(Component owner, Graphics g, int x, int y) {
                int width = Math.min(getIconWidth(), Math.max(1, owner.getWidth() - x - space(4)));
                int height = Math.max(1, getIconHeight() * width / getIconWidth());
                bounds.setBounds(x, y + (getIconHeight() - height) / 2, width, height);
                Graphics2D preview = (Graphics2D) g.create();
                preview.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                preview.drawImage(photo, bounds.x, bounds.y, width, height, owner);
                preview.dispose();
            }
        });
        insert(" ", style);
        MouseAdapter mouse = new MouseAdapter() {
            @Override public void mouseMoved(MouseEvent event) {
                setCursor(Cursor.getPredefinedCursor(bounds.contains(event.getPoint())
                        ? Cursor.HAND_CURSOR : Cursor.TEXT_CURSOR));
            }

            @Override public void mouseClicked(MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event) && bounds.contains(event.getPoint())) {
                    open.run();
                }
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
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
        StyleConstants.setFontSize(style, scale(font.getSize()));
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
