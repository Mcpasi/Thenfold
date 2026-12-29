package de.thenfold.desktop.ui;

import de.thenfold.core.Journal;
import de.thenfold.core.Revision;
import de.thenfold.desktop.io.DesktopData;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static de.thenfold.desktop.ui.Ui.*;
import static javax.swing.BorderFactory.*;

final class Chronicle extends JPanel {
    private static final long serialVersionUID = 1L;
    private final transient DesktopData data;
    private final boolean compact;
    private final JList<Revision> list = new JList<>() {
        @Override public boolean getScrollableTracksViewportWidth() {
            return true;
        }
    };
    private final JTextField search = new JTextField() {
        @Override protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (!hasFocus() && getDocument().getLength() == 0) {
                g.setColor(MUTED);
                g.drawString(t("search"), 0, getBaseline(getWidth(), getHeight()));
            }
        }
    };
    private final JLabel count = label("", STRONG, MUTED);
    private final JPanel sidebar = panel(18);
    private final JPanel detail = panel(14);
    private final JPanel navigation = panel(10);
    private final JButton create = button("new", Artwork.ADD, true, () -> edit(null));
    private final JButton preferences;
    private transient List<Revision> entries = List.of();
    private EntryView view;
    private LocalDate asOf;
    private boolean updating;

    Chronicle(DesktopData data, boolean compact, Runnable settings, Runnable lockNow) {
        super(new BorderLayout());
        this.data = data;
        this.compact = compact;
        setBackground(SURFACE);
        sidebar.setOpaque(true);
        sidebar.setBackground(PAPER);
        sidebar.setPreferredSize(scaledSize(324, 0));
        sidebar.setBorder(createCompoundBorder(createMatteBorder(0, 0, 0, 1, BORDER), pad(22, 18)));
        JButton lock = iconButton("lock", Artwork.LOCK, lockNow);
        lock.setVisible(data.lock.isEnabled());
        preferences = iconButton("settings", Artwork.SETTINGS, () -> {
            settings.run();
            lock.setVisible(data.lock.isEnabled());
        });
        JPanel top = panel(22);
        JPanel brand = panel(8);
        brand.add(new JLabel(Artwork.BOOK), BorderLayout.WEST);
        brand.add(label("Thenfold", TITLE, INK));
        brand.add(row(lock, preferences), BorderLayout.EAST);
        top.add(brand, BorderLayout.NORTH);
        top.add(create);
        top.add(searchBox(), BorderLayout.SOUTH);
        sidebar.add(top, BorderLayout.NORTH);

        list.setBackground(PAPER);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        EntryCell cell = new EntryCell();
        list.setCellRenderer(cell);
        list.setFixedCellHeight(cell.rowHeight());
        list.getAccessibleContext().setAccessibleName(t("chronicle"));
        list.addListSelectionListener(event -> {
            if (!updating && !event.getValueIsAdjusting()) {
                select(0);
            }
        });
        JPanel contents = panel(10);
        contents.add(row(label(t("chronicle"), STRONG, INK), Box.createHorizontalGlue(), count), BorderLayout.NORTH);
        JScrollPane items = scroll(list);
        items.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        contents.add(items);
        sidebar.add(contents);
        sidebar.add(navigation, BorderLayout.SOUTH);
        add(sidebar, BorderLayout.WEST);
        detail.setBorder(compact ? pad(18, 14) : pad(24, 22));
        add(detail);

        bind(this, shortcut(KeyEvent.VK_N), () -> create.doClick(0));
        bind(this, shortcut(KeyEvent.VK_F), () -> {
            search.requestFocusInWindow();
            search.selectAll();
        });
        bind(this, shortcut(KeyEvent.VK_L), lockNow);
    }

    private JPanel searchBox() {
        search.setFont(scaled(BODY));
        search.setBorder(null);
        search.setBackground(SURFACE);
        search.setCaretColor(ACCENT);
        search.getAccessibleContext().setAccessibleName(t("search"));
        search.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent event) { filter(); }
            @Override public void removeUpdate(DocumentEvent event) { filter(); }
            @Override public void changedUpdate(DocumentEvent event) { filter(); }
            private void filter() {
                if (!updating) {
                    showEntries(null, 0);
                }
            }
        });
        search.addActionListener(event -> list.requestFocusInWindow());
        JPanel box = panel(9);
        box.setOpaque(true);
        box.setBackground(SURFACE);
        box.setBorder(createCompoundBorder(createLineBorder(BORDER), pad(9, 10)));
        JLabel icon = new JLabel(Artwork.SEARCH);
        icon.setForeground(MUTED);
        box.add(icon, BorderLayout.WEST);
        box.add(search);
        return box;
    }

    void reload(LocalDate day, UUID entry, int version) {
        Work.run(this, () -> data.journal.latestEntries(day, ZoneId.systemDefault()),
                revisions -> display(revisions, day, "", entry, version));
    }

    void restore(Chronicle previous) {
        Revision selected = previous.list.getSelectedValue();
        display(previous.entries, previous.asOf, previous.search.getText(),
                selected == null ? null : selected.entryId(), previous.view == null ? 0 : previous.view.version());
    }

    private void display(List<Revision> revisions, LocalDate day, String filter, UUID entry, int version) {
        entries = revisions;
        asOf = day;
        updating = true;
        search.setText(filter);
        updating = false;
        create.setVisible(day == null);
        create.setEnabled(day == null);
        preferences.setVisible(day == null);
        navigation.removeAll();
        if (day == null) {
            JButton date = button("asOf", Artwork.CALENDAR, false, () -> Comparisons.asOf(this));
            JButton changes = button("changes", Artwork.DIFF, false, () -> Comparisons.period(this, data.journal));
            date.setBorder(pad(10, 7));
            changes.setBorder(pad(10, 7));
            navigation.add(date);
            navigation.add(changes, BorderLayout.EAST);
            Insets insets = sidebar.getInsets();
            int width = navigation.getPreferredSize().width + insets.left + insets.right;
            sidebar.setPreferredSize(new Dimension(Math.max(scale(324), width), 0));
        } else {
            navigation.add(label(t("asOfDate", date(day)), STRONG, ACCENT), BorderLayout.NORTH);
            navigation.add(button("now", null, true, () -> reload(null, null, 0)));
        }
        showEntries(entry, version);
    }

    private void showEntries(UUID entry, int version) {
        Revision previous = list.getSelectedValue();
        String query = search.getText().strip().toLowerCase(locale());
        DefaultListModel<Revision> results = new DefaultListModel<>();
        int index = 0;
        for (Revision revision : entries) {
            if (query.isEmpty() || revision.text().toLowerCase(locale()).contains(query)) {
                if (revision.entryId().equals(entry)) {
                    index = results.size();
                }
                results.addElement(revision);
            }
        }
        count.setText(Integer.toString(results.size()));
        updating = true;
        list.setModel(results);
        if (!results.isEmpty()) {
            list.setSelectedIndex(index);
            list.ensureIndexIsVisible(index);
        }
        updating = false;
        if (previous == null || previous != list.getSelectedValue()) {
            select(version);
        }
    }

    private void select(int version) {
        detail.removeAll();
        Revision current = list.getSelectedValue();
        if (current == null) {
            view = null;
            detail.add(empty());
        } else {
            view = new EntryView(this, data, current, version, asOf, compact);
            detail.add(view);
        }
        revalidate();
        repaint();
    }

    private JPanel empty() {
        boolean filtered = !entries.isEmpty();
        JPanel center = new JPanel(new GridBagLayout());
        center.setOpaque(false);
        JPanel content = panel(compact ? 14 : 22);
        content.add(new JLabel(Artwork.LANDSCAPE), BorderLayout.NORTH);
        JPanel copy = panel(10);
        String title = t(filtered ? "noMatches" : asOf == null ? "emptyTitle" : "noEntries");
        copy.add(centered(title, compact ? TITLE.deriveFont(22f) : TITLE, INK), BorderLayout.NORTH);
        if (!filtered && asOf == null) {
            copy.add(centered(t("emptyText"), BODY.deriveFont(16f), MUTED));
            JButton start = button("new", Artwork.ADD, true, () -> edit(null));
            JButton load = button("import", () -> Backups.load(this, data.journal, () -> reload(null, null, 0)));
            if (compact) {
                JPanel actions = panel(8);
                actions.add(start, BorderLayout.NORTH);
                actions.add(load);
                content.add(actions, BorderLayout.SOUTH);
            } else {
                content.add(row(Box.createHorizontalGlue(), start, load, Box.createHorizontalGlue()), BorderLayout.SOUTH);
            }
        }
        content.add(copy);
        center.add(content);
        return center;
    }

    private JComponent centered(String text, Font font, Color color) {
        if (!compact) {
            JLabel line = label(text, font, color);
            line.setHorizontalAlignment(SwingConstants.CENTER);
            return line;
        }
        JTextPane lines = new JTextPane();
        lines.setEditable(false);
        lines.setFocusable(false);
        lines.setOpaque(false);
        lines.setBorder(null);
        lines.setForeground(color);
        lines.setFont(scaled(font));
        lines.setText(text);
        SimpleAttributeSet center = new SimpleAttributeSet();
        StyleConstants.setAlignment(center, StyleConstants.ALIGN_CENTER);
        lines.setParagraphAttributes(center, false);
        int width = scale(248);
        lines.setSize(width, Short.MAX_VALUE);
        lines.setPreferredSize(new Dimension(width, lines.getPreferredSize().height));
        return lines;
    }

    void edit(Revision base) {
        if (asOf == null) {
            Editor.entry(this, data, base, saved -> reload(null, saved.entryId(), saved.number()));
        }
    }

    private static final class EntryCell extends JPanel implements ListCellRenderer<Revision> {
        private static final long serialVersionUID = 1L;
        private final JLabel date = label("", BODY.deriveFont(13f), MUTED);
        private final JLabel summary = label("", STRONG, INK);
        private final JLabel photo = new JLabel(Artwork.PHOTO);

        EntryCell() {
            super(new BorderLayout(space(8), space(4)));
            photo.setForeground(ACCENT);
            add(date, BorderLayout.NORTH);
            add(summary);
            add(photo, BorderLayout.EAST);
        }

        int rowHeight() {
            return date.getFontMetrics(date.getFont()).getHeight()
                    + Math.max(summary.getFontMetrics(summary.getFont()).getHeight(), Artwork.PHOTO.getIconHeight())
                    + space(13) + space(12) + space(4) + 1;
        }

        @Override public Component getListCellRendererComponent(JList<? extends Revision> owner, Revision revision,
                                                                 int index, boolean selected, boolean focus) {
            setBackground(selected ? SELECTED : PAPER);
            setBorder(createCompoundBorder(createMatteBorder(0, selected ? space(3) : 0, 1, 0, selected ? ACCENT : BORDER),
                    createEmptyBorder(space(13), space(selected ? 9 : 12), space(12), space(12))));
            date.setText(stamp(revision.recordedAt()) + "   ·   v" + revision.number());
            String text = revision.text().strip();
            if (Journal.hasText(text)) {
                summary.setText(text.substring(0, Math.min(120, text.length())).replace('\n', ' ').replace('\r', ' '));
            } else {
                summary.setText(revision.attachment() == null ? t("photoEntry") : revision.attachment().name());
            }
            photo.setVisible(revision.hasPhoto());
            return this;
        }
    }
}
