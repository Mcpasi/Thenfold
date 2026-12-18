package de.thenfold.desktop.ui;

import de.thenfold.core.Revision;

import javax.swing.*;
import javax.swing.border.Border;
import javax.swing.plaf.ColorUIResource;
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
    static final Locale LOCALE = Locale.getDefault().getLanguage().equals("de") ? Locale.GERMAN : Locale.ENGLISH;
    static final ResourceBundle LABELS = ResourceBundle.getBundle("de.thenfold.desktop.ui.Labels", LOCALE);

    private Ui() { }

    static String t(String key, Object... args) {
        return String.format(LOCALE, LABELS.getString(key), args);
    }

    static String date(LocalDate day) {
        return DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(LOCALE).format(day);
    }

    static String stamp(Instant at) {
        return DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                .withLocale(LOCALE).withZone(ZoneId.systemDefault()).format(at);
    }

    static void install() {
        MetalLookAndFeel.setCurrentTheme(new DefaultMetalTheme() {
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
        for (String key : new String[]{"Label", "Button", "ComboBox", "TextField", "PasswordField", "List", "Spinner"}) {
            UIManager.put(key + ".font", BODY);
            UIManager.put(key + ".foreground", INK);
        }
        UIManager.put(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        UIManager.put("ScrollBar.width", 12);
        UIManager.put("ComboBox.background", SURFACE);
        UIManager.put("OptionPane.background", PAPER);
    }

    static Border pad(int vertical, int horizontal) {
        return createEmptyBorder(vertical, horizontal, vertical, horizontal);
    }

    static JLabel label(String value, Font font, Color color) {
        JLabel label = new JLabel();
        label.putClientProperty("html.disable", Boolean.TRUE);
        label.setText(value);
        label.setFont(font);
        label.setForeground(color);
        return label;
    }

    static JPanel panel(int gap) {
        JPanel panel = new JPanel(new BorderLayout(gap, gap));
        panel.setOpaque(false);
        return panel;
    }

    static JPanel row(Component... controls) {
        JPanel panel = new JPanel();
        panel.setOpaque(false);
        panel.setLayout(new BoxLayout(panel, BoxLayout.X_AXIS));
        for (Component control : controls) {
            if (panel.getComponentCount() != 0) {
                panel.add(Box.createHorizontalStrut(8));
            }
            panel.add(control);
        }
        return panel;
    }

    static JScrollPane scroll(Component component) {
        JScrollPane pane = new JScrollPane(component);
        pane.setBorder(null);
        pane.getVerticalScrollBar().setUnitIncrement(20);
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
                Color fill = primary ? ACCENT : SURFACE;
                g.setColor(state.isPressed() ? fill.darker() : hover ? (primary ? ACCENT.brighter() : PAPER) : fill);
                g.fillRoundRect(0, 0, w, h, 14, 14);
                g.setColor(primary ? ACCENT : BORDER);
                g.drawRoundRect(0, 0, w, h, 14, 14);
                if (button.hasFocus()) {
                    g.setColor(button.getForeground());
                    g.drawRoundRect(3, 3, w - 6, h - 6, 10, 10);
                }
                g.dispose();
                super.paint(graphics, component);
            }
        });
        button.setRolloverEnabled(true);
        button.setOpaque(false);
        button.setContentAreaFilled(false);
        button.setBorder(pad(10, 14));
        button.setIconTextGap(8);
        button.setForeground(primary ? Color.WHITE : ACCENT);
        button.setFont(STRONG);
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

    static JComboBox<Revision> versions(java.util.List<Revision> history, Revision selected) {
        JComboBox<Revision> combo = new JComboBox<>(history.toArray(new Revision[0]));
        combo.setRenderer((list, revision, index, active, focus) -> {
            JLabel text = label(t("version", revision.number()) + "   ·   " + stamp(revision.recordedAt()), BODY, INK);
            text.setBorder(pad(6, 7));
            text.setOpaque(true);
            text.setBackground(active ? SELECTED : SURFACE);
            return text;
        });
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

    static void showDialog(JDialog dialog) {
        dialog.pack();
        Dimension size = dialog.getSize();
        Rectangle screen = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        dialog.setSize(Math.min(size.width, screen.width), Math.min(size.height, screen.height));
        dialog.setLocationRelativeTo(dialog.getOwner());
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
