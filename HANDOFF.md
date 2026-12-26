# Phase 2.3 交接文档 — 备份/恢复 v2 接线（进行中）

> **2026-12-26 仓库历史清理（Owner 授权的一次性操作）**：为缩小仓库体积，用 `git-filter-repo` 从全部历史中移除了测试/CI 不依赖的媒体文件（7,247 个 png/jpg/gif/mp4/webm/ico，约 1.18 GB 当前树），保留 `native/**/goldens`、`native/**/screenshots`、`native/android/camera/src/test/resources/qr`、`native/android/widgets/src/main/res/drawable*`、`docs/native/qa/s31-app` 及全部源码/测试/文本证据；强推了 4 个分支与 `gradle-dist-9.9.0` tag，因此**本文档及 `REPORT.md` / `PHASE2_HANDOFF.md` 中此前引用的所有 commit SHA 均属清理前历史，已失效**。清理前后分支 tip 映射：
> - `native/reboot`：`b7a51dbefc` → `85fac75e55`
> - `phase2/providers-gateway-backup`：`4a4f6545d9` → `ecce6cf21a`
> - `baseline/c9ef9ec1` 与 `baseline/c9ef9ec1-qa`：`c9ef9ec15e` → `8d317960b8`
> - `gradle-dist-9.9.0` tag：`c9ef9ec15e` → `8d317960b8`（Release 附件 `gradle-9.9.0-bin.zip` 未动，sha256 核对一致）
> - 效果：普通 `git clone` 从 3.5 GB / 2.0 GB 下载降到 **503 MB / 约 240 MB 包（20 秒）**；契约测试 89 + 29 + 112 与 B-604 图片台账校验通过；源码树与清理前相比只有媒体文件删除（7,247 D，0 M，0 A）。

> 更新时间：2026-12-26
> 工作分支：`phase2/providers-gateway-backup`（从 `origin/native/reboot` 切出，未合回）
> 详细规格与验收清单见 `docs/handoff/PHASE2_HANDOFF.md` §8 / `docs/handoff/REPORT.md` Phase 2 小节。

## 1. 当前完成状态

### 已完成（已提交）

| 层 | 内容 | 位置 |
|---|---|---|
| 纯策略 + ZIP IO | v2 manifest 编解码、v1/tooNew/foreign/damaged 拒绝、ZIP 路径/符号链接校验、7/30/90/all 窗口与 500 会话上限、text-only、逐键冲突（`KEEP_LOCAL`/`USE_ARCHIVE`/`SKIP`）、server config 按 provider ID 合并、流式 ZIP 读写与 20,000 条目 / 512 MiB / 8 MiB 单条目硬上限、写后回读、staging `finally` 清理、只读架 `restored-v2` 幂等去重 | `native/android/backup/`（模块 `:android:backup`，13 个单测全绿，detekt 0 告警） |
| 设置页入口与路由 | `SettingsRoute.Backup`、`SettingsOutside.Backup`、`SettingsEntries` 注册 `BackupViewModel`/`BackupScreen`、`LocalDataPage` 增加“备份与恢复”入口行、`SettingsWiring` 的 `SETTINGS_OPENS` 补上 `Backup`、en/zh 字符串 `strings_phase2.xml` | `native/feature/settings/`、`native/ui/routes/`、`native/ui/words/`、`native/androidApp/.../graph/SettingsWiring.kt` |
| ViewModel / 屏幕 | `BackupSettings.kt`（`BackupViewModel`，Metro 注入 `BackupPort` + `AppNavigator`）、`BackupScreen.kt`（导出范围/开关/明文凭据警告确认、导入预检、设置/凭据分组冲突选择、完成报告） | `native/feature/settings/src/commonMain/.../presentation/BackupSettings.kt`、`.../ui/BackupScreen.kt` |
| 端口与存储适配（未接线） | `BackupPort` 接口与 `BackupPortResult`/`BackupProblem`；`AndroidBackupStores.kt` 的 `BackupPrefsStore`/`BackupSecretsStore`/`AndroidServerFileTarget` 及 `runBlockingOnIo`/`associateNotNull` 辅助 | `native/engine/settings/.../backup/BackupPort.kt`、`native/androidApp/.../graph/AndroidBackupStores.kt` |
| 依赖 | `androidApp/build.gradle.kts` 加入 `:android:backup` | `native/androidApp/build.gradle.kts` |

