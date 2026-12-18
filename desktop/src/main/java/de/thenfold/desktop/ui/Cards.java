package de.thenfold.desktop.ui;

import de.thenfold.core.Journal;
import de.thenfold.core.Revision;
import de.thenfold.core.ShareCard;
import de.thenfold.desktop.io.HistoryFiles;
import de.thenfold.desktop.io.Photos;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.font.LineBreakMeasurer;
import java.awt.font.TextAttribute;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.text.AttributedString;

import static de.thenfold.desktop.ui.Ui.*;

final class Cards {
    private static final int WIDTH = 900;
    private static final int MARGIN = 48;
    private static final int CONTENT = WIDTH - 2 * MARGIN;

    private Cards() { }

    static void show(Component owner, Journal journal, ShareCard card) {
        Work.run(owner, () -> render(journal, card), image -> {
            JDialog dialog = dialog(owner, "card");
            dialog.add(new JLabel(new ImageIcon(Photos.fit(image, 600, 470))));
            dialog.add(row(button("cancel", dialog::dispose), button("savePng", Artwork.SAVE, true, () -> {
                Path target = Backups.destination(dialog, "card", "png");
                if (target != null) {
                    Work.run(dialog, () -> HistoryFiles.writeNew(target, output -> {
                        if (!ImageIO.write(image, "png", output)) {
                            throw new IOException("PNG writer unavailable.");
                        }
                        return target;
                    }), saved -> dialog.dispose());
                }
            })), BorderLayout.SOUTH);
            showDialog(dialog);
        });
    }

    static BufferedImage render(Journal journal, ShareCard card) throws IOException {
        BufferedImage image = new BufferedImage(WIDTH, 2000, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setColor(SURFACE);
            g.fillRect(0, 0, WIDTH, image.getHeight());
            g.drawImage(Artwork.logo(52), MARGIN, 30, null);
            g.setFont(TITLE.deriveFont(42f));
            g.setColor(INK);
            g.drawString("Thenfold", MARGIN + 68, 70);
            int y = 110;
            for (Revision revision : card.versions()) {
                g.setColor(BORDER);
                g.drawLine(MARGIN, y, WIDTH - MARGIN, y);
                g.setFont(STRONG.deriveFont(23f));
                g.setColor(ACCENT);
                g.drawString(t("version", revision.number()) + "   ·   " + stamp(revision.recordedAt()), MARGIN, y + 49);
                y += 78;
                if (revision.hasPhoto()) {
                    BufferedImage photo = Photos.read(journal.photoPath(revision), CONTENT, 430);
                    g.drawImage(photo, (WIDTH - photo.getWidth()) / 2, y, null);
                    y += photo.getHeight() + 20;
                }
                if (Journal.hasText(revision.text())) {
                    y = caption(g, revision.text(), y);
                }
                y += 30;
            }
            return image.getSubimage(0, 0, WIDTH, y);
        } finally {
            g.dispose();
        }
    }

    private static int caption(Graphics2D g, String text, int y) {
        g.setColor(INK);
        g.setFont(BODY.deriveFont(29f));
        // Skip complete blank lines before counting lines, preserving the first line's indentation.
        text = text.replaceFirst("(?U)^\\s*\\R", "");
        int lines = 0;
        for (String paragraph : text.split("\\R", 10)) {
            AttributedString line = new AttributedString(paragraph.isEmpty() ? " " : paragraph);
            line.addAttribute(TextAttribute.FONT, g.getFont());
            LineBreakMeasurer measurer = new LineBreakMeasurer(line.getIterator(), g.getFontRenderContext());
            while (measurer.getPosition() < Math.max(1, paragraph.length())) {
                if (lines++ == 7) {
                    g.drawString("…", MARGIN, y + 30);
                    return y + 40;
                }
                measurer.nextLayout(CONTENT).draw(g, MARGIN, y + 30);
                y += 40;
            }
        }
        return y;
    }
}
