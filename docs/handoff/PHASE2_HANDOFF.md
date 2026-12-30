# Phase 2 交接文档（Providers 高级能力 / Claude 网关 / 备份恢复 v2）
> **2026-12-30 工作流更新（Owner）**：当前交接入口已变为 `docs/handoff/PHASE3_HANDOFF.md`（提示词 `docs/handoff/PHASE3_AGENT_PROMPT.md`）。`main` 已建立（2026-12-30，`1683478a8`），`phase3/android-integration`、`phase2/providers-gateway-backup`、`baseline/*` 均已包含在 `main` 中（线性快进合并），之后 Phase 4–7 与全部修复统一在 `main` 提交，不再长期并行分叉；本文中的 Phase 2 分叉步骤仅作为历史记录。不 force push、不碰旧仓库 `Azx8788/opencode-plus`。


> **读者**：接手 **Phase 2** 的工程师或 Agent（Owner 将本阶段交给他人执行）。
> **前置阅读顺序**：本文（主执行手册） → `docs/handoff/AGENT_BRIEF.md`（原始任务书原样快照） → `docs/handoff/REPORT.md`（Owner 覆盖规则与 Phase 0/1 实际结果） → `docs/handoff/BASELINE.md`（基线、签名、环境细节）。
> **原始任务书冲突时的优先级**：Owner 在任务书第 7、10、68 行及会话中的覆盖指令 > 本文整理 > `AGENT_BRIEF.md` 正文。冲突点已经在 `REPORT.md` 第 0 节列成表，先看那张表再动手，避免把包名改回 `.mini` 或把签名改回正式 key。

---

## 0. 实时进度快照（2026-12-26 更新，以 `docs/handoff/REPORT.md` Phase 2 小节为准）

> **历史清理提示**：Owner 于 2026-12-26 授权一次性 `git-filter-repo` 清空历史媒体，本节及 `REPORT.md` 中清理前的 commit SHA 已全部更新为清理后映射；`native/reboot` = `85fac75e55`，`phase2/providers-gateway-backup` 原 `4a4f6545d9` → `ecce6cf21a`，当前与 `origin/native/reboot` 同 tip `89db814c45`。此后全部正常提交与推送，绝不 force push、不再清理历史、不动 tag/Release。

- **当前工作分支**：`phase2/providers-gateway-backup` 与 `native/reboot` 同 tip `89db814c45`（Phase 2 已合回 `native/reboot`，定向 CI 全绿）。后续提交全部在此分支上，绝不 force push。
- **Owner 覆盖（最新）**：**所有安装包统一使用正式证书 `6EF379E5…7EFFC`**（PKCS12 alias `1`），测试/预发布也不再用测试证书；见 §2 表格与 `REPORT.md` §0。
- **已完成**：
  - 正式签名全安装包 + CI 定向验证 `51799319331`（清理前 run，代码等价链 `c41a151dc8`…）。
  - **Phase 2.1 全部实现与接线**（`:engine:integrations-catalog` `provideradv/` + settings 路由与 kit-only UI + 台账 2 行翻 `READ`）；CI `51807187238`、`51807200847`、`51810792945`、`51810799923` 全绿（清理前 run）。
  - **Phase 2.2 完整实现**：纯转换引擎 + `:android:claude-gateway` loopback 模块（含台账 `oc.claudeGateway.v1.` 翻 `READ`、`M2Secrets` 分类与 sweep；CI `51895804722`、`51895810344`、`51895815989` 全绿），以及 app 层接线 `AppClaudeGateway` + `AppPhoneOwnProviders` + `ProviderAdvanced` 网关状态/停止入口（`02443eff07`；`fc0127da41` 清完 9 条 detekt 新告警）。清理前定向 CI `51912034507`/`51912040503` 实查均为 `cancelled`（head `70a529ba8e` 已失效），已在清理后的新 SHA 上重跑，见 `REPORT.md` Phase 2 小节。
  - **Phase 2.3 纯策略与 ZIP IO 已完成**（`5411ea044e`）：新模块 `:android:backup`（`MODULE_OWNERS` 已登记）涵盖 manifest/format、路径与 symlink 安全、导出窗口与 500 会话上限、text-only、逐键冲突（`KEEP_LOCAL`/`USE_ARCHIVE`/`SKIP`）、server config 按 provider ID 合并、流式 ZIP 读写硬上限、写后回读与 staging `finally` 清理、只读会话架；`B-BACK-201…213` 13 项测试全绿，detekt 0 告警。
  - **Phase 2.3 app 接线已完成**（`e7c11a52ee`，编译/单测修复 `4d11c129c0`/`fbe5ddb5ec`/`84032bf9f7`，安全债精确登记 `f291eeb285`）：`AndroidBackupPort` + `BackupExporter`/`BackupPreflightRunner`/`BackupApplyRunner`/`BackupChatTransfer`/`AndroidBackupStores`/`AndroidBackupShelfPort`/`BuiltinServerBackupBridge`，SAF 导出/导入与 `MainActivity` 生命周期接线，Metro 绑定 `BackupPort`/`BackupShelfPort`；settings 入口、批量冲突选择、只读架浏览页与 en/zh 字符串；旧 `oc.providerKeys.v1.*` / `oc.claudeGateway.v1.*` 转换接入 secret store + Native key ring / 网关 binding；端口层单测 `B-BACK-214…225` 12 项；本地 `:quality:scan` 133/0/0、`:android:backup:testDebugUnitTest` 13/0/0、detekt ratchet 0 新告警。
- **Phase 2 定向 CI**：`:androidApp:compilePreviewDebugKotlin` + `:androidApp:testPreviewDebugUnitTest` `51942878991`（640/0/0，含 B-BACK-214…225）、detekt `51943944152`（0 新告警）、fast lane `51946572902`（plan/detekt/android unit 2275/compile/apk/desktop tests 0（quality 169 + secTest 63）/summary 全绿）均 `success`，真实 URL 见 `REPORT.md` Phase 2 小节。
- **未完成（需 Owner 决策）**：① 历史清理后 full lane 的 golden 参考图来源（`fetch_all_goldens.sh` 从历史 ref 提取失败，1045 个图片基准用例报缺图；按红线未恢复历史）；② 等待 Owner 指示 Phase 3。
- **每完成一个点即更新 `REPORT.md` Phase 2 小节与本节快照**，纯文档提交带 `[skip ci]`。

---

## 1. 当前仓库状态与分支起点

### 1.1 仓库与分支事实（2026-12-25 实时核对）

- **目标仓库**：`https://github.com/Azx8788/opencode-Go`
  - 可见性：**PUBLIC**（`private=false`）。**任何密码、keystore、token、`secrets.env` 内容一旦提交进仓库就会公开暴露** —— 绝对禁止。
  - 默认分支：`native/reboot`。
  - 远端 `main`：**不存在**（Owner/brief 要求 `不要碰 main`，最终分支切换在 Phase 6 第 8 项才做）。
  - `origin/native/reboot` 包含 Phase 1 代码提交 `f3371da61c` 及其上方的 CI 修复提交 **`6e8de6a3bcc117bbac1dfb59f7e9fd42ad157789`**（`fix(release): escape signer literal and materialize ABI sequence`，上方仅有 `[skip ci]` 的纯交接文档提交）。因此直接从 `origin/native/reboot` 切分支即可拿到全绿 Phase 1 代码与全部交接文档。
- 修复后 `6e8de6a3bc` 的全绿 Phase 1 GitHub CI（接手人可直接打开核对，作为 Phase 2 的对比基线，均为 `attempt=1` 一次通过）：
  - full lane（push 自动触发，run ID `51793909458`，`conclusion=success`，`plan`/`detekt`/`android unit tests`/`compile`/`apk`/8 个 desktop 分片/`summary` 全绿）：https://github.com/Azx8788/opencode-Go/actions/runs/51793909458
  - 定向 custom 验证（`workflow_dispatch`，run ID `51793923240`，`conclusion=success`；`assembleSwitchRelease` + `verifySwitchReleaseNativeLibraries` + `proveFirebaseAbsent` + `ReleaseShapeTest`/`ReleaseScriptContractTest`/`AppEntryContractTest` 23 项测试 0 失败 0 跳过）：https://github.com/Azx8788/opencode-Go/actions/runs/51793923240
- 历史失败记录（headSha（清理前）`336ec25bc8`，两个问题均已在 `6e8de6a3bc` 修复，仅作追溯）：run `51787331932`（full lane `failure`，`ReleaseShapeTest.kt:180` `$PUBLIC_CI_CERT_SHA256` 未写 `\$` 转义导致 Kotlin 插值编译报错）https://github.com/Azx8788/opencode-Go/actions/runs/51787331932 ；run `51787353689`（custom `failure`：同一编译报错 + `VerifyNativeLibraries.presentAbis` 惰性 `Sequence` 被消费两次抛 `IllegalStateException`）https://github.com/Azx8788/opencode-Go/actions/runs/51787353689
- **旧 Flutter 参考仓库（只读）**：`https://github.com/Azx8788/opencode-plus`
  - 冻结 tag：`flutter-final` → `78fec8f6e029573ac2f1cbfafda4a5a0a2b0732b`（`v4.1.3+69`，旧线终点；`v4.1.2+68` = `fd7cfcfb` 也保留着）。
  - 旧 APK 包名 `com.azx8788.opencode.mini`，`versionCode` 4.1.2=`100277` / 4.1.3=`100281`，正式签名 SHA-256 = `6EF379E5E8F4356F2C8F3E0C21290692BE6D94BFBC4B34D3BDF54FF089A7EFFC`。
  - **不要**向旧仓库 push、不要改它的 `main`/tag/release/PR、不要归档它。

### 1.2 第一天 10 分钟上手步骤

如果你有自己的机器（任意能跑 JDK 21 + Android SDK 37.1 的 Linux/macOS 机器即可，不依赖 Phase 1 执行者的那台沙箱）：

```bash
# 1. 克隆 Native 仓库（需要仓库读权限；如非 Azx8788 本人，让 Owner 加 Collaborator 或 fork）
git clone https://github.com/Azx8788/opencode-Go.git
cd opencode-Go

# 2. 从 native/reboot 切 Phase 2 工作分支（不要直接在 native/reboot 上改后强推）
git checkout -b phase2/providers-gateway-backup origin/native/reboot

# 3. 只读克隆旧 Flutter 参考仓库（检出冻结 tag，单独目录，永不修改它）
git clone --branch flutter-final --depth 1 https://github.com/Azx8788/opencode-plus.git legacy-flutter-ref

# 4. 工具链环境（JDK 17 与 JDK 21 都装；Gradle 用 JDK 21 启动，字节码 target 17）
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64     # macOS: /Library/Java/JavaVirtualMachines/<jdk21>/Contents/Home
export ANDROID_HOME="$HOME/android-sdk"                # 需要 platforms;android-37.1、build-tools;37.0.0
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"
echo "sdk.dir=$ANDROID_HOME" > native/local.properties
(cd native && bash tools/vendor/fetch.sh)               # 拉取 hash-pinned sherpa-onnx AAR（Termux AAR 走仓库 Maven 配置）
```

**如果你正好接管本沙箱机器**，现成路径是：
- Native 工作区 `/root/projects/opencode-plus-native`（先 `cd` 进去确认 `git status` 干净再 `git checkout -b phase2/... origin/native/reboot`，**不要删 `.codebuddy` 目录**）。
- 只读旧源码 `/root/projects/opencode`（`78fec8f6`，**绝不修改此目录里的任何文件**）。
- 原始任务书/参考文档副本 `/root/projects/native-handoff/`（其中 `secrets.env` 与 `test-signing/store.pass` **不要 cat、不要打印、不要写进仓库、不要写进 remote URL 或 commit message**）。
- 旧项目参考文档在线地址（已实测 HTTP 200，换机器也能直接下）：
  - 备份：`https://raw.githubusercontent.com/Azx8788/opencode-plus/flutter-final/docs/BACKUP.md`
  - 备份重写交接：`https://raw.githubusercontent.com/Azx8788/opencode-plus/flutter-final/HANDOVER_BACKUP_RESTORE_REWRITE.md`
  - Claude 网关：`https://raw.githubusercontent.com/Azx8788/opencode-plus/flutter-final/docs/CLAUDE_GATEWAY.md`
  - 记忆（Phase 5 参考，2.1 理解 provider 配置时也可看）：`https://raw.githubusercontent.com/Azx8788/opencode-plus/flutter-final/MEMORY.md`
  - 源码文件直接读 `https://github.com/Azx8788/opencode-plus/tree/flutter-final/lib/...` 或本地只读 checkout。

### 1.3 Git 与协作纪律（违者算失败）

1. **绝不 force push**（`--force` / `--force-with-lease` 都不要用），绝不删除/移动已有 tag 或 Release，绝不改写 `native/reboot` 已推送历史。回滚用 `git revert`。
2. **不要创建或修改 `main`**；不要动旧仓库 `Azx8788/opencode-plus`。
3. **提交信息全部英文**，格式 `type(scope): summary`，不带 `/root/...` 私人路径、设备序列号、密钥。除非纯 markdown 文档改动，不要加 `[skip ci]`。
4. **不要为了让测试变绿而删测试、放宽断言或加无理由 `@Suppress`**（brief §2.18，quality 门禁也会查）。改动既有契约时同步更新契约测试，把新契约写得更严而不是更松。
5. 工作流建议：
   - 按 2.1 → 2.2 → 2.3 分 3 个（或更多）小步提交/PR，便于 review 和定位 CI 问题。每完成一小块就跑本地 `:quality:scan` + 模块单测。
   - 合并回 `native/reboot` 前在分支上把 GitHub CI 跑绿（见 §5 怎么手动触发 CI，因为 push 触发只覆盖 `main`、`native/reboot`、`native/ci-*` 三个模式）。
6. 接手他人并行改动的冲突规避：
   - Phase 1 刚改过 `identity_gate.sh`、`native/androidApp/build.gradle.kts`、`Namespaces.kt`、`ReleaseShapeTest.kt`、`scripts/native-release.sh`、`store-ledger.json`、`M2Secrets.kt`。Phase 2 **不要**去改这些文件里的包名/证书/版本号常量；除非确实需要修 bug，改动前先与 Owner 对齐。
   - `store-ledger.json` 每行一个 JSON 对象，行级冲突好解；只改你自己负责的那几行状态与 reader 路径（见 §4.4）。

