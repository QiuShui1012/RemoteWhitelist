package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.util.Objects;
import java.util.UUID;

/**
 * A single player entry of the remote whitelist.
 *
 * <p>The identity is keyed by the {@linkplain #uuid() uuid} for matching against the
 * vanilla whitelist, mirroring how the game stores whitelist entries. The name is kept
 * as a human-readable side channel and as the fallback while a uuid is still missing.
 */
public final class PlayerIdentity {
    private final String name;
    private final UUID uuid;

    public PlayerIdentity(String name, UUID uuid) {
        this.name = Objects.requireNonNull(name, "name");
        this.uuid = uuid;
    }

    public String name() {
        return name;
    }

    /** May be null when the format has no {@code <uuid>} and resolution is still pending. */
    public UUID uuid() {
        return uuid;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        return obj instanceof PlayerIdentity other
            && Objects.equals(name, other.name)
            && Objects.equals(uuid, other.uuid);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, uuid);
    }

    @Override
    public String toString() {
        return uuid != null ? name + " (" + uuid + ")" : name + " (uuid pending)";
    }
}
