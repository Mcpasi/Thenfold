package de.thenfold.desktop.ui;

import de.thenfold.core.AppLock;
import de.thenfold.core.MemoryRecapSchedule;
import de.thenfold.core.Revision;
import de.thenfold.desktop.io.DesktopData;
import de.thenfold.desktop.io.DisplaySettings;

import javax.swing.*;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Random;

import static de.thenfold.desktop.ui.Ui.*;

public final class DesktopApp {
    private final JFrame frame;
    private final DesktopData data;
    private final Timer reminders = new Timer(60_000, event -> checkRecap());
    private AppLock.Session access;
    private Chronicle chronicle;
    private Rectangle windowBounds;

    public static void main(String[] args) {
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println(t("noDisplay"));
            System.exit(1);
        }
        SwingUtilities.invokeLater(() -> {
            Path directory = DesktopData.location();
            try {
                new DesktopApp(new DesktopData(directory)).open();
            } catch (IOException | RuntimeException error) {
                install(DisplaySettings.read(DesktopData.displayFile(directory)), screenSize());
                message(null, error instanceof DesktopData.AlreadyOpenException
                        ? t("alreadyOpen") : t("startupFailed") + "\n" + directory);
            }
        });
    }

    DesktopApp(DesktopData data) {
        this.data = data;
        install(DisplaySettings.read(data.display), screenSize());
        frame = new JFrame("Thenfold");
        frame.setIconImages(Arrays.asList(Artwork.logo(32), Artwork.logo(64), Artwork.logo(128)));
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        frame.setUndecorated(true);
        frame.setBounds(frame.getGraphicsConfiguration().getBounds());
        bind(frame.getRootPane(), KeyStroke.getKeyStroke(KeyEvent.VK_F11, 0), this::toggleFullScreen);
        bind(frame.getRootPane(), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), () -> {
            if (frame.isUndecorated()) {
                toggleFullScreen();
            }
        });
        windowControls();
        reminders.setInitialDelay(500);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent event) {
                // Changing native decorations recreates the window without ending the session.
                if (frame.isDisplayable()) {
                    return;
                }
                reminders.stop();
                access.close();
                try {
                    data.close();
                } catch (IOException error) {
                    Work.failure(null, error);
                }
            }
        });
    }

    private static Dimension screenSize() {
        return GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice()
                .getDefaultConfiguration().getBounds().getSize();
    }

    private void windowControls() {
        if (!frame.isUndecorated()) {
            frame.setJMenuBar(null);
            return;
        }
        JMenuBar bar = new JMenuBar();
        bar.setBackground(PAPER);
        bar.setBorder(pad(3, 8));
        bar.add(Box.createHorizontalGlue());
        JButton minimize = iconButton("minimize", Artwork.MINIMIZE, () -> frame.setState(Frame.ICONIFIED));
        JButton restore = button("exitFullScreen", Artwork.RESTORE, false, this::toggleFullScreen);
        JButton quit = iconButton("quit", Artwork.CLOSE,
                () -> frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING)));
        for (JButton action : new JButton[]{minimize, restore, quit}) {
            action.setBorder(pad(4, 10));
            bar.add(Box.createHorizontalStrut(space(6)));
            bar.add(action);
        }
        frame.setJMenuBar(bar);
    }

    private void toggleFullScreen() {
        Rectangle screen = frame.getGraphicsConfiguration().getBounds();
        boolean entering = !frame.isUndecorated();
        if (entering) {
            windowBounds = frame.getBounds();
        } else if (windowBounds == null || !screen.intersects(windowBounds)) {
            windowBounds = new Rectangle(screen);
            windowBounds.grow(-screen.width / 12, -screen.height / 12);
        }
        frame.dispose();
        frame.setExtendedState(Frame.NORMAL);
        frame.setUndecorated(entering);
        frame.setBounds(entering ? screen : windowBounds);
        windowControls();
        frame.setVisible(true);
        if (chronicle != null) {
            showJournal();
        }
    }

    JFrame open() {
        access = data.lock.openSession();
        if (access.canAccess()) {
            showJournal();
        } else {
            showUnlock();
        }
        frame.setVisible(true);
        return frame;
    }

    private void showUnlock() {
        reminders.stop();
        chronicle = null;
        access.close();
        access = data.lock.openSession();
        JPanel page = new JPanel(new GridBagLayout());
        page.setBackground(SURFACE);
        JPanel form = panel(24);
        form.add(row(new JLabel(Artwork.BOOK), label(t("unlockTitle"), TITLE, INK)), BorderLayout.NORTH);
        JPasswordField field = new JPasswordField(22);
        field.getAccessibleContext().setAccessibleName(t("password"));
        field.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(BORDER), pad(10, 12)));
        form.add(field);
        JButton unlock = button("unlock", Artwork.LOCK, true, () -> {
            char[] password = field.getPassword();
            field.setText("");
            try {
                Work.run(page, () -> access.unlock(password), result -> {
                    if (result == AppLock.Result.SUCCESS) {
                        showJournal();
                    } else {
                        message(page, t("wrongPassword"));
                        field.requestFocusInWindow();
                    }
                });
            } finally {
                Arrays.fill(password, '\0');
            }
        });
        form.add(unlock, BorderLayout.SOUTH);
        page.add(form);
        frame.setContentPane(page);
        frame.getRootPane().setDefaultButton(unlock);
        frame.revalidate();
        frame.repaint();
        SwingUtilities.invokeLater(field::requestFocusInWindow);
    }

    private void showJournal() {
        Chronicle previous = chronicle;
        boolean compact = frame.getWidth() < scale(890);
        chronicle = new Chronicle(data, compact, this::showSettings, () -> {
            if (data.lock.isEnabled()) {
                showUnlock();
            }
        });
        frame.getRootPane().setDefaultButton(null);
        // On very small displays keep every control reachable, including Settings to reduce the scale.
        chronicle.setPreferredSize(scaledSize(compact ? 634 : 880, 380));
        frame.setContentPane(scroll(chronicle));
        frame.revalidate();
        frame.repaint();
        if (previous == null) {
            chronicle.reload(null, null, 0);
        } else {
            chronicle.restore(previous);
        }
        reminders.start();
    }

    private void showSettings() {
        DisplaySettings next = new Settings(data, access, chronicle).open();
        if (next != null) {
            install(next, frame.getGraphicsConfiguration().getBounds().getSize());
            windowControls();
            showJournal();
        }
    }

    private void checkRecap() {
        if (chronicle == null || !frame.isActive()) {
            return;
        }
        try {
            MemoryRecapSchedule schedule = Work.await(chronicle, () -> {
                MemoryRecapSchedule current = MemoryRecapSchedule.read(data.recaps);
                Instant now = Instant.now();
                if (current.isDue(now)) {
                    Random random = new Random();
                    Revision chosen = data.journal.selectMemoryRecap(current.versions(), current.lastSource(), random);
                    current = current.advance(now, ZoneId.systemDefault(), random, chosen);
                    current.write(data.recaps);
                }
                return current;
            });
            if (schedule.pendingId() != null) {
                MemoryRecapSchedule.Source source = schedule.lastSource();
                if (confirm(chronicle, t("recapReady"), "openMemory")) {
                    chronicle.reload(null, source.entryId(), source.version());
                }
                Work.await(chronicle, () -> {
                    schedule.dismiss(schedule.pendingId()).write(data.recaps);
                    return null;
                });
            }
        } catch (IOException error) {
            reminders.stop();
            Work.failure(chronicle, error);
        }
    }
}
