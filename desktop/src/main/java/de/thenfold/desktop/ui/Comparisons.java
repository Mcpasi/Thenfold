package de.thenfold.desktop.ui;

import de.thenfold.core.ChronicleDiff;
import de.thenfold.core.Journal;
import de.thenfold.core.PhotoChange;
import de.thenfold.core.Revision;
import de.thenfold.core.ShareCard;
import de.thenfold.core.TextDiff;
import de.thenfold.desktop.io.Photos;

import javax.swing.*;
import javax.swing.text.DateFormatter;
import javax.swing.text.DefaultFormatterFactory;
import java.awt.*;
import java.io.IOException;
import java.text.ParseException;
import java.text.ParsePosition;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Calendar;
import java.util.Date;
import java.util.List;

import static de.thenfold.desktop.ui.Ui.*;

final class Comparisons {
    private Comparisons() { }

    static void versions(Component owner, Journal journal, List<Revision> history, Revision selected) {
        JDialog dialog = dialog(owner, "compare");
        int index = history.indexOf(selected);
        JComboBox<Revision> left = Ui.versions(history, index == 0 ? selected : history.get(index - 1));
        JComboBox<Revision> right = Ui.versions(history, index == 0 ? history.get(1) : selected);
        dialog.add(row(left, label(" → ", STRONG, ACCENT), right), BorderLayout.NORTH);
        JPanel result = panel(14);
        result.setPreferredSize(scaledSize(710, 380));
        dialog.add(result);
        JButton card = button("card", Artwork.SAVE, false, () -> Cards.show(dialog, journal,
                ShareCard.of(history.get(left.getSelectedIndex()), history.get(right.getSelectedIndex()))));
        dialog.add(row(legend(), Box.createHorizontalGlue(), card, button("close", dialog::dispose)), BorderLayout.SOUTH);
        Runnable compare = () -> {
            Revision first = history.get(left.getSelectedIndex());
            Revision second = history.get(right.getSelectedIndex());
            result.removeAll();
            card.setEnabled(first != second);
            ReadingPane page = new ReadingPane();
            result.add(scroll(page));
            if (first == second) {
                page.note(t("differentVersions"));
            } else {
                List<Revision> pair = ShareCard.of(first, second).versions();
                Revision before = pair.get(0);
                Revision after = pair.get(1);
                page.heading(t("version", before.number()) + "   →   " + t("version", after.number()));
                if (before.text().equals(after.text())) {
                    page.note(t("sameText"));
                } else {
                    Work.run(dialog, () -> TextDiff.between(before.text(), after.text()), page::diff);
                }
                PhotoChange change = PhotoChange.between(before, after);
                if (change != PhotoChange.NONE) {
                    JPanel photos = new JPanel(new GridLayout(1, 2, scale(12), 0));
                    photos.setOpaque(false);
                    photos.add(photo(dialog, before, journal));
                    photos.add(photo(dialog, after, journal));
                    page.note("\n" + t("photo." + change));
                    result.add(photos, BorderLayout.SOUTH);
                }
            }
            result.revalidate();
            result.repaint();
        };
        left.addActionListener(event -> compare.run());
        right.addActionListener(event -> compare.run());
        compare.run();
        showDialog(dialog);
    }

    private static JComponent photo(JDialog dialog, Revision revision, Journal journal) {
        if (revision.hasPhoto()) {
            try {
                JButton preview = PhotoViewer.preview(() -> PhotoViewer.open(dialog, journal.photoPath(revision)));
                preview.setText(t("version", revision.number()));
                preview.getAccessibleContext().setAccessibleName(t("enlarge") + " · " + preview.getText());
                Rectangle screen = dialog.getGraphicsConfiguration().getBounds();
                preview.setIcon(new ImageIcon(Work.await(dialog, () -> Photos.read(journal.photoPath(revision),
                        Math.min(scale(300), screen.width * 2 / 5), Math.min(scale(160), screen.height / 3)))));
                return preview;
            } catch (IOException error) {
                // The rest of the comparison can still be displayed.
            }
        }
        JLabel label = label(t(revision.hasPhoto() ? "unavailablePhoto" : "noPhoto"), BODY, MUTED);
        label.setHorizontalAlignment(SwingConstants.CENTER);
        return label;
    }