---

## 2. Owner 已拍板的规则（与 Phase 2 直接相关）

| 项 | 当前生效值 |
|---|---|
| 新应用包名（`switch` release） | `com.azx8788.opencode.go` |
| Preview / benchmark 包名（`preview` flavor） | `com.azx8788.opencode.go.preview`（`applicationIdSuffix = ".preview"`，端口 `4100`） |
| Kotlin `namespace` / 类 FQCN | 保持 `io.github.eslamasabry.opencode_mobile`（例如 `MainActivity` = `io.github.eslamasabry.opencode_mobile.MainActivity`）；不要全局重命名 Kotlin package |
| Legacy Flutter 包名（数据来源） | `com.azx8788.opencode.mini`（`MigrationWiring.FLUTTER_PACKAGE` 已设为它） |
| Flavor | 只剩 `preview` 和 `switch`（`dev` 已删除）；buildType 有 `debug`、`release`、`benchmark`、`qa` |
| Release ABI | **`arm64-v8a` only**（release 的 `jniLibs.excludes` 已排除 `armeabi-v7a`/`x86`/`x86_64`；debug/benchmark 可在模拟器用 x86_64） |
| 版本 | `versionName=5.0.0`、`versionCode=2000000`；非公开构建自动带 `-test.<code>`（`5.0.0-test.2000000`），公开构建需 `-Poc.publicRelease=true` 且用正式证书签名 |
| 签名 | **所有安装包统一使用正式证书 `6EF379E5E8F4356F2C8F3E0C21290692BE6D94BFBC4B34D3BDF54FF089A7EFFC`**（`6EF379E5…7EFFC`，PKCS12 alias `1`，`RELEASE_KEYSTORE_*`）；`verifyProductionLineage` 拒绝 test/preview/upstream 证书。早期“测试/预发布用 `FDEB941F…A134`”已被 Owner 覆盖，不再生效 |
| Firebase / 遥测 | 默认无 Firebase；无 `google-services.json` 时插件不应用、遥测 no-op。不要把 `FIREBASE_GOOGLE_SERVICES_B64` 加回强制检查 |
| `minSdk` / `targetSdk` / `compileSdk` | `26` / `36` / `37.1`（`Sdk.kt` 钉死，不要改） |

**跨包数据桥（极其重要）**：新包名 `.go` 与旧包名 `.mini` 不同 → Android 给不同 UID 和私有目录 → **不能 `adb install -r` 覆盖安装迁移旧数据**。
- 从旧 Flutter 4.1.2/4.1.3 搬到 OpenCode Plus 5.0 的主路径是：**旧版导出 backup v2 → 新版（干净安装）导入 backup v2（Phase 2.3）**。
- `MigrationWiring.adoptsFlutterData` 在新包名安装时为 false（同包迁移门不会把干净安装误判成同包覆盖）。
- Phase 2.1 / 2.2 写的 key ring / 网关绑定 reader，除了服务 Native 内部读取外，还要能被 **Phase 2.3 的 backup v2 恢复流程**调用（把 `config/settings.json` 里的旧键值转换进 Native 模型与 secret store），见 §6/§7/§8。

---

## 3. 编译与门禁红线（不遵守会直接挂 `:quality:scan` 或编译）

以下规则已对照 `native/AGENTS.md`、`build-logic/.../ModuleRules.kt`、`ExternalRules.kt`、`native/quality/src/test/...` 的 Konsist/KitOnly/BuildRestGates 逐项核实。动手前先读 `native/AGENTS.md` 和对应模块里一个现有 feature（例如 settings 里一个简单页）照着结构写。

### 3.1 模块依赖方向（`ModuleRules.kt`）

- **`:feature:*`**：
  - 只能依赖 kit（`:ui:kit`、`:ui:kit-chat`、`:ui:kit-content`）、`:ui:design`、`:ui:words`、`:ui:routes`、`:core:domain`、`:core:model`、`:core:common`，以及允许顺序内的 `:engine:*`（另外部分 feature 基线已有特例，以 `ModuleRules.kt` 为准）。
  - **不能 import 其它 `:feature:*`**（K19）；**不能 import `:protocol:*`**（B-BUILD-001）。
- **`:engine:*` 之间的依赖顺序（最容易踩的坑）**：
  - `engineOrder` = `settings, analytics, diagnostics, profiles, connection, transcript, requests, delivery, composer, runtime, agents, attention, schedule, media, project, integrations, entry, team`。
  - `engineIsAbove(to, from)` 用 `indexOf` 判断：只有 `to` 和 `from` 都在 `engineOrder` 里且 `to` 排在 `from` 前面才允许 `project(":engine:to")` 依赖。
  - **`integrations-catalog`、`factsbook` 等不在 `engineOrder` 列表里的 engine**：`indexOf` 返回 `-1`，导致它们**不能通过 `project(":engine:...")` 依赖其它 engine**！需要别的 engine 的能力时，在自己的 engine 里定义纯 Kotlin **端口（interface/port）**，在 `:androidApp`（或允许的装配模块）里做适配绑定。动手给 engine 的 `build.gradle.kts` 加 `project(":engine:...")` 前先核对 `ModuleRules.kt` / `ModuleRulesTest`。
- **`:android:*`**：只能依赖 `:core:*`、`:engine:*`、`:ui:words`、`:ui:design`。**不能依赖 `:ui:kit`，不能依赖 `:feature:*`**。
  - 特例：`:android:migration` 只能依赖 `:core:common`、`:core:security`、`:core:data`、`:core:model`、`:core:db`（所以**不要**把 ZIP 备份引擎塞进 `:android:migration` 去碰 UI 或 feature；新建独立模块如 `:android:backup` 或复用 `:core:common` + `:android:backup`）。
- **`:androidApp`** 可以依赖所有模块（端口到实现的 Metro DI 绑定写在这里）。`:desktopApp` 不能依赖 `:android:*`。
- **新模块目录会被自动发现**（`core`、`protocol`、`engine`、`ui`、`feature`、`android`、`tools` 下含 `build.gradle.kts` 的目录）。**每个新模块必须在 `native/MODULE_OWNERS` 加一行**，否则 `ModuleOwnersTest` 失败（先读该文件现有格式与 `oc.android.library` / kotlin multiplatform 模块写法）。
- `platformSourceSets`（允许 `androidMain`/`desktopMain` 的模块）只有 `:core:common`、`:core:data`、`:core:net`、`:core:db`、`:ui:kit*`、`:ui:shell`、`:ui:testing`、`:ui:gate`。
  - **`engine`、`feature`、`protocol` 模块只能是纯 `commonMain` + `commonTest`**（测试跑 `desktopTest`）。要碰 Android `Context`、文件系统、`java.net.ServerSocket`、`java.util.zip` 的实现放进 `:android:*`（`oc.android.library` 插件，源码 `src/main`，测试 `src/test`）或 `:androidApp`。

### 3.2 第三方库可见性（`ExternalRules`）

- **`io.ktor`** 只允许出现在 `:core:net`、`:protocol:*`、`:core:testing`、`:androidApp`、`:desktopApp`。**`:engine:*` 里严禁 import `io.ktor.*`**！
  - 2.1 的余额查询 HTTP、2.2 的上游 OpenAI HTTP/SSE 调用：在 engine `commonMain` 定义窄端口（输入 URL/method/headers/body/stream，输出状态码/headers/字节流或 `Flow`），在 `:core:net` 或 `:android:*` / `:androidApp` 写 Ktor 适配器绑定。
- **`okhttp3`** 只允许在 `:core:net-okhttp`。
- **`material3`** 只允许在 `:ui:kit*`（feature 里写 `material3` 必挂）。

### 3.3 `commonMain` 与代码风格门禁（Konsist K1–K20 / BuildRestGates）

- `explicitApi()` 对 `:core:*`、`:protocol:*`、`:engine:*`、`:ui:design`、`:ui:routes`、kit 模块开启：**所有 `public` 声明必须显式写 `public` 和返回类型**。
- **K11（`commonMain` 禁用 JVM API）**：`commonMain` 里**禁止 `java.*` / `javax.*` import**，也禁止 `String.format`、`System.`、`Thread.`。
  - `java.net.ServerSocket`（loopback HTTP server）→ 放 `:android:*`（或专用 JVM/Android 适配层，不进 engine `commonMain`）。
  - `java.util.zip.ZipFile` / `ZipOutputStream` → 放 `:android:backup`（或你新建的 `:android:*` 模块）的 `src/main`。
  - `commonMain` 里可用的：`kotlin.*`、`kotlinx.serialization.json`、`kotlinx.coroutines`（Flow 等）、`kotlinx.collections.immutable`、`kotlinx.datetime` / `kotlin.time`、`:core:common` 自带原语。随机数/UUID 用 `:core:common` 里现有的随机源/`Clock` 抽象（搜一下 `core/common` 里的现有接口，不要直接写 `java.util.UUID` 或 `java.security.SecureRandom` 进 `commonMain`；安全随机 token 的生成可放在 Android 层用 `SecureRandom` 再注入，或复用 `core:security` 现有原语）。
- **K2**：包名以 `.presentation` 结尾的文件**不能 import `androidx.compose.*` 或 `.ui.words.res`**（`presentation` 只放 `XUi` state / `XActions` 数据类与纯映射逻辑，字符串在 `ui` 层用 `stringResource` 解析）。
- **K3**：含 `suspend` 的生产文件里**禁止 `runCatching`** → 用 `io.github.eslamasabry.oc.core.common.attempt`（返回 `Outcome<T>`，自动重抛 `CancellationException`）。先看同模块现有 `attempt` 用法。
- **K4 / brief 16**：`:core:common` 之外禁止 `Dispatchers.`、`Clock.System` → 注入 `AppDispatchers` / `kotlin.time.Clock`。**注意 feature 的 K1 不允许 import `AppDispatchers`**（ViewModel/协程作用域用 feature 里现有模式，别自己 new dispatcher）。
- **K16**：生产代码禁止 `runBlocking`、`GlobalScope`、`launch(Job())`（用注入 scope / 结构化并发 `coroutineScope`）。
- **K5 日志**：禁止 `println`、`android.util.Log`、`printStackTrace`、`HttpLoggingInterceptor` → 用 `AppLog.tagged("tag").i { ... }`（签名以现有调用为准）。**严禁打印 API key、Authorization header、自定义 secret header 值、URL query 里的 key**。参考 `OwnProviderStore` 里的 `Redactor` / `registerSecret` 用法，把 provider key 和自定义 header 中的 secret 值注册进 `Redactor`。

### 3.4 UI Kit-only 规则（`KitOnly.kt` + `BuildRestGates`）

- **允许 import 的白名单（在 feature 内）**：
  - `androidx.compose.runtime.*`、`androidx.compose.foundation.layout.*`、`androidx.compose.foundation.lazy.*`、指定的 scroll/text input 符号、`Modifier`、`Alignment`、`androidx.compose.ui.unit.*`、部分 semantics/focus/platform 符号、`androidx.lifecycle.*`、`dev.zacsweers.metro.*`、`dev.zacsweers.metrox.viewmodel.*`、`stringResource`/`pluralStringResource`
  - `io.github.eslamasabry.oc.ui.kit.*`、`ui.kitchat.*`、`ui.kitcontent.*`、`ui.design.*`、`ui.words.*`、`ui.routes.*`、`engine.*`、`core.domain.*`、`core.model.*`、`core.common.*`
  - `kotlinx.coroutines.flow.*`、`kotlinx.coroutines.launch`、`kotlinx.coroutines.CoroutineScope`、`kotlinx.collections.immutable.*`、`kotlinx.serialization.*`、`kotlin.*`
  - `androidx.navigation3.runtime.*` **只允许在文件名以 `*Entries` 结尾的文件里 import**。
- **禁止**：`material3`、`androidx.compose.ui.graphics.Color`、`ui.kit.platform.*`、`AppDispatchers`（在 feature 内）。
- **B-BUILD-023 字面量/组件禁令（feature 文件内）**：
  - 禁 `Color(0x...)`、禁 `tween(`/`spring(`/`keyframes`/`durationMillis=`
  - 禁 `AlertDialog(`、`Dialog(`、`Snackbar(`、`ModalBottomSheet(`、`Popup(` → 用 kit 里的 `KitConfirm` / `KitDialog` / `KitInputFormDialog`（在 `io.github.eslamasabry.oc.ui.kit.modal`）
  - 禁 `Alignment.TopLeft`（用 `Alignment.TopStart` / `Alignment.Start` / `Alignment.End`）
  - 禁 `widthIn(max = <纯数字>)`
- **可用 kit 组件**（使用前打开对应文件读准函数签名，别凭记忆写参数名）：
  - 框架/列表：`KitScreen`、`KitTopBar`/`KitPageHeading`、`KitRowGroup`、`KitSectionLabel`
  - 行：`KitSwitchRow`、`KitActionRow`、`KitFactRow`、`KitKeyValue`、`KitExpandRow`
  - 输入/按钮/文本：`input/KitField.kt`、`KitButton`、`KitText(text, role)`（`KitTextRole`）
  - 弹窗：`modal/` 下 `KitConfirm`、`KitDialog`、`KitInputFormDialog`
  - 选择：`choice/` 下 `KitChoiceGroup`、`KitSegmented`
  - 规则：UI 只能用 `ui/kit*` 组装；缺组件时加到 kit 模块，不在 feature 里用 `Canvas`/底层 composable 硬画（K1）。
