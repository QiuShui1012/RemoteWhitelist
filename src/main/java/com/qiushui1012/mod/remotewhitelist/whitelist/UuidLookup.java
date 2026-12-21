package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 将玩家名转换为 UUID，供未提供 UUID 的白名单模板使用。 */
public interface UuidLookup {

    /**
     * 解析给定的玩家名字。
     *
     * @param names 待解析的玩家名字
     * @return 仅包含成功解析结果的名字与 UUID 映射
     */
    Map<String, UUID> resolve(List<String> names);
}
