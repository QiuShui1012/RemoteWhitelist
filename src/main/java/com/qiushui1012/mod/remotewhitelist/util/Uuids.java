package com.qiushui1012.mod.remotewhitelist.util;

import java.util.UUID;

import org.jspecify.annotations.Nullable;

/** 在各个 JDK 上按相同的格式读取玩家 UUID。 */
public final class Uuids {
    // 部分 JDK 的 UUID.fromString 也接受缩短的分段，需先检查每一段的位数。
    private static final java.util.regex.Pattern STANDARD = java.util.regex.Pattern.compile(
        "[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");

    private Uuids() {
    }

    /** 接受标准 UUID 和 Mojang 返回的 32 位紧凑写法，格式无效时返回 {@code null}。 */
    @Nullable
    public static UUID tryParse(@Nullable String raw) {
        if (raw == null) {
            return null;
        }
        String value = raw.trim();
        if (value.length() == 32) {
            value = new StringBuilder(36)
                .append(value, 0, 8).append('-')
                .append(value, 8, 12).append('-')
                .append(value, 12, 16).append('-')
                .append(value, 16, 20).append('-')
                .append(value, 20, 32).toString();
        }
        return Uuids.STANDARD.matcher(value).matches() ? UUID.fromString(value) : null;
    }
}
