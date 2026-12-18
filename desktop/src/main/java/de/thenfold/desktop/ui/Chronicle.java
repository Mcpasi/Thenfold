package de.thenfold.desktop.ui;

import de.thenfold.core.Journal;
import de.thenfold.core.Revision;
import de.thenfold.desktop.io.DesktopData;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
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
    private LocalDate asOf;
    private boolean updating;

    Chronicle(DesktopData data, Runnable settings, Runnable lockNow) {
        super(new BorderLayout());
        this.data = data;
        setBackground(SURFACE);
        sidebar.setOpaque(true);
        sidebar.setBackground(PAPER);
        sidebar.setPreferredSize(new Dimension(324, 0));
        sidebar.setBorder(createCompoundBorder(createMatteBorder(0, 0, 0, 1, BORDER), pad(22, 18)));
        JButton lock = iconButton("lock", Artwork.LOCK, lockNow);
        lock.setVisible(data.lock.isEnabled());
        preferences = iconButton("settings", Artwork.SETTINGS, () -> {
            settings.run();
            lock.setVisible(data.lock.isEnabled());
        });
        JPanel top = panel(22);
        top.add(row(new JLabel(Artwork.BOOK), label("Thenfold", TITLE, INK),
                Box.createHorizontalGlue(), lock, preferences), BorderLayout.NORTH);
        top.add(create);
        top.add(searchBox(), BorderLayout.SOUTH);
        sidebar.add(top, BorderLayout.NORTH);

        list.setBackground(PAPER);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new EntryCell());
        list.setFixedCellHeight(76);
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
        detail.setBorder(pad(32, 32));
        add(detail);

        bind(this, shortcut(KeyEvent.VK_N), () -> create.doClick(0));
        bind(this, shortcut(KeyEvent.VK_F), () -> {
            search.requestFocusInWindow();
            search.selectAll();
        });
        bind(this, shortcut(KeyEvent.VK_L), lockNow);
    }

    private JPanel searchBox() {
        search.setFont(BODY);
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
        Work.run(this, () -> data.journal.latestEntries(day, ZoneId.systemDefault()), revisions -> {
            entries = revisions;
            asOf = day;
            updating = true;
            search.setText("");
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
                sidebar.setPreferredSize(new Dimension(Math.max(324, width), 0));
            } else {
                navigation.add(label(t("asOfDate", date(day)), STRONG, ACCENT), BorderLayout.NORTH);
                navigation.add(button("now", null, true, () -> reload(null, null, 0)));
            }
            showEntries(entry, version);
        });
    }

    private void showEntries(UUID entry, int version) {
        Revision previous = list.getSelectedValue();
        String query = search.getText().strip().toLowerCase(LOCALE);
        DefaultListModel<Revision> results = new DefaultListModel<>();
        int index = 0;
        for (Revision revision : entries) {
            if (query.isEmpty() || revision.text().toLowerCase(LOCALE).contains(query)) {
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
            detail.add(empty());
        } else {
            detail.add(new EntryView(this, data, current, version, asOf));
        }
        revalidate();
        repaint();
    }

    private JPanel empty() {
        boolean filtered = !entries.isEmpty();
        JPanel center = new JPanel(new GridBagLayout());
        center.setOpaque(false);
        JPanel content = panel(22);
        content.add(new JLabel(Artwork.LANDSCAPE), BorderLayout.NORTH);
        JPanel copy = panel(10);
        JLabel title = label(t(filtered ? "noMatches" : asOf == null ? "emptyTitle" : "noEntries"), TITLE, INK);
        title.setHorizontalAlignment(SwingConstants.CENTER);
        copy.add(title, BorderLayout.NORTH);
        if (!filtered && asOf == null) {
            copy.add(label(t("emptyText"), BODY.deriveFont(16f), MUTED));
            content.add(row(Box.createHorizontalGlue(),
                    button("new", Artwork.ADD, true, () -> edit(null)),
                    button("import", () -> Backups.load(this, data.journal, () -> reload(null, null, 0))),
                    Box.createHorizontalGlue()), BorderLayout.SOUTH);
        }
        content.add(copy);
        center.add(content);
        return center;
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
            super(new BorderLayout(8, 4));
            photo.setForeground(ACCENT);
            add(date, BorderLayout.NORTH);
            add(summary);
            add(photo, BorderLayout.EAST);
        }

        @Override public Component getListCellRendererComponent(JList<? extends Revision> owner, Revision revision,
                                                                 int index, boolean selected, boolean focus) {
            setBackground(selected ? SELECTED : PAPER);
            setBorder(createCompoundBorder(createMatteBorder(0, selected ? 3 : 0, 1, 0, selected ? ACCENT : BORDER),
                    createEmptyBorder(13, selected ? 9 : 12, 12, 12)));
            date.setText(stamp(revision.recordedAt()) + "   ·   v" + revision.number());
            String text = revision.text().strip();
            summary.setText(Journal.hasText(text) ? text.substring(0, Math.min(120, text.length()))
                    .replace('\n', ' ').replace('\r', ' ') : t("photoEntry"));
            photo.setVisible(revision.hasPhoto());
            return this;
        }
    }
}