> 说明：上述“设置页入口与路由 / ViewModel / 端口与存储适配”的改动**目前还在工作区未提交**（`git status` 显示 8 个修改文件 + 4 个未跟踪目录/文件），本轮已与本文档一起暂存待提交。

### 未完成（下一步直接接手）

1. **`AndroidBackupPort` 实现**：`androidApp/src/main/kotlin/io/github/eslamasabry/opencode_mobile/graph/AndroidBackupPort.kt`，实现 `BackupPort` 的 `export` / `preflight` / `apply` / `cancel`。
   - SAF launcher：`ActivityResultContracts.CreateDocument("application/zip")`（导出）与 `ActivityResultContracts.OpenDocument`（导入），沿用 `AndroidProjectExport.kt` 的 `attach/activate/detach` + `CompletableDeferred<Uri?>` 模式；`MainActivity.onCreate` 调 `attach(this)`、`onResume` 调 `activate(this)`、`onDestroy` 调 `detach(this)`。
   - 导出：从 `ConnectionRegistry.live` 取活跃 `ConnectionGraph`，用 `sessionPage(cursor, limit)` 分页 + `exportSession(id, sanitize)` 抓取会话，交给 `BackupExportPlanner.plan(options, chats)` → `BackupZipWriter.write(...)` → 组装 `BackupExportReceipt`（含 manifest counts + 压缩/未压缩字节）。
   - 预检/恢复：`BackupRestoreSession.run(input/file, staging, targets, decisions)` 与 `.apply(...)`，`BackupRestoreOutcome.Rejected(failure)` 映射 `BackupReadFailure` → `BackupProblem`（NotABackup / V1Rejected / TooNew / Damaged / Empty / Device / Storage）；`BackupRestoreReport` → `BackupRestoreReceipt`（补 `shelfChats`、`legacyMigrated`）。
   - 存储：`BackupPrefsStore`（`PreviewStores.prefs`，读取走 `migrationReader()`，写入走 `commit(lanes.app)`）、`BackupSecretsStore`（`PreviewStores.secrets`）、`AndroidServerFileTarget`（`BuiltinLinux.get(app)`，仅内置本机服务器时启用）。
   - 恢复后：若本机服务器归属为当前设备（`oc.builtinServerOwner` + `LoadedProfile.managedOnPhone`），通过 `BuiltinRuntime.restartOwned(profile)`（参考 `LinuxVoiceWiring.kt:1594`）重启本机服务器；只读会话落 `BackupChatShelf.persist(filesDir/restored-v2, archive, importedAt)`。
   - 文件选择取消/失败 → `BackupProblem.Device`；写入失败 → `BackupProblem.Storage`；用户取消恢复 → `BackupPortResult.Cancelled`。
2. **图与生命周期接线**：
   - `AndroidAppGraph` 增加 `val androidBackupPort: AndroidBackupPort` 访问器。
   - `MainActivity.onCreate`/`onDestroy` 调用 `androidBackupPort.attach(this)` / `detach(this)`（与 `projectExport`、`androidSessionImportFiles`、`composerFiles` 并列）。
   - Metro 绑定：`@SingleIn(AppScope::class) @ContributesBinding(AppScope::class, binding = binding<BackupPort>()) @Inject class AndroidBackupPort(...) : BackupPort`，确保 `BackupViewModel` 能解析到真实实现。
