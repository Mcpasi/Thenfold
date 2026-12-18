package de.thenfold.desktop.ui;

import de.thenfold.core.Journal;
import de.thenfold.core.PhotoEdit;
import de.thenfold.core.Revision;
import de.thenfold.core.ShareCard;
import de.thenfold.desktop.io.DisplaySettings;
import de.thenfold.desktop.io.DisplaySettings.Language;
import de.thenfold.desktop.io.DisplaySettings.Size;

import javax.swing.*;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.Locale;
import java.util.Properties;
import java.util.UUID;

import static de.thenfold.desktop.DesktopTests.*;

public final class ViewTests {
    private static final Dimension FULL_HD = new Dimension(1920, 1080);

    public static void run(Path root) throws Exception {
        test("English and German desktop labels have the same keys", () ->
                check(labels("").keySet().equals(labels("_de").keySet()), "Missing translations."));
        test("The display language follows the device, with explicit overrides and English fallback", () ->
                SwingUtilities.invokeAndWait(ViewTests::languages));
        test("Automatic text sizing follows the logical screen and leaves room on wide displays", () -> {
            check(Ui.fontSize(Size.AUTOMATIC, FULL_HD) == 28, "Full HD needs a readable default.");
            check(Ui.fontSize(Size.AUTOMATIC, new Dimension(3840, 2160)) >= 56,
                    "The automatic size did not grow on a high-resolution display.");
            check(Ui.fontSize(Size.AUTOMATIC, new Dimension(3840, 1080)) == 28,
                    "An ultrawide display left too little room for content.");
            for (Dimension screen : new Dimension[]{new Dimension(1280, 900), FULL_HD, new Dimension(2560, 1440)}) {
                int normal = Ui.fontSize(Size.AUTOMATIC, screen);
                int large = Ui.fontSize(Size.LARGE, screen);
                check(Ui.fontSize(Size.COMPACT, screen) < normal && normal < large
                                && large < Ui.fontSize(Size.EXTRA_LARGE, screen),
                        "Size choices must be distinct and ordered.");
            }
        });
        test("Portrait photos fit the available height and stay centered regardless of source size", () ->
                SwingUtilities.invokeAndWait(() -> {
                    for (int width : new int[]{60, 1024}) {
                        PhotoViewer viewer = new PhotoViewer(new BufferedImage(width, width * 2, BufferedImage.TYPE_INT_RGB));
                        viewer.setSize(1920, 1000);
                        check(viewer.imageBounds().equals(new Rectangle(710, 0, 500, 1000)),
                                "The portrait photo was cropped, distorted or left too small.");
                    }
                }));
        test("Double-click zoom works after reversing a mouse wheel zoom", () ->
                SwingUtilities.invokeAndWait(() -> {
                    PhotoViewer viewer = new PhotoViewer(new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB));
                    viewer.setSize(800, 600);
                    Rectangle fitted = viewer.imageBounds();
                    for (int rotation : new int[]{-4, 4}) {
                        viewer.dispatchEvent(new MouseWheelEvent(viewer, MouseEvent.MOUSE_WHEEL, 0, 0, 400, 300,
                                0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, rotation));
                    }
                    check(viewer.imageBounds().equals(fitted), "Reversing the wheel zoom did not restore the fit.");
                    viewer.dispatchEvent(new MouseEvent(viewer, MouseEvent.MOUSE_CLICKED, 0, 0, 400, 300,
                            2, false, MouseEvent.BUTTON1));
                    check(viewer.imageBounds().width > fitted.width, "Double-click did not enlarge the fitted photo.");
                }));
        Instant now = Instant.parse("2026-03-15T12:00:00Z");
        Journal journal = new Journal(root.resolve("views"), Clock.fixed(now, ZoneOffset.UTC));
        UUID id = UUID.randomUUID();
        Revision first = journal.save(id, 0, "<html>old", PhotoEdit.KEEP);
        Revision second = journal.save(id, 1, "<html>new", PhotoEdit.KEEP);
        test("The desktop comparison renders plain text and styles additions and deletions", () -> {
            LocalDate day = LocalDate.ofInstant(now, ZoneOffset.UTC);
            var diff = journal.chronicleDiff(day, day, ZoneOffset.UTC);
            SwingUtilities.invokeAndWait(() -> {
                Ui.install(DisplaySettings.DEFAULTS, FULL_HD);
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
        test("Share cards keep the note and its indentation after leading blank lines", () -> {
            String note = "  A winter morning\n\nA second line.";
            String blankLines = " \r\n\t\u00a0\n".repeat(10);
            Revision plain = journal.save(UUID.randomUUID(), 0, note, PhotoEdit.KEEP);
            Revision padded = journal.save(UUID.randomUUID(), 0, blankLines + note, PhotoEdit.KEEP);
            BufferedImage expected = Cards.render(journal, ShareCard.of(plain, null));
            BufferedImage actual = Cards.render(journal, ShareCard.of(padded, null));
            int width = expected.getWidth();
            int height = expected.getHeight();
            check(actual.getWidth() == width && actual.getHeight() == height,
                    "Leading blank lines changed the size of the share card.");
            check(Arrays.equals(expected.getRGB(0, 0, width, height, null, 0, width),
                    actual.getRGB(0, 0, width, height, null, 0, width)),
                    "The note rendered differently after leading blank lines.");
        });
        test("Scaling resizes styled journal text without changing exported card dimensions", () -> {
            ShareCard card = ShareCard.of(second, first);
            BufferedImage before = Cards.render(journal, card);
            SwingUtilities.invokeAndWait(() -> {
                Ui.install(new DisplaySettings(Language.DEVICE, Size.EXTRA_LARGE), FULL_HD);
                ReadingPane page = new ReadingPane();
                page.prose("Large print");
                check(StyleConstants.getFontSize(page.getStyledDocument().getCharacterElement(0).getAttributes())
                        == 46, "Styled journal text did not use the selected size.");
            });
            BufferedImage after = Cards.render(journal, card);
            check(before.getWidth() == after.getWidth() && before.getHeight() == after.getHeight(),
                    "Changing the interface size changed the exported PNG.");
            SwingUtilities.invokeAndWait(() -> Ui.install(DisplaySettings.DEFAULTS, FULL_HD));
        });
    }

    private static void languages() {
        Locale original = Locale.getDefault();
        Locale display = Locale.getDefault(Locale.Category.DISPLAY);
        LocalDate march = LocalDate.of(2026, 3, 15);
        try {
            Locale.setDefault(Locale.GERMANY);
            Ui.install(DisplaySettings.DEFAULTS, FULL_HD);
            check(Ui.t("settings").equals("Einstellungen"), "German device labels were missing.");
            String germanDate = Ui.date(march);
            Ui.install(new DisplaySettings(Language.ENGLISH, Size.AUTOMATIC), FULL_HD);
            check(Ui.t("settings").equals("Settings") && !Ui.date(march).equals(germanDate),
                    "The German JVM default overrode English labels or dates.");
            JFileChooser chooser = new JFileChooser();
            check("Open".equals(chooser.getUI().getApproveButtonText(chooser)),
                    "The file chooser did not inherit the selected language.");
            check(Locale.getDefault().equals(Locale.GERMANY), "The application changed the device locale.");
            Locale.setDefault(Locale.Category.DISPLAY, Locale.UK);
            Ui.install(DisplaySettings.DEFAULTS, FULL_HD);
            check(Ui.locale().equals(Locale.UK) && Ui.t("settings").equals("Settings"),
                    "Device mode did not follow the current display locale.");
            Ui.install(new DisplaySettings(Language.GERMAN, Size.AUTOMATIC), FULL_HD);
            check(Ui.t("settings").equals("Einstellungen") && Ui.date(march).equals(germanDate),
                    "The German override did not restore German labels and dates.");
            JFileChooser german = new JFileChooser();
            check("Öffnen".equals(german.getUI().getApproveButtonText(german)),
                    "The file chooser did not switch back to German.");
            Locale.setDefault(Locale.Category.DISPLAY, Locale.JAPAN);
            Ui.install(DisplaySettings.DEFAULTS, FULL_HD);
            check(Ui.t("settings").equals("Settings") && Ui.locale().equals(Locale.ENGLISH),
                    "An unsupported device language did not fall back to English.");
        } finally {
            Locale.setDefault(original);
            Locale.setDefault(Locale.Category.DISPLAY, display);
            Ui.install(DisplaySettings.DEFAULTS, FULL_HD);
        }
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