- **标准页面结构**（照抄 feature:settings 里现有页面的模式）：
  1. `presentation/XxxModel.kt`：`data class XxxUi(...)` + `interface/class XxxActions`（无 Compose、无 `Res` import）。
  2. `XxxViewModel`（Metro `@Inject`，用项目统一的 ViewModel 注解与 StateFlow 模式）。
  3. `ui/XxxScreen.kt`：`XxxScreen(state, actions)`，内部组装 kit + `stringResource`。
  4. 路由：在 `native/ui/routes/src/commonMain/kotlin/io/github/eslamasabry/oc/ui/routes/` 定义 `@Serializable data object/data class XxxRoute : SettingsRoute`（或所属 route family）。先读同目录现有 `SettingsRoute` 子类型与 `RouteSaving`/序列化注册要求。
  5. `ui/XxxEntries.kt`：`@Inject @ContributesIntoSet(AppScope::class, binding = binding<EntryInstaller>())` 注册 `entry<XxxRoute>` + `metroViewModel` / `assistedMetroViewModel`。
  6. **B-BUILD-033**：每个新 Route **必须**有对应的 `entry<XxxRoute>` 注册，否则构建门禁报错。
- **UI 分支条件**（brief 15）：只能按 `ServerCapabilities` / `PlatformCapabilities` 分支，不能按 `BackendKind`。
- **失败文案**（brief 17）：不把异常 `toString()`/堆栈直接显示给用户；用 `Outcome`/Failure 映射成普通可读文案。

### 3.5 字符串资源与 Termux 禁令

- 字符串集中放在 `:ui:words`，feature 模块**不生成 `Res` 类**。
- **为避免多人改 `strings.xml` 冲突**：新建专用文件（en + zh 各一个）：
  - `native/ui/words/src/commonMain/composeResources/values/strings_phase2.xml`
  - `native/ui/words/src/commonMain/composeResources/values-zh/strings_phase2.xml`
  - 其它 10 个语言会自动回退英文，不需要手翻（语言覆盖率门槛只统计，不会要求新 key 立刻翻 10 国语言；若 `LanguageGate` 有额外规则以 `:quality:scan` 实测为准）。
- en 和 zh 的 `%1$s` / `%2$d` 占位符数量与顺序必须一致；XML 转义（`&amp;`、`'`/`\'` 按现有 `strings.xml` 写法处理）。key 名加模块前缀防重名，例如 `provKeyRingTitle`、`claudeGwPortLabel`、`backupV2PlaintextWarning`（先 grep 确认没重名）。
- 访问方式：
  ```kotlin
  import org.jetbrains.compose.resources.stringResource
  import io.github.eslamasabry.oc.ui.words.res.Res
  import io.github.eslamasabry.oc.ui.words.res.provKeyRingTitle
  // 在 composable 里：stringResource(Res.string.provKeyRingTitle)
  ```
- **`NoTermuxApp` 门禁（`secTest`）**：除了已有的 `andr_termuxRetiredNotice`（英文和阿拉伯语）之外，**任何新增字符串/代码注释不得提及 Termux App 桥（`com.termux.permission`、`RUN_COMMAND` 等）**，字符串里也不要出现 Termux 字样。终端模拟器库 `:android:terminal`（`com.termux.terminal`）是另一回事，别混淆。

### 3.6 测试命名、Robolectric、Scope 文件

- 测试名优先带 brief ID 便于追溯（命名风格参考现有 `B-MIGR-101 ...`、`B-BUILD-029 ...`）：建议
  - 2.1 用 `B-PROV-1xx`（如 `B-PROV-101 named key ring ...`）
  - 2.2 用 `B-CLGW-1xx`（如 `B-CLGW-101 ...`；若担心与上游已有 `B-CLGW-0xx` 冲突可先用 grep 查重）
  - 2.3 用 `B-BACK-2xx` 或先 grep 现有 `B-BACK-` 避开冲突编号（**不要复用已存在于 catalog 的编号表达不同行为**；测试函数名本身不要求写进 `behaviors.jsonl`）。
- **不要修改 `catalog/behaviors.jsonl` 的既有行**（`ScopeFileTest` 校验 `behaviors.lock` hash 与冻结 plan 副本）。新增的 JUnit/Kotlin 测试类不需要登记进 `behaviors.jsonl`。
- **Robolectric 离线 SDK 限制**：本仓库离线预取 SDK 只有 **23, 26, 30, 32, 35, 36, 37**（**没有 31、33、34**！）。Robolectric 测试类加 `@Config(sdk = [26, 30, 35, 36])`（或其中单个值），否则运行时会去联网下载不存在的 jar 而失败。
- `:android:*` 模块单测任务名：
  - `:android:migration` 特殊，测试 buildType 是 `qa` → **`:android:migration:testQaUnitTest`**（没有 `testDebugUnitTest`）。
  - 其它 `:android:*` 一般是 `:android:<name>:testDebugUnitTest` 或直接 `:android:<name>:test`（CI 的 `android_tasks.sh` 对每个含 `src/test` 的 `android/*` 跑 `:android:<name>:test`）。
- `explicitApi` 对 `:android:*` 关闭（仍建议写清返回类型）。

---

## 4. 迁移台账与 Secret 存储规则（Phase 2 必须接住的部分）

### 4.1 为什么 Phase 1 把这些标成 `DEFERRED`

`docs/native/migration/store-ledger.json` 当前 436 行。Phase 2 直接相关的 3 行是：

| 现有 row id | kind | name | 当前 status / nativeReader | 谁负责落地 |
|---|---|---|---|---|
| `pref:oc.providerKeys.v1.`（以文件里实际 id 为准，按 `name` 查） | `pref` | `oc.providerKeys.v1.` | `DEFERRED` → `deferred: Phase 2.1 named provider key ring` | 2.1 |
| `pref:oc.hiddenProviderTemplates.v1`（按 `name` 查） | `pref` | `oc.hiddenProviderTemplates.v1` | `DEFERRED` → `deferred: Phase 2.1 hidden provider templates` | 2.1 |
| `pref:oc.claudeGateway.v1.`（按 `name` 查） | `pref` | `oc.claudeGateway.v1.` | `DEFERRED` → `deferred: Phase 2.2 Claude gateway provider binding` | 2.2 |

- 旧 `oc.providerKeys.v1.*` 存在 **SharedPreferences（明文 prefs）** 里，key 格式 `'oc.providerKeys.v1.$profileID.$providerID'`，value 是 JSON `{keys: [...], activeID}`（见旧 `lib/builtin/provider_key_ring_store.dart`）。
- 新 Native 规则（brief 2.1 + 安全约束 12/13）：**key 本体必须进 Native secret store，不能继续写明文 prefs**；profile 相关键命名 `oc.<what>.<profileId>` 并注册 `ProfileScope`。

### 4.2 跨包场景下 reader 到底做什么（关键设计点，别做无用功）

新包 `.go` 在干净安装时读不到旧包 `.mini` 的私有 SharedPreferences 文件。所以把 `oc.providerKeys.v1.` 翻成 `READ` 的“reader”要落在**真实可运行的 Native 代码路径**上：

- 对 `oc.providerKeys.v1.`（以及 2.2 的 `oc.claudeGateway.v1.`）：
  1. 写一个**纯 `commonMain` 的旧格式解析 + 转换 mapper**（例如把旧 `{keys, activeID}` JSON 解析成领域模型 `ProviderKeyRingEntry` / `LegacyKeyRingSnapshot`，不打印 key 值），放在你实现导入逻辑的 engine 模块（或 `:android:backup` 的纯策略部分若不含 `java.*`）。这个 mapper 被 **Phase 2.3 的 backup v2 恢复**直接调用：v2 的 `config/settings.json` 里就带着这些 pref 键值，导入时经 mapper 解析后**写入 secret store（key 本体）+ Native key ring 元数据**，而不是把原 JSON 原样塞回 Native prefs！
  2. 同包/文件级 reader（如需要）放在 `tools/flutter-migration-readers` 或在 `:android:*` 的实际迁移/导入读取器里，确保真实 import 它。
  3. 台账 `nativeReader` 填这个**真实存在的 repo 相对 `.kt` 文件路径**（例如 `native/engine/.../src/commonMain/kotlin/.../LegacyProviderKeyRingReader.kt`）。`LocalStoreLedgerCoverageTest` 会断言 `File(repoRoot, nativeReader).isFile` —— 写不存在的路径测试立刻失败。
- 对 `oc.hiddenProviderTemplates.v1`：这个不含密钥（隐藏的 provider template ID 集合），可实现真实读取 mapper（用于 backup v2 导入以及设置页显示）并把 prefs 值迁移到 Native 的可见性存储键上。
- **同包 `M2Secrets` 已经做了什么**：`M2Secrets.kt` 里对 `oc.providerKeys.` 前缀的 FSS key 已显式登记为 `Deferred`（同 key 复制、不覆盖较新 Native 值、不标重输）。2.1 如果你的 secret store 改用新的 Native 命名（如 `oc.providerKeys.<profileId>.<ringEntryId>` 或现有 `SecretStore` 接口），保持向后兼容读取 `M2Secrets` 复制过来的旧 key 名，避免升级把已有 key 读丢。

### 4.3 翻转台账行的硬性规则（测试会卡）

修改 `docs/native/migration/store-ledger.json` 时注意：

- 保持 JSON 顶层结构（`schema`、`title`、`flutterSource`、`statuses`、`surfaces`、`rules`、`rows`）和**一行一个 row JSON 对象**的现有排版风格（别用 `json.dumps(indent=2)` 把整个文件重排成几万行 diff；用逐行文本替换那一行）。
- `status: "READ"` 时：
  - `nativeReader` 必须是存在的 repo 相对路径（如 `native/.../RealReader.kt`；或 `same as ...` 引用已有 reader 的写法，见现有 READ 行），文件必须真实存在。
  - `decision`、`fallback` 按 `StoreLedger` 约束保持非空/符合状态规则（先看相邻 READ 行和 `StoreLedger.kt` 校验函数）。`flutterWriter` 非空不能删。
- **ID 与 `(kind, name+aliases)` 全局唯一**：改 `aliases` 前先查别的行有没有同名/同 alias，重复会挂。
- **`surface` 字段不要乱加 `"notice"`**：`feature/gate` 的 `GateFallbackLedgerTest`（B-MIGR-009）会检查 `surface == "notice"` 的行与 fallback 列表的数量和一致性。Phase 1 新增行都用 `"silent"`（普通 DEFERRED/DROPPED）或 `"reenter"`（secrets DEFERRED 行）。把 DEFERRED 改成 READ 时保持原 `surface` 不变最安全（若改成 READ 后有用户可见的重输/降级提示需求，先看 `GateFallbackLedgerTest` 断言再动，别私自新增 `"notice"` 行）。
- 不要顺手把本地键加进 `tools/flutter-migration-readers` 的 `FlutterKey` 枚举（`B-MIGR-007` 要求枚举 `Handling` 与台账状态严格一致，`B-MIGR-005` 用枚举快照做实扫 oracle）。Phase 1 特意保持 `FlutterKey` 不变，用 `LocalStoreLedgerCoverageTest` 单独校验本地 29 家族与 40 键名。

### 4.4 `M2Secrets` 与 `ProfileScope`

- 若 2.1/2.2 新增的是**全新** Native secret key 名（不再沿用旧前缀），确认 `M2Secrets.SecretKind.of` 不会被 `else -> Other to null` 错误归类要求用户重输；若希望同框架内复制不重输，给它加明确分支并补 `android:migration` 单测（参考 `LocalSecretsAndSeedMigrationTest`）。
- 每个 profile 维度的键遵守 `oc.<what>.<profileId>` 并注册 `ProfileScope`（在 `:core:data` 搜 `KeyShape` / `ProfileScope` / `ProfileKeyRule` 现有用法，照写注册代码；secret 用 `core:security` 的 secret store 端口和 secret 注册机制）。brief 规则 13 是硬约束。

---

## 5. 本地测试命令与 GitHub CI 触发（务实操作指南）

### 5.1 常用本地命令

```bash
export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
export ANDROID_HOME=/root/android-sdk   # 换机器则改成自己的 SDK 路径
export PATH="$JAVA_HOME/bin:$PATH"
cd native   # 仓库根下的 native/ 才是 Gradle root

# 1. 最快架构/源码门禁（每次改完一批代码就跑；约 1 分钟增量）
./gradlew :quality:scan -Poc.testCompileGuard=off

# 2. 改了 engine 纯逻辑：跑该模块 desktopTest（可按 --tests 过滤单个类）
./gradlew :engine:integrations-catalog:desktopTest --tests "*Provider*"
./gradlew :engine:agents:desktopTest

# 3. 新增 Android 模块单测（举例）
./gradlew :android:backup:testDebugUnitTest
# 若改动了 migration 本身：
./gradlew :android:migration:testQaUnitTest

# 4. UI feature 测试（若有 desktopTest 源集，先看该 feature 现有测试目录与 task 名）
./gradlew :feature:settings:tasks --group verification | head -30

# 5. 台账 standalone 验证（注意：这是独立 Gradle 工程，在 tools/flutter-migration-readers 目录下）
cd tools/flutter-migration-readers
./gradlew test                                            # 常规全绿（不带 -PflutterTree，2 个实机扫描测试会 skip）
./gradlew test --tests "*LocalStoreLedgerCoverageTest*" -PflutterTree=/path/to/legacy-flutter-ref
# 说明：不要跑 `./gradlew test -PflutterTree=...`（不加 --tests 过滤）——那会让旧 oracle `FlutterKeyRegistryTest` B-MIGR-005
# 因 FlutterKey 枚举不含本地键而报 1 个失败，原因见 REPORT.md Phase 1 测试表。

# 6. CI / 发布脚本契约测试（改了 workflow 或 release 脚本必跑）
cd ../..   # 回到仓库根
python3 -I native/tool/ci/test_gate.py                     # 89 tests
python3 -I native/tool/ci/test_release_gate.py             # 29 tests
bash native/tool/release/test/run_tests.sh                 # 112 tests
python3 -I native/tool/qa/check_tested_pins.py
```

关于 `-Poc.testCompileGuard=off`：
- 本机内存小（如果也是 8 GB 机器），跑单个测试模块时加它可以避免 Gradle 去编译全仓库所有测试源码。
- **不要**把它当成最终验收通过的遮羞布。最终 PR/分支必须在 GitHub-hosted 16 GB runner 上跑完整 lane（那里 CI 自己会对 `:quality:test` 等带 `-Poc.testCompileGuard=off` 或不带，按 `native-ci.yml` 编排执行）。

