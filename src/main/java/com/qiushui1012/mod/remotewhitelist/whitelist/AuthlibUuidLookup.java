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
 * 用服务器的 authlib 资料库查询玩家 UUID。失败时按 {@code lookupRetries} 限制重试次数。
 * 1.20 起查询不再接收 {@code Agent}，1.21.9 起成功回调直接提供玩家名和 UUID。
 */
public final class AuthlibUuidLookup implements UuidLookup {

    private static final Logger LOGGER = LogManager.getLogger(AuthlibUuidLookup.class);

    private final MinecraftServer server;
    private final int retries;
    private final Map<String, Boolean> absent = new ConcurrentHashMap<>();

    /**
     * 创建服务端资料库解析器。
     *
     * @param server 提供资料库的 Minecraft 服务端
     * @param retries 每个名字在首次查询失败后的重试次数
     */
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
