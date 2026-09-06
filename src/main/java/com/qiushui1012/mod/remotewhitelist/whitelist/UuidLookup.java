package com.qiushui1012.mod.remotewhitelist.whitelist;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 把玩家名字解析为 uuid。实现基于原版服务端的 authlib 服务（profile cache /
 * profile repository），而不是自行向 Mojang 发起请求。
 */
public interface UuidLookup {

    /**
     * 解析给定的名字。返回的 map 为每个成功解析的名字包含一个条目；未知（或无法
     * 查询）的名字不出现在 map 中。
     */
    Map<String, UUID> resolve(List<String> names);
}
