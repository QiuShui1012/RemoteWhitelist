package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Resolves player names to uuids. Implementations back onto the vanilla server's
 * authlib services (profile cache / profile repository) instead of issuing their
 * own requests to Mojang.
 */
public interface UuidLookup {

    /**
     * Resolves the given names. The returned map contains an entry for every name
     * that could be resolved; names that are unknown (or that could not be looked
     * up) are absent from the map.
     */
    Map<String, UUID> resolve(List<String> names);
}
