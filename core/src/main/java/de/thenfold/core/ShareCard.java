package de.thenfold.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/** The saved versions of one entry selected for a share card. */
public final class ShareCard {
    private final Revision primaryVersion;
    private final List<Revision> versions;

    private ShareCard(Revision primaryVersion, List<Revision> versions) {
        this.primaryVersion = primaryVersion;
        this.versions = versions;
    }

    /** Use a null additional version for a single-version card. */
    public static ShareCard of(Revision primary, Revision additional) {
        Objects.requireNonNull(primary);
        if (additional == null) {
            return new ShareCard(primary, Collections.singletonList(primary));
        }
        if (!primary.entryId().equals(additional.entryId()) || primary.number() == additional.number()) {
            throw new IllegalArgumentException("Choose different versions of the same entry.");
        }
        List<Revision> ordered = primary.number() < additional.number()
                ? Arrays.asList(primary, additional) : Arrays.asList(additional, primary);
        return new ShareCard(primary, Collections.unmodifiableList(ordered));
    }

    /** Lists the selected versions in the order they were saved. */
    public List<Revision> versions() {
        return versions;
    }

    /** Returns the version to keep when switching back to a single-version card. */
    public Revision primaryVersion() {
        return primaryVersion;
    }

    /** Replaces a selected version, updating the primary selection if it was replaced. */
    public ShareCard withVersion(int position, Revision revision) {
        Objects.requireNonNull(revision);
        if (versions.get(position) != primaryVersion) {
            return of(primaryVersion, revision);
        }
        Revision additional = versions.size() == 1 ? null : versions.get(1 - position);
        return of(revision, additional);
    }

    /** Returns the visible versions that can be used at the given position on the card. */
    public List<Revision> choices(List<Revision> visibleHistory, int position) {
        Revision current = versions.get(position);
        Revision other = versions.size() == 1 ? null : versions.get(1 - position);
        return visibleHistory.stream()
                .filter(revision -> current.entryId().equals(revision.entryId()))
                .filter(revision -> other == null || (position == 0
                        ? revision.number() < other.number() : revision.number() > other.number()))
                .collect(Collectors.toList());
    }
}
