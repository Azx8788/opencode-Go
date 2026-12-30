# Phase 3 交接文档 — Android 集成（Shizuku / 字体 / 应用主题 / SAF / 日志镜像）

> 读者：接手 Phase 3 收尾与 Phase 4–7 的隔离 Agent。
> 前置阅读：`docs/handoff/REPORT.md`（Owner 覆盖规则与实际测试/CI 记录）→ `docs/handoff/AGENT_BRIEF.md`（原始任务书，§394 起为 Phase 3）→ 本文 → `docs/handoff/PHASE3_AGENT_PROMPT.md`（可直接复制的启动提示词）。
> **本文只写已实际执行的命令和结果；未完成的明确写未执行。**

## 0. 交接时的仓库事实

- 目标仓库：`https://github.com/Azx8788/opencode-Go`（PUBLIC，当前默认分支 `native/reboot`，远端 `main` 目前**不存在**）。**绝不向旧仓库 `Azx8788/opencode-plus` 推 Native 代码**，不改其 `main`/tag/Release。
- 本次工作分支：`phase3/android-integration`，基线 `bd1df967e25e`（= `origin/native/reboot`）。
- Phase 3 代码提交：`2e0a46445a0` `feat(phase3): integrate Android access, fonts, app themes and log mirroring [skip ci]`（108 文件、+7453/-75，已过 `native/tool/scan_push.sh` 与 `git diff --check`）。
- **尚未 dispatch GitHub Actions CI；尚未发布正式版；尚未做真机/模拟器 360dp 截图验收。**
- Owner 覆盖规则（高于 `AGENT_BRIEF.md` 正文冲突条款，详见 `REPORT.md` §0）：包名 `com.azx8788.opencode.go`（`preview` 为 `.preview`）、Kotlin namespace 保持 `io.github.eslamasabry.opencode_mobile`、只发 `arm64-v8a`、所有安装包统一正式证书 `6EF379E5E8F4356F2C8F3E0C21290692BE6D94BFBC4B34D3BDF54FF089A7EFFC`、`minSdk 26` / `targetSdk 36` / `compileSdk 37.1`、无 Firebase 要求。
- **新增文案只做英文与简体中文**：`values/strings_phase3.xml` 与 `values-zh/strings_phase3.xml` 各 80 键逐一配对，占位符一致；保留历史其它语言文件，不作为新增键门槛。`Drift` 与 `B-L10N-010` 已改为要求新增键有中文对应，仍校验已存在翻译与占位符；`translation-state/zh.tsv` 已写回。

### 分支合并与单一主分支要求（Owner 要求，必须执行并更新文档）

1. 把 `phase3/android-integration`（以及尚存的其它工作分支）按依赖顺序合并进统一主分支；`native/reboot` 是当前已验证的绿色基线，不得 force push、不得丢弃任何未完成工作。
2. 后续 Phase 4–7 与全部修复**统一在主分支上提交**，不再长期分叉多个并行功能分支；需要隔离验证时用临时 worktree，但不改写历史、不 force push。
3. 同步更新相关文档以反映新工作流：`docs/handoff/REPORT.md`（§0 与 Phase 3 小节）、根目录 `HANDOFF.md`、`docs/handoff/PHASE2_HANDOFF.md`、`docs/handoff/BASELINE.md`、`docs/handoff/PHASE3_HANDOFF.md`，说明主分支名称、合并来源与验证结论。
4. 本仓库当前没有 `main`，旧 `main` 在 `Azx8788/opencode-plus`；具体把 `native/reboot` 改名 `main` 或新建 `main` 属于 Phase 6 的最终分支切换，先与 Owner 确认再执行不可逆的默认分支操作。**绝不碰旧仓库。**

## 1. Phase 3 实现清单（代码已提交）

