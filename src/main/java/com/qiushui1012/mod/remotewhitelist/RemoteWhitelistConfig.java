package com.qiushui1012.mod.remotewhitelist;

import com.qiushui1012.mod.remotewhitelist.whitelist.WhitelistRefresh;
import com.qiushui1012.mod.remotewhitelist.whitelist.WsReloader;

/** 各加载器在服务器启动时读取配置快照，后台刷新任务无需访问平台配置接口。 */
final class RemoteWhitelistConfig implements WhitelistRefresh.Settings {

    private final boolean enabled;
    private final String url;
    private final String format;
    private final int pollIntervalSeconds;
    final int lookupRetries;
    final WsReloader.Settings subscription;

    RemoteWhitelistConfig(boolean enabled, String url, String format, int pollIntervalSeconds,
        int lookupRetries, WsReloader.Settings subscription) {
        this.enabled = enabled && !url.trim().isEmpty();
        this.url = url;
        this.format = format;
        this.pollIntervalSeconds = pollIntervalSeconds;
        this.lookupRetries = lookupRetries;
        this.subscription = subscription;
    }

    @Override
    public boolean enabled() {
        return this.enabled;
    }

    @Override
    public String url() {
        return this.url;
    }

    @Override
    public String format() {
        return this.format;
    }

    @Override
    public int pollIntervalSeconds() {
        return this.pollIntervalSeconds;
    }
}
