# OpenCode Go Native — 当前交接：Phase 3（Android 集成，已合并入 `main`）

> 更新时间：2027-01-01。主入口是 **`docs/handoff/PHASE3_HANDOFF.md`**，接手提示词是 **`docs/handoff/PHASE3_AGENT_PROMPT.md`**，真实执行记录见 **`docs/handoff/REPORT.md`**（Owner 覆盖规则在该文件 §0，优先级高于 `docs/handoff/AGENT_BRIEF.md` 正文冲突条款）。
>
> **统一主分支 `main` 已建立并推送**：`baseline/c9ef9ec1`（`8d317960`）→ `phase2/providers-gateway-backup`/`native/reboot`（`bd1df967`）→ `phase3/android-integration`（`2e0a4644`、`75c40655`）是线性祖先链，快进合并无冲突；`main` 当前 `549873a168`（`1683478a8` 之后再叠加 detekt 清理、两处 CI 修复与交接文档回填：`ea6e7fa7e`、`2599a47f01`、`bdb07424b6`、`913ce194d4`、`cecfd4f724`、`9f821ab5ae`、`6ee8071765`、`549873a168`）。之后 Phase 4–7 与全部修复只在 `main` 提交。**默认分支已于 2027-01-01 切换为 `main`**（GitHub API `PATCH default_branch=main`，`origin/HEAD -> origin/main`）；`native/reboot` 仍停在 `bd1df967`（未快进，待 Owner 确认）。不 force push、不碰旧仓库 `Azx8788/opencode-plus`。
>
> **CI 实测（`workflow_dispatch`）**：`52788265777`（`main` @ `f7a8271ec`，custom tasks）**success**（`:quality:test` 171/171、`:quality:secTest` 64/64、`compileAllTestSources` 运行、双 flavor 编译）；`52785070702` 首曝的 `ExportedSurfaceTest` 已在 `f7a8271ec` 修复。**最新 fast lane `53108702909`（`main` @ `6ee8071765`）全绿 PASS**（见下）。
>
> **2027-01-01 fast lane 全绿 `53108702909`**（`main` @ `6ee8071765`，`workflow_dispatch`，`lane=fast`/`base=native/reboot`/`android_unit=true`/`runner=github`）：compile ok；9 个 desktop 分片 **7630 run / 0 failed / 0 new**；apk ok（`native-previewBenchmark-apk`，72 MB）；android unit tests **2351 run / 0 failing**；detekt **0 new findings**（17 模块，16589 old，按签名 ratchet）；security suite executed。summary **PASS**。
> 本轮闭环的两处回归：`9f821ab5ae`（`accentWords` 为 `@Composable`，函数引用不可作普通 lambda → `kitAccentSwatches` 标 `@Composable`、调用点改 `{ accentWords(it) }`）、`6ee8071765`（该 helper 签名行 124 > 120 触发 `MaxLineLength` → 参数逐行换行）。三个失败 run `53101185941`/`53104676188`/`53106273941` 的逐步 verdict 见 `docs/handoff/REPORT.md` §Phase 3 后续。
>
> **2027-01-01 detekt 债务清理（已提交并推送）**：按“不得重新基线化、不得无故 `@Suppress`”修复全部 **476 条 detekt 新告警**，`native/tool/qa/detekt.sh --new-against origin/native/reboot` 全量 12 模块复核 **new 0**（涉及 80 修改 + 10 新增拆分文件）。已随上述提交链推送 `main`，并由 `53108702909` 确认 detekt 0 new。
>
> **尚未完成**：`native/reboot` 快进到 `main`（默认分支已于 2027-01-01 切换为 `main`）、360dp en/zh 截图与真机 smoke、正式发布（均待 Owner 确认后执行，未执行）。**Phase 3 后续代码/detekt/CI 部分已全部闭环。**
>
> 已实现 3.1 Shizuku（59 项）、3.2 字体（4+155 项）、3.3 Lucent/Claude 主题（217 项 + 设置页 416 通过/38 跳过）、3.4 SAF 私有存储（5 项）、3.5 日志镜像（8 项）；中英 `strings_phase3.xml` 各 80 键、`:tools:strings:test` 90/90、`:quality:scan` 133/133、`:ui:kit:compileAndroidMain` 成功。远程 `dal` 在本轮沙箱已不可达（无 SSH 密钥），后续以 GitHub CI 为准。

