package de.thenfold.desktop.ui;

import de.thenfold.core.Journal;
import de.thenfold.core.PhotoEdit;
import de.thenfold.core.Revision;
import de.thenfold.core.ShareCard;

import javax.swing.*;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.image.BufferedImage;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Properties;
import java.util.UUID;

import static de.thenfold.desktop.DesktopTests.*;

public final class ViewTests {
    public static void run(Path root) throws Exception {
        test("English and German desktop labels have the same keys", () ->
                check(labels("").keySet().equals(labels("_de").keySet()), "Missing translations."));
        Instant now = Instant.parse("2026-03-15T12:00:00Z");
        Journal journal = new Journal(root.resolve("views"), Clock.fixed(now, ZoneOffset.UTC));
        UUID id = UUID.randomUUID();
        Revision first = journal.save(id, 0, "<html>old", PhotoEdit.KEEP);
        Revision second = journal.save(id, 1, "<html>new", PhotoEdit.KEEP);
        test("The desktop comparison renders plain text and styles additions and deletions", () -> {
            LocalDate day = LocalDate.ofInstant(now, ZoneOffset.UTC);
            var diff = journal.chronicleDiff(day, day, ZoneOffset.UTC);
            SwingUtilities.invokeAndWait(() -> {
                Ui.install();
                ReadingPane page = Comparisons.changes(diff);
                String text = page.getText();
                check(text.contains("<html>"), "Journal text was interpreted as markup.");
                StyledDocument styles = page.getStyledDocument();
                check(StyleConstants.isStrikeThrough(styles.getCharacterElement(text.indexOf("old")).getAttributes()),
                        "Removed text needs a strikethrough.");
                check(Ui.GREEN.equals(StyleConstants.getForeground(styles.getCharacterElement(text.indexOf("new"))
                        .getAttributes())), "Added text was not highlighted.");
            });
        });
        test("Share cards render a preview for one or two versions and bound long text", () -> {
            BufferedImage single = Cards.render(journal, ShareCard.of(second, null));
            BufferedImage pair = Cards.render(journal, ShareCard.of(second, first));
            check(pair.getHeight() > single.getHeight(), "The second version did not appear on the card.");
            Revision longText = journal.save(id, 2, "A story\n".repeat(300), PhotoEdit.KEEP);
            check(Cards.render(journal, ShareCard.of(first, longText)).getHeight() < 2000, "The card was too tall.");
        });
    }

    private static Properties labels(String suffix) throws Exception {
        Properties labels = new Properties();
        try (InputStreamReader input = new InputStreamReader(
                Ui.class.getResourceAsStream("Labels" + suffix + ".properties"), StandardCharsets.UTF_8)) {
            labels.load(input);
        }
        return labels;
    }
}
