package de.thenfold.android;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;
import android.util.Log;

import de.thenfold.core.Journal;
import de.thenfold.core.PhotoEdit;
import de.thenfold.core.Revision;
import de.thenfold.core.ShareCard;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.Comparator;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;

public final class ShareCardRenderingTests extends Instrumentation {
    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        try {
            keepsTextAfterLeadingBlankLines(getTargetContext());
            result.putString("stream", "\nOK  Share cards keep entry text and look the same in light and dark mode.\n");
            finish(Activity.RESULT_OK, result);
        } catch (IOException | RuntimeException | AssertionError failure) {
            result.putString("stream", "\n" + Log.getStackTraceString(failure));
            finish(Activity.RESULT_CANCELED, result);
        }
    }

    static void keepsTextAfterLeadingBlankLines(Context context) throws IOException {
        Path directory = Files.createTempDirectory(context.getCacheDir().toPath(), "share-card-test-");
        try {
            Clock clock = Clock.fixed(Instant.parse("2026-01-03T08:17:12Z"), ZoneOffset.UTC);
            Journal journal = new Journal(directory, clock);
            String note = "  A winter morning\nA second line.";
            String blankLines = "\u200B\n" + String.join("", Collections.nCopies(100, " \r\n"));
            Revision plain = journal.save(UUID.randomUUID(), 0, note, PhotoEdit.KEEP);
            Revision padded = journal.save(UUID.randomUUID(), 0, blankLines + note, PhotoEdit.KEEP);

            ShareCardRenderer.Preview expected = ShareCardRenderer.render(context, ZoneOffset.UTC, Locale.ENGLISH,
                    ShareCard.of(plain, null), journal::photoPath);
            ShareCardRenderer.Preview actual = ShareCardRenderer.render(context, ZoneOffset.UTC, Locale.ENGLISH,
                    ShareCard.of(padded, null), journal::photoPath);

            if (actual.shortened) {
                throw new AssertionError("Leading blank lines made the share card truncate a short note.");
            }
            if (!actual.image.sameAs(expected.image)) {
                throw new AssertionError("The share card did not render the same note after leading blank lines.");
            }

            Configuration otherMode = new Configuration(context.getResources().getConfiguration());
            boolean dark = (otherMode.uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
            otherMode.uiMode = (otherMode.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                    | (dark ? Configuration.UI_MODE_NIGHT_NO : Configuration.UI_MODE_NIGHT_YES);
            Context other = context.createConfigurationContext(otherMode);
            ShareCardRenderer.Preview alternate = ShareCardRenderer.render(other, ZoneOffset.UTC, Locale.ENGLISH,
                    ShareCard.of(plain, null), journal::photoPath);
            if (context.getColor(R.color.paper) == other.getColor(R.color.paper)
                    || !alternate.image.sameAs(expected.image)) {
                throw new AssertionError("The window theme should change the journal but leave the shared image intact.");
            }
        } finally {
            try (Stream<Path> files = Files.walk(directory)) {
                for (Path file : files.sorted(Comparator.reverseOrder()).toArray(Path[]::new)) {
                    Files.delete(file);
                }
            }
        }
    }
}
