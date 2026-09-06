package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * {@link UuidLookup} backed by the vanilla server's authlib services.
 *
 * <p>On 1.21.x the server's {@code GameProfileCache} resolves unknown names through
 * the game profile repository on the background executor; on 26.x the repository is
 * queried directly. Both reuse the server's own caches instead of issuing separate
 * HTTP requests to Mojang.</p>
 */
public final class AuthlibUuidLookup implements UuidLookup {

    private static final Logger LOGGER = LoggerFactory.getLogger(AuthlibUuidLookup.class);

    private final MinecraftServer server;
    private final Map<String, Boolean> absent = new ConcurrentHashMap<>();

    public AuthlibUuidLookup(MinecraftServer server) {
        this.server = server;
    }

    @Override
    public Map<String, UUID> resolve(List<String> names) {
        Map<String, UUID> result = new LinkedHashMap<>();
        for (String name : names) {
            if (absent.containsKey(name)) {
                continue;
            }
            //#if MC >= 26_01_02
            //$$ Optional<UUID> uuid = lookupOn26(name);
            //#else
            Optional<UUID> uuid = lookupOn121(name);
            //#endif
            if (uuid.isPresent()) {
                result.put(name, uuid.get());
            } else {
                absent.put(name, Boolean.TRUE);
                LOGGER.warn("No uuid could be resolved for player '{}' through the server's profile services", name);
            }
        }
        return result;
    }

    //#if MC >= 26_01_02
    //$$ private Optional<UUID> lookupOn26(String name) {
    //$$     // The profile repository answers synchronously on the calling thread.
    //$$     List<UUID> found = new ArrayList<>();
    //$$     com.mojang.authlib.GameProfileRepository repository = server.services().profileRepository();
    //$$     try {
    //$$         repository.findProfilesByNames(new String[]{name.toLowerCase(java.util.Locale.ROOT)},
    //$$             new com.mojang.authlib.ProfileLookupCallback() {
    //$$                 @Override
    //$$                 public void onProfileLookupSucceeded(String profileName, UUID profileId) {
    //$$                     found.add(profileId);
    //$$                 }
    //$$
    //$$                 @Override
    //$$                 public void onProfileLookupFailed(String profileName, Exception exception) {
    //$$                     LOGGER.warn("Profile lookup failed for player '{}': {}", profileName, exception.toString());
    //$$                 }
    //$$             });
    //$$     } catch (RuntimeException e) {
    //$$         LOGGER.warn("Profile lookup threw for player '{}': {}", name, e.toString());
    //$$     }
    //$$     return found.isEmpty() ? Optional.empty() : Optional.of(found.get(0));
    //$$ }
    //#else
    private Optional<UUID> lookupOn121(String name) {
        try {
            return server.getProfileCache().getAsync(name).join().map(com.mojang.authlib.GameProfile::getId);
        } catch (RuntimeException e) {
            LOGGER.warn("Profile lookup threw for player '{}': {}", name, e.toString());
            return Optional.empty();
        }
    }
    //#endif
}