本机内存保护（8 GB 机器建议放在 `~/.gradle/gradle.properties`，**不要写进 git**）：
```properties
org.gradle.jvmargs=-Xmx2560m -XX:MaxMetaspaceSize=768m -XX:+UseParallelGC -Dfile.encoding=UTF-8
org.gradle.workers.max=2
kotlin.compiler.execution.strategy=in-process
oc.test.forks=1
ocTestCertSha256=FDEB941FD30E315FAAFCDFD1C2CAC376D34A65592EC099B6EEDD65358168A134
```
如果沙箱里 `/root/.gradle/init.gradle` 存在且报 Groovy 语法错，那是沙箱坏文件（正确备份在 `/root/projects/native-handoff/init.gradle.sandbox-bak`），不要恢复它。R8 全量 `:androidApp:assembleSwitchRelease` 需要 `-Xmx6g` 和 16 GB RAM，放 GitHub Actions 上跑。

### 5.2 GitHub Actions 触发方式（`native-ci.yml`）

重要事实（已读 `native-ci.yml` 源码核对）：

- `push` 只在这些分支自动触发：`main`、`native/reboot`、`native/ci-*`。
  - 所以你 push `phase2/providers-gateway-backup` **不会自动触发 CI**！要么手动 `workflow_dispatch`，要么推一个 `native/ci-phase2` 分支（后者会触发 `full` lane，比较重）。
- `workflow_dispatch` 输入（默认值已改好）：
  - `lane`：`fast`（默认，按相对 `base` 改动的模块及传递依赖选 desktop 分片，无图片 goldens）、`full`（全模块 desktop tests + 图片 goldens + `compileAllTests`）、`candidate`（发布候选：全测试 + quality/secTest + release self-tests + Android host tests 等）、`goldens`（重录图片基准）。
  - `base`：默认 `native/reboot`。
  - `runner`：只剩选项 `github`，job 里硬编码 `runs-on: ubuntu-latest`（GitHub-hosted 4 CPU / 16 GB）。
  - `tasks`：非空时进入 **custom tasks job**（忽略 lane，只跑你指定的 Gradle 命令，跑在 `ubuntu-latest`），适合做定向验证。
  - `android_unit`：默认 `true`（fast/full/candidate/push 下会跑 `android_tasks.sh` 列出的测试，其中 `:androidApp` 跑的是 **`:androidApp:testPreviewDebugUnitTest`**，含 `ReleaseShapeTest` / `ReleaseScriptContractTest` / `AppEntryContractTest`）。
  - CI 的 `plan` job 总是先跑 `test_gate.py`（89）、`test_release_gate.py`（29）、`run_tests.sh`（112）、detekt ratchet、CI egress、`B-CI-313` 自测 —— 任何一个挂了整个 run 就红。

命令示例（用 `gh`，已登录或有权限的 token）：

```bash
# A. 在 Phase 2 分支上跑 fast lane（改动模块 + 依赖方 desktop 测试 + Android 单元测试）
gh workflow run native-ci.yml --repo Azx8788/opencode-Go \
  --ref phase2/providers-gateway-backup \
  -f lane=fast -f base=native/reboot -f runner=github -f android_unit=true

# B. 定向跑你负责的模块测试 + release 契约测试（快速，约几分钟）
gh workflow run native-ci.yml --repo Azx8788/opencode-Go \
  --ref phase2/providers-gateway-backup \
  -f runner=github \
  -f tasks=":android:backup:testDebugUnitTest :engine:integrations-catalog:desktopTest :androidApp:testPreviewDebugUnitTest --tests *ReleaseShapeTest --tests *ReleaseScriptContractTest -Poc.testCompileGuard=off"

# C. 合并进 native/reboot 前跑完整 candidate（对齐发布级门槛；耗时较长）
gh workflow run native-ci.yml --repo Azx8788/opencode-Go \
  --ref phase2/providers-gateway-backup \
  -f lane=candidate -f base=native/reboot -f runner=github

# 查状态 / 看日志
gh run list --repo Azx8788/opencode-Go --branch phase2/providers-gateway-backup --limit 5
gh run watch <RUN_ID> --repo Azx8788/opencode-Go --exit-status
gh run view <RUN_ID> --repo Azx8788/opencode-Go --log-failed
```

> **注意 custom `tasks` 参数拼接**：`native-ci.yml` 里 custom job 用未加引号的 `${{ inputs.tasks }}` 展开给 `gradle_retry.sh`，因此 `--tests *Pattern` 的通配符模式里**不要加空格、不要套单引号**（例如写 `--tests *KeyRingTest` 或完整类名 `--tests io.github...KeyRingTest`），否则单引号会作为字面量传给 Gradle。通配符不会被 runner 的默认工作目录意外展开（Gradle task 参数里没有匹配文件名的 `*` 时 bash 保持原样；为保险优先写**完整测试类全限定名**，最稳）。

`native-release.yml`（发布用，Phase 2 不需要改它）：
- 只能 `workflow_dispatch`，`signing` 默认 `test`，只产 draft release（`--draft --latest=false`），正式 signer 走 `RELEASE_KEYSTORE_*`。
- 前置条件：tag `vX.Y.Z+N` 已存在于远端且在 `origin/main`（或 `origin/native/reboot`）祖先链上、`native/version.properties` 与 tag 一致、`docs/releases/<TAG>.md` 存在且首行为 `# OpenCode Plus <versionName>+<versionCode>`、通过 `check_tested_pins.py`（Phase 1 已实测 rc=0）。**Phase 2 不要自行打正式 tag 或发布 Release**（属于 Phase 6/Owner 权限）。

---

## 6. Phase 2.1 — Providers 高级能力（详细规格）

### 6.1 目标与验收（brief §2.1 原样要求 + 展开）

在 Native 现有 `engine:integrations-catalog`、`feature:settings`、`feature:integrations` 基础上补齐 7 项能力（先读这三个模块现有代码再决定落在哪个 engine —— 注意 §3.1 的 `engineOrder` 依赖限制，`integrations-catalog` 可能不能 `project()` 依赖其它 engine，纯逻辑可以放在 `integrations-catalog` 自己内部或 `core:domain`/`core:model` 合适位置，端口在 `:androidApp` 绑定）：

1. **每个 provider 多个命名 key（Key Ring）**
   - 数据项：key ID（稳定 UUID/随机串）、显示名 `label/name`、key 密文（**只存 Native secret store**）、创建时间/更新时间（用注入 `Clock`，别用 `Clock.System`）、是否 active（每个 `profileId + providerId` 恰有一个 active 或零 active 的明确不变量）、最后测试/错误状态（可选，不存敏感信息）。
   - 操作：添加（名称 + key 值）、重命名、删除（若删的是 active，按规则选下一个或置空并明确反馈）、选中切换 active、查看列表（**UI 只显示掩码如 `sk-…1234` 或尾 4 位，不回显完整 key；截图/日志/测试断言里不出现完整 key**）。
   - **旧单 key 兼容**：Native 现有的单 provider key 存储（读 `OwnProviderStore` / `KeyShape` / `core:security` 里现有 provider credential 存取代码）作为未建 ring 时的 fallback；一旦为该 provider 建了 ring，以 ring 的 active key 为准，切换 key **不影响已选模型/model ID**（切 key 只换凭据，不改 `model` 字段）。
   - **旧 Flutter `oc.providerKeys.v1.$profileID.$providerID`**：prefs 里 JSON `{keys:[...], activeID}`（去旧源码读 `lib/builtin/provider_key_ring_store.dart` 确认 `keys` 数组元素的确切字段名，如 `id`/`label`/`key` 等，不要猜字段名）。写纯解析器（`kotlinx.serialization.json`），解析后 key 值写入 Native secret store，prefs 不存明文；失败（损坏 JSON/缺字段）返回可读错误且不产生半写状态（先全解析验证再落盘，或逐条记录失败清单）。同时写台账 reader 并翻转 `pref:oc.providerKeys.v1.` → `READ`（见 §4）。

2. **余额查询（Balance）**
   - 旧参考：`lib/domain/provider_balance.dart`（读旧仓库 `flutter-final` 上的真实实现，提取它支持的 provider 类型、endpoint 拼接规则、认证 header 和 JSON path 解析口径，**不要照抄 Dart UI**）。
   - 设计：纯 Kotlin 余额响应解析器（输入 endpoint 模板/URL path、JSON body 或解析器配置 → `Outcome<BalanceResult>`，含可用余额数值/币种/原始未知态）；HTTP 走你定义的端口，在允许层用 Ktor 适配实现；支持超时（用协程 `withTimeout` / 端口超时参数）、非 200 状态码、非 JSON 响应、空 body、网络异常 → 失败显示“未知/查询失败 + 可重试”，**绝不把异常 message 或带 key 的 header 显示到 UI/日志**。
   - 只读查询，不发任何修改状态的请求；只向该 provider 配置的 origin 发送 key（防跨 origin 泄漏：若用户配的 balance URL host 与 provider base host 不同，按旧规则或显式确认策略处理，默认不向第三方 origin 发送 Authorization header）。

3. **TLS Pin（按 profile + origin）**
   - 旧参考：`lib/domain/provider_tls.dart`。
   - 规则：
     - 按 `profileId + origin`（scheme + host + effective port 规范化，小写 host、默认端口归一）存**证书 SHA-256 指纹**（明确是 leaf 证书 SHA-256 还是公钥 SPKI SHA-256 —— 跟旧实现保持一致并写进文档与测试；推荐同时记录/校验口径说明）。
     - **只接受用户确认的指纹**（首次 pin 或手动录入/确认对话框展示指纹让用户确认）；证书变化/指纹不匹配 → **fail closed（拒绝连接）**，UI 显示明确的安全警告与指纹对比（旧指纹 vs 新指纹），**绝不自动接受新证书、绝不静默降级**。
     - 提供清除 pin / 重新确认的显式用户操作（二次确认对话框 `KitConfirm`）。
     - 实现位置：TLS 校验需要 socket/SSLSocket/证书链回调，属于平台网络能力 —— 在 `:android:*`（或 `:core:net` / `:core:net-okhttp` 允许的模块内）实现证书链 pin 校验器并通过端口注入给请求链路；engine 内只放指纹规范化、pin 记录模型、匹配决策纯逻辑（`desktopTest` 单测覆盖：大小写/冒号分隔归一、匹配通过、不匹配拒绝、不同 origin 隔离、不同 profile 隔离、删除 profile 清理 pin）。
     - 检查 TLS pin 是否真正接入实际发请求的 client 工厂（仅写 UI 不接 client 等于没做！）。

4. **`prompt_cache_key` 开关**
   - 规则（brief 原文）：**Chat Completions 默认关，Responses API 默认开**；写入模型/compat 配置的 `compatibility.supportsPromptCacheKey`（先在 `native/` 里 grep `compatibility`、`supportsPromptCacheKey` 看 Native 是否已有该字段或同义结构，有则复用，没有则按现有序列化模型扩展并补迁移兼容默认值）。
   - 识别上游返回的 `unsupported_feature`（或错误 message 指明 `prompt_cache_key` 不支持，按旧代码的错误判定规则）并给出可操作文案（提示可关闭该开关，不自动静默改用户设置除非 brief/旧代码明确如此 —— 先读旧代码里 `prompt_cache_key` 的处理逻辑对齐行为）。
   - 在旧仓库 grep 命令（在有旧源码的机器上）：
     `grep -rn "prompt_cache_key\|supportsPromptCacheKey\|unsupported_feature" lib/ docs/`

5. **每模型 context window（context_length 覆盖）**
   - 读取来源优先级：先看模型 endpoint 返回的 `context_length` / `context_window` / `limit.context`（JSON 解析路径与旧代码一致），再看用户覆盖值；写回/序列化为 `limit {context, output}` 结构（先 grep Native 里 `limit` / `contextWindow` 现有模型字段对齐命名）。
   - 要求：保存后能回读；非法值（0、负数、非数字、超大溢出）拒绝保存并给文案；覆盖值优先于拉取值且切换 provider/model 不串值；清除覆盖后恢复 endpoint 报告值或默认值。
   - 旧源码检索：`grep -rn "context_length\|context_window\|limit" lib/domain lib/builtin lib/state | head -60`

6. **TokenRouter 模板**
   - 预设：`https://api.tokenrouter.com/v1`，类型 **OpenAI Chat Completions**。
   - 加进内置 provider template 目录（看 `engine/integrations-catalog` 或 `feature:settings` 现有 provider template 定义文件；写模板单元测试断言 base URL、协议类型、默认 headers 不含硬编码 key）。
   - **不要把旧线已移除的 AiHubMix / Vercel / 302.AI 等模板重新加回来**（brief 明确点名）。同时 `oc.hiddenProviderTemplates.v1` 的隐藏列表逻辑（若模板在隐藏列表里）与模板显示开关保持一致：实现 provider 可见性存储端口 + 迁移 mapper（把隐藏列表从旧 key 读到 Native 可见性存储），翻转 `oc.hiddenProviderTemplates.v1` 行为 `READ`。

7. **自定义 Header 预设**
   - 配置里保留用户填写的 header 原文（名称与值原样保存，UI 编辑可回读原文，但列表/日志默认掩码敏感值）。
   - **发请求时丢弃平台/传输层不允许发送的 header**：例如 HTTP/2 伪头（`:method`、`:authority`、`:path`、`:scheme`）、`Host`、`Content-Length`、`Connection`、`Transfer-Encoding` 等由客户端接管的 hop-by-hop / framing 头（具体丢弃清单先 grep Native 现有 HTTP 发送代码里是否已有过滤函数 —— 复用现有清单比新造一套更稳；同时对照旧代码 header 过滤规则）。
   - **丢弃这些 header 不能导致配置保存失败**（保存成功，发送时过滤）。写一个纯函数 `sanitizeHeaders(configured: Map<String, String>): Map<String, String>`（或保留 List<Pair> 处理多值）在 `commonMain`，单测覆盖伪头被丢弃、普通自定义头（`X-Custom`）保留、大小写重复 key 合并策略明确、敏感头值不出现在日志/`toString()` 中（自定义 header map 的数据类**覆写 `toString()`** 掩码 values，防崩溃日志泄露 —— 非常实用的细节！）。