3. **修正 `AndroidBackupStores.kt` 编译问题**：`AndroidServerFileTarget` 用到的 `BuiltinLinux` 类型缺少 import（`io.github.eslamasabry.opencode_mobile.BuiltinLinux`），接线时一并确认构造来源 `BuiltinLinux.get(app)` 与 `run(...)` 签名。
4. **测试**：端口层映射单测（`BackupReadFailure` → `BackupProblem`、`BackupRestoreReport` → `BackupRestoreReceipt`、导出请求 → `BackupExportOptions` 字段映射）放 `androidApp/src/test/kotlin/.../graph/`；现有图测试风格参考 `OwnProviderLinkTest.kt`。
5. **编译验证**：`:androidApp:compilePreviewDebugKotlin`、`:androidApp:testPreviewDebugUnitTest`、`bash native/tool/qa/detekt.sh --new-against origin/native/reboot :androidApp :feature:settings`。
6. **交接记录**：完成后更新 `docs/handoff/REPORT.md` Phase 2 的“变更 / 测试 / 风险”与 `docs/handoff/PHASE2_HANDOFF.md` 的 Phase 2 落地说明（backup 导出/导入入口接口与只读架存储位置）。

## 2. 关键接口速查

- `BackupPort`：`export(BackupExportRequest)`、`preflight()`、`apply(BackupRestoreChoices)`、`cancel()`，返回 `BackupPortResult<T>`（`Ok` / `Refused(BackupProblem)` / `Cancelled`）。
- `BackupExportRequest` 字段：`days` / `textOnly` / `includeSecrets` / `includeChat` / `includeServerFiles`（对应 `BackupExportOptions`，后者多 `nowEpochMillis`）。
- `BackupProblem`：`NotABackup` / `V1Rejected` / `TooNew` / `Damaged` / `Empty` / `Device` / `Storage`。
- 会话抓取：`connectionGraph.session.server.facet<SessionTransferGateway>()`，`exportSession(SessionId, sanitize): Outcome<ByteArray>`、`importSession(JsonObject): Outcome<Session>`；`SessionGateway.sessionPage(cursor, limit): ServerPage<Session>`；`Session(id, title, time: SessionTime{createdMs, updatedMs, ...})`。
- 只读架：`BackupChatShelf.persist(root, archive, importedAt)` / `BackupChatShelf.read(root)`，`root` 用 app 私有目录（如 `app.filesDir` 下）。
- 本机服务器归属：`oc.builtinServerOwner` 偏好键 + `LoadedProfile.managedOnPhone`；重启入口 `BuiltinRuntime.restartOwned(profile)`。

## 3. 已知约束与坑

- `:android:backup` 不能依赖 `feature:*` / `ui:kit`；UI 不能直接 import `:android:backup`，端口与数据模型放 `:engine:settings` 的 `backup` 包（`BackupPort.kt` 已在此）。
- feature 的 `.presentation` 文件不 import `ui.words.res`，字符串只在 Screen composable 里 `stringResource(Res.string.xxx)`；新增字符串必须同时改 `values/strings_phase2.xml` 与 `values-zh/strings_phase2.xml`，占位符一致。
- 含 `suspend` 的文件不能用 `runCatching`，用 `attempt(...)` 返回 `Outcome<T>`；线程切换用注入的 `AppDispatchers`；时间用注入的 `kotlin.time.Clock`。
- Robolectric 只用 `{23, 26, 30, 32, 35, 36, 37}` 中的 SDK 值。
- 未合回 `native/reboot`；不 force push、不碰 `main`/旧 Flutter 仓库/tag/Release。
- 本机 8GB 内存下 `:androidApp:compilePreviewDebugKotlin` 可能触发 Kotlin 编译器 `GC overhead limit exceeded`，可改由 GitHub 16GB runner 定向 CI 验证。

## 4. 验收路径（Phase 7 真机用）

旧版 `.mini`（4.1.2/4.1.3）导出 v2 备份 zip → 新版 `.go`（5.0）干净安装后导入 → 核对预检计数、冲突策略结果、回读报告、凭据进入 secret store、会话进入服务器或只读架、服务器文件合并、v1 备份被明确拒绝、旧版数据未被修改。
