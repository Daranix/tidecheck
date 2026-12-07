package io.tidecheck.domain;

import java.util.UUID;

/** Conversions for UUID values coming back from native queries (PostgreSQL returns UUID, SQLite text). */
public final class UuidValues {

    private UuidValues() {
    }

    public static UUID from(Object value) {
        if (value instanceof UUID uuid) {
            return uuid;
        }
        if (value instanceof String text) {
            try {
                return UUID.fromString(text);
            } catch (IllegalArgumentException ignored) {
                return null;
            }
        }
        return null;
    }
}
