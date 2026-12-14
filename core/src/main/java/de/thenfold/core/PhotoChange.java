package de.thenfold.core;

import java.util.Objects;

public enum PhotoChange {
    NONE, ADDED, REMOVED, REPLACED;

    /** A new entry has no previous version or photo. */
    public static PhotoChange between(Revision before, Revision after) {
        String oldKey = before == null ? null : before.photoKey();
        if (Objects.equals(oldKey, after.photoKey())) {
            return NONE;
        }
        if (oldKey == null) {
            return ADDED;
        }
        return after.hasPhoto() ? REPLACED : REMOVED;
    }
}
