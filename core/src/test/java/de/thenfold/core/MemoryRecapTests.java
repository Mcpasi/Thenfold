package de.thenfold.core;

import de.thenfold.core.MemoryRecapSchedule.Frequency;
import de.thenfold.core.MemoryRecapSchedule.Source;
import de.thenfold.core.MemoryRecapSchedule.Versions;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

final class MemoryRecapTests {
    private static final Instant START = Instant.parse("2026-03-28T08:30:00Z");
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    private MemoryRecapTests() { }

    static void startsDisabled(Path directory) throws IOException {
        MemoryRecapSchedule schedule = MemoryRecapSchedule.read(directory.resolve("missing"));
        assert schedule.frequency() == Frequency.OFF;
        assert schedule.versions() == Versions.ANY;
        assert schedule.nextDue() == null && schedule.pendingId() == null;
        assert !schedule.isDue(START);
        assert schedule.advance(START, BERLIN, new Random(1), null) == schedule;
    }

    static void followsLocalCalendar() {
        MemoryRecapSchedule schedule = MemoryRecapSchedule.disabled();
        Random random = new Random(1);
        MemoryRecapSchedule daily = schedule.withFrequency(Frequency.DAILY, START, BERLIN, random);
        assert daily.nextDue().equals(Instant.parse("2026-03-29T07:30:00Z"));
        assert !daily.isDue(daily.nextDue().minusNanos(1));
        assert daily.isDue(daily.nextDue());

        MemoryRecapSchedule weekly = daily.withFrequency(Frequency.WEEKLY, START, BERLIN, random);
        assert weekly.nextDue().equals(Instant.parse("2026-04-04T07:30:00Z"));

        Instant monthEnd = Instant.parse("2028-01-31T12:15:00Z");
        MemoryRecapSchedule monthly = weekly.withFrequency(Frequency.MONTHLY, monthEnd, BERLIN, random);
        assert monthly.nextDue().equals(Instant.parse("2028-02-29T12:15:00Z"));
    }

    static void choosesFreshRandomIntervals() {
        Random endpoints = new Random() {
            private boolean first = true;

            @Override
            public int nextInt(int bound) {
                assert bound == 13;
                if (first) {
                    first = false;
                    return 0;
                }
                return bound - 1;
            }
        };
        MemoryRecapSchedule first = MemoryRecapSchedule.disabled()
                .withFrequency(Frequency.RANDOM, START, BERLIN, endpoints);
        assert first.nextDue().equals(Instant.parse("2026-03-30T07:30:00Z"));
        MemoryRecapSchedule next = first.advance(first.nextDue(), BERLIN, endpoints, null);
        assert next.nextDue().equals(Instant.parse("2026-04-13T07:30:00Z"));
    }

    static void advancesFromADeferredDelivery() {
        Random random = new Random(1);
        MemoryRecapSchedule daily = MemoryRecapSchedule.disabled().withFrequency(Frequency.DAILY, START, BERLIN, random);
        Instant late = Instant.parse("2026-04-07T21:24:00Z");
        assert daily.advance(START, BERLIN, random, null) == daily;
        MemoryRecapSchedule updated = daily.advance(late, BERLIN, random, null);
        assert updated.nextDue().equals(Instant.parse("2026-04-08T21:24:00Z"));
        assert updated.advance(late, BERLIN, random, null) == updated;
        assert updated.pendingId() == null;
    }

    static void observesVersionChoices(Path directory) throws IOException {
        Journal journal = journal(directory);
        UUID entry = UUID.randomUUID();
        journal.save(entry, 0, "First memory", PhotoEdit.KEEP);
        journal.save(entry, 1, "A second version", PhotoEdit.KEEP);
        journal.save(entry, 2, "Current version", PhotoEdit.KEEP);

        Random random = new Random(1);
        Set<Integer> any = new HashSet<>();
        Set<Integer> earlier = new HashSet<>();
        for (int i = 0; i < 30; i++) {
            any.add(journal.selectMemoryRecap(Versions.ANY, null, random).number());
            earlier.add(journal.selectMemoryRecap(Versions.EARLIER, null, random).number());
            assert journal.selectMemoryRecap(Versions.LATEST, null, random).number() == 3;
        }
        assert any.equals(new HashSet<>(Arrays.asList(1, 2, 3)));
        assert earlier.equals(new HashSet<>(Arrays.asList(1, 2)));

        UUID untouched = UUID.randomUUID();
        journal.save(untouched, 0, "One saved version", PhotoEdit.KEEP);
        Revision current = journal.selectMemoryRecap(Versions.LATEST, new Source(entry, 3), random);
        assert current.entryId().equals(untouched) && current.number() == 1;
    }

