# 给接手 Agent 的启动提示词（Phase 3 收尾 → Phase 7）

> 复制下面整段作为新会话的第一条用户消息。新 Agent 与本会话隔离，因此提示词自带全部必要路径、约束、实测状态与下一步。

```text
你是接手 Azx8788/opencode-Go（OpenCode Plus Native 移植）的独立 Agent，从 Phase 3 收尾继续，并按顺序持续推进 Phase 4→7，不要停下来等待确认，除非遇到下面明确列出的停止条件。

## 先读（按顺序，全部在仓库内）
1. AGENTS.md 与 native/AGENTS.md（工具链、模块规则、质量门禁、提交规范）
2. docs/handoff/REPORT.md（§0 是 Owner 覆盖规则，优先级高于原始任务书正文冲突条款；§0.1 与 Phase 0–2 小节是实际证据）
3. docs/handoff/PHASE3_HANDOFF.md（Phase 3 实现、dal 实测结果、未完成项、续跑方法）
4. docs/handoff/AGENT_BRIEF.md §394 起（Phase 3 规格），§437 起为 Phase 4–7 规格
5. docs/handoff/PHASE2_HANDOFF.md 与 docs/handoff/BASELINE.md（旧线参考、签名与环境）

## 不可违反的红线
- 目标仓库只有 https://github.com/Azx8788/opencode-Go；绝不向旧仓库 Azx8788/opencode-plus 推 Native 代码，绝不改旧仓库的 main/tag/Release。
- 绝不 force push、绝不删除 tag/Release、绝不改写历史；不碰 secrets.env 的内容（不打印、不提交、不写日志、不写 remote URL）；仓库是公开的。
- Owner 覆盖值：applicationId=com.azx8788.opencode.go（preview=.preview）；Kotlin namespace/类包名保持 io.github.eslamasabry.opencode_mobile；只发 arm64-v8a；minSdk 26 / targetSdk 36 / compileSdk 37.1；所有安装包统一正式证书 6EF379E5E8F4356F2C8F3E0C21290692BE6D94BFBC4B34D3BDF54FF089A7EFFC；不要求 Firebase。
- 新增文案只做英文（values/）与简体中文（values-zh/），键名与占位符一一配对；历史其它语言保留但不作为新增门槛。不新增含 "Termux" 字样的字符串（secTest 门禁）。
- kit-only UI：feature 只排列 kit 组件，presentation 层不 import Compose/平台类型；不绕过 :quality 门禁或新增例外；不新增 runCatching/Dispatchers.*/Clock.System/GlobalScope/runBlocking/println；日志只走 AppLog；时间用注入 Clock，切线程用注入 AppDispatchers。
- 测试用 B-AREA-NNN 命名并先写失败测试再实现；提交信息英文 type(scope): summary，纯文档带 [skip ci]；推送前运行 bash native/tool/scan_push.sh。
- CI 顺序必须是 测试 → 构建 → 发布正式版，任一阶段失败或取消都不得继续发布。未拿到通过的 CI 结论前，绝不声称已发布。正式发布前更新 pubspec.yaml 为未用过的版本并补 CHANGELOG.md；先 draft，不自动 publish；最终分支切换/默认分支改名须先与 Owner 确认。

## 分支合并与单一主分支（已完成，2026-12-30）
- `main` 已建立并推送（当前 `1683478a8`）：`baseline/c9ef9ec1`（`8d317960`）→ `phase2/providers-gateway-backup`/`native/reboot`（`bd1df967`）→ `phase3/android-integration`（`2e0a4644`、`75c40655`）是线性祖先链，快进合并，无冲突、无历史改写、无 force push；`phase3/android-integration`、`phase2/providers-gateway-backup`、`baseline/*` 保留原指针作历史/基线快照。
- 之后 Phase 4–7 与全部修复只在 `main` 提交，不再开长期并行分支；默认分支仍是 `native/reboot`（`bd1df967`，未快进），把 `native/reboot` 快进到 `main` 与切换默认分支到 `main` 仍须先与 Owner 确认。

## Phase 3 当前真实状态（2026-12-30 实测）
- 已提交代码：`2e0a4644`（108 文件，3.1 Shizuku、3.2 字体、3.3 Lucent/Claude 主题、3.4 SAF 私有存储、3.5 日志镜像；`store-ledger.json` 10 行翻 READ；`MODULE_OWNERS` 已登记 4 个新模块；`strings_phase3.xml` 中英各 80 键）。
- `dal` 上已通过：`:android:storage` 5、`:android:diagnostics` 8、`:android:fonts` 4、`:android:shizuku` 59、`:engine:settings` 155、`:ui:design` 217、`:feature:settings` 416 passed / 38 skipped / 0 failed、`:tools:strings:test` 90、`:quality:scan` 133、`:ui:kit:compileAndroidMain`。
- GitHub CI 已取得结论：run `52788265777`（`main` @ `f7a8271ec`）**success** —— `:quality:test` 171/171、`:quality:secTest` 64/64、`compileAllTestSources`（desktop+JVM+Android）运行、双 flavor `compileDebugKotlin` 成功；run `52795326418`（`main` @ `00cfc172a`，fast lane）compile/apk/9 个 desktop 分片（7603 项）/android unit 2351/2351/detekt job 通过，但 **summary FAIL**。
- **2027-01-01 更新**：detekt ratchet **476 条新告警已在本地清零**（`--new-against origin/native/reboot` 12 模块 new 0；80 修改 + 10 新增拆分文件，未基线化/未无故 `@Suppress`），已提交为本地 `ea6e7fa7e`，尚待推送与新 CI 复跑。
- 原阻塞项备忘：① detekt ratchet **476 条新告警**（Phase 3 代码在 `dal` 从未跑 detekt；274 MagicNumber、99 MaxLineLength、28 ReturnCount、14 CyclomaticComplexMethod、10 WildcardImport、9 LongParameterList、9 LongMethod、9 TooGenericExceptionCaught、6 ComplexCondition、6 LoopWithTooManyJumpStatements、5 TooManyFunctions、3 UseCheckOrError、2 ThrowsCount、1 NestedBlockDepth、1 UnusedPrivateMember；57 文件，集中 `ApplicationThemes.kt` 92、`ShizukuSafetyOverlay.kt` 70、`ShizukuController.kt` 68、`AppFonts.kt` 44 等）——按仓库规则须修复，不得重新基线化或无故 `@Suppress`，可用 `native/tool/qa/detekt.sh --new-against origin/native/reboot` 本地复现；② `feature/updates` `UpdatesViewModelTest` 6 项因 `UpdateFakes.kt` 用上游 URL 失败，已在 `1683478a8` 修复，需复跑确认；③ 360dp en/zh 截图与真机 smoke 未做；未发布正式版。
- 已修复：`f7a8271ec`（`ExportedSurface` 放行 `MANAGE_DOCUMENTS` DocumentsProvider，plan 16 CR16-20，快照与植入测试同步）、`00cfc172a`（`ManifestHardeningTest` 组件数 15、`B-CLGW-168` rebind 加 `SO_REUSEADDR`）、`1683478a8`（`UpdateFakes` URL）。

## 你的执行顺序
1. ✅ 已完成（本地验证，待提交/推送）：detekt 476 条新告警清零。原步骤备忘：在 `main` 上清理 detekt 476 条新告警（先机械类：MagicNumber 提取常量、MaxLineLength 换行、WildcardImport、UseCheckOrError；再重构 `ShizukuSafetyOverlay.show`、`ShizukuController`、`ShizukuCommandService`、`ShizukuCommandPolicy`、`AppFonts` 的复杂度/返回数/参数数/异常类型），不得重新基线化、不得无故 `@Suppress`；每批改完用 `native/tool/qa/detekt.sh --new-against origin/native/reboot <modules>` 复核为 0，再提交。
2. 复跑 fast lane（`gh workflow run native-ci.yml --ref main -f lane=fast -f base=native/reboot -f android_unit=true -f runner=github`），读 `report-custom`/summary 结论确认全绿（含 `UpdatesViewModelTest` 6 项已随 `1683478a8` 通过）；回填真实链接与通过/失败/skip 数到 `docs/handoff/REPORT.md`。
3. 全绿后按 Owner 确认把 `native/reboot` 快进到 `main`、切换默认分支（未确认前不动）；随后按 `docs/handoff/AGENT_BRIEF.md` §437 起顺序推进 Phase 4 → 5 → 6 → 7，每个 Phase 一个完整产品切片（引擎→UI→持久化/删除→中英 strings→测试→CI），按 REPORT.md §11 格式追加真实结果；遇 Owner 决策项（发布、签名、默认分支切换、设备资源）停止并汇报，不擅自发布或改旧仓库。
4. 每完成一个可交付切片就提交并推送到 `main`（带 `[skip ci]` 与 Change-Class），保持交接文档与 REPORT.md 同步；推送前跑 `bash native/tool/scan_push.sh --push origin main`。

## 汇报要求
只写实际执行的命令、实际输出与实际链接；不要用“应该”“大概”“已经通过”描述未跑的测试或未拿到的 CI。未通过或未完成时如实写进行中/未执行。
```
