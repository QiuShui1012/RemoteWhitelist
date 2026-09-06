package com.qiushui1012.mod.remotewhitelist.util;

import java.util.UUID;

import javax.annotation.Nullable;

/** JSON 接口里常见的宽松 UUID 解析工具。 */
public final class Uuids {
    private Uuids() {
    }

    /**
     * 解析 UUID，支持标准（8-4-4-4-12）与紧凑（32 位十六进制，Mojang 名字转 UUID
     * 接口的返回形式）两种写法。不是合法 UUID 时返回 {@code null}。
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