    static void handlesUnavailableVersions(Path directory) throws IOException {
        Journal journal = journal(directory);
        Random random = new Random(1);
        for (Versions versions : Versions.values()) {
            assert journal.selectMemoryRecap(versions, null, random) == null;
        }
        UUID entry = UUID.randomUUID();
        journal.save(entry, 0, "First memory", PhotoEdit.KEEP);
        assert journal.selectMemoryRecap(Versions.EARLIER, new Source(entry, 1), random) == null;
        assert journal.selectMemoryRecap(Versions.ANY, new Source(entry, 1), random).number() == 1;
    }

    static void restoresTheSelectedVersion(Path directory) throws IOException {
        Journal journal = journal(directory.resolve("journal"));
        UUID entry = UUID.randomUUID();
        byte[] image = {5, 6, 7};
        journal.save(entry, 0, "", PhotoEdit.replace(new ByteArrayInputStream(image)));
        journal.save(entry, 1, "This version has a caption", PhotoEdit.REMOVE);
        Random random = new Random(1);
        MemoryRecapSchedule active = MemoryRecapSchedule.disabled().withVersions(Versions.EARLIER)
                .withFrequency(Frequency.WEEKLY, START.plusNanos(123), BERLIN, random);
        Revision original = journal.selectMemoryRecap(active.versions(), active.lastSource(), random);
        MemoryRecapSchedule delivered = active.advance(active.nextDue(), BERLIN, random, original);
        Path file = directory.resolve("settings").resolve("memory-recaps");
        delivered.write(file);

        journal.save(entry, 2, "A newer edit", PhotoEdit.KEEP);
        MemoryRecapSchedule restored = MemoryRecapSchedule.read(file);
        assert restored.frequency() == Frequency.WEEKLY && restored.versions() == Versions.EARLIER;
        assert restored.nextDue().equals(delivered.nextDue());
        assert restored.pendingId().equals(delivered.pendingId());
        Revision selected = journal.memoryRecapVersion(restored.lastSource());
        assert selected.number() == 1 && selected.text().isEmpty();
        assert Arrays.equals(Files.readAllBytes(journal.photoPath(selected)), image);
        Revisit response = journal.saveRevisit(selected.entryId(), selected.number(), UUID.randomUUID(),
                "I still remember this photo.");
        assert response.revisionNumber() == 1;
    }

    static void remembersTheLastVersionAfterDismissal(Path directory) throws IOException {
        Journal journal = journal(directory);
        UUID entry = UUID.randomUUID();
        Revision first = journal.save(entry, 0, "First memory", PhotoEdit.KEEP);
        journal.save(entry, 1, "An edit", PhotoEdit.KEEP);
        Random random = new Random(1);
        MemoryRecapSchedule active = MemoryRecapSchedule.disabled().withFrequency(Frequency.DAILY, START, BERLIN, random);
        MemoryRecapSchedule delivered = active.advance(active.nextDue(), BERLIN, random, first);
        assert delivered.dismiss(UUID.randomUUID()) == delivered;

        Path file = directory.resolve("memory-recaps");
        delivered.write(file);
        delivered.dismiss(delivered.pendingId()).write(file);
        MemoryRecapSchedule dismissed = MemoryRecapSchedule.read(file);
        assert dismissed.pendingId() == null;
        Revision next = journal.selectMemoryRecap(Versions.ANY, dismissed.lastSource(), random);
        assert next.entryId().equals(entry) && next.number() == 2;

        MemoryRecapSchedule refreshed = dismissed.advance(dismissed.nextDue(), BERLIN, random, next);
        assert refreshed.dismiss(delivered.pendingId()) == refreshed;
    }

    static void clearsThePendingRecapWhenSettingsChange() {
        Random random = new Random(1);
        MemoryRecapSchedule active = MemoryRecapSchedule.disabled().withFrequency(Frequency.DAILY, START, BERLIN, random);
        Revision latest = new Revision(UUID.randomUUID(), 1, START, "A memory", null);
        MemoryRecapSchedule delivered = active.advance(active.nextDue(), BERLIN, random, latest);
        assert delivered.withFrequency(Frequency.DAILY, START, BERLIN, random) == delivered;
        MemoryRecapSchedule earlier = delivered.withVersions(Versions.EARLIER);
        assert earlier.pendingId() == null && earlier.nextDue().equals(delivered.nextDue());

        MemoryRecapSchedule off = delivered.withFrequency(Frequency.OFF, START, BERLIN, random);
        assert off.pendingId() == null && off.nextDue() == null;
        assert off.versions() == delivered.versions();
        assert off.lastSource().matches(latest.entryId(), latest.number());
    }

    private static Journal journal(Path directory) throws IOException {
        return new Journal(directory, Clock.fixed(START, ZoneOffset.UTC));
    }
}
