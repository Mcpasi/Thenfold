package de.thenfold.desktop.ui;

import de.thenfold.core.Revision;
import de.thenfold.desktop.io.DisplaySettings;

import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.plaf.ColorUIResource;
import javax.swing.plaf.FontUIResource;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.metal.DefaultMetalTheme;
import javax.swing.plaf.metal.MetalLookAndFeel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;
import java.util.ResourceBundle;

import static javax.swing.BorderFactory.*;

final class Ui {
    static final Color PAPER = new Color(0xF6EFE8);
    static final Color SURFACE = new Color(0xFFFCF8);
    static final Color ACCENT = new Color(0x773E49);
    static final Color SELECTED = new Color(0xEEDCDA);
    static final Color BORDER = new Color(0xE0D1C9);
    static final Color MUTED = new Color(0x725F5A);
    static final Color INK = new Color(0x322322);
    static final Color GREEN = new Color(0x285239);
    static final Color RED = new Color(0x802F35);
    static final Font BODY = new Font(Font.SANS_SERIF, Font.PLAIN, 14);
    static final Font STRONG = BODY.deriveFont(Font.BOLD);
    static final Font TITLE = new Font(Font.SERIF, Font.BOLD, 28);
    private static DisplaySettings settings = DisplaySettings.DEFAULTS;
    private static int bodySize = BODY.getSize();
    private static Locale locale = settings.language.locale();
    private static ResourceBundle labels = loadLabels();

    private Ui() { }

    static DisplaySettings settings() {
        return settings;
    }

    static Locale locale() {
        return locale;
    }

    private static ResourceBundle loadLabels() {
        // English is the root bundle. Never fall back to the JVM's German bundle for explicit English.
        return ResourceBundle.getBundle("de.thenfold.desktop.ui.Labels", locale,
                ResourceBundle.Control.getNoFallbackControl(ResourceBundle.Control.FORMAT_PROPERTIES));
    }

    static String t(String key, Object... args) {
        return String.format(locale, labels.getString(key), args);
    }

    static String date(LocalDate day) {
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(day);
    }

    static String stamp(Instant at) {
        return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                .withLocale(locale).withZone(ZoneId.systemDefault()).format(at);
    }

    // Swing reports the display in logical coordinates, already accounting for OS HiDPI scaling.
    // Use the tighter dimension so wide screens still have room for the journal vertically.
    static int fontSize(DisplaySettings.Size size, Dimension screen) {
        switch (size) {
            case COMPACT:     return fitText(screen, 80, 46);
            case AUTOMATIC:   return fitText(screen, 68, 38);
            case LARGE:       return fitText(screen, 56, 34);
            case EXTRA_LARGE: return fitText(screen, 46, 30);
            default: throw new AssertionError(size);
        }
    }

    private static int fitText(Dimension screen, int columns, int rows) {
        return Math.max(16, Math.round(Math.min((float) screen.width / columns, (float) screen.height / rows)));
    }

    static int scale(int units) {
        return Math.round((float) units * bodySize / BODY.getSize());
    }

    // Keep more space for content as text grows.
    static int space(int units) {
        return Math.round(units * (bodySize + 8) / 24f);
    }

    static Dimension scaledSize(int width, int height) {
        return new Dimension(scale(width), scale(height));
    }

    static Font scaled(Font font) {
        return font.deriveFont((float) scale(font.getSize()));
    }

    static void install(DisplaySettings display, Dimension screen) {
        settings = display;
        bodySize = fontSize(display.size, screen);
        locale = display.language.locale();
        labels = loadLabels();
        // Swing's built-in English strings also live in its root bundle. Request it directly
        // so file choosers cannot silently use the JVM's default language instead.
        Locale swingLocale = labels.getLocale();
        JComponent.setDefaultLocale(swingLocale);
        FontUIResource font = new FontUIResource(scaled(BODY));
        MetalLookAndFeel.setCurrentTheme(new DefaultMetalTheme() {
            @Override public FontUIResource getControlTextFont() { return font; }
            @Override public FontUIResource getSystemTextFont() { return font; }
            @Override public FontUIResource getUserTextFont() { return font; }
            @Override public FontUIResource getMenuTextFont() { return font; }
            @Override public FontUIResource getWindowTitleFont() { return font; }
            @Override public FontUIResource getSubTextFont() { return font; }
            @Override protected ColorUIResource getPrimary1() { return new ColorUIResource(ACCENT); }
            @Override protected ColorUIResource getPrimary2() { return new ColorUIResource(BORDER); }
            @Override protected ColorUIResource getPrimary3() { return new ColorUIResource(SELECTED); }
            @Override protected ColorUIResource getSecondary1() { return new ColorUIResource(MUTED); }
            @Override protected ColorUIResource getSecondary2() { return new ColorUIResource(BORDER); }
            @Override protected ColorUIResource getSecondary3() { return new ColorUIResource(PAPER); }
        });
        try {
            UIManager.setLookAndFeel(new MetalLookAndFeel());
        } catch (UnsupportedLookAndFeelException unavailable) {
            // Keep the installed Swing look and feel.
        }
        UIManager.getDefaults().setDefaultLocale(swingLocale);
        UIManager.getLookAndFeelDefaults().setDefaultLocale(swingLocale);
        for (String key : new String[]{"Label", "Button", "ComboBox", "TextField", "PasswordField", "List", "Spinner"}) {
            UIManager.put(key + ".font", font);
            UIManager.put(key + ".foreground", INK);
        }
        UIManager.put(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        UIManager.put("ScrollBar.width", scale(14));
        UIManager.put("ComboBox.background", SURFACE);
        UIManager.put("OptionPane.background", PAPER);
    }

    static Border pad(int vertical, int horizontal) {
        return createEmptyBorder(space(vertical), space(horizontal), space(vertical), space(horizontal));
    }

    static JLabel label(String value, Font font, Color color) {
        JLabel label = new JLabel();
        label.putClientProperty("html.disable", Boolean.TRUE);
        label.setText(value);
        label.setFont(scaled(font));
        label.setForeground(color);
        return label;
    }

    static JPanel panel(int gap) {
        JPanel panel = new JPanel(new BorderLayout(space(gap), space(gap)));
        panel.setOpaque(false);
        return panel;
    }

    static JPanel row(Component... controls) {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new BoxLayout(panel, BoxLayout.X_AXIS));
        for (Component control : controls) {
            if (panel.getComponentCount() != 0) {
                panel.add(Box.createHorizontalStrut(space(8)));
            }
            panel.add(control);
        }
        return panel;
    }

