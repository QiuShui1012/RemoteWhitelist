package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.server.MinecraftServer;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/**
 * 由原版服务端 authlib 服务支撑的 {@link UuidLookup}。
 *
 * <p>本类复用服务端自身的资料库（profile repository）来解析名字，而不是单独向
 * Mojang 发起 HTTP 请求。某个名字解析失败时按构造参数重试若干次（默认由配置
 * {@code lookupRetries} 决定）。</p>
 *
 * <p>authlib 的接口在目标版本区间里换过三次：1.19.4 及更早的
 * {@code findProfilesByNames} 需要一个 {@code Agent} 参数，并且回调接收
 * {@code GameProfile}；1.20.2–1.20.6 去掉了 {@code Agent}，但回调仍接收
 * {@code GameProfile}；1.21.x 起回调改为接收名字与 uuid，资料库也要从
 * {@code MinecraftServer#services()} 取。三者在下面分别处理。</p>
 */
public final class AuthlibUuidLookup implements UuidLookup {

    private static final Logger LOGGER = LogManager.getLogger(AuthlibUuidLookup.class);

    private final MinecraftServer server;
    private final int retries;
    private final Map<String, Boolean> absent = new ConcurrentHashMap<>();

    public AuthlibUuidLookup(MinecraftServer server, int retries) {
        this.server = server;
        this.retries = Math.max(0, retries);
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
            Optional<UUID> uuid = this.lookupWithRetries(name);
            if (uuid.isPresent()) {
                result.put(name, uuid.get());
            } else {
                this.absent.put(name, Boolean.TRUE);
                AuthlibUuidLookup.LOGGER.warn(
                    "No uuid could be resolved for player '{}' after {} attempt(s) through the server's profile services",
                    name, this.retries + 1);
            }
        }
        return result;
    }

    private Optional<UUID> lookupWithRetries(String name) {
        Optional<UUID> uuid = this.lookup(name);
        for (int attempt = 1; !uuid.isPresent() && attempt <= this.retries; attempt++) {
            AuthlibUuidLookup.LOGGER.info(
                "Retrying uuid lookup for player '{}' (attempt {}/{})", name, attempt, this.retries);
            try {
                Thread.sleep(500L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            }
            uuid = this.lookup(name);
        }
        return uuid;
    }

    private Optional<UUID> lookup(String name) {
        List<UUID> found = new ArrayList<>();
        String query = name.toLowerCase(Locale.ROOT);
        // 1.21.9 起资料库改由 MinecraftServer.services() 提供，GameProfile 也换成了 record。
        //#if MC >= 1_21_09
        // 资料库会在调用线程上同步应答。
        com.mojang.authlib.GameProfileRepository repository = this.server.services().profileRepository();
        try {
            repository.findProfilesByNames(new String[]{query},
                new com.mojang.authlib.ProfileLookupCallback() {
                    @Override
                    public void onProfileLookupSucceeded(String profileName, UUID profileId) {
                        found.add(profileId);
                    }

                    @Override
                    public void onProfileLookupFailed(String profileName, Exception exception) {
                        AuthlibUuidLookup.LOGGER.warn(
                            "Profile lookup failed for player '{}': {}", profileName, exception.toString());
                    }
                });
        } catch (RuntimeException e) {
            AuthlibUuidLookup.LOGGER.warn("Profile lookup threw for player '{}': {}", name, e.toString());
        }
        //#elseif MC >= 1_20_02
        //$$ com.mojang.authlib.GameProfileRepository repository = this.server.getProfileRepository();
        //$$ try {
        //$$     repository.findProfilesByNames(new String[]{query},
        //$$         new com.mojang.authlib.ProfileLookupCallback() {
        //$$             @Override
        //$$             public void onProfileLookupSucceeded(com.mojang.authlib.GameProfile profile) {
        //$$                 found.add(profile.getId());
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
        //#else
        //$$ com.mojang.authlib.GameProfileRepository repository = this.server.getProfileRepository();
        //$$ try {
        //$$     repository.findProfilesByNames(new String[]{query},
        //$$         com.mojang.authlib.Agent.MINECRAFT,
        //$$         new com.mojang.authlib.ProfileLookupCallback() {
        //$$             @Override
        //$$             public void onProfileLookupSucceeded(com.mojang.authlib.GameProfile profile) {
        //$$                 found.add(profile.getId());
        //$$             }
        //$$
        //$$             @Override
        //$$             public void onProfileLookupFailed(com.mojang.authlib.GameProfile profile, Exception exception) {
        //$$                 AuthlibUuidLookup.LOGGER.warn(
        //$$                     "Profile lookup failed for player '{}': {}", name, exception.toString());
        //$$             }
        //$$         });
        //$$ } catch (RuntimeException e) {
        //$$     AuthlibUuidLookup.LOGGER.warn("Profile lookup threw for player '{}': {}", name, e.toString());
        //$$ }
        //#endif
        return found.isEmpty() ? Optional.empty() : Optional.of(found.get(0));
    }
}
