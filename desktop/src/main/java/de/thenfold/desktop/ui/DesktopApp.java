package de.thenfold.desktop.ui;

import de.thenfold.core.AppLock;
import de.thenfold.core.MemoryRecapSchedule;
import de.thenfold.core.Revision;
import de.thenfold.desktop.io.DesktopData;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.Random;

import static de.thenfold.desktop.ui.Ui.*;

public final class DesktopApp {
    private final JFrame frame = new JFrame("Thenfold");
    private final DesktopData data;
    private final Timer reminders = new Timer(60_000, event -> checkRecap());
    private AppLock.Session access;
    private Chronicle chronicle;

    public static void main(String[] args) {
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println(t("noDisplay"));
            System.exit(1);
        }
        SwingUtilities.invokeLater(() -> {
            install();
            try {
                new DesktopApp(new DesktopData(DesktopData.location())).open();
            } catch (DesktopData.AlreadyOpenException busy) {
                message(null, t("alreadyOpen"));
            } catch (IOException | RuntimeException error) {
                message(null, t("startupFailed") + "\n" + DesktopData.location());
            }
        });
    }

    DesktopApp(DesktopData data) {
        this.data = data;
        frame.setIconImages(Arrays.asList(Artwork.logo(32), Artwork.logo(64), Artwork.logo(128)));
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        frame.setMinimumSize(new Dimension(900, 560));
        Rectangle bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        frame.setSize(Math.min(1100, bounds.width), Math.min(740, bounds.height));
        frame.setLocationRelativeTo(null);
        reminders.setInitialDelay(500);
        frame.addWindowListener(new WindowAdapter() {
            @Override public void windowClosed(WindowEvent event) {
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
        chronicle = new Chronicle(data, () -> new Settings(data, access, chronicle).open(), () -> {
            if (data.lock.isEnabled()) {
                showUnlock();
            }
        });
        frame.getRootPane().setDefaultButton(null);
        frame.setContentPane(chronicle);
        frame.revalidate();
        frame.repaint();
        chronicle.reload(null, null, 0);
        reminders.start();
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