| 子阶段 | 内容 | 主要位置 |
|---|---|---|
| 3.1 Shizuku | 新模块 `:android:shizuku`（AIDL `IShizukuCommandService`、14 个移植类 + `AndroidShizuku`/`ShizukuLinuxAccess`、59 测试）；`ShizukuPort`；设置页与路由；ledger 5 行 READ | `native/android/shizuku/`、`native/engine/settings/.../shizuku/`、`native/androidApp/.../graph/ShizukuWiring.kt` |
| 3.2 字体 | `AppFontsState` + legacy `oc.chatFont` 迁移；`FontFileStore` + `FontTableCheck`；`AndroidAppFonts`（SAF 导入、私有校验、Compose FontFamily）；`AppFontsScreen`/`AppFontsViewModel`；`KitTheme`/`KitTypography.chatStyle`/`KitMarkdown`/`App`；ledger READ | `native/engine/settings/.../prefs/AppFonts.kt`、`native/android/fonts/`、`native/androidApp/.../graph/AndroidAppFonts.kt` |
| 3.3 Lucent / Claude | `ApplicationThemes`、`KitAppearance.applicationTheme*`、`KitTheme` 暂停 Appearance 配色/布局/背景/字体；`AppThemeScreen`/ViewModel；Appearance 入口；ledger READ | `native/ui/design/.../color/ApplicationThemes.kt`、`native/feature/settings/.../AppThemeSettings.kt`、`AppThemeScreen.kt` |
| 3.4 SAF | `InternalStorageProvider`（canonical 边界、拒绝 `..`/symlink/兄弟前缀、隐藏 `.oc-backup-staging`）+ `InternalStorageAccess`；`MANAGE_DOCUMENTS`；设置页与警告；ledger READ | `native/android/storage/`、`native/androidApp/.../graph/AndroidInternalStoragePort.kt` |
| 3.5 日志镜像 | `LogFileMirror`（私有 `filesDir/logs` 始终写、公开 `OpenCodePlus/logs` 仅授权后尽力而为、每天 1 文件、8 MiB 轮转、7 天保留、日志脱敏）；`AllFilesAccess`；`AppLogMirrorService` 挂在 `OcApplication`/`AndroidAppGraph`/`MainActivity`；报告问题页日志区；ledger READ | `native/android/diagnostics/`、`native/androidApp/.../AppLogMirrorService.kt`、`SettingsWiring.kt` |

- `native/MODULE_OWNERS` 已登记 `:android:storage`、`:android:diagnostics`、`:android:fonts`、`:android:shizuku`。
- `docs/native/migration/store-ledger.json` 10 行翻 `READ`，`nativeReader` 路径全部存在。
- `:android:linux` 保持 HEAD，**不得依赖** `:android:shizuku`（ModuleRules ADR §6.1/§6.2）；桥接生命周期在 `:androidApp` 的 `LinuxVoiceWiring`/`SetupWiring` 调 `ShizukuLinuxAccess.sync(...)`。

## 2. 已实测结果（远程 `dal`，真实报告 XML 与日志）

| 任务 | 结果 |
|---|---|
| `:android:storage:testDebugUnitTest` | 5 passed / 0 failed（`B-SAF-301…305`） |
| `:android:diagnostics:testDebugUnitTest` | **8 passed / 0 failed**（`B-LOG-401…408`；先用 5 条新回归测试复现重复回放、权限撤销后继续写、符号链接、跨天回放问题，再修 `LogFileMirror` 后全绿） |
| `:android:fonts:testDebugUnitTest` | 4 passed / 0 failed（`B-FONT-301…304`） |
| `:android:shizuku:testDebugUnitTest` | 59 passed / 0 failed（`B-SHIZUKU-301…367`，Robolectric `@Config(sdk = [35])`） |
| `:engine:settings:desktopTest` | 155 passed / 0 failed（`B-FONT-201…204`、`B-THEME-301…303`） |
| `:ui:design:desktopTest` | 217 passed / 0 failed（`B-THEME-311…312`） |
| `:feature:settings:desktopTest` | 454 总：**416 passed / 38 skipped / 0 failed**；38 跳过中 24 条为缺少 Flutter golden 参考（`OC-GUARD-SKIPPED`），14 条为既有 `@Ignore`，均非本分支引入 |
| `:tools:strings:test` | 90 passed / 0 failed |
| `:quality:scan` | 133 passed / 0 failed |
| `:ui:kit:compileAndroidMain` | BUILD SUCCESSFUL |

**未完成、必须继续验证：**
1. `:quality:test`（完整架构门禁，含 `compileAllTestSources`）；`dal` 在两次执行中因宿主机重启中断，**没有结论**。
2. `:androidApp:compileSwitchDebugKotlin :androidApp:compilePreviewDebugKotlin`（两个 flavor 的编译）；同上，没有结论。
3. `:androidApp:assembleSwitchDebug` / 360dp en+zh 截图与真机 smoke；未执行。
4. GitHub Actions CI：未 dispatch；正式发布：未执行。

## 3. 远程构建机 `dal` 与续跑方法