### 6.2 旧参考文件（在 `Azx8788/opencode-plus` tag `flutter-final` 上）

- `lib/builtin/provider_key_ring_store.dart`（多 key 存储格式、activeID）
- `lib/builtin/builtin_provider_templates.dart`（内置模板清单、TokenRouter、已移除模板）
- `lib/builtin/provider_visibility_store.dart`（`oc.hiddenProviderTemplates.v1`）
- `lib/domain/provider_balance.dart`（余额 endpoint/JSON path/解析）
- `lib/domain/provider_tls.dart`（TLS pin 规则）
- 也可 grep：`grep -rn "prompt_cache_key\|context_length\|TokenRouter\|tokenrouter\|headerPreset\|customHeaders" lib/ docs/`

### 6.3 Native 落点锚点

- `native/engine/agents/src/commonMain/kotlin/.../providers/OwnProvider.kt`（读 `OwnProviderRules.endpointOk`、`OwnProviderStore`、`OwnProviderScript` —— 特别是 key 怎么存 secret、请求时怎么取 key 拼 header、Claude `settings.json` 怎么写）。
- `native/engine/integrations-catalog/`（provider 目录/模板/模型元数据现有位置）。
- `native/core/data`（`KeyShape`、`ProfileScope`）、`native/core/security`（secret store 端口、`Redactor`）。
- `native/feature/settings`（Provider 设置页与 Edit 表单现有结构；新页可挂 Settings → Providers 或独立子页）。
- `native/androidApp/.../graph/`（Metro 绑定处；参照现有 engine 端口绑到 `:core:net` / Android 实现的写法）。

### 6.4 2.1 验收清单（DoD）

> **状态（2026-12-26）**：7 项能力、旧格式导入、UI/路由、台账 2 行翻 `READ`、`:quality:scan` 与定向 CI 已完成；下列清单保留作复核基线，未逐项打勾的条目以 `REPORT.md` Phase 2 小节的实际测试结果为准。

- [ ] 7 项功能全部有实现 + 单测（命名含 `B-PROV-1xx`），先红后绿或至少证明拒绝路径真的会被测到（planted failure 测试）。
- [ ] 旧单 key 与旧 `oc.providerKeys.v1.` JSON 能正确解析导入 Native secret store + ring 元数据；切 key 后 active 模型 ID 不变。
- [ ] 余额查询成功/超时/非 200/坏 JSON/跨 origin 保护有测试；余额失败 UI 显示未知而非报错堆栈。
- [ ] TLS pin 指纹规范化、确认后生效、指纹变化拒绝连接（fail closed）、跨 profile/origin 隔离有测试，且真实接入网络 client 工厂。
- [ ] `prompt_cache_key` 默认规则（Chat off / Responses on）、`unsupported_feature` 识别与文案、context_length 覆盖保存/回读/校验有测试。
- [ ] TokenRouter 模板存在且参数正确，AiHubMix/Vercel/302.AI 未被加回（写断言测试）。
- [ ] 自定义 header 保存原文、发送时过滤受限 header 不报错；secret 值不出现在日志/异常/UI 完整回显/`toString()`。
- [ ] UI kit-only（无 material3、无 `AlertDialog`、无 `Color(0x`）、route 已注册、en + zh `strings_phase2.xml` 文案齐全。
- [ ] `store-ledger.json` 的 `oc.providerKeys.v1.` 与 `oc.hiddenProviderTemplates.v1` 行改为 `READ` 且 `nativeReader` 文件存在，`LocalStoreLedgerCoverageTest` 通过。
- [ ] `:quality:scan`、相关模块 `desktopTest`/Android 单测、CI fast（或 candidate）全绿；更新 `docs/handoff/REPORT.md` Phase 2 小节。

---

## 7. Phase 2.2 — Claude Code OpenAI → Anthropic 本机转换网关（详细规格）

### 7.1 旧实现与 Native 现状（先读代码）

- 旧方案：在 Paseo daemon worker 的 `127.0.0.1:4102` 上跑一个 OpenAI Chat Completions / Responses → Anthropic Messages 转换器，供 Claude Code 连接；原生 Anthropic 供应商直连、不经过转换器。
- 旧参考：
  - `docs/CLAUDE_GATEWAY.md`（先完整读）
  - `lib/domain/claude_gateway.dart`（转换协议、路由、token、端口、错误映射逻辑）
  - `lib/domain/claude_settings.dart`（`ocPlusClaudeBridge` 键 —— 台账里这行是 `NOT_STORED`， Native 侧不要恢复这个旧键名，用 Native profile 模型存）
  - `lib/builtin/claude_gateway_store.dart`（`oc.claudeGateway.v1.<profileID>.<providerID>` 存于 SharedPreferences —— 对应台账 DEFERRED 行，记录每个 profile+provider 的网关绑定/开关/配置）
- Native 现状（Phase 1 已核实）：
  - `native/engine/agents/.../providers/OwnProvider.kt` 里的 `OwnProviderScript` 会给 Claude Code 写 `settings.json`（`ANTHROPIC_BASE_URL`、`ANTHROPIC_AUTH_TOKEN` 和模型名）。
  - **Native 目前没有 OpenAI→Anthropic 转换器**（brief 明确说“没有找到转换器”）。当用户给 Claude agent 选了一个 **OpenAI Chat/Responses** provider 时，只把 `ANTHROPIC_BASE_URL` 指到 `https://api.openai.com/v1` 是跑不通的（Anthropic 协议 ≠ OpenAI 协议）—— 这正是本任务要补的核心。

### 7.2 安全架构（硬性要求，安全测试围绕这些写）

1. **纯协议转换器 vs 网络 IO 分层**（为了过 K11 / ExternalRules / `engineOrder` 门禁，强烈推荐下面分法）：
   - **纯转换核心放 `commonMain`**（如 `engine/agents` 或 `engine/delivery` 内新包 `.../claude/gateway/`，注意确认该 engine 能依赖 `kotlinx-serialization-json` 和 `:core:common`；若 `engine/delivery` 在 `engineOrder` 且位置合适也可放那，按 §3.1 核对依赖）：
     - 请求体：Anthropic `/v1/messages` 请求 JSON → 上游 OpenAI Chat Completions（`/chat/completions`）或 Responses（`/responses`）请求 JSON（**纯 `kotlinx.serialization.json` `JsonObject` ↔ `JsonObject` 变换函数**，不在 `commonMain` 里开 socket、不 import `java.*`、不 import `io.ktor`）。
     - 非流式响应：上游 OpenAI 响应 JSON → Anthropic Messages 响应 JSON。
     - 流式 SSE 转换：写一个**增量状态机（纯 Kotlin，不依赖 JVM）**：输入逐块字符串/字节解码后的 SSE event（或任意切分的 `ByteArray` chunk，内部用纯 Kotlin UTF-8 增量解码或按 `\n\n`/`\r\n\r\n` 边界缓冲，**处理跨任意 chunk 边界的半行 JSON**），输出 Anthropic SSE 事件列表。
     - URL/路径拼接与 header 构造纯函数、上游错误映射纯函数。
   - **Loopback HTTP 服务器与上游客户端放在 Android/JVM 层**（不在 engine `commonMain` 起 socket）：
     - 新建模块（例如 `:android:claude-gateway` 或并入一个合适的现有 `:android:*` 模块 —— 新建模块记得加 `native/MODULE_OWNERS` 行并用 `oc.android.library`）或者用 `:core:net` 适配 + Android 层 server。
     - 用 `java.net.ServerSocket`（或项目已有可用的轻量 server 依赖 —— 不要为服务器新引 Ktor Netty server 进 engine）监听 **`127.0.0.1`**（绑地址写 `InetAddress.getByName("127.0.0.1")`，**绝不绑 `0.0.0.0` 或 `::`**）。
     - 协程调度器：从注入的 `AppDispatchers.io` 起 `launch`，**不要写 `Dispatchers.IO` 字面量**（K4 门禁）。
     - 上游 HTTP 调用使用允许模块里的 Ktor client（如通过 `:core:net` 现有 `EngineFactory`/`HttpClient` 构造口，参照 `:core:net` `Http.kt` / `ws/` 用法），**禁止跟随 3xx 重定向**（`followRedirects = false` 或手工拒绝 3xx：收到 301/302/307/308 直接返回错误给调用方，绝不带着 Authorization key 跳到另一个 Location origin！）。

2. **端口与随机 token（防本机其它 app 蹭网关/盗上游 key）**：
   - **端口**：优先绑定端口 `0`（系统分配空闲端口）后读取实际 `localPort`；若 brief/兼容要求固定默认端口（旧默认 `4102` 在本机 `feature:integrations` 或别处若已被占用需查一下），用“先尝试首选端口，冲突则退到系统随机空闲端口”策略，并把实际端口写回 `OwnProviderScript` 使用的 `ANTHROPIC_BASE_URL`。**网关生命周期与 Claude agent/profile 绑定**：切换/关闭网关或停止对应 agent 时关闭 `ServerSocket` 与活跃连接，端口释放（写测试验证停止后原端口可立即重新 bind 或连接失败）。随机端口下 `OwnProviderScript` 必须在启动 Claude Code 前拿到**当前正在监听的真实端口**写进 `ANTHROPIC_BASE_URL`，不能写死 4102 而 server 实际跑在别的端口。
   - **独立随机本地 gateway token**（不是上游 provider key！）：
     - 用密码学安全随机数生成（Android 层 `java.security.SecureRandom` 生成 32 字节 hex/base64url）存入 Native **secret store**，每个 profile（或每次启用）独立。
     - 本地 server 收到请求必须校验 `Authorization: Bearer <gatewayToken>`（或 `x-api-key` header，Claude Code 对 `ANTHROPIC_AUTH_TOKEN` 用哪个 header 去 `OwnProviderScript` 和旧 gateway 源码确认，两种都兼容也行，但必须严格常量时间或等长比较避免时序侧信道、不匹配返回 **401**）。
     - 拒绝非本机来源请求：server 只监听 loopback 已保证网络层来源是 127.0.0.1；同时可检查 `Host` header 指向 loopback（防 DNS rebinding 场景浏览器请求打到 127.0.0.1 带外站 Host），非 loopback Host 拒绝。
   - **真实上游 provider API key 绝不进入任何子进程环境/argv/`settings.json`/日志**：
     - `ANTHROPIC_AUTH_TOKEN` 写的是**本地 gateway token**，不是 OpenAI 真 key！`ANTHROPIC_BASE_URL` 写的是 `http://127.0.0.1:<实际端口>`。
     - 上游真 key 只存在 Native secret store，由 loopback server 收到已鉴权的本地请求后，在发往上游 origin 的 HTTPS 请求 header（如 `Authorization: Bearer <上游key>`）里**临时注入**。
     - 网关转发上游响应/错误给 Claude Code 前，检查错误体/异常文案里是否意外回显了上游 key 或 Authorization header —— 用 `Redactor` 做一层兜底脱敏后再返回/记日志。
   - **保留上游路径语义**（brief 2.2 第 3 条）：上游 base URL 若带路径前缀（如 `https://example.com/api/v1`），转换器请求上游时要拼成 `https://example.com/api/v1/chat/completions` 或 `https://example.com/api/v1/responses`（不要粗暴地拼成 `.../api/v1/v1/chat/completions` 或丢掉 `/api/v1`）。规则先对齐旧 `lib/domain/claude_gateway.dart` 里怎么规范化 base path（尾部 `/` 处理、已含 `/v1` 时是否再追加 `/v1`），并写单测固定：
     - base `https://api.example.com/v1` → `/v1/chat/completions`
     - base `https://api.example.com/api/v1` → `/api/v1/chat/completions`（或按上游真实约定）
     - base `https://api.example.com`（无 `/v1`）→ 按旧规则 `/v1/chat/completions` 或原样（以旧源码测试为准）。

