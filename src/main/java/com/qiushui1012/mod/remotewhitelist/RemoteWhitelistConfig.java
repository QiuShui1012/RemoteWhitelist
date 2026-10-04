package com.qiushui1012.mod.remotewhitelist;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 与白名单 manager 相关的配置值的不可变快照。
 *
 * <p>各平台的配置实现（NeoForge / Forge 的 config spec、Fabric 的 JSON 配置）都产出
 * 该类型，使共享逻辑不必依赖任何平台的配置 API。</p>
 */
public final class RemoteWhitelistConfig {

    private final boolean enabled;
    private final String url;
    private final String format;
    private final int pollIntervalSeconds;
    private final int lookupRetries;
    private final String wsUrl;
    private final String wsApiKey;
    private final List<String> wsEventTypes;
    private final boolean wsReconnect;

    public RemoteWhitelistConfig(boolean enabled, String url, String format, int pollIntervalSeconds,
        int lookupRetries, String wsUrl, String wsApiKey, List<String> wsEventTypes, boolean wsReconnect) {
        this.enabled = enabled;
        this.url = url;
        this.format = format;
        this.pollIntervalSeconds = pollIntervalSeconds;
        this.lookupRetries = lookupRetries;
        this.wsUrl = wsUrl;
        this.wsApiKey = wsApiKey;
        this.wsEventTypes = Collections.unmodifiableList(new ArrayList<>(wsEventTypes));
        this.wsReconnect = wsReconnect;
    }

    public boolean enabled() {
        return this.enabled;
    }

    public String url() {
        return this.url;
    }

    public String format() {
        return this.format;
    }

    public int pollIntervalSeconds() {
        return this.pollIntervalSeconds;
    }

    public int lookupRetries() {
        return this.lookupRetries;
    }

    public String wsUrl() {
        return this.wsUrl;
    }

    public String wsApiKey() {
        return this.wsApiKey;
    }

    public List<String> wsEventTypes() {
        return this.wsEventTypes;
    }

    public boolean wsReconnect() {
        return this.wsReconnect;
    }
}