---

## 历史：Phase 2.3 交接文档 — 备份/恢复 v2 接线（已完成，CI 全绿）

> **2026-12-26 仓库历史清理（Owner 授权的一次性操作）**：为缩小仓库体积，用 `git-filter-repo` 从全部历史中移除了测试/CI 不依赖的媒体文件（7,247 个 png/jpg/gif/mp4/webm/ico，约 1.18 GB 当前树），保留 `native/**/goldens`、`native/**/screenshots`、`native/android/camera/src/test/resources/qr`、`native/android/widgets/src/main/res/drawable*`、`docs/native/qa/s31-app` 及全部源码/测试/文本证据；强推了 4 个分支与 `gradle-dist-9.9.0` tag，因此**本文档及 `REPORT.md` / `PHASE2_HANDOFF.md` 中此前引用的所有 commit SHA 均属清理前历史，已失效**。清理前后分支 tip 映射：
> - `native/reboot`：`b7a51dbefc` → `85fac75e55`
> - `phase2/providers-gateway-backup`：`4a4f6545d9` → `ecce6cf21a`
> - `baseline/c9ef9ec1` 与 `baseline/c9ef9ec1-qa`：`c9ef9ec15e` → `8d317960b8`
> - `gradle-dist-9.9.0` tag：`c9ef9ec15e` → `8d317960b8`（Release 附件 `gradle-9.9.0-bin.zip` 未动，sha256 核对一致）
> - 效果：普通 `git clone` 从 3.5 GB / 2.0 GB 下载降到 **503 MB / 约 240 MB 包（20 秒）**；契约测试 89 + 29 + 112 与 B-604 图片台账校验通过；源码树与清理前相比只有媒体文件删除（7,247 D，0 M，0 A）。

> 更新时间：2026-12-26
> 工作分支：`phase2/providers-gateway-backup` 与 `native/reboot` 同 tip `89db814c45`（Owner PR #12 合并 + 后续 5 个修复/文档提交；未 force push、未打 tag/Release）
> 详细规格与验收清单见 `docs/handoff/PHASE2_HANDOFF.md` §8 / `docs/handoff/REPORT.md` Phase 2 小节。

## 1. 当前完成状态

### 已完成（已提交并推送到 `phase2/providers-gateway-backup`）

