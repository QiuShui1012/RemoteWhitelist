package com.qiushui1012.mod.remotewhitelist.util;

import java.util.UUID;

import javax.annotation.Nullable;

/** UUID parsing helpers for the lenient forms found in JSON APIs. */
public final class Uuids {
    private Uuids() {
    }

    /**
     * Parses a uuid in either canonical (8-4-4-4-12) or compact (32 hex digits, as
     * returned by Mojang's name-to-uuid API) form. Returns {@code null} for anything
     * that is not a valid uuid.
     */
    @Nullable
    public static UUID tryParse(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.length() == 32 && value.indexOf('-') < 0) {
            StringBuilder canonical = new StringBuilder(36);
            canonical.append(value, 0, 8).append('-');
            canonical.append(value, 8, 12).append('-');
            canonical.append(value, 12, 16).append('-');
            canonical.append(value, 16, 20).append('-');
            canonical.append(value, 20, 32);
            value = canonical.toString();
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
