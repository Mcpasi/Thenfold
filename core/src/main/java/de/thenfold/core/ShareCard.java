package de.thenfold.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/** The saved versions of one entry selected for a share card. */
public final class ShareCard {
    private final List<Revision> versions;

    private ShareCard(List<Revision> versions) {
        this.versions = versions;
    }

    /** Use a null second version for a single-version card. */
    public static ShareCard of(Revision first, Revision second) {
        Objects.requireNonNull(first);
        if (second == null) {
            return new ShareCard(Collections.singletonList(first));
        }
        if (!first.entryId().equals(second.entryId()) || first.number() == second.number()) {
            throw new IllegalArgumentException("Choose different versions of the same entry.");
        }
        List<Revision> ordered = first.number() < second.number()
                ? Arrays.asList(first, second) : Arrays.asList(second, first);
        return new ShareCard(Collections.unmodifiableList(ordered));
    }

    /** Lists the selected versions in the order they were saved. */
    public List<Revision> versions() {
        return versions;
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
