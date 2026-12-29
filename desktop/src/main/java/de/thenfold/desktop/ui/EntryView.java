package de.thenfold.desktop.ui;

import de.thenfold.core.Journal;
import de.thenfold.core.Revision;
import de.thenfold.core.Revisit;
import de.thenfold.core.ShareCard;
import de.thenfold.desktop.io.DesktopData;
import de.thenfold.desktop.io.Photos;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.List;
import java.util.stream.Collectors;

import static de.thenfold.desktop.ui.Ui.*;

final class EntryView extends JPanel {
    private static final long serialVersionUID = 1L;
    private int displayedVersion;

    int version() {
        return displayedVersion;
    }

    EntryView(Chronicle owner, DesktopData data, Revision current, int version, LocalDate day, boolean compact) {
        super(new BorderLayout(0, space(20)));
        setOpaque(false);
        Journal journal = data.journal;
        ZoneId zone = ZoneId.systemDefault();
        List<Revision> history;
        List<Revisit> reflections;
        try {
            history = Work.await(owner, () -> journal.history(current.entryId(), day, zone));
            reflections = Work.await(owner, () -> journal.revisits(current.entryId(), day, zone));
        } catch (IOException error) {
            add(label(t("operationFailed"), BODY, RED));
            return;
        }
        if (history.isEmpty()) {
            return;
        }
        Revision latest = history.get(history.size() - 1);
        Revision selected = history.stream().filter(r -> r.number() == version).findFirst().orElse(latest);
        JComboBox<Revision> versions = versions(history, selected);
        JPanel header = panel(compact ? 8 : 14);
        JLabel title = label("", TITLE, INK);
        JButton edit = button("edit", compact ? null : Artwork.EDIT, true, () -> owner.edit(latest));
        JButton compare = button("compare", compact ? null : Artwork.DIFF, false,
                () -> Comparisons.versions(owner, journal, history, history.get(versions.getSelectedIndex())));
        compare.setVisible(history.size() > 1);
        JButton card = iconButton("card", Artwork.SAVE, () -> Cards.show(owner, journal,
                ShareCard.of(history.get(versions.getSelectedIndex()), null)));
        if (compact) {
            edit.setBorder(pad(10, 7));
            compare.setBorder(pad(10, 7));
            header.add(title, BorderLayout.NORTH);
            header.add(versions);
            JPanel actions = panel(8);
            actions.add(edit);
            actions.add(compare, BorderLayout.EAST);
            JPanel toolbar = panel(8);
            toolbar.add(actions);
            toolbar.add(card, BorderLayout.EAST);
            header.add(toolbar, BorderLayout.SOUTH);
        } else {
            JPanel heading = panel(8);
            heading.add(title);
            heading.add(edit, BorderLayout.EAST);
            header.add(heading, BorderLayout.NORTH);
            JPanel toolbar = panel(8);
            toolbar.add(versions);
            toolbar.add(row(compare, card), BorderLayout.EAST);
            header.add(toolbar);
        }
        add(header, BorderLayout.NORTH);
        title.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent event) {
                showDate(title, history.get(versions.getSelectedIndex()), zone);
            }
        });

        JPanel page = panel(10);
        add(page);
        JPanel footer = panel(8);
        footer.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, BORDER),
                BorderFactory.createEmptyBorder(space(15), 0, 0, 0)));
        add(footer, BorderLayout.SOUTH);
        Runnable render = () -> {
            Revision source = history.get(versions.getSelectedIndex());
            displayedVersion = source.number();
            edit.setVisible(day == null && source == latest);
            showDate(title, source, zone);
            List<Revisit> replies = reflections.stream().filter(reply -> reply.revisionNumber() == source.number())
                    .collect(Collectors.toList());
            ReadingPane text = new ReadingPane();
            footer.removeAll();
            if (source.hasPhoto()) {
                try {
                    Runnable open = () -> PhotoViewer.open(owner, journal.photoPath(source));
                    int width = Math.max(scale(compact ? 260 : 460), owner.getWidth() - scale(370));
                    int height = Math.min(scale(310), owner.getGraphicsConfiguration().getBounds().height / 2);
                    text.image(Work.await(owner, () -> Photos.read(journal.photoPath(source), width, height)), open);
                    text.prose("\n");
                    footer.add(button("enlarge", Artwork.ZOOM_IN, false, open),
                            compact && day == null ? BorderLayout.NORTH : BorderLayout.WEST);
                } catch (IOException error) {
                    text.note(t("unavailablePhoto"));
                }
            }
            if (Journal.hasText(source.text())) {
                text.prose(source.text());
            }
            if (source.attachment() != null) {
                text.note(t("attachment", source.attachment().name()));
            }
            if (!replies.isEmpty()) {
                text.heading("\n" + t("reflections", replies.size()));
                for (Revisit reply : replies) {
                    text.note("\n" + stamp(reply.recordedAt()));
                    text.prose(reply.text());
                }
            }
            page.removeAll();
            page.add(scroll(text));
            if (day == null) {
                footer.add(button("reflect", compact && source.hasPhoto() ? null : Artwork.REPLY, false,
                        () -> Editor.reflection(owner, data, source)), BorderLayout.EAST);
            } else {
                footer.add(label(compact ? t("readOnlyShort") : t("readOnly", date(day)), STRONG, ACCENT),
                        BorderLayout.EAST);
            }
            revalidate();
            repaint();
        };
        versions.addActionListener(event -> render.run());
        render.run();
    }

    private static void showDate(JLabel title, Revision revision, ZoneId zone) {
        FontMetrics metrics = title.getFontMetrics(title.getFont());
        for (FormatStyle style : FormatStyle.values()) {
            String date = DateTimeFormatter.ofLocalizedDate(style).withLocale(locale())
                    .withZone(zone).format(revision.recordedAt());
            if (style == FormatStyle.FULL) {
                title.setToolTipText(date);
            }
            if (metrics.stringWidth(date) <= title.getWidth() || style == FormatStyle.SHORT) {
                title.setText(date);
                return;
            }
        }
    }

}