| 层 | 内容 | 位置 |
|---|---|---|
| 纯策略 + ZIP IO | v2 manifest 编解码、v1/tooNew/foreign/damaged 拒绝、ZIP 路径/符号链接校验、7/30/90/all 窗口与 500 会话上限、text-only、逐键冲突（`KEEP_LOCAL`/`USE_ARCHIVE`/`SKIP`）、server config 按 provider ID 合并、流式 ZIP 读写与 20,000 条目 / 512 MiB / 8 MiB 单条目硬上限、写后回读、staging `finally` 清理、只读架 `restored-v2` 幂等去重 | `native/android/backup/`（`:android:backup`，13 个单测 B-BACK-201…213 全绿，detekt 0 告警） |
| 设置页入口与路由 | `SettingsRoute.Backup` / `SettingsRoute.BackupShelf`、`SettingsEntries`、`LocalDataPage` 入口行、`SettingsWiring` 的 `SETTINGS_OPENS`、en/zh `strings_phase2.xml`（100 键逐一对应、占位符一致） | `native/feature/settings/`、`native/ui/routes/`、`native/ui/words/`、`native/androidApp/.../graph/SettingsWiring.kt` |
| ViewModel / 屏幕 | `BackupSettings.kt`（`BackupViewModel`，Metro 注入 `BackupPort` + `AppNavigator`）、`BackupScreen.kt`（导出范围/开关/明文凭据警告确认、导入预检计数与时间、设置/凭据分组与批量冲突选择、完成报告含 500 截断与归档大小、只读架入口）；`BackupShelfSettings.kt` / `BackupShelfScreen.kt`（只读会话列表与消息浏览，en/zh） | `native/feature/settings/src/commonMain/.../presentation/`、`.../ui/` |
| 端口与真实设备实现 | `BackupPort` / `BackupShelfPort` 接口与模型在 `:engine:settings/.../backup/`；`AndroidBackupPort` 以 `@SingleIn(AppScope) @ContributesBinding(AppScope, binding = binding<BackupPort>())` 绑定，SAF `CreateDocument`/`OpenDocument` 沿用 `attach/activate/detach`；`BackupExporter` 分页 `sessionPage` + `exportSession` → planner → staging 写+回读 → SAF 原子复制/失败清理；`BackupPreflightRunner` 缓存预检与 v1/损坏/空归档/Device/Storage 映射；`BackupApplyRunner` 逐键真实回读、server 文件合并、旧 `oc.providerKeys.v1.*` 经 `ProviderKeyRingStore.importLegacy` 进 secret store + Native key ring、旧 `oc.claudeGateway.v1.*` 建网关 binding 并补本地 token、会话优先 `importSession` 否则落 `BackupChatShelf.persist(filesDir/restored-v2)`、本机服务器 `BuiltinRuntime.restartOwned` 重启；`AndroidBackupShelfPort` 只读架浏览 | `native/engine/settings/.../backup/BackupPort.kt`、`BackupShelfPort.kt`、`native/androidApp/.../graph/AndroidBackup*.kt`、`Backup*.kt`、`BuiltinServerBackupBridge.kt` |
| 存储适配与图接线 | `AndroidBackupStores.kt`（`BackupPrefsStore` 走 `migrationReader()` / `commit(lanes.app)`，`BackupSecretsStore` 写读均登记 `Redactor`，`AndroidServerFileTarget` 直读 rootfs `/root` 并做 allowlist + canonical 边界校验，无 `runBlocking`/`Dispatchers.*`/`runCatching`）；`AndroidAppGraph.androidBackupPort` 与 `MainActivity` onCreate/onResume/onDestroy 接线；`androidApp/build.gradle.kts` 依赖 `:android:backup` | `native/androidApp/.../graph/AndroidBackupStores.kt`、`AndroidAppGraph.kt`、`MainActivity.kt`、`build.gradle.kts` |
| 端口层单测 | `AndroidBackupMappingTest.kt`（B-BACK-214…225 共 12 项：错误映射、导出字段、冲突决策、预检脱敏、报告/回执映射、prefs typed 编解码、旧键转换、只读消息提取、窗口与 500 上限、缺 manifest/空归档、server 文件路径边界） | `native/androidApp/src/test/kotlin/.../graph/AndroidBackupMappingTest.kt` |

### Phase 2 定向 CI 结论（head `f291eeb285`，全绿）

- `:androidApp:compilePreviewDebugKotlin` + `:androidApp:testPreviewDebugUnitTest`：`https://github.com/Azx8788/opencode-Go/actions/runs/51942878991`（`success`，640 tests / 0 failed / 0 skipped，含 `B-BACK-214…225` 12 项）。
- detekt ratchet：`:androidApp :feature:settings :engine:settings :android:backup :ui:routes :ui:words` 0 新告警，`https://github.com/Azx8788/opencode-Go/actions/runs/51943944152`（`success`）。
- fast lane：`https://github.com/Azx8788/opencode-Go/actions/runs/51946572902`（`success`，`plan`/`detekt`/`android unit tests` 2275 项/`compile`/`apk`/`desktop tests 0`（`:quality:test` 169 + `:quality:secTest` 63）/`summary` 全绿）。
- 合回 `native/reboot`（`89db814c45`）后：`:tools:strings:test :quality:scan` `https://github.com/Azx8788/opencode-Go/actions/runs/51950862384`（`success`）、fast lane `https://github.com/Azx8788/opencode-Go/actions/runs/51953049112`（`success`）；自动 full lane `51950808981` 仅因历史清理导致的 golden 参考图缺失而 `summary=failure`（非 Phase 2 代码问题，需 Owner 决策）。

### 收尾清单

1. 定向 CI 全绿并回填 `docs/handoff/REPORT.md` Phase 2 小节：已完成（见上）。
2. 回填 `docs/handoff/PHASE2_HANDOFF.md` §0 与 §9.4「Phase 2 实际落地说明」（backup v2 入口接口、只读架存储位置、key ring / 网关接入点）：已完成。
3. 已合回 `native/reboot`（`89db814c45`）并在其上验证定向 CI 全绿；等待 Owner 指示 Phase 3，以及历史清理后 full lane golden 参考图的恢复方案。