3. **协议转换覆盖范围**（对照旧 `lib/domain/claude_gateway.dart` 和 `docs/CLAUDE_GATEWAY.md` 确认细节，至少做到）：
   - **Endpoint**：Claude Code 调用 Anthropic `/v1/messages`（含 `/v1/messages/count_tokens` 若旧 converter 支持或有简单处理 —— 查旧源码，不支持就明确返回合适错误而非 404 崩溃）；上游侧支持 **OpenAI Chat Completions** 和 **Responses** 两种 API 形态（brief 2.2 验收明确说“Claude Code 使用 OpenAI Chat/Responses provider 能完成一轮带工具的对话”，所以**两种上游模式都要支持**，由 provider 配置决定上游走 Chat 还是 Responses）。
   - **请求转换 Anthropic → OpenAI**：
     - `system`（字符串或 block 数组）→ OpenAI system/developer 消息（Chat 是 `role: "system"`，Responses 是 `instructions` 或 system input —— 按 OpenAI Responses 规范与旧实现）。
     - `messages` 内 content blocks：`text` → 文本部分；`image`（`source.type = "base64"` + `media_type` + `data` → `data:<media_type>;base64,<data>`；URL source 若旧代码支持）→ `image_url`（Chat）/ `input_image`（Responses）；注意 Anthropic tool_result 里嵌套 image 的处理。
     - `tools`（Anthropic `{name, description, input_schema}`）→ OpenAI `tools`（Chat：`type:"function", function:{name, description, parameters}`；Responses：`type:"function", name, description, parameters`）。`tool_choice`（auto/any/tool/none 映射）若旧代码支持则对齐。
     - `tool_use` block（assistant 发起的工具调用）→ OpenAI assistant `tool_calls`（`id`, `type:"function"`, `function:{name, arguments: JSON字符串}`）或 Responses `function_call`；**多个并行 tool_use** 都要保留且 id 一一对应。
     - `tool_result` block（`tool_use_id`, `content`）→ OpenAI `role:"tool"` + `tool_call_id` + 文本内容（Chat）或 Responses `function_call_output`（`call_id`, `output`）。
     - 采样参数：`max_tokens`（Anthropic 必填/常用 → OpenAI `max_tokens` 或 `max_completion_tokens`/`max_output_tokens`，按上游模型兼容处理）、`temperature`、`top_p`、`stop_sequences`（→ `stop`）。注意部分模型（o 系列等）不接受 temperature —— 若旧代码有 omit 逻辑就带上。
     - `stream: true` 透传标记。
     - **Chat Completions ↔ Responses 差异**：Responses 输入是 `input` 数组（`type: "message"`、`role`、`content: [{"type":"input_text","text":...},{"type":"input_image","image_url":...}]`）以及 `function_call` / `function_call_output` 项，`max_output_tokens`、`text`/`tools` 结构不同，输出事件也是 `response.output_text.delta`、`response.output_item.done` 等 —— 写之前先读旧转换器对 Responses 的实现（`grep -n "responses" lib/domain/claude_gateway.dart`），不要自己凭印象发明字段名。
   - **非流式响应转换 OpenAI → Anthropic**：
     - 文本 → `content: [{"type":"text","text":...}]`
     - `tool_calls` / `function_call` → 多个 `{"type":"tool_use","id":...,"name":...,"input": <解析后的JSON对象>}`（`arguments` 是字符串，要 parse 成 JSON；arguments 为空串时给 `{}`；arguments 不是合法 JSON 时不要抛崩导致 500 泄漏堆栈，按旧策略包裹或报错）
     - `finish_reason` / status 映射：`stop`→`end_turn`，`length`→`max_tokens`，`tool_calls`/`function_call`→`tool_use`（注意若同时有 text 和 tool_calls，`stop_reason` 以 `tool_use` 优先，与 Anthropic 语义一致）。
     - `usage`：`prompt_tokens`/`input_tokens` → `input_tokens`，`completion_tokens`/`output_tokens` → `output_tokens`（Responses 若有 cached_tokens 映射以旧实现为准）。
     - 顶层模型 `model` 回传为响应 `model`，生成消息 id（`msg_...` 格式合法 id）。
   - **SSE 流式转换（最容易出 bug 的地方，重点写测试）**：
     - Anthropic 事件序列：`message_start` → `content_block_start`（text 或 tool_use）→ 多个 `content_block_delta`（`text_delta` 或 `input_json_delta` 的 `partial_json`）→ `content_block_stop` → （若有新 block 重复 start/delta/stop）→ `message_delta`（带 `stop_reason` 和 `usage`）→ `message_stop`。
     - 输入侧要能处理：
       - SSE 事件块跨任意网络 chunk 边界（例如 `"data: {\"choices\""` 和 `":[...]}\n\n"` 分两次到；`\r\n\r\n` 换行；空行 keep-alive `:` comment；`data: [DONE]`）。
       - 工具参数 JSON 字符串跨多个 delta 碎片到达（**做增量透传 `partial_json` 累积即可，不要试图每收到半个 JSON token 就 parse 一次完整 JSON！** 只在 block 结束时确认完整/非空）。多个 tool call 并发交错 index 时要按 OpenAI `index` 分别映射到独立的 Anthropic `content_block` index（Anthropic content_block index 按实际输出块递增，与 OpenAI tool_call index 建立映射表！这是并行工具调用最容易写错的地方）。
       - 文本 delta 与 tool delta 之间的 block 切换要正确关闭前一个 block 再开新 block，index 单调递增不重复。
       - 上游流中途返回 error JSON / 非 200 状态 / 连接中断：发 Anthropic `error` 事件（`{"type":"error","error":{"type":"api_error" 或合适类型,"message": <脱敏文案>}}`）并正常关闭流，不把上游 key 写进 `error.message`。
       - 取消传播：Claude Code 断开本地连接 / 协程取消时取消上游 HTTP 调用（结构化并发，不要泄漏一个还在烧 token 的后台流）。
   - **原生 Anthropic 入口仍可用 & 用户提示**（brief 2.2 第 6 条）：
     - 当 provider 原生就是 Anthropic Messages 协议时，`ANTHROPIC_BASE_URL` 直接指向原生 endpoint（或既有直连配置），**不强制走转换器**。
     - 当用户为 Claude 选 OpenAI provider 时，UI 明确显示转换器状态（启用/运行中端口/未运行原因）；转换器未启动/启动失败时给出可操作文案（如“本机转换器未运行，请先在 Providers 中启动 Claude 网关或改用 Anthropic 供应商”），不要静默把 `ANTHROPIC_BASE_URL` 写成 OpenAI 地址导致 Claude Code 报莫名其妙错误。

### 7.3 2.2 测试要求（必须写全）

在 `commonMain` 测试（`desktopTest`）覆盖：
1. 纯文本请求/响应 round-trip（多轮 system + user + assistant，中文/emoji Unicode 不损坏）。
2. 图片 base64 → OpenAI image_url / input_image data URL（MIME 类型保留）。
3. 单个工具调用、多个并行工具调用（Chat 与 Responses 两种上游格式各测一遍），`tool_result` 回传，多工具 id 配对不串。
4. `stop_reason` / `finish_reason` 各分支（`end_turn`/`max_tokens`/`tool_use`）与 `usage` 字段映射。
5. 流式：完整 SSE → Anthropic 事件序列正确；**把上游字节流按 1 字节、7 字节、13 字节、随机边界切片后结果与整段输入完全一致**（这是证明跨 chunk 健壮性的标准测法）；`\r\n` 与 `\n`、keep-alive 注释行、`[DONE]`；多工具 index 交错；长参数 JSON 跨 delta。
6. 错误路径：上游 401、404、429、500、返回 HTML 非 JSON、流中途 error、`unsupported_feature` —— 均映射为 Anthropic 错误形态，**上游 API key 绝不出现在输出里**（在测试里故意把假 key `sk-test-SECRET-...` 塞进上游错误回显字符串，断言输出不包含它！）。

Android/JVM 层 server 测试（放在 `:android:<gw>:src/test`，Robolectric `@Config(sdk = [26, 30, 35, 36])` 或直接 JVM socket 测试）：
- 未带 token / 错 token → 401，且不向上游发请求（用 fake upstream 端口计数器断言 0 次调用！）。
- 正确本地 gateway token → 上游收到 `Authorization` 注入真 key；真 key 未出现在传给 Claude 的响应或 `settings.json` 里（`settings.json` 断言测试：只含 gateway token 和 `127.0.0.1` URL）。
- server 只绑 `127.0.0.1`（断言 `socket.inetAddress.isLoopbackAddress`）；非 loopback Host header 拒绝。
- 上游返回 302 `Location: https://evil.example/` → 网关**不跟随**，返回错误且不向 `evil.example` 发起任何请求。
- 生命周期：start → 随机端口写入配置 → stop → 端口释放可重新 bind；重复 start/stop 不抛异常、不泄漏线程。

### 7.4 2.2 验收清单（DoD）

> **状态（2026-12-26）**：纯转换引擎、SSE 状态机、loopback server/上游客户端、台账 `oc.claudeGateway.v1.` 翻 `READ`、`M2Secrets`/sweep、app 层启动/停止与 `OwnProviderScript` 注入、设置页状态/停止入口与本地门禁均已完成；真机 Claude Code 闭环仍属 Phase 7 设备验收，本阶段以 loopback server 的 JVM 模拟上游端到端测试证明。

- [ ] 对应台账行 `oc.claudeGateway.v1.` 有真实 reader/mapper 并翻 `READ`（`nativeReader` 文件存在），`LocalStoreLedgerCoverageTest` 通过。
- [ ] Claude Code 使用 OpenAI Chat Completions provider 完成“文本 + 一轮带工具调用 + tool_result 回传”对话；使用 OpenAI Responses provider 同样完成一轮（测试中用模拟上游 HTTP server 端到端跑通完整闭环）。
- [ ] 原生 Anthropic provider 直连不被网关拦截/改写（测试覆盖）。
- [ ] 真上游 key 不出现在 env/`argv`/`settings.json`/日志/异常/测试输出；随机本地 token 鉴权 401 测试通过。
- [ ] 转换器停止/agent 停止后端口释放测试通过；失败文案用户可读、可操作（en + zh）。
- [ ] `:quality:scan`、模块测试、GitHub CI 绿；更新 `docs/handoff/REPORT.md` Phase 2 小节。

---

## 8. Phase 2.3 — 整机备份 / 恢复 v2 与跨包数据桥（详细规格）

### 8.1 旧格式与参考资料（动手前必须读完）

- 参考资料（raw URL 已验证 200，见 §1.2）：
  - `docs/BACKUP.md`（格式权威说明）
  - `HANDOVER_BACKUP_RESTORE_REWRITE.md`（旧仓库根目录 —— 备份重写的设计与踩坑，强烈建议先读这个再读代码）
- 旧源码（`Azx8788/opencode-plus` tag `flutter-final`，只读）：
  - `lib/backup/app_backup.dart`（导出实现：zip 结构、manifest、chat 文件名、天数过滤、text-only、计数上限）
  - `lib/backup/app_restore.dart`（导入实现：预检、冲突、回读、恢复计数）
  - `lib/backup/backup_server_files.dart`（服务器文件包含/合并规则）
  - `lib/backup/backup_staging.dart`（临时 staging 目录生命周期）
  - `lib/backup/backup_wiring.dart`（接线、UI 文案里的警告内容、`restored-chats` 暂存目录 —— 台账中 `restored-chats` 已标 `DROPPED`，意思是 Native 不复用旧 staging 目录名作为永久数据，而不是说 staging 机制可以不做）
- 先在旧源码里确认并记录以下精确值（本文列出已知值，但你写代码时要对着源码核对字段名）：
  - `manifest.json` 的顶层键名与格式标识（`format = "opencode-plus-backup"` / version = 2 或类似字段 —— **以旧源码实际键名为准**，同时写出能读旧 4.1.2/4.1.3 实际导出文件的真实解析测试，把字段名固定在测试里！）。
  - `chat/<date>-<title>-<id>.json` 的文件名清洗规则（标题里非法文件名字符、`/`、`..` 怎么处理、文件名长度截断）与 JSON 内部 schema（session 元数据、messages 数组字段、model/provider 字段、createdAt/updatedAt 时间单位是秒还是毫秒）。
  - `config/settings.json` 是 SharedPreferences 扁平 map 原样导出（`prefs` 所有 key-value 原样）—— 确认是否过滤了部分内部键，以旧源码白/黑名单为准。
  - `config/secrets.json` 是 `flutter_secure_storage` 键值对**明文**原样导出。

### 8.2 v2 归档布局

```text
manifest.json
config/settings.json      # prefs（按旧格式原样，冲突逐键处理）
config/secrets.json       # secure storage 键值，明文！（UI + README.txt 必须显著警告）
chat/<date>-<title>-<id>.json   # 会话文件（0 个或多个）
README.txt                # 说明文件：内容、明文密钥风险、恢复方法、计数摘要
```

### 8.3 导出规则（全部硬性）

1. **时间范围选项**：最近 `7` 天 / `30` 天 / `90` 天 / 全部（按会话最后活跃时间过滤，边界值规则与旧 `app_backup.dart` 对齐并用测试固定）。
2. **text-only 选项**：开启时不导出图片/附件 base64 大字段（只保留文本与工具文本部分 —— 具体剔除哪些 block/字段看旧代码对 text-only 的实现，保持一致；UI 清楚说明会省略图片/附件）。
3. **数量与体积上限**：
   - 单次导出最多 **500 个会话**（超出截断时在 `manifest.json` 和结果摘要/UI 里明确说明“已选 N，实际导出 500（达到上限）”，不要静默让用户以为全导出了）。
   - zip 最多 **20,000 个条目**（entries）。
   - zip 文件大小最多 **512 MB**（导出侧边写边统计压缩后字节数，超限时中止并清理半成品文件，给出明确文案；manifest/README 与实际条目数保持一致，不能中止后还留一个看似完整但损坏的 zip 在分享目录里）。
4. 原子写出：先写到 app 私有 staging 临时文件，完整写完、关闭 `ZipOutputStream`、校验可读后再移动到目标 SAF `Uri`（通过 SAF `ACTION_CREATE_DOCUMENT` 让用户选保存位置，别直接写 `/sdcard` 裸路径无权限）。失败/取消删除临时文件。

### 8.4 导入安全与拒绝规则（安全测试重点）

在**解压/读取任何内容之前**先做流式 preflight 扫描（`ZipInputStream` 逐条读 header 或用 `ZipFile` 遍历中央目录，但注意 `ZipInputStream` 与中央目录条目数可能不一致 —— 建议以**实际解压读取的条目流**做权威计数和字节计数，防止 zip 中央目录伪造绕过限制）：

1. **拒绝 v1 备份（按名与按格式双重拒绝）**：
   - 文件名或 manifest 表明是旧 v1（如包含 v1 专属文件名/结构，`manifest` format/version 为 v1 或无 v2 format 标记但出现 v1 目录布局）→ 明确报错“不支持旧版 v1 备份，请使用 OpenCode Plus 4.1.2+ 的整机备份 v2”，**绝不尝试半兼容解析**。
   - 写一个 fixture 测试构造 v1 样式 zip 断言被拒绝且错误文案指明 v1。
2. **拒绝路径穿越与畸形条目**：
   - 条目名包含 `..` 路径段、以 `/` 或 `\` 开头、包含反斜杠路径分隔 `\`（统一按危险拒绝或严格校验后拒绝任何含 `\` 的条目 —— 直接拒绝含 `\` 的最稳，因为旧导出只用 `/`）、Windows 盘符（如 `C:`）、NUL 字节 `\u0000`、空条目名。
   - **符号链接 / 特殊文件**条目：Unix mode 里文件类型位不是普通文件/目录（例如 `S_IFLNK` 0120000）的条目直接拒绝（java.util.zip 本身不直接暴露 symlink 位，需解析 central directory external attributes，或采用“只读条目内容为字节、绝不把 zip 内权限/链接属性应用到磁盘”策略 + 拒绝未知系统特殊文件 —— 在 Native 里所有 zip 内容**只通过 `Context` 私有存储 API/受控路径落盘，绝不调用 `Runtime.exec`/`chmod` 或写 zip entry 绝对路径**，并在文档/测试里验证 zip 内嵌 `../`、软链接属性位 fixture 不会写出目标目录外任何文件！）。
   - **规范化后重名碰撞**：两个不同原始名字规范化后指向同一个目标路径（例如 `chat/a.json` 与 `./chat/a.json`、`chat//a.json`、`chat/A.json` 大小写折叠策略按文件系统决定）→ 拒绝或明确去重报错（推荐拒绝冲突归档，避免覆盖未定义行为）。重复条目名也拒绝。
