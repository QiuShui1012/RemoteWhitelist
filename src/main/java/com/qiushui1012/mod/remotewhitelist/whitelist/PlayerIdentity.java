package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.util.Objects;
import java.util.UUID;

/**
 * 远程白名单中的单个玩家条目。
 *
 * <p>与游戏内白名单条目的存储方式一致，该身份以 {@linkplain #uuid() uuid} 为键参与
 * 匹配。名字仅作为可读的辅助信息，以及在 uuid 尚缺失时的兜底。</p>
 */
public record PlayerIdentity(String name, UUID uuid) {
    public PlayerIdentity(String name, UUID uuid) {
        this.name = Objects.requireNonNull(name, "name");
        this.uuid = uuid;
    }

    /**
     * 当格式中不含 {@code <uuid>} 且尚未解析完成时可能为 null。
     */
    @Override
    public UUID uuid() {
        return this.uuid;
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }
        return obj instanceof PlayerIdentity(String name1, UUID uuid1)
               && Objects.equals(this.name, name1)
               && Objects.equals(this.uuid, uuid1);
    }

    @Override
    public String toString() {
        return this.uuid != null
            ? this.name + " (" + this.uuid + ")"
            : this.name + " (uuid pending)";
    }
}
