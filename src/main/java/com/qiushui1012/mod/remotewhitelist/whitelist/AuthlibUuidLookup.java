package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 由原版服务端 authlib 服务支撑的 {@link UuidLookup}。
 *
 * <p>1.21.x 上服务端的 {@code GameProfileCache} 会在后台执行器里通过游戏资料库解析
 * 未知名字；26.x 上则直接查询资料库。两者都复用服务端自身的缓存，而不是单独向
 * Mojang 发起 HTTP 请求。</p>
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
        int total = names.size();
        int done = 0;
        for (String name : names) {
            done++;
            if (done == total || (done % 10 == 0 && done < total)) {
                AuthlibUuidLookup.LOGGER.info(
                    "Resolving player names against the profile services: {}/{}", done, total);
            }
            if (this.absent.containsKey(name)) {
                continue;
            }
            Optional<UUID> uuid = this.lookup(name);
            if (uuid.isPresent()) {
                result.put(name, uuid.get());
            } else {
                this.absent.put(name, Boolean.TRUE);
                AuthlibUuidLookup.LOGGER.warn(
                    "No uuid could be resolved for player '{}' through the server's profile services", name);
            }
        }
        return result;
    }

    private Optional<UUID> lookup(String name) {
        //#if MC >= 26_01_02
        //$$ // 资料库会在调用线程上同步应答。
        //$$ java.util.List<UUID> found = new java.util.ArrayList<>();
        //$$ com.mojang.authlib.GameProfileRepository repository = this.server.services().profileRepository();
        //$$ try {
        //$$     repository.findProfilesByNames(new String[]{name.toLowerCase(java.util.Locale.ROOT)},
        //$$         new com.mojang.authlib.ProfileLookupCallback() {
        //$$             @Override
        //$$             public void onProfileLookupSucceeded(String profileName, UUID profileId) {
        //$$                 found.add(profileId);
        //$$             }
        //$$
        //$$             @Override
        //$$             public void onProfileLookupFailed(String profileName, Exception exception) {
        //$$                 AuthlibUuidLookup.LOGGER.warn(
        //$$                     "Profile lookup failed for player '{}': {}", profileName, exception.toString());
        //$$             }
        //$$         });
        //$$ } catch (RuntimeException e) {
        //$$     AuthlibUuidLookup.LOGGER.warn("Profile lookup threw for player '{}': {}", name, e.toString());
        //$$ }
        //$$ return found.isEmpty() ? Optional.empty() : Optional.of(found.get(0));
        //#else
        try {
            return Objects.requireNonNull(this.server.getProfileCache()).getAsync(name).join()
                .map(com.mojang.authlib.GameProfile::getId);
        } catch (RuntimeException e) {
            AuthlibUuidLookup.LOGGER.warn("Profile lookup threw for player '{}': {}", name, e.toString());
            return Optional.empty();
        }
        //#endif
    }
}
