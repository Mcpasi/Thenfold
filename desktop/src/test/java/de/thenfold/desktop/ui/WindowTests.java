package de.thenfold.desktop.ui;

import de.thenfold.core.AttachmentEdit;
import de.thenfold.core.Journal;
import de.thenfold.core.PhotoEdit;
import de.thenfold.core.TextFile;
import de.thenfold.desktop.io.DesktopData;
import de.thenfold.desktop.io.DisplaySettings;
import de.thenfold.desktop.io.DisplaySettings.Language;
import de.thenfold.desktop.io.DisplaySettings.Size;
import de.thenfold.desktop.io.HistoryFiles;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Locale;
import java.util.UUID;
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
            frame = edt(() -> new DesktopApp(data).open());
            try {
                edt(() -> {
                    frame.validate();
                    check(frame.isUndecorated() && frame.getBounds().equals(frame.getGraphicsConfiguration().getBounds()),
                            "The journal should fill the screen on startup.");
                    for (String key : new String[]{"asOf", "changes"}) {
                        JButton action = button(frame, key);
                        check(action.getWidth() >= action.getPreferredSize().width, "Clipped sidebar action: " + key);
                    }
                    return null;
                });
                System.out.println("PASS: The sidebar controls fit at the automatic size.");
                click(frame, "exitFullScreen");
                await(() -> frame.isShowing() && !frame.isUndecorated());
                check(edt(() -> frame.getWidth() < frame.getGraphicsConfiguration().getBounds().width),
                        "Leaving full screen did not restore a smaller window.");
                shortcut(frame.getRootPane(), KeyEvent.VK_F11);
                await(() -> frame.isShowing() && frame.isUndecorated());
                System.out.println("PASS: The journal starts full screen and can switch to a window and back.");
                displaySettings();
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
                edt(() -> {
                    frame.validate();
                    for (String action : new String[]{"edit", "compare", "card", "reflect"}) {
                        fits(button(frame, action), action);
                    }
                    fits(find(frame, JComboBox.class, combo -> combo.getItemCount() == 2), "version history");
                    return null;
                });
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
                JDialog asOf = dialog("asOf");
                rejectInvalidDates(asOf);
                click(asOf, "show");
                await(() -> button(frame, "now") != null);
                check(edt(() -> button(frame, "new") == null && button(frame, "edit") == null
                        && button(frame, "reflect") == null), "The as-of view exposed editing controls.");
                click(frame, "now");
                click(frame, "changes");
                JDialog period = dialog("period");
                await(() -> contains(period, "A reply to the first version"));
                click(period, "close");
                System.out.println("PASS: The window enforces read-only history and displays the period comparison.");

                edt(() -> {
                    search().setText("thought");
                    find(frame, JComboBox.class, combo -> combo.getItemCount() == 2).setSelectedIndex(0);
                    return null;
                });
                apply(Language.ENGLISH, Size.LARGE);
                check(edt(() -> contains(frame, "A first thought") && button(frame, "edit") == null
                        && search().getText().equals("thought") && button(frame, "new").getText().equals("New entry")),
                        "Changing the display lost the search, selected version or language.");
                System.out.println("PASS: Switching languages keeps the search and selected version open.");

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
                photos(data);
                importedTextFile(data);
            } finally {
                edt(() -> {
                    for (Window window : Window.getWindows()) {
                        window.dispose();
                    }
                    return null;
                });
            }
        }
        try (DesktopData reopened = new DesktopData(home)) {
            frame = edt(() -> {
                Ui.install(DisplaySettings.DEFAULTS, new Dimension(1280, 900));
                return new DesktopApp(reopened).open();
            });
            try {
                check(edt(() -> button(frame, "unlock").getText().equals("Unlock")
                        && frame.isUndecorated() && find(frame, JPasswordField.class, field -> true).getFont().getSize()
                        == Ui.fontSize(Size.LARGE, frame.getGraphicsConfiguration().getBounds().getSize())),
                        "The startup lock screen did not use the saved language and size.");
            } finally {
                edt(() -> { frame.dispose(); return null; });
            }
        }
        System.out.println("PASS: The startup lock screen uses the saved display settings.");
        System.out.println("Window tests passed: 11");
    }

    private static void rejectInvalidDates(JDialog asOf) throws Exception {
        JFormattedTextField date = edt(() -> find(asOf, JFormattedTextField.class, field -> true));
        String today = edt(date::getText);
        for (String invalid : new String[]{today + "x", "26-03-15", "2026-3-15", "2026-03-5", "2026-02-29"}) {
            rejectDate(asOf, date, invalid);
        }
        edt(() -> { date.setText(today); return null; });
        System.out.println("PASS: The as-of dialog requires a valid date in YYYY-MM-DD format.");
    }

    private static void rejectDate(JDialog asOf, JFormattedTextField date, String invalid) throws Exception {
        edt(() -> { date.setText(invalid); return null; });
        click(asOf, "show");
        JOptionPane warning = awaitValue(() -> {
            check(asOf.isShowing(), "The as-of dialog accepted an invalid date: " + invalid);
            for (Window child : asOf.getOwnedWindows()) {
                if (child.isShowing()) {
                    return find(child, JOptionPane.class, pane -> true);
                }
            }
            return null;
        });
        edt(() -> {
            check(t("invalidDate").equals(warning.getMessage()), "Expected the invalid date message.");
            warning.setValue(JOptionPane.OK_OPTION);
            return null;
        });
    }

    private static void shortcut(JComponent owner, int key) throws Exception {
        edt(() -> {
            Object binding = owner.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).get(KeyStroke.getKeyStroke(key, 0));
            owner.getActionMap().get(binding).actionPerformed(new ActionEvent(owner, ActionEvent.ACTION_PERFORMED, ""));
            return null;
        });
    }

    private static void photos(DesktopData data) throws Exception {
        Path file = data.directory.resolve("small.png");
        BufferedImage image = new BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Ui.GREEN);
        g.fillRect(0, 0, 200, 100);
        g.setColor(Ui.PAPER);
        g.fillOval(60, 10, 80, 80);
        g.setColor(Ui.ACCENT);
        g.drawString("Thenfold", 75, 53);
        g.dispose();
        ImageIO.write(image, "png", file.toFile());
        UUID entry = UUID.randomUUID();
        try (InputStream input = Files.newInputStream(file)) {
            data.journal.save(entry, 0, "A small photo", PhotoEdit.replace(input));
        }
        edt(() -> {
            find(frame, Chronicle.class, item -> true).reload(null, entry, 1);
            return null;
        });
        await(() -> contains(frame, "A small photo"));
        edt(() -> {
            frame.validate();
            JButton enlarge = button(frame, "enlarge");
            fits(enlarge, "enlarge photo");
            check(t("enlarge").equals(enlarge.getText()), "The photo button needs a visible label.");
            return null;
        });
        click(frame, "enlarge");
        JDialog dialog = dialog("enlarge");
        PhotoViewer viewer = edt(() -> find(dialog, PhotoViewer.class, item -> true));
        Rectangle fitted = edt(() -> {
            dialog.validate();
            check(dialog.isUndecorated() && dialog.getBounds().equals(frame.getGraphicsConfiguration().getBounds()),
                    "The photo viewer should fill the same screen.");
            Rectangle bounds = viewer.imageBounds();
            check(bounds.width == viewer.getWidth() && bounds.height * 2 == bounds.width && bounds.y >= 0,
                    "A small image should fill the available width without distortion or cropping.");
            return bounds;
        });
        click(dialog, "zoomIn");
        await(() -> viewer.imageBounds().width > fitted.width);
        edt(() -> {
            Rectangle before = viewer.imageBounds();
            viewer.dispatchEvent(new MouseEvent(viewer, MouseEvent.MOUSE_PRESSED, 0, 0, 50, 50, 1, false));
            viewer.dispatchEvent(new MouseEvent(viewer, MouseEvent.MOUSE_DRAGGED, 0, 0, 100, 50, 1, false));
            check(viewer.imageBounds().x == before.x + 50, "A zoomed photo should follow the drag.");
            viewer.dispatchEvent(new MouseWheelEvent(viewer, MouseEvent.MOUSE_WHEEL, 0, 0, 100, 50, 0, false,
                    MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, -1));
            check(viewer.imageBounds().width > before.width, "The mouse wheel did not zoom the photo.");
            return null;
        });
        click(dialog, "fitPhoto");
        await(() -> viewer.imageBounds().equals(fitted));
        shortcut(viewer, KeyEvent.VK_ESCAPE);
        await(() -> !dialog.isShowing());
        check(edt(() -> frame.isUndecorated() && contains(frame, "A small photo")),
                "Closing the viewer changed the window mode or selected entry.");
        SwingUtilities.invokeLater(() -> {
            ReadingPane page = find(frame, ReadingPane.class, pane -> true);
            page.paintImmediately(page.getVisibleRect());
            page.dispatchEvent(new MouseEvent(page, MouseEvent.MOUSE_CLICKED, 0, 0,
                    page.getInsets().left + 20, page.getInsets().top + 20, 1, false, MouseEvent.BUTTON1));
        });
        JDialog fromClick = dialog("enlarge");
        click(fromClick, "close");
        await(() -> !fromClick.isShowing());
        click(frame, "edit");
        JDialog editor = dialog("edit");
        click(editor, "enlarge");
        click(dialog("enlarge"), "close");
        click(editor, "cancel");
        await(() -> !editor.isShowing());
        System.out.println("PASS: Photos fill the screen and support zoom, dragging and reset.");
    }

    private static void importedTextFile(DesktopData data) throws Exception {
        Journal source = new Journal(data.directory.resolve("source"), Clock.systemUTC());
        UUID entry = UUID.randomUUID();
        String name = "März.TXT";
        String contents = "A quiet morning";
        TextFile file = TextFile.read(name, new ByteArrayInputStream(contents.getBytes(StandardCharsets.UTF_8)));
        source.save(entry, 0, "", PhotoEdit.KEEP, AttachmentEdit.replace(file));
        Path archive = data.directory.resolve("history.zip");
        HistoryFiles.writeNew(archive, source::exportHistory);
        HistoryFiles.load(data.journal, archive);

        edt(() -> {
            find(frame, Chronicle.class, item -> true).reload(null, entry, 1);
            frame.validate();
            JList<?> entries = find(frame, JList.class, list -> list.getSelectedValue() != null);
            String summary = selectedSummary(entries);
            check(name.equals(summary), "Expected the TXT filename in the sidebar, got " + summary);
            check(contains(frame, name), "The entry did not identify its TXT attachment.");
            check(!contains(frame, contents), "The desktop entry exposed the contents of the TXT file.");
            return null;
        });
        System.out.println("PASS: Imported TXT-only entries show the filename in the sidebar and the entry.");
    }

    private static <T> String selectedSummary(JList<T> list) {
        Container row = (Container) list.getCellRenderer().getListCellRendererComponent(
                list, list.getSelectedValue(), list.getSelectedIndex(), true, false);
        BorderLayout layout = (BorderLayout) row.getLayout();
        return ((JLabel) layout.getLayoutComponent(BorderLayout.CENTER)).getText();
    }

    private static JTextField search() {
        return find(frame, JTextField.class, field -> t("search").equals(field.getAccessibleContext().getAccessibleName()));
    }

    private static void fits(JComponent control, String name) {
        Rectangle visible = control.getVisibleRect();
        Dimension preferred = control.getPreferredSize();
        check(visible.width >= preferred.width && visible.height >= preferred.height,
                "Clipped control at " + Ui.settings().size + ": " + name);
    }

    private static JComboBox<?> option(JDialog settings, String key) {
        JLabel label = find(settings, JLabel.class, item -> t(key).equals(item.getText()));
        return (JComboBox<?>) label.getLabelFor();
    }

    private static void apply(Language language, Size size) throws Exception {
        click(frame, "settings");
        JDialog settings = dialog("settings");
        Container previous = edt(() -> {
            option(settings, "language").setSelectedItem(t("language." + language));
            option(settings, "scale").setSelectedItem(t("size." + size));
            fits(button(settings, "apply"), "apply");
            fits(option(settings, "language"), "language selector");
            fits(option(settings, "scale"), "size selector");
            return frame.getContentPane();
        });
        click(settings, "apply");
        await(() -> !settings.isShowing() && frame.getContentPane() != previous);
    }

    private static void displaySettings() throws Exception {
        check(edt(() -> button(frame, "new").getText().equals("Neuer Eintrag")),
                "The default language did not follow the German display.");
        apply(Language.ENGLISH, Size.COMPACT);
        int[] small = edt(() -> {
            frame.validate();
            fits(button(frame, "import"), "import history");
            fits(button(frame, "settings"), "settings");
            JButton create = button(frame, "new");
            check(create.getText().equals("New entry"), "English could not override a German device.");
            return new int[]{create.getHeight(), create.getFont().getSize(), create.getIcon().getIconWidth(),
                    search().getHeight(), find(frame, JList.class, list -> true).getFixedCellHeight()};
        });
        apply(Language.GERMAN, Size.COMPACT);
        check(edt(() -> button(frame, "new").getText().equals("Neuer Eintrag")
                && button(frame, "new").getFont().getSize() == small[1]),
                "A language-only change also changed the interface size.");
        apply(Language.DEVICE, Size.COMPACT);
        apply(Language.DEVICE, Size.EXTRA_LARGE);
        edt(() -> {
            frame.validate();
            fits(button(frame, "import"), "import history");
            fits(button(frame, "settings"), "settings");
            JButton create = button(frame, "new");
            check(create.getText().equals("Neuer Eintrag"), "Selecting the device language did not restore German.");
            check(create.getHeight() > small[0] && create.getFont().getSize() > small[1]
                    && create.getIcon().getIconWidth() > small[2] && search().getHeight() > small[3]
                    && find(frame, JList.class, list -> true).getFixedCellHeight() > small[4],
                    "The display setting must resize controls, text, icons, fields and list rows.");
            return null;
        });
        click(frame, "settings");
        JDialog settings = dialog("settings");
        edt(() -> {
            check(option(settings, "scale").getSelectedItem().equals(t("size.EXTRA_LARGE"))
                    && option(settings, "language").getSelectedItem().equals(t("language.DEVICE")),
                    "Reopening settings lost the active choices.");
            option(settings, "language").setSelectedItem("English");
            return null;
        });
        click(settings, "close");
        await(() -> !settings.isShowing());
        check(edt(() -> button(frame, "new").getText().equals("Neuer Eintrag")),
                "Closing settings applied an unsaved change.");
        System.out.println("PASS: Language and scale changes resize the journal and can be reverted.");
    }

    private static void write(String key, String value) throws Exception {
        JDialog dialog = dialog(key);
        edt(() -> {
            JTextArea editor = find(dialog, JTextArea.class, field -> true);
            check(editor.getFont().getSize() == Ui.scale(17), "The editor did not use the selected text size.");
            fits(button(dialog, "save"), "save");
            editor.setText(value);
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
