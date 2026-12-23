# LiveCheck 首轮结果（2026-12-23）

## 结论

`scripts/livecheck/run_livecheck.py --mode all --trials 4 --seed 20261222`
在真实客户端 `D:\minceraft` + 独立 NeoForge 21.1.268 服务端上：

- **83 PASS / 0 FAIL / 1 WARN / 0 SKIP**，耗时 244.2s。
- 完整报告：[build/livecheck/runs/final-20261223b/report.md](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/runs/final-20261223b/report.md>)、
  [report.json](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/runs/final-20261223b/report.json>)。
- 被测 jar：`build/livecheck/csgobox-1.21.1-2.1.1-livecheck.jar`
  （sha256 `063bdc6f…cd14`，由 23:03:50 编译产物 + resources 打包；含 TACZ preview 类加载修复）。

## 启动排列（boot，4 trials）

| trial | 联动单元 | 实际加载 mods | 结果 |
|---|---|---|---|
| baseline | 无（仅 cloth-config + csgobox + LiveBridge） | 5 | 四类 GUI 冒烟全过、无崩溃 |
| user-tlm | TLM 1.5.4（真实客户端原装） | 6 | 四类 GUI 冒烟全过、无崩溃 |
| random-1 | entity_features, artifacts, create, slashblade, prefab, jade | 26 | 四类 GUI 冒烟全过、无崩溃 |
| all-integration | 15 个单元（34 jar，含 TACZ/Create/TLM/SBW/IA/Curios/…） | 61 | 四类 GUI 冒烟全过、无崩溃 |

每个 trial 实际打开：`CsboxScreen` → `TerminalBootScreen` → `ArmoryRecyclerScreen` →
`WeaponCrateScreen`。随机顺序与 jar 前缀见各 `boot/<trial>/plan.json`。

## 服务端 + 真实客户端（sync）

- 16 个联动单元 / 37 jar 同装服务端与客户端；客户端加载 62 个 mod；
- 服务端 18s 就绪；客户端 31s 通过 `--quickPlayMultiplayer` 进服；
- `sync_join`：客户端收到 10 个服务端箱子定义、9 个配置文件 + 30 个价格条目；
  本地 `lc_client_only.json` 不入注册表、本地同名 `lc_sync.json` 未被覆盖、本地 `minecraft:apple=999` 保留；
  `_pulled.json` 账本、`quoteCaps=[7,39,242,1500]`、`SERVER-TEXT-MARKER-V1` 均验证；
  客户端日志：`stored 9 box file(s) and 30 price(s), left 1 local box file(s) and 1 local price(s) alone`。
- `sync_reload`：服务端新增 `lc_reload.json`、改名 `LiveCheck Sync v2`、改价后 `/csbox reload`，
  在线客户端 `boxCount=11`、`quoteCaps=[7,40,253,1600]` 即时更新。
- 真实包/功能链：
  - 单开：`PacketRequestBoxItems`→`PacketSyncBoxItems`（5 项）→`PacketCsgoProgress`→`PacketBoxOpenResult`→`CsLookItemScreen`，stone +1、箱 -1；
  - 钥匙箱：key 1→0、apple +2；
  - wear：diamond_sword damage=693/1561（0.444）；
  - `pity.first_open`：diamond_block +1；
  - `max_per_player`：首开 stone +1，二次被拒（stone 0→0、screen 关闭）；
  - 终端：`PacketTerminalOpen`→`PacketTerminalState`，`stateReceived=True`、uid/round=1、pending offer（status=PENDING）；
  - 武器箱：`PacketStorageView`→`PacketStorageState`（totalStored=0, pageCount=1, stacks=54）；
  - 回收机 `ArmoryRecyclerScreen`；
  - 批量：总览 boxCount=3/openable=3 → 进度 → 结果屏 itemCount=3 → 3 箱消耗、apple +3；
  - `/csbox upgrade`：3 份源箱（手持 1 + 背包 2）→ 目标箱 +1；
  - `/csbox help|info|validate|info error|scope` 全部通过。

## 唯一 WARN（已知边界）

`/csbox reload` 会实时推送箱子定义、检视文字与 `quoteCaps`，但**不会重新推送 `_prices.json` 配置文件**；
客户端本地 `config/csbox/_prices.json` 的拉取副本仍是上次登录时值（stone=10、trident=800），
直到下次登录才刷新。运行时服务端权威值已正确生效（`quoteCaps` 由 1500 → 1600）。
本次按已知边界记为 WARN，不判 FAIL；若希望 reload 同步刷新本地拉取副本，可另开需求补 `sendConfigFiles` 广播。

## 回归反证：旧 2.1.0 jar

`--jar build/livecheck/mods/csgobox-1.21.1-2.1.0.jar --mode boot --trials 1` 在 baseline（无 TACZ）复现：
`java.lang.NoClassDefFoundError: com/tacz/guns/client/model/bedrock/BedrockModel`，
崩溃报告 `D:\minceraft\.minecraft\versions\1.21.1-NeoForge\crash-reports\crash-2026-12-23_00.30.54-client.txt`；
报告：[build/livecheck/runs/regression-old-2.1.0c/report.md](<C:/Users/FrostStarInquire/Desktop/CS2-Box/build/livecheck/runs/regression-old-2.1.0c/report.md>)。
当前 2.1.1 编译产物在同一 baseline 下通过，说明该套件能抓住此前的生产式客户端缺 TACZ 崩溃。
