# TACZ-CSGO

基于 [TaCZ Refabricated (Unofficial)](https://github.com/q14433686-arch/TaCZ_Refabricated_Unofficial) 的 Fabric 枪械模组，加上一套 CS2 风格的玩法：CS2 武器数据、回合制竞技场（经济、购买、C4 安放与拆除、护甲、投掷物），以及让 Paper/Folia 服务端权威处理开火与伤害的服务端插件。

## 仓库结构

| 目录 | 内容 | 运行在 |
| --- | --- | --- |
| `TACZ-Refabricated-26.3/` | 客户端模组，Minecraft 26.3 | Fabric 客户端 |
| `TACZ-Refabricated-26.1.2/` | 客户端模组，Minecraft 26.1.2（与 26.3 线功能同步） | Fabric 客户端 |
| `TACZ-Server-Bridge/` | `YG-TACZServerBridge`：服务端权威的开火、换弹、伤害、投掷物、C4 与工作台合成 | Paper / Folia 插件 |
| `YG-CSGOArena/` | `YG-CSGOArena`：CS2 竞技场，包括房间、回合、经济、购买菜单与比分 | Paper / Folia 插件 |
| `TACZ-Folia-Plugin/` | `YG-TACZProtect`：付费的枪械伤害保护（SQLite 存储，Vault / PlayerPoints 付款） | Paper / Folia 插件 |
| `cs2-weapon-schema-v3/` | CS2 武器数据（伤害、射速、精度、护甲）与生成脚本，客户端和 Bridge 共用 | 数据 |

`PROTOCOL_ACTION_TIMELINE.md` 说明 Bridge 与客户端之间的 `tacz:s2c_action_timeline` 动作时间线协议。

## 构建

需要 **JDK 25**。每个子工程都自带 Gradle Wrapper，所有依赖都从公开仓库下载，不需要任何本地 jar。

一条命令构建全部子工程，并把发布用的 jar 收集到 `dist/`：

```bash
./build-all.sh
```

常用参数：

- `--skip-clients`：只构建服务端插件（客户端模组最耗时）
- `--skip-tests`：只打包，不跑测试
- `--`：之后的参数原样传给每次 Gradle 调用，例如 `./build-all.sh -- -PmarketTaxApiJar=/path/YG-MarketTax.jar`

也可以单独构建某个子工程，在它的目录里执行 `./gradlew build`，产物在 `build/libs/`。注意 Bridge 编译时依赖竞技场插件的 jar，单独构建 Bridge 之前要先在 `YG-CSGOArena` 里执行一次 `./gradlew shadowJar`。

可选的 Gradle 属性：

| 属性 | 作用 |
| --- | --- |
| `-PserverApiJar=<jar>` | 用本地的服务端 API jar（例如自建的 Folia 分支）代替 `paper-api` |
| `-PpaperApiVersion=<版本>` | 换用其他版本的 `io.papermc.paper:paper-api` |
| `-PmarketTaxApiJar=<jar>` | 竞技场插件：YG-MarketTax 的 API jar（也可直接放到 `YG-CSGOArena/libs/YG-MarketTax-api.jar`） |
| `-PprotocolLibJar=<jar>` | Bridge：用本地 ProtocolLib jar 代替 Maven 上的 5.3.0 |
| `-PoutputDir=<目录>` | 插件构建完成后，把 jar 复制到该目录 |
| `-PasciiBuildDir=<目录>` | Windows 且仓库路径含中文时，把构建输出放到纯 ASCII 路径下 |

YG-MarketTax 是我们服务器专用的可选插件，一般用不到：没有它的 API jar 时，竞技场插件编译 `YG-CSGOArena/compat-stubs/` 中的替身，构建出的 jar 照常可用，经济走 Vault。

## 部署

**服务端**（Paper 或 Folia 26.3，Java 25）：

1. 安装 [ProtocolLib](https://github.com/dmulloy2/ProtocolLib) 的 26.3 兼容版本（Bridge 的必需前置）。
2. 把 `dist/` 中的 `YG-CSGOArena-*.jar` 和 `YG-TACZServerBridge-*.jar` 放进 `plugins/`；需要伤害保护时再加 `YG-TACZProtect-*.jar`（付款需要 Vault 或 PlayerPoints）。
3. 启动一次生成配置文件，按需修改后重启。

可选联动：Residence、GSit、PlaceholderAPI 等，插件检测到才会启用对应功能。

竞技场的官方奖励和押注需要一个经济插件：装 Vault 加任意经济插件（EssentialsX、CMI 等）即可，也支持我们自用的 YG-MarketTax。由 `config.yml` 的 `economy-provider` 选择（默认 `auto`）。没有经济插件时比赛照常进行，只是不发奖励、不能开押注房间。

**客户端**（Fabric）：把对应版本的 `TACZ-Refabricated-*.jar` 放进 `mods/`，同时需要 Fabric API 和 [Forge Config API Port](https://modrinth.com/mod/forge-config-api-port)。

## 开发

- 客户端开发环境：在客户端目录执行 `./gradlew runClient`。
- 插件的单元测试随 `./gradlew build` 一起运行；每次推送和 Pull Request 都会由 GitHub Actions 执行 `./build-all.sh`。
- 修改客户端功能时，请同时修改 26.3 和 26.1.2 两条线。
- 修改 `cs2-weapon-schema-v3/` 中的武器数据后，要提升 `weapons.json` 中的 `data_revision`，已部署的服务端才会重新读取。
- `TACZ-Refabricated-26.3/scripts/pack_audit.py` 可以静态检查枪包的资源引用；`TACZ-Server-Bridge/extract_*.mjs` 用于从枪包重新生成 Bridge 的枪械元数据。

## 许可证

- 客户端模组基于 TACZ，使用 GPL-3.0，见 `TACZ-Refabricated-*/LICENSE` 与 `THIRD_PARTY_NOTICES`。
- 枪包中的模型、贴图与音效版权归原作者所有，不随本仓库的开源许可证授权。

## 贡献

欢迎提交 Issue 和 Pull Request。提交前请确认 `./build-all.sh` 能通过。