## 2. 关键接口速查

- `BackupPort`：`export(BackupExportRequest)`、`preflight()`、`apply(BackupRestoreChoices)`、`cancel()`，返回 `BackupPortResult<T>`（`Ok` / `Refused(BackupProblem)` / `Cancelled`）。
- `BackupExportRequest` 字段：`days` / `textOnly` / `includeSecrets` / `includeChat` / `includeServerFiles`（对应 `BackupExportOptions`，后者多 `nowEpochMillis`）。
- `BackupProblem`：`NotABackup` / `V1Rejected` / `TooNew` / `Damaged` / `Empty` / `Device` / `Storage`。
- 会话抓取：`ConnectionRegistry.live` → `Active ConnectionGraph`，`session.server.facet<SessionTransferGateway>()`；`exportSession(SessionId, sanitize): Outcome<ByteArray>`、`importSession(JsonObject): Outcome<Session>`；`sessionPage(cursor, limit): ServerPage<Session>`。
- 只读架：`BackupChatShelf.persist(root, archive, importedAt)` / `BackupChatShelf.read(root)`，`root` 为 `app.filesDir`（实际目录 `filesDir/restored-v2`）；浏览端口 `BackupShelfPort.items()` / `.messages(chatId)`，实现 `AndroidBackupShelfPort`。
- 本机服务器归属：`oc.builtinServerOwner` 偏好键 + `LoadedProfile.managedOnPhone`；重启入口 `BuiltinRuntime.restartOwned(profile)`。
- 旧键转换：`oc.providerKeys.v1.<profileId>.<providerId>` → `ProviderKeyRingStore.importLegacy`（key 值进 SecretStore + Native key ring，原明文 prefs 键删除）；`oc.claudeGateway.v1.<profileId>.<providerId>` → `ClaudeGatewayStore.saveBinding` + `gatewayToken`。

## 3. 已知约束与坑

- `:android:backup` 不能依赖 `feature:*` / `ui:kit`；UI 不能直接 import `:android:backup`，端口与数据模型放 `:engine:settings` 的 `backup` 包（`BackupPort.kt`、`BackupShelfPort.kt`）。
- feature 的 `.presentation` 文件不 import `androidx.compose.*` 或 `ui.words.res`，字符串只在 Screen composable 里 `stringResource(Res.string.xxx)`；新增字符串必须同时改 `values/strings_phase2.xml` 与 `values-zh/strings_phase2.xml`，占位符一致；新增字符串/注释不得出现 "Termux" 字样。
- 含 `suspend` 的文件不能用 `runCatching`，用 `attempt(...)` 返回 `Outcome<T>`；线程切换用注入的 `AppDispatchers`，时间用注入的 `kotlin.time.Clock`；日志只用 `AppLog.tagged(...)`，严禁打印密钥/凭据。
- Robolectric `@Config(sdk = [...])` 只用 `{23, 26, 30, 32, 35, 36, 37}`；测试名带 B-BACK-2xx 等 catalog 编号（避开已用编号），不要改 `catalog/behaviors.jsonl`。
- 提交信息英文 `type(scope): summary`；纯文档改动加 `[skip ci]`；push 到 phase2 分支不自动触发 CI，必须手动 dispatch `native-ci.yml`。推送前跑 `native/tool/scan_push.sh`（本机 owner 身份需临时本地 allow，邮箱绝不写进仓库）。
- 未合回 `native/reboot`；不 force push、不碰 `main`/旧 Flutter 仓库/tag/Release；不提前实现 Phase 3/4。
- 本机 8GB 内存下 `:androidApp:compilePreviewDebugKotlin` 在 `:ui:words:compileAndroidMain` 触发 Kotlin 编译器 GC 抖动，已改由 GitHub 16GB runner 定向 CI 验证。

## 4. 验收路径（Phase 7 真机用）

旧版 `.mini`（4.1.2/4.1.3）导出 v2 备份 zip → 新版 `.go`（5.0）干净安装后导入 → 核对预检计数、冲突策略结果、回读报告、凭据进入 secret store、会话进入服务器或只读架、服务器文件合并、v1 备份被明确拒绝、旧版数据未被修改。