    static JScrollPane scroll(Component component) {
        JScrollPane pane = new JScrollPane(component);
        pane.setBorder(null);
        pane.getVerticalScrollBar().setUnitIncrement(scale(20));
        pane.setOpaque(false);
        pane.getViewport().setOpaque(false);
        return pane;
    }

    static JButton button(String key, Runnable action) {
        return button(key, null, false, action);
    }

    static JButton button(String key, Artwork icon, boolean primary, Runnable action) {
        JButton button = new JButton(t(key), icon);
        button.setUI(new BasicButtonUI() {
            @Override public void paint(Graphics graphics, JComponent component) {
                Graphics2D g = (Graphics2D) graphics.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                ButtonModel state = button.getModel();
                int w = button.getWidth() - 1;
                int h = button.getHeight() - 1;
                boolean hover = state.isRollover() && state.isEnabled();
                Color fill = !state.isEnabled() ? BORDER : primary ? ACCENT : SURFACE;
                g.setColor(state.isPressed() ? fill.darker() : hover ? (primary ? ACCENT.brighter() : PAPER) : fill);
                int arc = scale(14);
                g.fillRoundRect(0, 0, w, h, arc, arc);
                g.setColor(primary && state.isEnabled() ? ACCENT : BORDER);
                g.drawRoundRect(0, 0, w, h, arc, arc);
                if (button.hasFocus()) {
                    g.setColor(button.getForeground());
                    int inset = scale(3);
                    g.drawRoundRect(inset, inset, w - 2 * inset, h - 2 * inset, scale(10), scale(10));
                }
                g.dispose();
                super.paint(graphics, component);
            }
        });
        button.setRolloverEnabled(true);
        button.setOpaque(false);
        button.setContentAreaFilled(false);
        button.setBorder(pad(10, 14));
        button.setIconTextGap(scale(8));
        button.setForeground(primary ? Color.WHITE : ACCENT);
        button.setFont(scaled(STRONG));
        button.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        button.addActionListener(event -> action.run());
        return button;
    }

    static JButton iconButton(String key, Artwork icon, Runnable action) {
        JButton button = button(key, icon, false, action);
        button.getAccessibleContext().setAccessibleName(t(key));
        button.setText(null);
        button.setToolTipText(t(key));
        button.setBorder(pad(10, 10));
        return button;
    }

    static JLabel choice(String value, boolean active) {
        JLabel item = label(value, BODY, INK);
        item.setBorder(pad(7, 8));
        item.setOpaque(true);
        item.setBackground(active ? SELECTED : SURFACE);
        return item;
    }

    static JComboBox<Revision> versions(java.util.List<Revision> history, Revision selected) {
        JComboBox<Revision> combo = new JComboBox<>(history.toArray(new Revision[0]));
        combo.setRenderer((list, revision, index, active, focus) ->
                choice(t("version", revision.number()) + " · " + stamp(revision.recordedAt()), active));
        combo.setSelectedItem(selected);
        combo.getAccessibleContext().setAccessibleName(t("history"));
        return combo;
    }

    static void bind(JComponent component, KeyStroke key, Runnable action) {
        component.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(key, key);
        component.getActionMap().put(key, new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) {
                action.run();
            }
        });
    }

    static KeyStroke shortcut(int key) {
        return KeyStroke.getKeyStroke(key, Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx());
    }

    static JDialog dialog(Component parent, String title) {
        Window owner = parent instanceof Window ? (Window) parent : SwingUtilities.getWindowAncestor(parent);
        JDialog dialog = new JDialog(owner, t(title), Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel body = panel(18);
        body.setOpaque(true);
        body.setBackground(SURFACE);
        body.setBorder(pad(22, 24));
        dialog.setContentPane(body);
        bind(body, KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                () -> dialog.dispatchEvent(new WindowEvent(dialog, WindowEvent.WINDOW_CLOSING)));
        return dialog;
    }

    static void fitDialog(JDialog dialog) {
        dialog.pack();
        Dimension size = dialog.getSize();
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        dialog.setSize(Math.min(size.width, screen.width), Math.min(size.height, screen.height));
        dialog.setLocationRelativeTo(dialog.getOwner());
    }

    static void showDialog(JDialog dialog) {
        fitDialog(dialog);
        dialog.setVisible(true);
    }

    static boolean confirm(Component owner, String message, String action) {
        String[] options = {t(action), t("cancel")};
        return JOptionPane.showOptionDialog(owner, message, "Thenfold", JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.QUESTION_MESSAGE, null, options, options[1]) == 0;
    }

    static void message(Component owner, String text) {
        JOptionPane.showMessageDialog(owner, text, "Thenfold", JOptionPane.PLAIN_MESSAGE);
    }
}
