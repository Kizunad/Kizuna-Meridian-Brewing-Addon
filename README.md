# 炼药

本仓提供 `meridian_brewing` 命名空间下的巫药、巫釜与炼药规则，面向 Minecraft 26.2 Fabric。
服务端规则位于 `server/`，Fabric 世界接线与资源位于 `fabric/`，目录解析和真实玩法验证分别位于
`verification/` 与 `gametest/`。器具的放置模型与枯木染色位于只在客户端加载的 `client/`，真实客户端截图验收位于
`clienttest/`，见 [器具外观与客户端模块](docs/wiki/Client-Models.md)。

单口釜的器具与用法见 [怎么熬药](docs/wiki/How-To-Brew.md)，多方块蓝图见 [药炉图样](docs/wiki/Structures.md)，丹方怎么加、丹药图鉴和丹方来路见 [丹方](docs/wiki/Pills.md)。

状态效果图标、卷轴、阅读背景和熬药式图标的出图和后处理，见 [美术素材](docs/wiki/Art.md)。

本仓依赖相邻工作区的 Framework 与 Technique 协议；Human、Threatening、Damage 和 BS3D 的跨仓入口
只在接口边界处声明，由对应仓库实现。`shared/src/main/resources/data/meridian_brewing/`
保存唯一的功法目录源文件。

本地检查：

```sh
flock "/tmp/kizuna-gradle.lock" -c '"./gradlew" test build --no-daemon'
flock "/tmp/kizuna-gradle.lock" -c '"./gradlew" :gametest:runGametest --no-daemon'
python3 "scripts/check_docs.py"
python3 "scripts/check_data.py"
python3 "scripts/import_bong_models.py" --check
git diff --check
```

改动器具外观后另跑真实客户端截图（命令见 Client-Models.md「真实客户端截图」），截图供人工检查。

本仓当前保留工作区改动，不在实现窗口创建远端或提交代码。

## 构建与测试

不需要维护者用的 kz 脚本。装好 JDK 25，把 [Kizuna-Meridian-Mod-Framework](https://github.com/Kizunad/Kizuna-Meridian-Mod-Framework) 和本仓克隆到同一个目录，在本仓目录运行：

```sh
python3 ../Kizuna-Meridian-Mod-Framework/scripts/siblings.py
./gradlew test
```

`siblings.py` 克隆缺的兄弟仓，并编好编译时要读的别的仓 JAR。GameTest、客户端验收和提 PR 的约定见[参与开发](https://github.com/Kizunad/Kizuna-Meridian-Mod-Framework/blob/main/CONTRIBUTING.md)。
