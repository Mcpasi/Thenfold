package de.thenfold.desktop.ui;

import de.thenfold.desktop.io.Photos;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;

import static de.thenfold.desktop.ui.Ui.*;

/** Fit the entire photo first, then zoom around the pointer without allocating enlarged copies. */
final class PhotoViewer extends JPanel {
    private static final long serialVersionUID = 1L;
    private static final double STEP = 1.5;
    private final BufferedImage photo;
    private double zoom = 1;
    private double offsetX;
    private double offsetY;

    static JButton preview(Runnable open) {
        JButton button = button("enlarge", open);
        button.setBorder(pad(4, 6));
        button.setToolTipText(t("enlarge"));
        button.getAccessibleContext().setAccessibleName(t("enlarge"));
        button.setText(null);
        button.setHorizontalTextPosition(SwingConstants.CENTER);
        button.setVerticalTextPosition(SwingConstants.BOTTOM);
        return button;
    }

    static void open(Component owner, Path source) {
        Window window = owner instanceof Window ? (Window) owner : SwingUtilities.getWindowAncestor(owner);
        Rectangle screen = window.getGraphicsConfiguration().getBounds();
        int detail = Math.max(4096, Math.max(screen.width, screen.height));
        Work.run(owner, () -> Photos.read(source, detail, detail), image -> {
            JDialog dialog = new JDialog(window, t("enlarge"), Dialog.ModalityType.APPLICATION_MODAL);
            dialog.setUndecorated(true);
            dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            PhotoViewer viewer = new PhotoViewer(image);
            Runnable closer = dialog::dispose;
            JButton smaller = iconButton("zoomOut", Artwork.ZOOM_OUT, () -> viewer.zoom(1 / STEP));
            JButton larger = iconButton("zoomIn", Artwork.ZOOM_IN, () -> viewer.zoom(STEP));
            JButton fit = button("fitPhoto", viewer::fit);
            fit.setToolTipText(t("photoHelp"));
            JPanel controls = row(smaller, larger, fit,
                    Box.createHorizontalGlue(), button("close", Artwork.CLOSE, true, closer));
            controls.setBorder(pad(6, 12));
            dialog.add(viewer);
            dialog.add(controls, BorderLayout.SOUTH);
            bind(viewer, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), closer);
            dialog.setBounds(screen);
            dialog.setVisible(true);
        });
    }

    PhotoViewer(BufferedImage photo) {
        this.photo = photo;
        setBackground(new Color(0x211B1A));
        getAccessibleContext().setAccessibleName(t("enlarge"));
        getAccessibleContext().setAccessibleDescription(t("photoHelp"));
        bind(this, KeyStroke.getKeyStroke('+'), () -> zoom(STEP));
        bind(this, KeyStroke.getKeyStroke('='), () -> zoom(STEP));
        bind(this, KeyStroke.getKeyStroke('-'), () -> zoom(1 / STEP));
        bind(this, KeyStroke.getKeyStroke('0'), this::fit);
        MouseAdapter mouse = new MouseAdapter() {
            private Point start;

            @Override public void mouseWheelMoved(MouseWheelEvent event) {
                zoomAt(Math.pow(1.2, -event.getPreciseWheelRotation()), event.getX(), event.getY());
            }

            @Override public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() == 2) {
                    if (zoom == 1) {
                        zoomAt(2, event.getX(), event.getY());
                    } else {
                        fit();
                    }
                }
            }

            @Override public void mousePressed(MouseEvent event) {
                start = event.getPoint();
            }

            @Override public void mouseDragged(MouseEvent event) {
                if (start != null) {
                    offsetX += event.getX() - start.x;
                    offsetY += event.getY() - start.y;
                    start = event.getPoint();
                    constrain();
                    repaint();
                }
            }
        };
        addMouseWheelListener(mouse);
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    private void fit() {
        zoom = 1;
        offsetX = offsetY = 0;
        setCursor(Cursor.getDefaultCursor());
        repaint();
    }

    private void zoom(double factor) {
        zoomAt(factor, getWidth() / 2, getHeight() / 2);
    }

    private void zoomAt(double factor, int x, int y) {
        double next = Math.min(32, zoom * factor);
        // Opposite wheel rotations can leave the zoom just above 1 due to rounding.
        if (next <= 1 + 1e-12) {
            fit();
            return;
        }
        double change = next / zoom;
        offsetX = offsetX * change + (x - getWidth() / 2.0) * (1 - change);
        offsetY = offsetY * change + (y - getHeight() / 2.0) * (1 - change);
        zoom = next;
        constrain();
        setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));
        repaint();
    }

    private void constrain() {
        Rectangle bounds = imageBounds();
        double limitX = Math.max(0, bounds.width - getWidth()) / 2.0;
        double limitY = Math.max(0, bounds.height - getHeight()) / 2.0;
        offsetX = Math.max(-limitX, Math.min(limitX, offsetX));
        offsetY = Math.max(-limitY, Math.min(limitY, offsetY));
    }

    Rectangle imageBounds() {
        double factor = zoom * Math.min((double) getWidth() / photo.getWidth(),
                (double) getHeight() / photo.getHeight());
        int width = Math.max(1, (int) Math.round(photo.getWidth() * factor));
        int height = Math.max(1, (int) Math.round(photo.getHeight() * factor));
        return new Rectangle((int) Math.round((getWidth() - width) / 2.0 + offsetX),
                (int) Math.round((getHeight() - height) / 2.0 + offsetY), width, height);
    }

    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Rectangle bounds = imageBounds();
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(photo, bounds.x, bounds.y, bounds.width, bounds.height, this);
        g.dispose();
    }
}
