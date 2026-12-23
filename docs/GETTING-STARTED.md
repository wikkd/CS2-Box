<!-- generated-by: gsd-doc-writer -->
# CS2-Box 快速入门

> 5 分钟跑起来 CS2-Box 客户端 + 体验一次开箱。详细的开发配置见 [docs/DEVELOPMENT.md](./DEVELOPMENT.md),架构见 [docs/ARCHITECTURE.md](./ARCHITECTURE.md)。

## 前置要求

| 要求 | v1_21_1 | v26_1_2 / v26_2 | forge_1_20_1 / forge_1_18_2 | fabric_1_21_1 |
|---|---|---|---|---|
| Java JDK | 21 | 25(`--enable-preview`) | 17 | 21 |
| Minecraft | 1.21.1 | 26.1.2 / 26.2 | 1.20.1 / 1.18.2 | 1.21.1 |
| NeoForge / Forge / Fabric | 21.1.248+ | 26.1.2.109 / 26.2.0.59(loader 11+) | MinecraftForge 47.4.22 / 40.3.0 | Fabric Loader 0.16.14 |
| Gradle | 9.5.1(wrapper 自动下载) | 同左 | 同左 | 同左 |
| NeoGradle / ForgeGradle / Loom | 7.1.38 | 7.1.38 | ForgeGradle 7.0.31 | Loom 1.17.21 |

另有 `forge_26_1_2` / `forge_26_2`（Java 25）与 `fabric_26_1_2`（Java 25，**无** `--enable-preview`）两个 26.x 平台，版本要求同 26.x 线。Java 版本必须与平台对应。Gradle Wrapper 自动下载对应 Gradle 版本。

验证 Java:

```bash
java -version  # v1_21_1 应输出 21.x.x;v26_1_2 应输出 25.x.x
```

## 安装步骤

1. **克隆仓库**:

```bash
git clone https://github.com/wikkd/CS2-Box.git
cd CS2-Box
```

2. **选择活动版本**(默认 `1.21.1`,便于 IDEA 直接导入):

编辑 `gradle.properties`:

```properties
active_versions=1.21.1  # 可选:1.21.1 / 26.1.2 / 26.2 / forge-26.1.2 / forge-26.2 / forge-1.20.1 / forge-1.18.2 / fabric-1.21.1 / fabric-26.1.2
```

3. **验证 Gradle Wrapper**:

```bash
./gradlew --version
```

4. **构建项目**:

```bash
./gradlew build
```

成功构建后,JAR 位于 `v1_21_1/build/libs/csgobox-1.21.1-2.1.1.jar` 或 `v26_1_2/build/libs/csgobox-26.1.2-2.1.1.jar`（Forge 平台为 `csgobox-forge-<mc>-2.1.1.jar`,1.20.1 / 1.18.2 发布产物为 `-srg.jar` 重映射版;Fabric 平台为 `csgobox-fabric-<mc>-2.1.1.jar`,见 [DEVELOPMENT.md](./DEVELOPMENT.md)）。

## 首次运行

### 启动开发客户端

```bash
# v1_21_1(默认，与 gradle.properties 的 active_versions 一致)
./gradlew :v1_21_1:runClient

# v26_1_2
./gradlew :v26_1_2:runClient
```

启动后:

1. 创建或加载一个世界
2. 用 `/give @p csgobox:csgo_box` 获取一个宝箱
3. 用 `/give @p csgobox:csgo_key0 3` 获取 3 把铁钥匙
4. 手持宝箱右键打开预览界面(2 行 × 10 列物品网格)
5. 放入对应钥匙,点开启按钮开始滚动动画

### 启动专用服务端

```bash
./gradlew :v1_21_1:runServer   # 或 :v26_1_2:runServer
```

服务端启动后,从客户端连接 `localhost:25565` 即可加入带模组的世界。

## 常用命令(`/csbox)

| 命令 | 功能 |
|---|---|
| `/csbox help`（或直接 `/csbox`）| 帮助文本，含网页配置工具与「打开教程文件夹」/「在线教程」的可点击链接（全员可用，无需 OP）|
| `/csbox editor` | 打开网页配置工具（与 help 中的链接相同，保留兼容入口）|
| `/csbox info` / `/csbox info error` | 列出箱子与加载错误 / 仅显示加载错误;加 `<箱子ID>` 查看详情 |
| `/give @p csgobox:csgo_box` | 发放箱子(vanilla);用 `csgobox:box_id` 组件覆盖指定箱子 |
| `/csbox reload` | 重新加载 `config/csbox/*.json` 箱子定义 |

详细命令列表见 `command/CsboxCommand.java`。

## 常见配置问题

### Java 版本不匹配

**症状**:构建失败,提示 `Unsupported class file major version` 或 `release version N not supported`。

**解决**:确保当前 Java 版本与目标平台一致。

```bash
# macOS 切换
export JAVA_HOME=$(/usr/libexec/java_home -v 21)  # 或 25

# 检查
java -version
```

### Gradle 内存不足

**症状**:macOS 上构建卡住或 OOM。

**解决**:在 `gradle.properties` 中调整:

```properties
org.gradle.jvmargs=-Xmx3G
org.gradle.daemon=false
```

### 配置不生效

**症状**:修改 `config/csgobox.toml` 后游戏里没变化。

**解决**:

- TOML:`/reload` 命令或重启游戏
- JSON:`config/csbox/*.json` 改动执行 `/csbox reload` 生效(文件监听也会自动重载,300ms 防抖)

### 配方加载失败

**症状**:日志出现 `Pack version declaration mismatch` 或 `Couldn't parse data file 'csgobox:csgo_key*'`。

**解决**:26.x 五平台(`v26_1_2` / `v26_2` / `forge_26_1_2` / `forge_26_2` / `fabric_26_1_2`)的 `pack.mcmeta` 必须用 `supported_formats` 字段(无 `min_format`/`max_format`,否则 Forge 26.x 资源重载失败并报 `LootModifierManager`);csgo_key 配方的 `ingredients` 字段必须用裸字符串(不是 `{"item": ...}` 包装,五平台各需副本)。

## 下一步

- 阅读 [docs/ARCHITECTURE.md](./ARCHITECTURE.md) 了解模块拓扑与渲染管线
- 阅读 [docs/CONFIGURATION.md](./CONFIGURATION.md) 查看完整配置选项
- 阅读 [docs/TESTING.md](./TESTING.md) 了解如何运行集成测试
- 查看 [docs/CONFIGURATION.md](./CONFIGURATION.md) §3 学习箱子数据格式（普通箱需自行创建 JSON）
- 在 [CHANGELOG.md](../CHANGELOG.md) 查看版本进度
