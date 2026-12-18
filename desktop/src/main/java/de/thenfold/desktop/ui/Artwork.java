package de.thenfold.desktop.ui;

import javax.swing.Icon;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;

/** Small, resolution-independent marks for the desktop controls. */
enum Artwork implements Icon {
    ADD, SETTINGS, CALENDAR, DIFF, PHOTO, EDIT, SEARCH, LOCK, SAVE, REPLY, BOOK, LANDSCAPE,
    ZOOM_IN, ZOOM_OUT, RESTORE, CLOSE, MINIMIZE;

    @Override public int getIconWidth() {
        return Ui.scale(this == BOOK ? 38 : this == LANDSCAPE ? 236 : 18);
    }

    @Override public int getIconHeight() {
        return this == LANDSCAPE ? Ui.scale(154) : getIconWidth();
    }

    @Override public void paintIcon(Component owner, Graphics graphics, int x, int y) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.translate(x, y);
        double scale = getIconWidth() / (this == BOOK ? 38.0 : this == LANDSCAPE ? 236.0 : 18.0);
        g.scale(scale, scale);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(owner.isEnabled() ? owner.getForeground() : Ui.MUTED);
        g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        switch (this) {
            case ADD:
                g.drawLine(2, 9, 16, 9);
                g.drawLine(9, 2, 9, 16);
                break;
            case RESTORE:
                path(g, 6, 2, 6, 6, 2, 6);
                path(g, 12, 2, 12, 6, 16, 6);
                path(g, 2, 12, 6, 12, 6, 16);
                path(g, 16, 12, 12, 12, 12, 16);
                break;
            case CLOSE:
                g.drawLine(3, 3, 15, 15);
                g.drawLine(3, 15, 15, 3);
                break;
            case MINIMIZE:
                g.drawLine(2, 12, 16, 12);
                break;
            case ZOOM_IN:
            case ZOOM_OUT:
            case SEARCH:
                g.drawOval(1, 1, 12, 12);
                g.drawLine(12, 12, 17, 17);
                if (this != SEARCH) {
                    g.drawLine(4, 7, 10, 7);
                }
                if (this == ZOOM_IN) {
                    g.drawLine(7, 4, 7, 10);
                }
                break;
            case SETTINGS:
                for (int i = 0; i < 8; i++) {
                    g.rotate(Math.PI / 4, 9, 9);
                    g.drawLine(9, 1, 9, 3);
                }
                g.drawOval(3, 3, 12, 12);
                g.drawOval(7, 7, 4, 4);
                break;
            case CALENDAR:
                g.drawRoundRect(2, 4, 14, 12, 3, 3);
                g.drawLine(2, 8, 16, 8);
                g.drawLine(6, 2, 6, 5);
                g.drawLine(12, 2, 12, 5);
                break;
            case DIFF:
                g.drawLine(1, 5, 9, 5);
                g.drawLine(5, 1, 5, 9);
                g.drawLine(9, 13, 17, 13);
                g.drawLine(3, 15, 15, 3);
                break;
            case PHOTO:
                g.drawRoundRect(1, 3, 16, 12, 3, 3);
                g.drawOval(4, 6, 2, 2);
                path(g, 2, 13, 6, 10, 8, 12, 12, 8, 16, 12);
                break;
            case EDIT:
                path(g, 2, 16, 3, 12, 13, 2, 16, 5, 6, 15, 2, 16);
                g.drawLine(11, 4, 14, 7);
                break;
            case LOCK:
                g.drawRoundRect(3, 8, 12, 8, 2, 2);
                g.drawArc(5, 1, 8, 13, 0, 180);
                break;
            case SAVE:
                path(g, 2, 11, 2, 16, 16, 16, 16, 11);
                path(g, 5, 8, 9, 12, 13, 8);
                g.drawLine(9, 2, 9, 12);
                break;
            case REPLY:
                g.drawRoundRect(2, 2, 14, 11, 5, 5);
                path(g, 5, 13, 5, 16, 9, 13);
                break;
            case BOOK:
                book(g, 38);
                break;
            case LANDSCAPE:
                landscape(g);
                break;
        }
        g.dispose();
    }

    static BufferedImage logo(int size) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        book(g, size);
        g.dispose();
        return image;
    }

    private static void book(Graphics2D g, int size) {
        g.scale(size / 48.0, size / 48.0);
        g.setColor(Ui.ACCENT);
        g.fillRoundRect(1, 1, 46, 46, 20, 20);
        g.setColor(new Color(0xD49891));
        g.fillPolygon(new int[]{24, 37, 37, 24, 11, 11}, new int[]{13, 18, 34, 30, 34, 18}, 6);
        g.setColor(new Color(0xFFF2E5));
        g.fillPolygon(new int[]{11, 24, 37, 37, 24, 11}, new int[]{14, 18, 14, 30, 35, 30}, 6);
        g.setColor(new Color(0xC48683));
        g.fillRect(23, 18, 2, 17);
    }

    private static void landscape(Graphics2D g) {
        g.setClip(new Ellipse2D.Double(26, 2, 184, 148));
        g.setColor(new Color(0xF9E8D8));
        g.fillRect(0, 0, 236, 154);
        g.setColor(new Color(0xEAAB70));
        g.fillOval(124, 24, 44, 44);
        g.setColor(new Color(0xE2B497));
        g.fillPolygon(new int[]{0, 65, 103, 134, 184, 236, 236, 0},
                new int[]{94, 51, 79, 56, 88, 55, 154, 154}, 8);
        g.setColor(new Color(0xBC7771));
        g.fillOval(-55, 70, 235, 150);
        g.setColor(new Color(0x889580));
        g.fillOval(58, 84, 265, 150);
        g.setColor(new Color(0x4C6451));
        g.fillOval(-60, 109, 266, 136);
        g.setColor(new Color(0xF6DBB6));
        Path2D path = new Path2D.Double();
        path.moveTo(143, 101);
        path.curveTo(195, 115, 93, 120, 139, 154);
        path.lineTo(115, 154);
        path.curveTo(78, 118, 188, 116, 143, 101);
        g.fill(path);
        g.setColor(new Color(0x384E42));
        for (int i = 0; i < 3; i++) {
            int x = 58 + i * 15;
            int y = i == 1 ? 44 : 66;
            g.fillOval(x, y, 14, 109 - y);
            g.fillRect(x + 6, y + 20, 2, 105 - y);
        }
        g.setColor(Ui.ACCENT);
        path(g, 94, 37, 99, 40, 104, 35);
        path(g, 104, 26, 108, 28, 111, 25);
    }

    private static void path(Graphics2D g, int... points) {
        Path2D line = new Path2D.Double();
        line.moveTo(points[0], points[1]);
        for (int i = 2; i < points.length; i += 2) {
            line.lineTo(points[i], points[i + 1]);
        }
        g.draw(line);
    }
}