    static void asOf(Chronicle owner) {
        JDialog dialog = dialog(owner, "asOf");
        JSpinner day = day(LocalDate.now(), "asOf");
        dialog.add(row(label(t("asOf"), STRONG, INK), day), BorderLayout.NORTH);
        JButton show = button("show", null, true, () -> {
            try {
                LocalDate date = value(day);
                dialog.dispose();
                owner.reload(date, null, 0);
            } catch (ParseException invalid) {
                message(dialog, t("invalidDate"));
            }
        });
        dialog.add(row(button("cancel", dialog::dispose), show), BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(show);
        showDialog(dialog);
    }

    static void period(Component owner, Journal journal) {
        JDialog dialog = dialog(owner, "period");
        LocalDate today = LocalDate.now();
        JSpinner from = day(today.minusDays(29), "from");
        JSpinner to = day(today, "to");
        JPanel result = panel(14);
        result.setPreferredSize(scaledSize(700, 400));
        JButton show = button("showChanges", null, true, () -> {
            try {
                LocalDate start = value(from);
                LocalDate end = value(to);
                if (start.isAfter(end)) {
                    message(dialog, t("invalidRange"));
                    return;
                }
                Work.run(dialog, () -> journal.chronicleDiff(start, end, ZoneId.systemDefault()), diff -> {
                    result.removeAll();
                    result.add(row(label("+" + diff.addedWords(), STRONG, GREEN),
                            label("−" + diff.removedWords(), STRONG, RED),
                            label(t("counts", diff.changedEntries(), diff.thoughtChanges(),
                                    diff.photoChanges(), diff.reflections()), BODY, INK)), BorderLayout.NORTH);
                    result.add(scroll(changes(diff)));
                    result.revalidate();
                    result.repaint();
                });
            } catch (ParseException invalid) {
                message(dialog, t("invalidDate"));
            }
        });
        dialog.add(row(label(t("from"), STRONG, INK), from, label(t("to"), STRONG, INK), to,
                Box.createHorizontalGlue(), show), BorderLayout.NORTH);
        dialog.add(result);
        dialog.add(row(legend(), Box.createHorizontalGlue(), button("close", dialog::dispose)), BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(show);
        show.doClick(0);
        showDialog(dialog);
    }

    private static JPanel legend() {
        return row(label(t("added"), STRONG, GREEN), label(t("removed"), STRONG, RED));
    }

    static ReadingPane changes(ChronicleDiff diff) {
        ReadingPane page = new ReadingPane();
        if (diff.changes().isEmpty()) {
            page.note(t("noChanges"));
        }
        for (ChronicleDiff.Change change : diff.changes()) {
            page.heading(stamp(change.recordedAt()) + "    ·    "
                    + t(change.isReflection() ? "replyTo" : "version", change.version()));
            page.note(t("created", stamp(change.entryCreatedAt())));
            if (!change.textDiff().isEmpty()) {
                page.diff(change.textDiff());
            }
            if (change.photoChange() != PhotoChange.NONE) {
                page.note(t("photo." + change.photoChange()));
            }
            page.prose("");
        }
        return page;
    }

    private static JSpinner day(LocalDate date, String name) {
        Date start = Date.from(date.atStartOfDay(ZoneId.systemDefault()).toInstant());
        JSpinner spinner = new JSpinner(new SpinnerDateModel(start, null, null, Calendar.DAY_OF_MONTH));
        JSpinner.DateEditor editor = new JSpinner.DateEditor(spinner, "yyyy-MM-dd");
        editor.getFormat().setLenient(false);
        // Even a non-lenient DateFormat accepts a valid date followed by unrelated text.
        DateFormatter formatter = new DateFormatter(editor.getFormat()) {
            @Override public Object stringToValue(String text) throws ParseException {
                ParsePosition position = new ParsePosition(0);
                Object date = getFormat().parseObject(text, position);
                if (date == null || position.getIndex() != text.length()) {
                    throw new ParseException("Invalid date.", position.getIndex());
                }
                return date;
            }
        };
        editor.getTextField().setFormatterFactory(new DefaultFormatterFactory(formatter));
        editor.getTextField().setFocusLostBehavior(JFormattedTextField.PERSIST);
        editor.getTextField().setColumns(10);
        editor.getTextField().setBorder(pad(7, 8));
        spinner.setEditor(editor);
        spinner.getAccessibleContext().setAccessibleName(t(name));
        return spinner;
    }

    private static LocalDate value(JSpinner spinner) throws ParseException {
        spinner.commitEdit();
        return ((Date) spinner.getValue()).toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
    }
}