3. **Zip Bomb / 超限防护（导入侧同样卡死上限）**：
   - 条目数 ≤ **20,000**；总未压缩字节数设硬上限（例如 512 MB 或合理推导出的安全上限并与文档一致 —— 即使 brief 512 MB 指 zip 文件大小，导入时也必须限制未压缩总字节数防止 1 GB 文本压成 5 MB 撑爆 8 GB 内存的 session JSON 解析；建议限制未压缩总字节 ≤ 1 GiB 或按旧 `app_restore.dart` 的常量 —— **先 grep 旧源码有没有 `MAX_` 常量，有就直接用同一个值**）。
   - 单条目大小上限（例如单个 chat JSON 或 `config/settings.json` 的合理最大字节数），超限立即中止读取，**不先把整包 `readBytes()` 读进内存**（流式读取到上限 + 1 字节即抛错）。
   - 所有文件先落在 app 私有 cache/files 下的**本次恢复专属 staging 目录**（随机目录名），校验与预演（dry-run summary）通过后再进入应用阶段。
4. **临时目录清理**：staging 目录清理必须放在 **`finally`** 块里，覆盖：成功、用户取消冲突确认、解析失败、写入中途失败、协程取消（`CancellationException` 重新抛出）五种路径。写单测断言失败注入后 staging 根目录为空。

### 8.5 逐键冲突、回读与服务器文件合并

1. **逐键冲突（按 key 逐个决定，不是一刀切全包覆盖或全包跳过）**：
   - 冲突定义：本机已存在同名 key 且值与归档值不同（不存在的 key 默认直接写入，不算冲突；值相同的 key 幂等跳过并计入“未变化”计数）。
   - 三种策略（按单个 key 或按一组选择应用到其余同类冲突，UI 提供“全部保留本机 / 全部使用归档 / 跳过剩余冲突”快捷选择，同时支持逐键挑选 —— brief 说“逐键冲突：保留本机/使用归档/跳过”，至少要能逐键表达这三种决定）：
     - **保留本机（keep local）**：不写该 key。
     - **使用归档（use archive）**：写入归档值（若归档是明文 secret 或 pref 需转换的按转换规则写入目标存储）。
     - **跳过（skip）**：语义上确认保留本机当前状态且不写入归档值（在摘要计数里与 keep local 区分或合并说明均可，但 `XActions` 模型里枚举值 `KEEP_LOCAL` / `USE_ARCHIVE` / `SKIP` 三个独立值，与旧代码对齐！先查旧 `app_restore.dart` 里三个选项的实际 Dart 枚举名和差异，按旧语义实现，别自己把 keep/skip 混成一个）。
   - **秘密（secrets）与设置（settings）分开处理**（brief 强调两遍）：
     - `config/secrets.json` 的冲突列表**单独一组**呈现（标注为“凭据/密钥”，值掩码显示，不展示完整明文 secret！提供“显示/隐藏”按需单次查看或干脆只显示掩码+来源长度更安全），策略可以单独选。
     - `config/settings.json` 的冲突是另一组（显示值摘要）。
     - 旧 prefs 中属于 provider key / channel token 的明文键（如 `oc.providerKeys.v1.*`）：**走 §4.2 的转换 mapper 进 secret store + Native key ring 模型**，冲突判断针对转换后的 Native secret/ring 状态，不把明文 key JSON 写回 Native prefs。
2. **写入后回读验证（read-after-write）**：
   - 每写一个 pref / secret / 服务器文件后，**从目标存储重新读出**与预期写入值比对；不一致记入失败清单（区分 `applied` / `skipped` / `keptLocal` / `failedVerification` 计数），不要宣称“恢复成功 N 项”但其实没写进去。
   - 部分失败（部分成功 partial success）：汇报成功多少、跳过多少、失败多少及失败类别（不含 secret 值），已成功的项不回滚成半空（除非设计为整体原子事务 —— 旧设计是逐键恢复并允许部分成功，brief 测试项也点名“部分成功”，所以按**部分成功 + 清晰失败报告**实现，写对应测试）。
3. **服务器文件（`backup_server_files.dart`）**：
   - 包含范围：`opencode.json`、OpenCode auth（`auth.json` 等，以旧源码为准）、provider key 文件。
   - **只在“本机内置服务器”时包含/应用**（UI 开关默认按旧规则；若当前 profile 是连接远程服务器而非内置本机服务器，不把这些文件写进远程服务器配置）。导出和导入两侧都检查这个条件。
   - **合并而非整体覆盖**：对 `opencode.json` 与 auth/provider key JSON，解析 JSON 后**按 provider ID 合并**（归档里的 provider 条目加入/更新进本机配置，本机已有的其它 provider ID 保留不丢），而不是拿归档的 `provider` map 替换掉本机整个 `provider` map！冲突 provider ID 的取舍与用户选择的冲突策略一致（或单独询问），合并结果写回后**回读 JSON 验证 provider ID 集合符合预期**。
4. **会话导入 vs 只读架（brief 2.3 第 5 条）**：
   - 优先导入服务器（本机内置 OpenCode server）：研究 Native 现有 session/transcript 导入 API（在 `engine/transcript`、`engine/requests`、`engine/runtime`、`:protocol:*` 或 `:android:*` 里 grep `importSession`、`createSession`、`messages` 批量写入等现有能力）。
   - **如果当前 Native 不支持把历史会话完整写回 OpenCode server DB**：退到 **Native 应用内的只读架（read-only shelf）** —— 在 app 私有数据库/存储中保存恢复的会话 JSON，提供只读浏览页（标题、时间、消息列表可打开查看，明确标注“来自备份的只读会话，未导入服务器”），不伪造一个服务器上不存在却看起来能继续对话的假 session。
   - 选择哪条路要基于代码事实写进 `REPORT.md`（做了 server 导入还是只读架、为什么），并给只读架的存储/读取/去重（重复导入同一个 `<id>` 不产生两条副本，按归档 session id 幂等去重或让用户选择）写单元测试。台账里的 `restored-chats` 行当前是 `DROPPED`（旧 staging 目录名被淘汰），若 Native 的只读架使用自己的存储位置，不必把旧 `restored-chats` 行改成 READ（保持 DROPPED 即代表不用旧目录）；把理由写进 `REPORT.md`。

### 8.6 UI 与模块分层建议（避免撞门禁）

- **纯逻辑（无 `java.*`）放 `commonMain`**：manifest 序列化模型、配置/secret 冲突分类与合并策略纯函数、服务器 JSON 按 provider ID 合并纯函数、zip 条目路径合法性校验纯函数（给条目名列表/流式条目名判定合法性与碰撞）、导出计划计算（按时间/500 上限筛选会话、text-only 过滤）。放哪个 engine？
  - 查看 `engineOrder`：可考虑 `:engine:settings` 或新建纯 Kotlin 模块但注意纯 `engine` 新建需在 `engineOrder`/`settings.gradle.kts` 规则允许内 —— **更省事且不踩 engineOrder 的办法**：放在 `:core:common` 不合适（太具体），可以查看 `:engine:settings`（`engineOrder` 第一位）或 `:engine:integrations` 是否允许承载备份领域模型；或者放在 `:android:backup` 的 `src/main`（**Android 模块允许用 `java.util.zip`、允许用 JVM API、`explicitApi` 关闭**，而且 `:android:backup` 可以依赖 `:core:*` 和 `:engine:*`！）。
  - 权衡：把 **纯校验/合并/manifest/冲突策略**写成不碰 `java.*` 的 Kotlin 类放在 `:android:backup/src/main/kotlin/...` 的普通包里（不用 import Android 类也能在 Robolectric/JUnit 里直接测），把 `java.util.zip` 与文件读写放在同模块 `io` 子包 —— 这样**完全避开新建 engine 模块的 `engineOrder`/commonMain K11 限制**，同时模块依赖允许（`:android:backup` → `:core:*`），业务端口由 `:androidApp` 注入给 ViewModel 使用！这是落地 2.3 最稳的路径。若你更想把策略放 `commonMain` engine，先核对 §3.1 规则再动。
  - **模块边界提醒**：`:android:backup` 不能依赖 `feature:*` 或 `ui:kit`。UI（`feature:settings` 或新建 `feature:backup`）不能直接 import `:android:backup`（feature 的依赖白名单不含 `:android:*`）！所以：
    - 把 UI 需要的接口/状态模型（导出选项、预检摘要、冲突项描述、恢复报告）定义在 **feature 可依赖的位置**（例如 `:core:domain` / `:core:model` 的 backup 子包，或一个合适的 `engine` 的 API 包，注意 `engine` `commonMain` 不能引用 `android.net.Uri` —— 用 `String` 标识 SAF uri 字符串或 opaque handle 在 `:androidApp` 转换！）。
    - `:android:backup` 实现这些接口（操作 `Uri` 时在 `:android:backup` 内把 `String` 转 `Uri.parse(...)` 或用 Android `ContentResolver`），在 `:androidApp` 的 Metro graph 里 `@Binds`/`@Provides` 绑定。
- **UI 页面/弹窗**（kit-only）：
  1. 入口：Settings 里加“备份与恢复 / Backup & restore”入口行（找到 `feature/settings` 首页条目列表加一行 + 路由），新建 `feature:backup`（或放 `feature:settings` 子页 —— 新建 `feature:backup` 记得加 `MODULE_OWNERS` 行和确认 `ModuleRules` 允许它依赖所需 engine/core 模块；直接放 `feature:settings` 的 backup 子包通常最省事，少一个新模块的 owners/graph 配置工作）。
  2. **导出页**：范围选择（`KitChoiceGroup`/`KitSegmented`：7/30/90/全部）、text-only 开关（`KitSwitchRow`）、服务器文件开关（仅内置服务器可用时启用并说明）、**明文密钥警告确认框**（`KitConfirm` 明确写“归档内 `config/secrets.json` 含未加密 API key 与 token，请妥善保管，不要发给他人”，用户必须勾选/点击确认后才启动导出）、进度与结果摘要（会话数、settings 数、secrets 数、是否触发 500 上限、文件位置/大小、失败原因）。
  3. **导入页**：SAF 选择 zip（`ActivityResultContracts.OpenDocument` 或项目现有 SAF 封装，找 `feature:settings` 里有没有现成的文件选择器用法）→ 读取预检（显示归档创建时间、会话/pref/secret 数量、跳过的超限/损坏项或 v1 拒绝原因）→ **分组冲突选择器**（“设置冲突（N）”与“凭据冲突（M）”两个独立区块，逐键显示 key 名和选项 保留本机/使用归档/跳过，秘密值只显示掩码）→ 开始恢复 → 进度 → 完成报告（成功/回读一致数、保留本机数、失败数与可读原因）。
  4. **只读架页**（如果会话未导入服务器）：恢复的会话列表与只读消息查看页，en + zh。
  5. `README.txt` 由导出器生成，内容明确写明：格式版本、生成时间、包含计数、**`config/secrets.json` 为明文凭据的安全警告**、用 OpenCode Plus 5.0+ 恢复的方法、官方渠道以外勿分享。`README.txt` 本身不含任何密钥值。

### 8.7 2.3 测试矩阵（brief 要求：round-trip、旧格式拒绝、冲突、损坏、超大、部分成功）

在 JVM 单测（`:android:backup` 的 `src/test`，用内存临时文件夹 `TemporaryFolder` / `Files.createTempDirectory` 动态构造对抗性 zip，**不要把含密钥样式的 fixture zip 二进制直接提交进 git**，在测试代码里用 `ZipOutputStream` 现场生成最干净）覆盖：

1. **Round-trip**：构造种子 prefs + secrets + 若干带中文/特殊字符标题的会话 + 服务器文件 → 导出 v2 zip → 解到全新空环境（新 target store）→ 恢复 → 断言回读后 prefs/secrets/会话计数与内容一致，`manifest.json` 计数与实际条目数一致，`README.txt` 含明文警告字样。
2. **v1 拒绝**：构造无 v2 manifest 标记 / v1 专属结构 / v1 文件名特征的 zip → 断言明确拒绝且错误码/文案专门指出 v1（不是笼统“文件损坏”）。
3. **冲突**：
   - 本机已有不同值：测 `KEEP_LOCAL`（本机原值不变）、`USE_ARCHIVE`（被改成归档值）、`SKIP`（按旧语义验证结果）三态各自生效。
   - 本机不存在的 key 正常新增（不需要冲突决定）。
   - secrets 冲突与 settings 冲突分开统计、分开应用策略（对 secret A 用 `USE_ARCHIVE`、对 setting B 用 `KEEP_LOCAL` 互不干扰）。
   - 秘密值在冲突 UI state 摘要/异常 message 里不泄露完整明文（断言 `state.toString()` 不含 secret 全文，除非你只在 UI 掩码层处理 —— 最好在数据类里就不放完整明文 secret，预览阶段只放掩码预览与条目 key 名，用户选定后用 key 名去归档密文/暂存里取原文写入，**从根上避免 secret 进 Compose state 和截图**！强烈建议这么设计）。
4. **损坏与对抗输入**：
   - 非 zip 文件、截断 zip、CRC 损坏 zip → 优雅报错，staging 目录 `finally` 清理为空。
   - `../evil`、`a/../../evil`、`/abs/path`、`C:\\evil`、`a\\b`、含 `\u0000`、规范化重名/重复条目 → 全部拒绝，且目标目录外**没有任何文件被创建**（断言 parent 目录文件树不变）。
   - 伪造 symlink 外部属性位的 zip entry → 被安全拒绝或只作为普通数据拒绝落盘链接（按你实现的校验断言）。
5. **超大**：
   - 构造 >20,000 空条目 zip（用流式写很快）→ 在读到第 20,001 个时立即拒绝，不读完整个包。
   - 构造高压缩比 bomb（例如重复 `'a'` 压缩成很小体积但声明/实际解压几十 MB）→ 在未压缩字节上限处截停拒绝，不 OOM、不超时卡死（测试设 JUnit timeout 防回归死循环）。
   - 导出 >500 会话 → 只写 500 个 chat 文件，manifest 记录上限截断标志与原始请求计数。
