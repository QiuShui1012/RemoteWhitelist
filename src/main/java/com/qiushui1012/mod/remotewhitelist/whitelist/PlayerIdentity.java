package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.util.Objects;
import java.util.UUID;

import org.jspecify.annotations.Nullable;

/**
 * 远程白名单中的单个玩家条目。
 *
 * <p>与游戏内白名单条目的存储方式一致，该身份以 {@linkplain #uuid() UUID} 为键参与
 * 匹配。名字作为可读的辅助信息，并在 UUID 缺失时参与备用匹配。</p>
 */
final class PlayerIdentity {

    private final String name;

    @Nullable
    private final UUID uuid;

    PlayerIdentity(String name, @Nullable UUID uuid) {
        this.name = Objects.requireNonNull(name, "name");
        this.uuid = uuid;
    }

    String name() {
        return this.name;
    }

    /**
     * 当格式中不含 {@code <uuid>} 且尚未解析完成时可能为 null。
     */
    @Nullable
    UUID uuid() {
        return this.uuid;
    }

    @Override
    public boolean equals(@Nullable Object obj) {
        if (this == obj) {
            return true;
        }
        if (!(obj instanceof PlayerIdentity)) {
            return false;
        }
        PlayerIdentity other = (PlayerIdentity) obj;
        return this.name.equals(other.name) && Objects.equals(this.uuid, other.uuid);
    }

    @Override
    public int hashCode() {
        return Objects.hash(this.name, this.uuid);
    }

    @Override
    public String toString() {
        return this.uuid != null
            ? this.name + " (" + this.uuid + ")"
            : this.name + " (uuid pending)";
    }
}