- `ssh dal` → `us-dal03.altare.global:29213`，密钥 `/root/.ssh/id_ed25519_private`（指纹 `SHA256:uID9PifuXH2qmph9Lyn1Bn5M6ss3gJ3YaomdtKWfXpg`），host key `AAAAC3NzaC1lZDI1NTE5AAAAIA73aKVBlUTJi1hhEasVTd7u+2adGPH5hubveepkg4P5`；真实 IP `142.0.206.116`，手机 TUN 下解析为 fake-ip `198.18.0.10`。SSH 经常在 banner 前断连，**必须重试循环**；可尝试 `ssh -oHostName=142.0.206.116 -oHostKeyAlias=us-dal03.altare.global dal`。不要关闭严格主机校验。
- `dal`：Ubuntu 24.04，cgroup 4 GiB / ~2 CPU；`JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64`、`ANDROID_HOME=/root/android-sdk`；已装 JDK 17/21、sherpa AAR、`libgl1 libglx-mesa0`（修复 Skiko `libGL.so.1` 缺失导致的 234 个桌面 UI 失败）。**内存峰值易触发容器重启**，建议拆阶段、每阶段单独 Gradle 调用，堆按模块选择（`:ui:words` / 完整质量门禁 3000m，其余 1400–2350m）。
- 同步：`/tmp/opencode/sync_dal.sh` 只发 `git ls-files -m -o`；改回 HEAD 的已跟踪文件须手动推到远端（如 `native/android/linux/build.gradle.kts`、`native/android/linux/.../BuiltinLinux.kt`）。
- 本地辅助脚本（仅本机 `/tmp/opencode/`，未入仓库）：`p3status.py`（查日志/报告）、`p3queue.py`（同步并起 detached 队列）、`p3resume.py`（容器重启后按哈希续跑）。远端日志前缀 `p3v-*`（`kit` 已成功，后续 `sources`/`quality`/`compile` 因重启未完成）；使用前先查 `dal:/tmp/p3v-*.log` 与 `ps -C java`，不要重复起构建。
- 失败过的旧日志：`p3l1`–`p3l3`、`p3p-*`、`p3r-*`、`p3s-*`、`p3t-*`、`p3u-*`；以最新成功证据为准，不能把旧失败当成现状。

## 4. CI 派发与发布门槛

本地验证通过后，先合并到统一主分支并推送，再显式 dispatch（分支 push 不自动触发 CI）：

```bash
source /root/projects/native-handoff/secrets.env   # 不要打印、提交或写入日志
gh workflow run native-ci.yml --ref <主分支> -f lane=fast -f base=native/reboot \
  -f tasks=":android:storage:testDebugUnitTest :android:diagnostics:testDebugUnitTest :android:fonts:testDebugUnitTest :android:shizuku:testDebugUnitTest :engine:settings:desktopTest :ui:design:desktopTest :feature:settings:desktopTest :tools:strings:test :quality:scan :quality:test :androidApp:compileSwitchDebugKotlin :androidApp:compilePreviewDebugKotlin"
```

- CI 顺序：**测试 → 构建 → 发布正式版**，任一阶段失败/取消不得继续。
- 正式发布前更新 `pubspec.yaml` 为未使用过的版本并补 `CHANGELOG.md`；只有主分支完整 CI 成功后才可能发布。分支产物不是正式版；未通过前绝不声称已发布。
- 每次新 commit（含 `[skip ci]` 文档提交）都会使原候选的 CI verdict 失效，需要重新取得结论。
- 推送前执行 `bash native/tool/scan_push.sh --diff-file <patch>`；commit 英文 `type(scope): summary`，纯文档带 `[skip ci]`；绝不 force push、不删 tag/Release、不打印或提交任何 token/keystore。

## 5. Phase 4–7 后续计划（按 `docs/handoff/AGENT_BRIEF.md` 与 `REPORT.md` Owner 覆盖）

- **Phase 4 — 三消息通道**：Telegram long polling（删除旧 webhook、命令菜单、allowlist 私聊）、QQ 官方 WebSocket（heartbeat/seq/resume、5 分钟 5 条被动回复窗口）、OneBot 11（正/反向 WS、Authorization header token、`self_id`）；统一 `ChannelPolicy`/`ChannelInbox` 去重/任务账本/投递账本（unknown 不重试）；Manager agent 默认关；token 入 secure storage，删 profile 同步删；kit-only en/zh UI；mock 全链路测试。台账 15 行待翻 `READ`。
- **Phase 5 — 记忆/用量/过程卡/精确压缩**：长期记忆（1024 UTF-8 字节/条、最多 8 条/次、100 条、7168 字节、仅提交候选、`mobile.long-term-memory` 同步）；本地用量仪表盘与过程卡/回复统计/任务时间线（不猜时间戳、缺失显示未知）；精确压缩先查 OpenCode 2.5.1 能力，不支持则淘汰并记录。
- **Phase 6 — 发布 hardening**：裁剪 Termux/A2A/ACP/桌面路径，arm64-v8a only、`minSdk 26`/`targetSdk 36`/`compileSdk 37.1`；补齐许可证与第三方声明（PRoot/talloc/libandroid-shmem、Native 依赖表）；隐私与 Firebase 复核；完整 candidate lane、detekt/lint/compileAllTests、真机 smoke；正式签名 `6EF379E5…7EFFC`、identity gate、SHA256SUMS/mapping/release notes；**最终分支切换先与 Owner 确认**，绝不碰旧仓库。
- **Phase 7 — 最终验收**：干净安装与从 4.1.2 跨包备份迁移、逐项 smoke、回滚、48h–7d soak、按 §11 写最终报告。
- 每个 Phase 结束在 `docs/handoff/REPORT.md` 追加固定格式小节（分支/commit、CI run、测试通过/失败/skip、设备、变更、迁移、风险、证据），并在主分支更新交接文档。