6. **服务器文件合并**：本机已有 `providerA` 与 `providerB`，归档有 `providerB`（新值）与 `providerC` → 合并后 `providerA` 保留、`providerB` 按冲突策略更新、`providerC` 加入；非内置服务器模式下导出不含服务器文件、导入不写服务器文件；合并后回读验证通过。
7. **部分成功与回读**：注入一个第 3 个 key 写入失败的 fake store → 断言恢复流程不崩溃、前 2 个成功项保持、失败项计入失败报告、staging 目录已清理。注入 fake store“写成功但读回旧值”模拟回读不一致 → 断言该项被标记为 verification failed 而不是成功。
8. **会话去重与只读架**（若做只读架）：同归档恢复两次，列表里同一 session ID 不重复；只读会话内容完整可读。

### 8.8 跨包验收路径（写清楚给 Phase 7 真机验收用）

端到端人工/设备验收步骤（当前无 KVM 本机跑不了，写到 Phase 7 验收清单并在你完成后尽量用可用模拟器/真机验证）：

1. 设备 A（或同一台设备先后装两个不同包名的 APK）安装旧正式版 `4.1.2+68`（`com.azx8788.opencode.mini`，`versionCode=100277`）或 `4.1.3+69`（`100281`）。
2. 在旧版中准备种子数据：若干会话（含工具调用/中文标题）、自定义 provider + 多 key（key ring）、provider base URL / header / TLS pin、字体/主题设置、开启 Telegram 或通道配置（假 token 亦可验证键迁移）。
3. 在旧版使用 **4.1.2/4.1.3 自带的整机备份 v2 导出** 生成 `.zip`（不要自己写导出器代替旧版来测导入 —— 跨包验收的意义就是证明**旧版真实导出的 zip** 能被新版读懂！）。
4. 在设备上干净安装 OpenCode Plus 5.0 `switch`（`com.azx8788.opencode.go`，`versionCode=2000000`）：测试签名包即可安装（**不能**覆盖 `.mini`，两者并存，UID 独立）。
5. 在 OpenCode Plus 里用 v2 导入该 zip：核对预检计数与旧版导出报告一致 → 选择冲突策略 → 执行恢复 → 检查回读报告。
6. 核对：
   - 设置项（非密钥 prefs）数量与值符合策略。
   - 凭据进入 Native secret store（provider 调模型能用导入的 key 发出真实请求；prefs XML 里无明文 `sk-...` key ring JSON 残留）。
   - 会话出现在服务器会话列表或只读架中，消息数/标题一致。
   - 服务器文件按合并规则生效（内置服务器开启时）。
   - 旧 `v1` 备份文件导入被明确拒绝。
   - 旧版 `.mini` 的原数据**未被修改或删除**（卸载新版 `.go` 后旧版仍完好可用 → 这就是天然回滚保障）。

---

## 9. Phase 2 收尾时必须交付的东西（交给 Owner / 下一阶段）

1. **代码合并**：Phase 2 分支 CI（至少 fast + 受影响模块测试 + Android unit tests，合并前推荐 candidate 或 full lane）全绿后，通过 PR 或 fast-forward 合入 `origin/native/reboot`（**禁止 force push**）。如果 CI full/candidate 里有上游基线就失败的 flaky/图片 golden 失败，先用基线分支 run（见 `BASELINE.md` §8 的 baseline CI 链接）对比证明不是 Phase 2 引入，并在 `REPORT.md` 附上对比证据，不要静默忽略。
2. **台账闭环**：
   - `store-ledger.json` 中 2.1/2.2 完成的行从 `DEFERRED` 翻成 `READ`（填真实 `nativeReader` 路径）；尚未完成的保持 `DEFERRED` 并写明剩余原因。
   - `LocalStoreLedgerCoverageTest` 通过；`flutter-migration-readers` 不带 `-PflutterTree` 的全量 `test` 通过。
   - `M2Secrets` / `ProfileScope` 若新增了 secret 类别，有对应单测。
3. **更新 `docs/handoff/REPORT.md`**：严格按文件里 Phase 2 已有的 §11 模板 8 个字段填写（`分支/commit`、`CI run` 写**真实 run URL 和真实 conclusion**、`测试` 写 `<命令> / <通过数> / <失败数> / <skip>` 表、`设备` 写实际设备型号/API/语言或如实写未跑、`变更`、`数据迁移` 写迁移前后计数和差异、`风险/未决`、`证据`）。**写完后检查全文没有“应该”“大概”字样**（brief §11 明令禁止）。
4. **更新本文（`PHASE2_HANDOFF.md`）或另写 `PHASE3_HANDOFF.md` 草稿**：在文末加一节“Phase 2 实际落地说明与给后续 Phase 的接口提示”，说明：
   - key ring 的 secret store key 命名规则与读取端口（Phase 5 用量统计、Phase 7 验收都要用）。
   - 网关 loopback server 的启动/停止 API 与端口分配方式（Phase 6 裁剪、Phase 7 smoke 要用）。
   - backup v2 的导出/导入入口接口与只读架存储位置（Phase 7 跨包验收与回滚步骤要用）。
5. **不要越界做的事**：不要提前做 Phase 3（Shizuku/字体/主题/SAF/日志）或 Phase 4（三通道）的实现（把它们的 `DEFERRED` 行保持原样即可）；不要改 `main` 分支、不要打正式 Release、不要动旧仓库。

---

## 9.4 Phase 2 实际落地说明与给后续 Phase 的接口提示

本节记录 Phase 2 已落地的真实入口、存储位置与迁移接入点，供 Phase 5 用量统计、Phase 6 裁剪、Phase 7 跨包验收与回滚直接使用。

### 9.4.1 Provider key ring 与网关

- **key ring secret store 命名**：`ProviderKeyRingStore` 的 key 条目值通过 `StoreProviderSecrets` 写入 Native `PreviewStores.secrets`，键名为 `ProviderKeyRingKeys.secret(profileId, entryId)` = `oc.providerRingKey.<profileId>.<entryId>`；prefs 中只保留 ring 元数据 `ProviderKeyRingKeys.meta(profileId, providerId)` = `oc.providerRing.v1.<profileId>.<providerId>`，不存明文 key。读取端口为 `ProviderKeyRingStore`（`:engine:integrations-catalog/.../provideradv/ProviderKeyRing.kt`），app 适配 `KvProviderPrefs` / `StoreProviderSecrets`（`ProviderAdvancedWiring.kt`）。
- **旧 `oc.providerKeys.v1.<profileId>.<providerId>` 转换**：`LegacyProviderKeyRingReader.parse` + `ProviderKeyRingStore.importLegacy`，并由 `BackupApplyRunner.migrateLegacyKeys` 在 v2 恢复时调用，导入后删除原明文 prefs 键；`oc.claudeGatewayToken.*` 在 `M2Secrets.kt` 分类为 `AppMade`。
- **网关 loopback API 与端口**：`AppClaudeGateway`（`androidApp/.../graph/AppClaudeGateway.kt`）持有单实例、单活动 loopback server；`ClaudeGatewayStore` 管理 per-profile 随机本地 token（`SecureRandom` 32 字节）与 binding；`ClaudeGatewayProtocols.resolve` 决定上游协议；端口由 `:android:claude-gateway` 的 `ClaudeGatewayServer` 在 `127.0.0.1` 动态分配，同 profile/协议/端点/密钥复用，其余切换时停止旧 server 释放端口；`OwnProviderSheets` 与 `ProviderAdvanced` 提供显式停止入口。旧 `oc.claudeGateway.v1.<profileId>.<providerId>` 由 `BackupApplyRunner.migrateLegacyGateways` 通过 `ClaudeGatewayStore.saveBinding` + `gatewayToken` 接入。

### 9.4.2 备份/恢复 v2 入口与只读架

- **设置入口**：`Settings > Local data > Backup and restore` → `SettingsRoute.Backup`（`BackupViewModel` / `BackupScreen`）；只读架入口 `SettingsRoute.BackupShelf`（`BackupShelfViewModel` / `BackupShelfScreen`）。
- **端口接口**：`:engine:settings/.../backup/BackupPort.kt` 的 `BackupPort` 提供 `export(BackupExportRequest)`、`preflight()`、`apply(BackupRestoreChoices)`、`cancel()`；`BackupShelfPort.kt` 的 `BackupShelfPort` 提供 `items()` / `messages(chatId)`。真实设备实现为 `androidApp/.../graph/AndroidBackupPort.kt`（`@SingleIn(AppScope)` + `@ContributesBinding(AppScope, binding = binding<BackupPort>())`）与 `AndroidBackupShelfPort.kt`。
- **SAF 与生命周期**：`BackupSafHost` 用 `CreateDocument("application/zip")` 导出、`OpenDocument`（zip / x-zip-compressed / octet-stream）导入，沿用 `attach(activity)` / `activate(activity)` / `detach(activity)`，由 `MainActivity` onCreate/onResume/onDestroy 调用；预检归档缓存在 `app.cacheDir/backup-pending.zip`，`apply` 或 `cancel()` 均清理。
- **只读架存储位置**：`BackupChatShelf.persist(app.filesDir, archive, importedAt)`，实际目录为 **`app.filesDir/restored-v2/<folder>/chat/*.json`**（按 session id 幂等去重，附 `archive.json` 元数据）；`BackupChatShelf.read(app.filesDir)` 列出会话，`AndroidBackupShelfPort` 只读该文件树，不触碰 OpenCode server 数据库。能导入服务器的会话先经 `SessionImportDocument` + `SessionTransferGateway.importSession` 导入，无法导入的落只读架。
- **服务器文件与重启边界**：`AndroidServerFileTarget(BuiltinLinux.get(app))` 直读 Ubuntu rootfs 的 `root` 目录，仅 allowlist + canonical 边界内的配置/凭据/`.key` 文件参与；仅当 `oc.builtinServerOwner` 与 `LoadedProfile.managedOnPhone` 均成立且内置 Linux 已安装时，恢复后才调用 `BuiltinRuntime.restartOwned(profile)`。
- **失败映射**：文件选择取消/读取失败 → `BackupProblem.Device`；写入/校验失败 → `BackupProblem.Storage`；v1/损坏/空归档分别映射 `V1Rejected` / `Damaged` / `NotABackup` / `Empty`；用户取消恢复 → `BackupPortResult.Cancelled`。

---

## 附：快速避坑速查表

| 你准备写的东西 | 错误写法（门禁必挂） | 正确做法 |
|---|---|---|
| 在 engine `commonMain` 发 HTTP | `import io.ktor.client...` | 定义纯 Kotlin 接口端口；Ktor client 在 `:core:net` 或 `:android:*` / `:androidApp` 实现并注入 |
| 在 engine `commonMain` 开本地 server / 解压 zip | `import java.net.ServerSocket` / `java.util.zip.*` | 放 `:android:*`（如 `:android:claude-gateway`、`:android:backup`） |
| engine 引用另一个不在前面的 engine | 随便加 `project(":engine:foo")` | 先查 `engineOrder` / `ModuleRules.kt`；不在 `engineOrder` 的 engine（如 `integrations-catalog`）不能依赖其它 engine，改用端口 + `:androidApp` 绑定 |
| 含 `suspend` 的文件捕获异常 | `runCatching { ... }` | `attempt(...) { ... }` 返回 `Outcome<T>` |
| 协程切线程/延时取当前时间 | `Dispatchers.IO`、`Clock.System` | 注入 `AppDispatchers`、`kotlin.time.Clock` |
| 打日志 | `println` / `Log.d` / 打印 header map | `AppLog.tagged(...)` + `Redactor`；自定义 header 数据类覆写 `toString()` 掩码 |
| feature 弹窗/颜色/动画 | `AlertDialog`、`Color(0xFF...)`、`tween`、`Alignment.TopLeft`、`widthIn(max = 300)` | kit `KitConfirm`/`KitDialog`、design token 颜色/动效、`Alignment.TopStart`、不写数字 `max` |
| feature 里用字符串 | 在 `.presentation` 文件 import `ui.words.res` | `.presentation` 只放纯数据/ID；在 `XxxScreen` composable 里 `stringResource(Res.string.xxx)` |
| 加字符串 | 直接往 `values/strings.xml` 末尾挤，漏 `values-zh` | 新建 `values/strings_phase2.xml` + `values-zh/strings_phase2.xml`，占位符 en/zh 一致 |
| 写字符串提终端兼容 | 文案里写 “Termux ...” | 禁止（除已有 `andr_termuxRetiredNotice`）；写普通“终端/Ubuntu”文案 |
| Robolectric 指定 SDK 31/33/34 | `@Config(sdk = [33])` | 只用离线 SDK `{23, 26, 30, 32, 35, 36, 37}` 中的值 |
| 改台账标 READ | `nativeReader` 写还没创建的类名 | 先落 reader `.kt` 文件，`nativeReader` 写 repo 相对真实路径；不新增 `surface="notice"` |
| 推 feature 分支后发现 CI 没跑 | 以为 push 自动跑了 CI | `push` 只触发 `main`/`native/reboot`/`native/ci-*`；feature 分支用 `gh workflow run native-ci.yml ...` 手动触发 |
| 跑 `:androidApp` 契约测试 | 找 `testSwitchDebugUnitTest` 在 CI android-unit 里 | CI `android_tasks.sh` 跑的是 `:androidApp:testPreviewDebugUnitTest`；定向 custom `tasks` 里显式写全测试类全名（`--tests` 参数不要带引号和空格） |
| 给 `llms.txt` 换链接前缀 | 把 `raw.githubusercontent.com/Eslamasabry/...` 全替换成 `Azx8788` | `LlmsTxtTest` 把 `prefix` 钉死为 `https://raw.githubusercontent.com/Eslamasabry/opencode-mobile-next/master/`；若新增 `docs/releases/vX.Y.Z+code.md` 为最高版本号，必须同步在 `llms.txt` 加一条带该 prefix 的链接，且 notes 前 40 行不能出现 `retired`/`superseded` 单词 |
