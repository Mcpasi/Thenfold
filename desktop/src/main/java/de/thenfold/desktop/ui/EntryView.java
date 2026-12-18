package de.thenfold.desktop.ui;

import de.thenfold.core.Journal;
import de.thenfold.core.Revision;
import de.thenfold.core.Revisit;
import de.thenfold.core.ShareCard;
import de.thenfold.desktop.io.DesktopData;
import de.thenfold.desktop.io.Photos;

import javax.swing.*;
import java.awt.*;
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

    EntryView(Chronicle owner, DesktopData data, Revision current, int version, LocalDate day) {
        super(new BorderLayout(0, 20));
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
        JPanel header = panel(14);
        JLabel title = label("", TITLE, INK);
        JButton edit = button("edit", Artwork.EDIT, true, () -> owner.edit(latest));
        header.add(row(title, Box.createHorizontalGlue(), edit), BorderLayout.NORTH);
        JPanel toolbar = panel(8);
        toolbar.add(versions);
        JButton compare = button("compare", Artwork.DIFF, false,
                () -> Comparisons.versions(owner, journal, history, history.get(versions.getSelectedIndex())));
        compare.setVisible(history.size() > 1);
        JButton card = iconButton("card", Artwork.SAVE, () -> Cards.show(owner, journal,
                ShareCard.of(history.get(versions.getSelectedIndex()), null)));
        toolbar.add(row(compare, card), BorderLayout.EAST);
        header.add(toolbar);
        add(header, BorderLayout.NORTH);

        JPanel page = panel(10);
        add(page);
        JPanel footer = panel(8);
        footer.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, BORDER),
                BorderFactory.createEmptyBorder(15, 0, 0, 0)));
        add(footer, BorderLayout.SOUTH);
        Runnable render = () -> {
            Revision source = history.get(versions.getSelectedIndex());
            edit.setVisible(day == null && source == latest);
            title.setText(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(LOCALE)
                    .withZone(zone).format(source.recordedAt()));
            List<Revisit> replies = reflections.stream().filter(reply -> reply.revisionNumber() == source.number())
                    .collect(Collectors.toList());
            ReadingPane text = new ReadingPane();
            footer.removeAll();
            if (source.hasPhoto()) {
                try {
                    int width = Math.max(460, owner.getWidth() - 420);
                    text.image(Work.await(owner, () -> Photos.read(journal.photoPath(source), width, 310)));
                    text.prose("\n");
                    footer.add(iconButton("enlarge", Artwork.PHOTO, () -> enlarge(owner, journal, source)), BorderLayout.WEST);
                } catch (IOException error) {
                    text.note(t("unavailablePhoto"));
                }
            }
            if (Journal.hasText(source.text())) {
                text.prose(source.text());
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
                footer.add(button("reflect", Artwork.REPLY, false,
                        () -> Editor.reflection(owner, data, source)), BorderLayout.EAST);
            } else {
                footer.add(label(t("readOnly", date(day)), STRONG, ACCENT), BorderLayout.EAST);
            }
            revalidate();
            repaint();
        };
        versions.addActionListener(event -> render.run());
        render.run();
    }

    private static void enlarge(Component owner, Journal journal, Revision revision) {
        Rectangle bounds = GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        Work.run(owner, () -> Photos.read(journal.photoPath(revision), bounds.width - 80, bounds.height - 120), photo -> {
            JDialog dialog = dialog(owner, "enlarge");
            dialog.add(scroll(new JLabel(new ImageIcon(photo))));
            showDialog(dialog);
        });
    }
}
