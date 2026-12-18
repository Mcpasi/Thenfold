package de.thenfold.desktop.ui;

import de.thenfold.desktop.io.DesktopData;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

import static de.thenfold.desktop.DesktopTests.check;
import static de.thenfold.desktop.ui.Ui.t;

/** Drive actual Swing controls on the event thread, using only the build's temporary home. */
public final class WindowTests {
    private static JFrame frame;

    public static void main(String[] args) throws Exception {
        // Exercise the longer German control labels. All test messages stay in English.
        Locale.setDefault(Locale.GERMAN);
        Path home = Files.createTempDirectory(Path.of(System.getProperty("user.home")), "window-tests-");
        try (DesktopData data = new DesktopData(home)) {
            frame = edt(() -> {
                Ui.install();
                return new DesktopApp(data).open();
            });
            try {
                edt(() -> {
                    frame.setSize(frame.getMinimumSize());
                    frame.validate();
                    for (String key : new String[]{"asOf", "changes"}) {
                        JButton action = button(frame, key);
                        check(action.getWidth() >= action.getPreferredSize().width, "Clipped sidebar action: " + key);
                    }
                    return null;
                });
                System.out.println("PASS: The date and comparison controls fit at the minimum window width.");
                click(frame, "new");
                write("new", "A first thought " + "with a long caption ".repeat(6));
                await(() -> contains(frame, "A first thought"));
                check(edt(() -> {
                    JList<?> entries = find(frame, JList.class, list -> list.getModel().getSize() == 1);
                    return entries.getWidth() <= entries.getParent().getWidth();
                }), "Long captions must fit inside the scrollable entry list.");
                click(frame, "edit");
                write("edit", "A second thought");
                await(() -> contains(frame, "A second thought"));
                click(frame, "compare");
                JDialog comparison = dialog("compare");
                await(() -> contains(comparison, "first") && contains(comparison, "second"));
                click(comparison, "card");
                click(dialog("card"), "cancel");
                click(comparison, "close");
                JComboBox<?> versions = edt(() -> find(frame, JComboBox.class, combo -> combo.getItemCount() == 2));
                edt(() -> { versions.setSelectedIndex(0); return null; });
                check(edt(() -> contains(frame, "A first thought") && button(frame, "edit") == null),
                        "An old version must be readable without editing it.");
                click(frame, "reflect");
                write("reflect", "A reply to the first version");
                await(() -> contains(frame, "A reply to the first version"));
                System.out.println("PASS: The window creates, edits, compares and revisits a saved version.");

                click(frame, "asOf");
                click(dialog("asOf"), "show");
                await(() -> button(frame, "now") != null);
                check(edt(() -> button(frame, "new") == null && button(frame, "edit") == null
                        && button(frame, "reflect") == null), "The as-of view exposed editing controls.");
                click(frame, "now");
                click(frame, "changes");
                JDialog period = dialog("period");
                await(() -> contains(period, "A reply to the first version"));
                click(period, "close");
                System.out.println("PASS: The window enforces read-only history and displays the period comparison.");

                click(frame, "settings");
                JDialog settings = dialog("settings");
                click(settings, "setPassword");
                JDialog password = dialog("setPassword");
                edt(() -> {
                    fillPasswords(password);
                    return null;
                });
                click(password, "setPassword");
                await(() -> button(settings, "changePassword") != null);
                click(settings, "close");
                click(frame, "lock");
                await(() -> button(frame, "unlock") != null);
                check(edt(() -> !contains(frame, "A second thought")), "The locked window still displayed the entry.");
                edt(() -> { fillPasswords(frame); return null; });
                click(frame, "unlock");
                await(() -> contains(frame, "A second thought"));
                System.out.println("PASS: Password protection hides the journal until the user unlocks it.");
            } finally {
                edt(() -> {
                    for (Window window : Window.getWindows()) {
                        window.dispose();
                    }
                    return null;
                });
            }
        }
        System.out.println("Window tests passed: 4");
    }

    private static void write(String key, String value) throws Exception {
        JDialog dialog = dialog(key);
        edt(() -> {
            find(dialog, JTextArea.class, field -> true).setText(value);
            return null;
        });
        click(dialog, "save");
        await(() -> !dialog.isShowing());
    }

    private static void fillPasswords(Container container) {
        for (Component child : container.getComponents()) {
            if (child instanceof JPasswordField) {
                ((JPasswordField) child).setText("test password");
            } else if (child instanceof Container) {
                fillPasswords((Container) child);
            }
        }
    }

    private static boolean contains(Container window, String text) {
        return find(window, ReadingPane.class, pane -> pane.getText().contains(text)) != null;
    }

    private static void click(Container owner, String key) throws Exception {
        await(() -> button(owner, key) != null);
        SwingUtilities.invokeLater(() -> button(owner, key).doClick(0));
    }

    private static JButton button(Container owner, String key) {
        return find(owner, JButton.class, button -> button.isEnabled() && (t(key).equals(button.getText())
                || t(key).equals(button.getAccessibleContext().getAccessibleName())));
    }

    private static JDialog dialog(String key) throws Exception {
        return awaitValue(() -> {
            for (Window window : Window.getWindows()) {
                if (window instanceof JDialog && window.isShowing() && t(key).equals(((JDialog) window).getTitle())) {
                    return (JDialog) window;
                }
            }
            return null;
        });
    }

    private static <T> T find(Container owner, Class<T> type, Predicate<T> match) {
        for (Component child : owner.getComponents()) {
            if (!child.isShowing()) {
                continue;
            }
            if (type.isInstance(child) && match.test(type.cast(child))) {
                return type.cast(child);
            }
            if (child instanceof Container) {
                T item = find((Container) child, type, match);
                if (item != null) {
                    return item;
                }
            }
        }
        return null;
    }

    private static <T> T edt(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        SwingUtilities.invokeLater(task);
        return task.get(20, TimeUnit.SECONDS);
    }

    private static void await(Callable<Boolean> ready) throws Exception {
        awaitValue(() -> ready.call() ? Boolean.TRUE : null);
    }

    private static <T> T awaitValue(Callable<T> get) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        do {
            T result = edt(get);
            if (result != null) {
                return result;
            }
            Thread.sleep(25);
        } while (System.nanoTime() < deadline);
        throw new AssertionError("The expected window state did not appear in time.");
    }
}
