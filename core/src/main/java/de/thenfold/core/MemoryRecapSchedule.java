package de.thenfold.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Objects;
import java.util.Properties;
import java.util.Random;
import java.util.UUID;

/** Local settings, the next delivery time, and the last selected journal version. */
public final class MemoryRecapSchedule {
    public enum Frequency {
        OFF, DAILY, WEEKLY, MONTHLY, RANDOM;

        private Instant nextAfter(Instant now, ZoneId zone, Random random) {
            ZonedDateTime local = now.atZone(zone);
            switch (this) {
                case OFF:
                    return null;
                case DAILY:
                    return local.plusDays(1).toInstant();
                case WEEKLY:
                    return local.plusWeeks(1).toInstant();
                case MONTHLY:
                    return local.plusMonths(1).toInstant();
                case RANDOM:
                    return local.plusDays(2 + random.nextInt(13)).toInstant();
                default:
                    throw new AssertionError(this);
            }
        }
    }

    public enum Versions {
        ANY, EARLIER, LATEST;

        boolean includes(boolean latest) {
            return this == ANY || (latest ? this == LATEST : this == EARLIER);
        }
    }

    public static final class Source {
        private final UUID entryId;
        private final int version;

        public Source(UUID entryId, int version) {
            this.entryId = Objects.requireNonNull(entryId);
            if (version <= 0) {
                throw new IllegalArgumentException("A memory recap needs a saved version.");
            }
            this.version = version;
        }

        public UUID entryId() {
            return entryId;
        }

        public int version() {
            return version;
        }

        boolean matches(UUID id, int number) {
            return version == number && entryId.equals(id);
        }
    }

    private final Frequency frequency;
    private final Versions versions;
    private final Instant nextDue;
    private final Source lastSource;
    private final UUID pendingId;

    private MemoryRecapSchedule(Frequency frequency, Versions versions, Instant nextDue,
                                 Source lastSource, UUID pendingId) {
        this.frequency = frequency;
        this.versions = versions;
        this.nextDue = nextDue;
        this.lastSource = lastSource;
        this.pendingId = pendingId;
    }

    public static MemoryRecapSchedule disabled() {
        return new MemoryRecapSchedule(Frequency.OFF, Versions.ANY, null, null, null);
    }

    public Frequency frequency() {
        return frequency;
    }

    public Versions versions() {
        return versions;
    }

    public Instant nextDue() {
        return nextDue;
    }

    public Source lastSource() {
        return lastSource;
    }

    public UUID pendingId() {
        return pendingId;
    }

    public boolean isDue(Instant now) {
        return nextDue != null && !now.isBefore(nextDue);
    }

    public MemoryRecapSchedule withFrequency(Frequency value, Instant now, ZoneId zone, Random random) {
        if (value == frequency) {
            return this;
        }
        return new MemoryRecapSchedule(value, versions, value.nextAfter(now, zone, random), lastSource,
                value == Frequency.OFF ? null : pendingId);
    }

    public MemoryRecapSchedule withVersions(Versions value) {
        return value == versions ? this : new MemoryRecapSchedule(frequency, value, nextDue, lastSource, null);
    }

    /** Advances one due slot. A late check produces at most one recap. */
    public MemoryRecapSchedule advance(Instant now, ZoneId zone, Random random, Revision selected) {
        if (!isDue(now)) {
            return this;
        }
        Instant next = frequency.nextAfter(now, zone, random);
        if (selected == null) {
            return new MemoryRecapSchedule(frequency, versions, next, lastSource, pendingId);
        }
        Source source = new Source(selected.entryId(), selected.number());
        return new MemoryRecapSchedule(frequency, versions, next, source, UUID.randomUUID());
    }

    public MemoryRecapSchedule dismiss(UUID id) {
        return pendingId == null || !pendingId.equals(id) ? this
                : new MemoryRecapSchedule(frequency, versions, nextDue, lastSource, null);
    }

    /** Reads device-local recap state. A journal without this file starts with recaps turned off. */
    public static MemoryRecapSchedule read(Path file) throws IOException {
        if (Files.notExists(file)) {
            return disabled();
        }
        Properties values = new Properties();
        try (InputStream input = Files.newInputStream(file)) {
            values.load(input);
            Frequency frequency = Frequency.valueOf(values.getProperty("frequency"));
            Versions versions = Versions.valueOf(values.getProperty("versions"));
            Instant due = frequency == Frequency.OFF ? null : Instant.parse(values.getProperty("nextDue"));
            String entry = values.getProperty("entry");
            Source last = entry == null ? null : new Source(UUID.fromString(entry),
                    Integer.parseInt(values.getProperty("version")));
            String pending = values.getProperty("pending");
            UUID id = frequency == Frequency.OFF || last == null || pending == null ? null : UUID.fromString(pending);
            return new MemoryRecapSchedule(frequency, versions, due, last, id);
        } catch (IllegalArgumentException | NullPointerException | DateTimeException malformed) {
            throw new IOException("Invalid memory recap settings.", malformed);
        }
    }

    public void write(Path file) throws IOException {
        Properties values = new Properties();
        values.setProperty("frequency", frequency.name());
        values.setProperty("versions", versions.name());
        if (nextDue != null) {
            values.setProperty("nextDue", nextDue.toString());
        }
        if (lastSource != null) {
            values.setProperty("entry", lastSource.entryId().toString());
            values.setProperty("version", Integer.toString(lastSource.version()));
        }
        if (pendingId != null) {
            values.setProperty("pending", pendingId.toString());
        }

        Path destination = file.toAbsolutePath();
        Path directory = Files.createDirectories(destination.getParent());
        Path temporary = Files.createTempFile(directory, "memory-recap-", ".tmp");
        try {
            try (OutputStream output = Files.newOutputStream(temporary)) {
                values.store(output, null);
            }
            Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
