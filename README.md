# RemoteWhitelist

RemoteWhitelist 让 Minecraft 服务器通过 HTTP 获取远程白名单，并可在收到 WebSocket 事件时刷新名单。开启原版白名单后，玩家通过原版或远程白名单中的任意一项检查即可登录。

## Forge 和 NeoForge 配置迁移

所有 Forge 和 NeoForge 版本都从服务器实例的 `config/remotewhitelist-server.toml` 读取白名单配置。加载器不会将这份配置同步给客户端。同一实例下的所有存档共用一份配置。Fabric 继续使用 `config/remotewhitelist.json`。

从旧版升级时，请在首次启动前停服并备份配置。模组不会自动迁移存档中的文件。

1. 检查 `<存档目录>/serverconfig/remotewhitelist-server.toml`。如果该文件存在，请将它移到实例的 `config/` 目录并保留文件名。目标文件已存在时，请手动合并所需设置，避免覆盖。仅有实例配置的服务器无需移动文件。
2. 如果旧版曾使用 `wsApiKey`，请在 WebSocket 服务端撤销旧密钥，将新密钥只写入实例配置，并清理旧存档和配置模板中的密钥。旧版可能已在玩家登录时同步过该值。
3. 启动服务器，使用 `/remotewhitelist status` 确认白名单刷新成功。`/remotewhitelist reload` 只会重新拉取名单，修改配置后需要重启服务器。

## WebSocket 订阅

同时配置白名单 `url` 和 `wsUrl` 后，模组会在每次连接成功时发送 `{"type":"subscribe"}`。如果 `wsEventTypes` 非空，消息还会包含按配置顺序去重的 `events` 数组。服务端只推送消息时，请将 `wsSubscribe` 设为 `false`。设置 `wsApiKey` 后，模组会同时发送 `Authorization: Bearer <key>` 和 `X-API-Key: <key>` 请求头，建议使用 `wss://`。

`{"type":"event","event":"whitelist.changed"}`、`{"type":"whitelist.changed"}`、`{"event":"whitelist.changed"}` 和纯文本 `whitelist.changed` 都能匹配同一事件。`wsEventTypes` 留空时接收所有业务事件。`subscribed`、`pong` 和 `error` 类型的控制消息不会触发刷新。单条文本消息的 UTF-8 编码超过 64 KiB 时，客户端会断开连接并按 `wsReconnect` 设置决定是否重连。

## 构建

[构建矩阵](settings.json) 列出各加载器的构建目标。[主工程](versions/mainProject) 使用 [共享源码](src/main/java)，其他目标通过[版本图](build.gradle)继承源码和平台专用文件。每个目标的 `gradle.properties` 分别定义编译所用的游戏版本与运行时兼容范围。

1.14 至 1.19 的 Fabric 和 Forge 目标用 `.x` 标识版本系列。26.1 至 26.3 使用 `26.3` 构件，26.4 系列使用 `26.4.1` 构件。Forge 1.14.4 需要安装 [MixinBootstrap](https://modrinth.com/mod/mixinbootstrap)，否则远程白名单无法参与登录检查。

构建所有目标需要 JDK 8、17、21 和 25。Gradle 可从 `JAVA_HOME_8_X64`、`JAVA_HOME_17_X64`、`JAVA_HOME_21_X64`、`JAVA_HOME_25_X64` 读取各版本的安装目录。在 Windows 上执行 `./gradlew.bat build --console=plain`，在 Linux 上执行 `./gradlew build --console=plain`。单独构建某个目标时，可使用 `./gradlew.bat :26.4.1-fabric:build --console=plain`。

## 开发规范

[AGENTS.md](AGENTS.md) 是规范入口。各专题按任务类型划分：

- [工作流程、错误处理与测试](docs/rules/workflow.md)
- [代码检索与审查](docs/rules/exploration-and-review.md)
- [编码与设计](docs/rules/coding-and-design.md)
- [Java 与 Gradle](docs/rules/java-and-gradle.md)
- [语言与文风](docs/rules/language-and-style.md)
- [提交与版本控制](docs/rules/version-control.md)
- [前端开发](docs/rules/frontend.md)
