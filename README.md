# RemoteWhitelist

RemoteWhitelist 让 Minecraft 服务器通过 HTTP 获取远程白名单，并可在收到 WebSocket 事件时刷新名单。开启原版白名单后，玩家通过原版或远程白名单中的任意一项检查即可登录。

## 构建

[构建矩阵](settings.json) 列出各加载器的构建目标。[主工程](versions/mainProject) 使用 [共享源码](src/main/java)，其他目标通过[版本图](build.gradle)继承源码和平台专用文件。每个目标的 `gradle.properties` 分别定义编译所用的游戏版本与运行时兼容范围。

构建所有目标需要 JDK 8、17、21 和 25。在 Windows 上执行 `./gradlew.bat build --console=plain`，在 Linux 上执行 `./gradlew build --console=plain`。单独构建某个目标时，可使用 `./gradlew.bat :26.3-fabric:build --console=plain`。

## 开发规范

[AGENTS.md](AGENTS.md) 是规范入口。各专题按任务类型划分：

- [工作流程、错误处理与测试](docs/rules/workflow.md)
- [代码检索与审查](docs/rules/exploration-and-review.md)
- [编码与设计](docs/rules/coding-and-design.md)
- [Java 与 Gradle](docs/rules/java-and-gradle.md)
- [语言与文风](docs/rules/language-and-style.md)
- [提交与版本控制](docs/rules/version-control.md)
- [前端开发](docs/rules/frontend.md)
