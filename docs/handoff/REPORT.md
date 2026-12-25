# OpenCode Plus Native — 接管执行报告（REPORT）

> 格式遵循任务书 `AGENT_BRIEF.md` §11（原件保存在 `docs/handoff/AGENT_BRIEF.md`）。每个 Phase 用固定字段汇报；所有测试数、commit、CI 链接、日志路径均来自实际运行结果。尚未跑完或未执行的项明确写“进行中”或“未执行”，不用推测措辞。
> 交接给 Phase 2 执行者的主入口文档是 **`docs/handoff/PHASE2_HANDOFF.md`**；起点与 Phase 0 细节见 `docs/handoff/BASELINE.md`。

## 0. 执行事实与 Owner 覆盖规则（优先级高于任务书正文冲突条款）

任务书开头与第 10 行、第 68 行的 Owner 指令（`//项目地址等使用实际为准`），加上会话中 Owner 的明确补充，覆盖正文 §1.1 / Phase 1.1 / Phase 1.2 / §8.3 中冲突的旧值：

| 决策项 | 任务书正文冲突写法 | **实际采用（Owner 决定）** | 依据 |
|---|---|---|---|
| 目标仓库 | 正文个别地方提到旧仓库 | **`https://github.com/Azx8788/opencode-Go`**（PUBLIC，`default_branch=native/reboot`） | 任务书第 7 行 + 第 68 行 `//项目地址等使用实际为准`；绝不向 `Azx8788/opencode-plus` 推 Native 代码 |
| 包名 `applicationId` | Phase 1.1 / §8.3 写 `com.azx8788.opencode.mini` | **`com.azx8788.opencode.go`**（`switch` 正式包，无后缀）；`preview` 为 **`com.azx8788.opencode.go.preview`** | 任务书第 10 行 `0，包名 com.azx8788.opencode.go，只发 arm64-v8a版本` |
| Flavor 保留 | Phase 1.1 写“删除/停用 preview、switch、dev，改单一 release/debug” | **保留 `preview` 与 `switch` 两个 flavor（`dev` 已删除，含 `src/dev`、`src/devDebug`、`devSigning`、LeakCanary devDebug 配置）** | 保留 `assemblePreviewBenchmark`（CI 与 Phase 1 验收要求）与 `assembleSwitchRelease`（正式 release 目标），同时去掉 `dev` 多 flavor |
| Kotlin `namespace` / 类包名 | 不改 6,427 个文件的 package（两边一致） | **保持 `io.github.eslamasabry.opencode_mobile`** 不变 | 任务书 Phase 1.1；`ComponentFreeze.APP_ID` 等类 FQCN 前缀不变 |
| 迁移来源包名 | `FLUTTER_PACKAGE = "com.azx8788.opencode.mini"` | **`MigrationWiring.FLUTTER_PACKAGE = "com.azx8788.opencode.mini"`**；因为新 `applicationId` 是 `.go`，`adoptsFlutterData` 在新包干净安装时为 false | Owner 包名决定 + brief Phase 1.1；跨包 UID 不同，Android 不做覆盖安装共享私有数据 |
| 跨包数据桥 | 同包 `adb install -r` 覆盖迁移 | **backup v2 导出 → 导入（Phase 2.3）** + 同 UID 框架保留（同包升级时 S0/M1/M2… 仍可用） | Owner 改包名为 `.go` 的必然结果 |
| 签名策略 | Phase 1.2 要求一律使用旧 release keystore | **测试/预发布构建用测试签名（证书 `FDEB941F…A134`）；正式版才用旧正式证书 `6EF379E5…7EFFC`（`RELEASE_KEYSTORE_*`）** | Owner 原话：`"你使用测试签名不就好了，只有正式版我才会签名"` |
| 旧正式证书 | `PUBLIC_CI_CERT_SHA256` 改本仓库证书 | **`6EF379E5E8F4356F2C8F3E0C21290692BE6D94BFBC4B34D3BDF54FF089A7EFFC`**（旧正式 APK `apksigner` 实测值） | 上游 `1DE5BF…`、`842284…` 与 Legacy CI `2D010C…` 均非旧正式 lineage，已拒绝 |
| ABI | arm64 only（x86_64 仅 emulator） | **release 严格 `arm64-v8a` only**：`splits.abi.include("arm64-v8a")`、`isUniversalApk = false`、release `jniLibs.excludes` 排除 `armeabi-v7a`/`x86`/`x86_64` | Owner 第 10 行 + brief §2.9 |
| `main` 分支 | Phase 6 第 8 项最终切换 | **不创建、不触碰远端 `main`**；`scripts/native-release.sh` 内 `RELEASE_BRANCH="main"` 是目标契约，留到 Phase 6 第 8 项分支切换后使用 | brief §4.5 `不要碰 main` + Phase 6 第 8 项 |

## 0.1 最终报告汇总（§11 要求的 7 项，当前累计状态）

1. **实际起点/上游 SHA/版本**：上游 `https://github.com/Eslamasabry/opencode-mobile-next` `master` 的 `c9ef9ec15ebe5d4c4f1e3cdf6c82680f388adeb4`（`versionName=3.0.9`, `versionCode=10211`，3.0.9-rc，无 3.0.9 正式 tag/Release；上游最新正式版仍为 `v3.0.8+10210`）。本仓库默认分支 `native/reboot`。详见 `docs/handoff/BASELINE.md`。
2. **各 Phase commit / CI / 测试 / 设备证据**：见下方 Phase 0、Phase 1 小节。设备证据：Phase 0/1 未连接 Android 真机（本机无 `/dev/kvm`，未跑模拟器/真机安装测试），本阶段设备栏如实标“未执行（无设备/KVM）”；跨包与覆盖安装的设备验证归入 Phase 2.3 完成后与 Phase 7 验收。
3. **数据迁移前后计数**：
   - `docs/native/migration/store-ledger.json` 行数：**396 → 436**（新增 40 行：34 `DEFERRED`、5 `DROPPED`、1 `NOT_STORED`，**0 个无 reader 的假 READ**；另修改 1 个既有行的 `aliases`，给 `pref:oc.providerRuntimeRefresh.v1.` 增加 `"oc.providerRuntimeRefresh"` 别名）。
   - 本地旧树 `78fec8f6`（`v4.1.3+69`）在 Phase 1 前扫描（`FlutterKeyRegistryTest` B-MIGR-005）：**38 个未映射名字**；Phase 1 后运行真实 `FlutterStoreScanner.scan(/root/projects/opencode)`：**`SCANNED_TOTAL=365 OC_NAMES_COUNT=251 UNMAPPED_COUNT=0`**（日志 `/root/projects/native-handoff/logs/after-phase1-ledger-scan.txt`）。
   - 真实设备/沙箱迁移前后 prefs/secrets/chat 计数对比：未在真机执行；本机以 Robolectric 种子数据测试（`LocalSecretsAndSeedMigrationTest`）验证迁移逻辑，见 Phase 1 测试表。
4. **未完成/淘汰项及原因**：
   - `DROPPED`（5 行，明确淘汰不迁移，原数据留在旧 app 私有目录不动）：`oc.appLaunchStatistics.v1`（旧启动统计）、`oc.requestLog.v1`（旧请求日志）、`oc.taskTrace.`（旧任务追踪）、`oc.launchSession.v1`（旧启动会话临时态）、`restored-chats`（旧备份恢复暂存目录）。均为旧线内部统计/临时状态，不属于用户资产。
   - `NOT_STORED`（1 行）：`ocPlusClaudeBridge`（旧 Claude 设置里的标记键，Native 用 profile-scoped 配置与转换器端口替代，Phase 2.2 处理）。
   - `DEFERRED`（34 行新增，写明负责 Phase，绝不冒充已读）：Phase 2.1（`oc.providerKeys.v1.`、`oc.hiddenProviderTemplates.v1`）、Phase 2.2（`oc.claudeGateway.v1.`）、Phase 3.1（Shizuku 相关 5 项）、Phase 3.2（字体 3 项）、Phase 3.3（主题 1 项）、Phase 3.4（`.InternalStorageProvider` SAF）、Phase 3.5（`logs` 目录）、Phase 4（三通道/Telegram/QQ/OneBot/Manager 共 15 项）、Phase 5.1（长期记忆 3 项）、Phase 5.4（`oc.compactionBackups.v1.` 精确压缩备份 1 项）。
5. **许可证/隐私状态**：
   - 未改上游 LICENSE/MIT 版权与 NOTICE；上游 vendored 基线完整历史保留。proot/talloc/libandroid-shmem 的 GPL/LGPL/BSD 声明补齐与 Flutter 包表替换为 Native 依赖表属于 **Phase 6 第 4 项，尚未执行**。
   - 隐私：默认无 Firebase（`FIREBASE_GOOGLE_SERVICES_B64` 未配置，所有 workflow 的 Firebase 注入均改为可选，无配置时插件不应用、遥测 no-op）；`androidApp/src/main/AndroidManifest.xml` 保留 `firebase_*_collection_enabled="false"`。测试 keystore、`secrets.env`、`local.properties` 均未进入 git；已用正则扫所有改动文件，无 `ghp_`/private key 等模式。
6. **Release 链接、APK SHA256、signer**：
   - **未发布任何正式 Release**（正式版留给 Owner 用 `RELEASE_KEYSTORE_*` 签名）。仓库当前唯一的 Release 是非草稿 prerelease 的 Gradle 镜像 `gradle-dist-9.9.0`（非应用 APK），以及历史基线阶段外无应用 tag/release。
   - 测试签名 draft 构建路径 `native-release.yml`（`signing` 默认 `test`）已就绪但未触发正式 tag（tag 创建属于发布动作）。Phase 1 在 GitHub CI 上验证了 `assemblePreviewBenchmark` 与 `assembleSwitchRelease` 的构建/打包（见 Phase 1 CI 记录）；真机测试签名的 `native-release.yml` 草稿构建结果目前**未生成**。
7. **回滚步骤**：
   - 代码回滚：`native/reboot` 是线性历史，使用 `git revert <phase-commit>` 生成反向提交后正常 push（**禁止 force push**，不改写历史）。
   - 设备回滚（Phase 7 验收项）：因为新旧 `applicationId` 不同（`.mini` vs `.go`），卸载新版 `.go` 不会删除旧版 `.mini` 的私有数据；前提是不在旧版上清理数据、且用户已通过 v2 备份导出保留副本。Phase 2.3 落地 v2 导入导出后，回滚/数据恢复路径才完整闭环。

---

## Phase 0 — 冻结旧线、建立基线与仓库/凭据准备 — 2026-12-24

- 分支/commit: `native/reboot` 起点 `c9ef9ec15ebe5d4c4f1e3cdf6c82680f388adeb4`；Phase 0 收尾提交 `42af1ca611`（`ci(dependabot): remove Dependabot config on native reboot`）。旧仓库 `Azx8788/opencode-plus` `main` 保持 `78fec8f6e029573ac2f1cbfafda4a5a0a2b0732b` 未动。
- CI run: 基线（未改业务代码的 `c9ef9ec1`）GitHub-hosted `ubuntu-latest` 全绿：
  - https://github.com/Azx8788/opencode-Go/actions/runs/51618360697 （`baseline/c9ef9ec1`，success）
  - https://github.com/Azx8788/opencode-Go/actions/runs/51618235998 （`baseline/c9ef9ec1-qa`，success）
  - 后续 `42af1ca611` push 触发的 run `51767548823` 因 `gradle-dist-9.9.0` mirror release 处于 draft 状态导致 wrapper 下载失败（conclusion=failure）；重新发布为非草稿 prerelease（sha256 `0b00b0ffe07c4d4789c12d4935a44a7057d55774b7540bd4a3f76f336deb177a`）后 wrapper 下载恢复（`curl -fsSL` + `./gradlew` 实测通过）。
- 测试: `./gradlew -p build-logic test` / PASS（基线 JUnit 52s 通过） / 0 失败 / 0 skip；`bash native/tool/release/test/run_tests.sh` / 112 / 0 / 0；`python3 -I native/tool/ci/test_release_gate.py` / 29 / 0 / 0；`flutter-migration-readers` `test` 基线首跑因两个并发 Gradle 任务争用 `in-progress-results-generic.bin` 报 `NoSuchFileException`（非断言失败），串行重跑通过；基线真实旧树扫描 `-PflutterTree` B-MIGR-005 / 失败（按预期暴露 38 个未映射名字）。
- 设备: 未执行（无 Android 设备连接，宿主机无 `/dev/kvm`）。
- 变更: 新建 `Azx8788/opencode-Go`（默认分支 `native/reboot`，`origin` 指向它，`upstream` push 禁用）；推送 `baseline/c9ef9ec1`、`baseline/c9ef9ec1-qa`；镜像 Gradle 9.9.0 到本仓库 Release `gradle-dist-9.9.0`（非 draft prerelease）；生成 PKCS12 测试 keystore（alias `opencodego-test`）并配置 `TEST_*` / `SIGNING_*` GitHub secrets；清理自动生成的 5 个 Dependabot PR（#1–#5）和 Dependabot 分支、移除 `.github/dependabot.yml`；旧仓库创建 `flutter-final` tag → `78fec8f6`（`v4.1.3+69`），在已提前被 owner 合并的 PR #20 和已提前被 owner 关闭（未合并）的 PR #14 下留言说明冻结，不改旧 `main`、不归档、不改旧源码；下载旧 `4.1.2+68`（`100277`）与 `4.1.3+69`（`100281`）APK 核实包名 `com.azx8788.opencode.mini` 与证书 `6EF379E5…7EFFC`。
- 数据迁移: 未跑迁移；完成本地旧树 store 扫描，产出 38 个未映射写入名与 40 个本地键集合（38 扫描名 + 2 个字符串插值 FSS secret），供 Phase 1 入册。
- 风险/未决: 正式签名 `RELEASE_KEYSTORE_*` secrets 不在新仓库（旧仓库 secret 只写不可读，也未去旧 CI 提取），正式签名只能由 Owner 提供/执行；旧正式签名 `versionCode=100277/100281` 高于 `versionName` 暗示的序号，Native `2000000` 已避开冲突，但包名改为 `.go` 后不存在同包覆盖，跨包数据依赖 Phase 2.3。
- 证据: `docs/handoff/BASELINE.md`；本机 `/root/projects/native-handoff/logs/baseline-*.log`、`/root/projects/native-handoff/old-apks/`（含 `SHA256SUMS`）、`test-signing/cert.env`（仅指纹非密码）；GitHub tag `flutter-final` 与 `gradle-dist-9.9.0`。

---

## Phase 1 — Native 基线、身份、CI、迁移框架 — 2026-12-25

- 分支/commit: `origin/native/reboot`（Phase 1 初始提交 SHA：`336ec25bc8addcd1cdc3de82befe52077399f867`；修复 Phase 1 CI 两个失败的提交 SHA：`f2bdbfa7ce5f3e388ff4500610216a63969174d6`，`fix(release): escape signer literal and materialize ABI sequence`）
- CI run:
  - 修复后全绿基线（headSha 均为 `f2bdbfa7ce5f3e388ff4500610216a63969174d6`，均一次通过 `attempt=1`）：
    - Push `native/reboot` 触发的 `Native CI` full lane：https://github.com/Azx8788/opencode-Go/actions/runs/51793909458 （run ID `51793909458`，`status=completed`、`conclusion=success`，2026-12-25T13:40:45Z → 2026-12-25T14:15:29Z；`runner`、`plan`、`detekt`、`android unit tests`、`compile`（含 `compileAllTests`）、`apk`、8 个 `desktop tests`（分片 0–7）、`summary` 全部 `success`）
    - 手动 `workflow_dispatch` 定向 custom tasks 验证：https://github.com/Azx8788/opencode-Go/actions/runs/51793923240 （run ID `51793923240`，`status=completed`、`conclusion=success`，2026-12-25T13:40:52Z → 2026-12-25T13:46:05Z；任务串 `:androidApp:assembleSwitchRelease :androidApp:proveFirebaseAbsent :androidApp:testPreviewDebugUnitTest --tests ...ReleaseShapeTest --tests ...ReleaseScriptContractTest --tests ...AppEntryContractTest`；`custom tasks` 日志 `BUILD SUCCESSFUL in 2m 57s`，`OC-VERDICT` 记录 `testPreviewDebugUnitTest` 23 tests / 0 failed / 0 skipped，`task_status` 中 `:androidApp:assembleSwitchRelease`、`:androidApp:verifySwitchReleaseNativeLibraries`、`:androidApp:proveFirebaseAbsent`、`:androidApp:verifySwitchReleaseIdentity` 均为 `RAN`；`summary` 为 `success`）
  - 历史失败 run（headSha `336ec25bc8addcd1cdc3de82befe52077399f867`，已由上方 `f2bdbfa7` 修复）：
    - Push `native/reboot` full lane：https://github.com/Azx8788/opencode-Go/actions/runs/51787331932 （run ID `51787331932`，最终 `conclusion=failure`，2026-12-25T13:11:50Z 完成；仅 `android unit tests`、`compile`、`summary` 三个 job 为 `failure`，`plan`、`detekt`、8 个 desktop 分片、`apk` 等均 `success`；失败原因仅一项：`ReleaseShapeTest.kt:180:95 Unresolved reference 'PUBLIC_CI_CERT_SHA256'`（普通字符串中 `$PUBLIC_CI_CERT_SHA256` 被当作 Kotlin 变量插值），导致 `:androidApp:compilePreviewDebugUnitTestKotlin` 与 `:androidApp:compileSwitchDebugUnitTestKotlin` 编译失败）
    - 手动 dispatch 定向 custom tasks：https://github.com/Azx8788/opencode-Go/actions/runs/51787353689 （run ID `51787353689`，最终 `conclusion=failure`，2026-12-25T13:08:55Z 完成；`custom tasks` 与 `summary` 为 `failure`，`:androidApp:assembleSwitchRelease` 打包本身成功；两个失败：① 同一 `ReleaseShapeTest.kt:180` 插值编译错误（`compilePreviewDebugUnitTestKotlin`）；② `:androidApp:verifySwitchReleaseNativeLibraries` 抛 `java.lang.IllegalStateException: This sequence can be consumed only once`（`presentAbis` 的 `distinct().sorted()` 返回惰性 `Sequence`，被 `!in` 和 `.any {}` 消费两次））
  - 基线 CI（未改代码 `c9ef9ec1`）见 Phase 0 小节两条 success 链接。
- 测试: 以下命令均在本机 JDK 21 + `ANDROID_HOME=/root/android-sdk` 实际执行并通过（`:quality:scan` 最后一次执行于 `llms.txt` 与 `docs/releases/v5.0.0+2000000.md` 更新之后）：

  | 命令 | 通过数 | 失败数 | skip | 备注/日志（本机路径前缀 `/root/projects/native-handoff/logs/`） |
  |---|---:|---:|---:|---|
  | `./gradlew -p build-logic test`（`native/` 下） | 35 | 0 | 0 | 3 个测试类（含 `ReleaseKeyTest` 新增 PKCS12/JKS `storeType` 用例）；`phase1/build-logic-test.log` |
  | `./gradlew :engine:entry:desktopTest :engine:updates:desktopTest :android:migration:testQaUnitTest` | 57 + 45 + 97 = **199** | 0 | 0 | `:engine:entry` 57、`:engine:updates` 45（含 `AppUpdatesTest` 25 条更新证书/更新源用例）、`:android:migration` 15 个类 97 条（含新增 `LocalSecretsAndSeedMigrationTest` 2 条）；`phase1/migration-entry-updates-tests.log` |
  | `./gradlew :feature:gate:desktopTest --tests "*GateFallbackLedgerTest*"` | 2 | 0 | 0 | 含 B-MIGR-009 notice 台账与 fallback 计数一致性；`phase1/gate-ledger-test.log`（`BUILD SUCCESSFUL in 5m 54s`） |
  | `./gradlew :quality:scan -Poc.testCompileGuard=off` | 133 | 0 | 0 | `scanTest` 28 个测试类全部通过（KonsistRules、BuildRestGates、ComponentFreezeTest/PlantedTest、LlmsTxtTest、ModuleOwnersTest、DeadModulesGuardTest、PrivacyLeakGuardTest 等）；`phase1/quality-scan-after-llms.log` |
  | `./gradlew :android:platform:test -Poc.testCompileGuard=off` | 110 | 0 | 0 | `testDebugUnitTest` 18 个类（含 `StaticShortcutsTest`、`LaunchHandoffContractTest`、`EntryCaptureTest`）；`phase1/android-platform-test.log`（`BUILD SUCCESSFUL in 1m 33s`） |
  | `cd native/tools/flutter-migration-readers && ./gradlew test`（不带 `-PflutterTree`） | 97 | 0 | 2 | 2 个 skip 为需传 `-PflutterTree` 才运行的实机树扫描用例；`phase1/` 对应 XML 统计 |
  | 同上，`./gradlew test --tests "*LocalStoreLedgerCoverageTest*" -PflutterTree=/root/projects/opencode` | 4 | 0 | 0 | 实跑旧仓库扫描，未映射数 = 0；`phase1/readers-live-scan.log` |
  | `python3 -I native/tool/ci/test_gate.py` | 89 | 0 | 0 | 修改 `native-ci.yml` `owner-build` 后复跑通过；`phase1/test-gate-py-after-ci.log` |
  | `bash native/tool/release/test/run_tests.sh` | 112 | 0 | 0 | 更新证书/包名/版本号契约后复跑通过；`phase1/release-tools-after-ci.log` |
  | `python3 -I native/tool/ci/test_release_gate.py` | 29 | 0 | 0 | 修改 `'master'→'main'` 契约后复跑通过；`phase1/test-release-gate-rerun.log` |
  | `python3 -I native/tool/qa/check_tested_pins.py` | 脚本通过（rc=0） | 0 | — | Claude Code / Paseo pins 均在 `agent-pins.json` tested 列表中 |
  | `native/tool/version_code.sh check` 与 `next --kind release` | rc=0；next=`2000010` | 0 | — | `native/BUILD_NUMBERS.md` 已追加 `2000000` 台账行 |
  | 本机额外预检：`ReleaseShapeTest`/`ReleaseScriptContractTest` 文件断言 Python 复刻 + 5 个沙箱动态用例 | 全部通过 | 0 | — | 预检中抓到并修复了 `ReleaseScriptContractTest` 残留的 `RELEASE_BRANCH="master"` 断言（已改为 `"main"`）；真 JVM `:androidApp` 测试以 CI 上述 custom 与 full run 为准 |

  以下三行为 CI 修复提交 `f2bdbfa7` 前的本地实测与预检（执行环境：重新分配的 Ubuntu Linux 沙箱，重新克隆 `origin/native/reboot` 至 `/root/projects/opencode-plus-native`，新装 Temurin JDK 21.0.13（Gradle 启动用）、JDK 17.0.21（`jvmToolchain(17)`）、Android SDK `platforms;android-37.1` 与 `build-tools;37.0.0` 至 `/root/android-sdk`，并拉取 hash-pinned `tools/vendor/fetch.sh` AAR；本机日志位于 `/root/projects/native-handoff/logs/phase1-fix/`）：

  | 命令 | 通过数 | 失败数 | skip | 备注/日志 |
  |---|---:|---:|---:|---|
  | `./gradlew :quality:scan -Poc.testCompileGuard=off`（`native/` 下，JDK 21 + `ANDROID_HOME=/root/android-sdk`） | 133 | 0 | 0 | `scanTest` 28 个 XML 测试类统计 `tests=133 failures=0 errors=0 skipped=0`，`BUILD SUCCESSFUL in 4m 24s`（rc=0）；`phase1-fix/quality-scan.log` |
  | `bash native/tool/release/test/run_tests.sh` | 112 | 0 | 0 | 输出 `release tools: 112 passed, 0 failed`、`PASS: release tools contract`（rc=0）；`phase1-fix/run_tests.sh.log` |
  | `ReleaseShapeTest.kt` 全部 13 处 `workflow.contains` 字面量 Python 解析核对 `.github/workflows/native-release.yml` | 13 | 0 | 0 | 第 180 行已改为 `\"\\$PUBLIC_CI_CERT_SHA256\"`（转义 `$` 字面量）；`workflow` 运行时断言以 CI run `51793923240` / `51793909458` 的真 JVM 测试通过为准 |

  - **已知预期内行为（非漏测隐瞒）**：在 `flutter-migration-readers` 里跑**全套** `./gradlew test -PflutterTree=/root/projects/opencode`（不加 `--tests` 过滤）时，唯一失败的是上游 `FlutterKeyRegistryTest` 的 `B-MIGR-005 rescanning a Flutter checkout...`，原因是它的 oracle 是 `FlutterKey` 枚举快照，而本阶段有意**没有把 40 个本地键加进 `FlutterKey` 枚举**（加进去会触发 B-MIGR-007 要求 `Handling` 枚举同步且改动共享模型语义）。`LocalStoreLedgerCoverageTest`（B-MIGR-101/102）专门用真实 `FlutterStoreScanner` + `StoreLedger.unmapped` 断言 0 未映射，已通过。Phase 2+ 若要把本地键纳入 `FlutterKey` 枚举，必须先读 `Handling` 映射规则再动。
- 设备: 未执行（本机无 Android 设备、无 `/dev/kvm`；Robolectric 单测使用离线 SDK，`:android:migration` 按既有配置运行通过）。brief Phase 1 验收中“同包覆盖安装 4.1.2”因 Owner 将包名改为 `com.azx8788.opencode.go` 在 Android 机制上变为跨包安装，数据迁移验收改由 Phase 2.3 v2 备份导入导出承担（本阶段完成 seed 单测与 `FLUTTER_PACKAGE` 指向核对）。
- 变更: 主要文件与模块如下（全部位于 `native/` 或 `.github/`、`scripts/`、`docs/`）：
  - **身份、版本、Flavor、ABI、签名**
    - `native/version.properties`：`5.0.0` / `2000000`；`native/BUILD_NUMBERS.md` 追加 `2000000` 行。
    - `native/build-logic/convention/src/main/kotlin/oc/buildlogic/Namespaces.kt`：新增 `GO_APPLICATION_ID="com.azx8788.opencode.go"`、`GO_PREVIEW_APPLICATION_ID="com.azx8788.opencode.go.preview"`（`PREVIEW_APPLICATION_ID` 指向后者，`APP` 不变）；`OcAndroidApplicationPlugin.kt`：`defaultConfig.applicationId = Namespaces.GO_APPLICATION_ID`，`preview` `applicationIdSuffix=".preview"`。
    - `native/build-logic/convention/src/main/kotlin/oc/buildlogic/ReleaseKey.kt`：支持 `storeType`（默认 `PKCS12`），`ReleaseKeyTest.kt` 增加 PKCS12 默认值与显式 JKS 用例。
    - `native/androidApp/build.gradle.kts`：Firebase `flavorIds` 改为 `.go.preview` / `.go`（无 `google-services.json` 时仍不 apply Firebase 插件）；`ReleaseSigning` 透传 `storeType`；删除 `dev` flavor、`devSigning`、`src/dev`、`src/devDebug` 与 LeakCanary dev 依赖注释；`preview` 加 `.preview` 后缀；`splits.abi` 只 `include("arm64-v8a")`、`isUniversalApk=false`；`release` `jniLibs.excludes` 排除 `armeabi-v7a`/`x86`/`x86_64`；`VerifyNativeLibraries` 按 APK 内实际 `lib/` 条目校验 `arm64-v8a` 存在且 arm64 split 不夹带其它 ABI；`VerifyReleaseIdentity` `SWITCH_PACKAGE="com.azx8788.opencode.go"`、`FIRST_RELEASE_CODE=2000000`；`verifyProductionLineage` 用 `KeyStore.getInstance(storeType)`，正式包（`-Poc.publicRelease=true`）只接受 `6EF379E5…7EFFC`，非公开构建额外接受 `ocTestCertSha256`/`OC_TEST_CERT_SHA256` 指定的测试证书，上游 `1DE5…`/`8422…` 移除。
    - 应用名：`androidApp/src/main/res/values*/strings.xml`（原本每个文件只有 `app_label_preview` 一项，未删除任何其它字符串）与 `src/switch/res/values/strings.xml` 统一为 `OpenCode Plus`（`translatable="false"`）。
  - **桌面快捷方式、Tile、组件冻结**
    - `androidApp/src/main/res/xml/shortcuts.xml`、`android/platform/src/main/res/xml/shortcuts.xml` `targetPackage` 改为 `com.azx8788.opencode.go`；`androidApp/src/preview/res/xml/shortcuts.xml`、`android/platform/src/main/res/xml/shortcuts_native.xml` 改为 `com.azx8788.opencode.go.preview`。
    - `android/platform/.../StaticShortcuts.kt`：`PREVIEW_PACKAGE = "com.azx8788.opencode.go.preview"`。
    - `engine/entry/.../EntryIntentParser.kt`：`APP_PACKAGE="com.azx8788.opencode.go"`，新增 `PREVIEW_PACKAGE="com.azx8788.opencode.go.preview"`；`ATTENTION_TILE`/`PAUSE_TILE` 保持类 FQCN（`io.github.eslamasabry.opencode_mobile.*TileService`），`tile` 同时接受正式包与 preview 包。同步更新 `EntryIntentParserTest`。
    - `quality/src/test/.../ComponentFreeze.kt`：新增 `TARGET_PACKAGE`/`PREVIEW_TARGET_PACKAGE` 校验 shortcut `targetPackage`，`APP_ID`（类包名）不变；`ComponentFreezePlantedTest.kt` 增加正/反 planted 用例。
  - **跨包迁移边界与 Updater**
    - `androidApp/.../graph/MigrationWiring.kt`：`FLUTTER_PACKAGE = "com.azx8788.opencode.mini"`。
    - `engine/updates`：`AppUpdates.kt` 的 `PUBLIC_RELEASE_SIGNER_SHA256` 改为 `6EF379E5…7EFFC`；`ReleaseCheck.kt`、`AppRelease.kt` 更新源改为 `Azx8788/opencode-Go`（owner `"Azx8788"`、repo `"opencode-Go"`）；相关 `commonTest` 与 `UpdateFakes.kt` 同步更新。
  - **Release 脚本与门禁**
    - `native/tool/release/identity_gate.sh`、`native/tool/qa/owner_preflight.sh`：包名 `com.azx8788.opencode.go`、`FIRST_RELEASE_CODE=2000000`、正式证书 `6EF379E5…` 与测试证书 `FDEB941F…` 白名单（Legacy CI `2D010C…`、debug key、上游证书拒绝）。
    - `scripts/native-release.sh`：`RELEASE_BRANCH="main"`（所有 `master` 引用改为 `main`）、正式证书 `6EF379E5…`、本机 owner/test lineage 对应测试证书 `FDEB941F…`、包名 `com.azx8788.opencode.go`、只收集 arm64 APK（`opencode-plus-<name>-<code>-arm64-v8a.apk`）、标题 `OpenCode Plus`。
    - `native/tool/release/test/run_tests.sh`、`native/tool/ci/test_release_gate.py`：同步上述常量与 `main` 分支契约。
    - `androidApp/src/test/.../ReleaseShapeTest.kt`（版本 `5.0.0`/`2000000`、包名、证书、仅 arm64、flavor 集合、label、workflow 字符串）、`ReleaseScriptContractTest.kt`（`main` 分支、正式与测试双证书、上游证书不在场）、`AppEntryContractTest.kt`（shortcut `targetPackage`）全部按新契约更新且未削弱拒绝条件。
    - CI 一行级修复提交 `f2bdbfa7ce5f3e388ff4500610216a63969174d6`（仅 2 文件各改 1 行，未删测试、未放宽断言）：① `ReleaseShapeTest.kt:180` 改为 `\"\\$PUBLIC_CI_CERT_SHA256\"`；② `androidApp/build.gradle.kts` 的 `VerifyNativeLibraries` 中 `presentAbis` 末尾加 `.toList()` 物化（保留 `val abis = listOf("arm64-v8a")` 与 `"an arm64-v8a split also carries"` 字面量不变）。
  - **Workflow 与 wrapper**
    - `native/gradle/wrapper/gradle-wrapper.properties`：指向本仓库 `gradle-dist-9.9.0` 镜像。
    - `.github/actions/native-setup/action.yml`：`cache-read-only` 仅在 `main` 或 `native/reboot` 为 false。
    - `.github/workflows/native-ci.yml`：`base` 默认 `native/reboot`；`runner` input 只剩 `github` 且 `where` job 固定输出 `runs_on=["ubuntu-latest"]`；`push.branches` 为 `main`、`native/reboot`、`native/ci-*`；protected branch 判断含 `main`/`native/reboot`；7 处 job 级 `continue-on-error` 设为 `false`；`owner-build` 改为只接受 `arm64-v8a`、Firebase secret 可选且文件名为 `google-services-com.azx8788.opencode.go.json`。
    - `.github/workflows/native-release.yml`：`workflow_dispatch` only；`signing` choice `[official, test]` **`default: test`**（文档定稿前由 `official` 改为 `test`，与 Owner 测试签名规则对齐）；`PUBLIC_CI_CERT_SHA256` 为正式证书 `6EF379E5…`；测试签名用 `SIGNING_KEYSTORE_*`/`TEST_KEYSTORE_*` 并用 `keytool` 预检证书指纹、写 `storeType=PKCS12` 的 runner 临时 `key.properties`（用后 `if: always()` 删除）；正式签名要求 `RELEASE_KEYSTORE_*`（兼容 `RELEASE_KEYSTORE_PASSWORD`）并用 `-Poc.publicRelease=true`；只收 arm64 APK + R8 `mapping.txt` + `SHA256SUMS`，过 `kept_classes_check.sh` 与 `identity_gate.sh`（`--plain-release` 或 `--test-build`）；只建 `--draft --latest=false`，遇到已发布 release 直接报错 `Refusing to touch a published release`；Firebase 可选；notes 首行校验 `# OpenCode Plus <name>+<code>`。tag 祖先检查兼容 `origin/main` 与 `origin/native/reboot`（Phase 6 切 `main` 前后都可用）。
    - `.github/workflows/byo-host-bundle.yml`：仅 `workflow_dispatch` 且 job `if: ${{ false }}` 停用。
    - 未改动 `native-ci.yml` 中 setup-java 的多行 `17\n21` 写法（`B-BUILD-031` 与 `test_gate.py` 89 项已验证通过）。
  - **新增 release notes 与索引**
    - `docs/releases/v5.0.0+2000000.md`（首行 `# OpenCode Plus 5.0.0+2000000`）与 `llms.txt` 最新 release notes 链接同步更新（`llms.txt` 链接 URL 前缀按 `LlmsTxtTest` 契约保留上游前缀，原因已写入 `PHASE2_HANDOFF.md`）。
  - **迁移台账与测试**
    - `docs/native/migration/store-ledger.json`：+40 行 + 1 个既有行 alias（明细见 Phase 0/1 数据迁移小节与上文 0.1）。
    - `native/android/migration/.../steps/M2Secrets.kt`：在 `SecretKind.of` 中显式登记 7 条本地 secure 分支（`oc.telegramBot.token.`、`oc.channels.manager.apiKey`、`oc.channels.qqOfficial.clientSecret`、`oc.channels.onebot11.accessToken`、`oc.channels.`、`oc.longTermMemory.`、`oc.providerKeys.`），返回 `SecretKind.Deferred to null`（同 key 名复制、不覆盖较新 Native 值、不标 reentry、不落进 `Other` 兜底）。
    - 新增 `tools/flutter-migration-readers/.../ledger/LocalStoreLedgerCoverageTest.kt`（4 个测试：29 家族覆盖、40 本地名字覆盖、所有 READ 行 reader 文件真实存在、传 `flutterTree` 时实扫 0 未映射）。
    - 新增 `android/migration/src/test/.../LocalSecretsAndSeedMigrationTest.kt`（2 个测试：本地 secure key 分类为 Deferred；seed `World` 跑迁移后 secrets 复制且不覆盖较新 native 值、无 reentry 标记、deferred prefs 不被误动、`files/linux/ubuntu`/`files/projects`/`opencode.db`/`agent_homes` 字节级一致）。
- 数据迁移:
  - 台账覆盖：29 个 brief 本地 `oc.*` 家族 100% 有非 catch-all 行；40 个本地写入/secure 名字 100% 有行；`LocalStoreLedgerCoverageTest` 同时断言所有既有与新增 `READ` 行的 `nativeReader` 指向真实存在的 repo 文件。
  - 实扫旧仓库 `78fec8f6`：迁移前未映射 38 → 迁移后台账未映射 **0**（`SCANNED_TOTAL=365 OC_NAMES_COUNT=251 UNMAPPED_COUNT=0`）。
  - 本阶段没有为本地 deferred pref 提供 Native reader（如实标 `DEFERRED`，留对应 Phase 实现后改 `READ`）；同包秘密复制在 `M2Secrets` 显式分类为 `Deferred` 且不触发重输；跨包（`.mini` → `.go`）的秘密/prefs 传递由 Phase 2.3 backup v2 完成。
- 风险/未决:
  1. **Phase 1 验收里依赖真机/跨包的部分尚未闭环**：本机无真机/KVM；“4.1.2 数据计数一致地跨包进入 Native”依赖 Phase 2.3 backup v2 完成后做设备验收（Phase 7 验收项）。本阶段只交付了同包/同框架下的 seed 单测与 0 未映射台账证据。
  2. **测试签名 `native-release.yml` 端到端草稿发布未实跑**：它需要已存在的 tag `v5.0.0+2000000`（且 tag 指向的 commit 在 `origin/main` 或 `origin/native/reboot` 上）以及对应 release notes 文件（`docs/releases/v5.0.0+2000000.md` 已备好）。打 tag 属于发布动作，本阶段未擅自打 tag；`native-release.yml` 在 CI 上通过脚本门禁自测、契约测试与 `assembleSwitchRelease` 编译打包验证。另外 `scripts/native-release.sh` 坚持 `RELEASE_BRANCH="main"`（brief 目标契约），在 Phase 6 第 8 项切出 `main` 之前不要用该脚本打 tag；用 `native-release.yml` 直接 dispatch 也要求 tag 已存在于远端分支祖先链上。
  3. **正式签名仍等 Owner**：`RELEASE_KEYSTORE_*` secrets 未配置，`signing=official` 会拒绝执行；测试签名使用 `FDEB941F…A134` 的证书，不能覆盖安装旧正式版 `.mini`，也无法与正式版互相覆盖升级（这正是跨包桥存在的意义）。
  4. **全量上游 desktop 测试/picture goldens 可能在 full lane 暴露基线已有差异**：基线分支 `baseline/c9ef9ec1` 和 `baseline/c9ef9ec1-qa` 的 dispatch CI 是 success，但 Phase 1 改动了包名/entry/shortcut/版本常量，full lane 若有个别硬编码旧包名或版本号的测试未被我们本地小模块测试覆盖，会在上述 push CI 链接中暴露；以链接中的实际结果为准并在接手后修复，不放宽断言。
- 证据: 上述本机日志路径（`/root/projects/native-handoff/logs/phase1/`）、JUnit XML（各模块 `build/test-results/`）、本文件列出的两个 GitHub Actions run 链接、仓库内改动 diff 与新增测试源码。

---

## Phase 2 — Providers 高级能力、Claude Code OpenAI→Anthropic 转换器、备份/恢复 v2 — 未开始（已交接）

- 分支/commit: 未开始；建议从 `origin/native/reboot`（Phase 1 文档定稿后的 tip）切 `phase2/providers-gateway-backup`。完整交接说明、红线规则与 2.1/2.2/2.3 实现规格见 **`docs/handoff/PHASE2_HANDOFF.md`**。负责人：Phase 2 接手人（由 Owner 指定）。
- CI run: 未执行。
- 测试: 未执行 / 0 / 0 / 0。
- 设备: 未执行。
- 变更: 未开始。预期涉及 `engine/integrations-catalog` 或 `engine/agents`（Provider key ring/balance/TLS pin/header/cache/context_length/TokenRouter 等端口与纯逻辑）、`engine:agents` 或 `engine:delivery`（OpenAI↔Anthropic 转换器 `commonMain` 纯逻辑）+ Android loopback server 模块、backup v2 校验/合并纯逻辑与 Android ZIP IO 模块、`feature:settings`（或 `feature:backup`）UI、`:ui:routes`、`:ui:words`（独立 `strings_phase2.xml` en/zh）、`store-ledger.json` 对应行翻 `READ`、`M2Secrets`/`ProfileScope` 注册。
- 数据迁移: 当前 Phase 2 相关的台账行仍为 `DEFERRED`：
  - `oc.providerKeys.v1.` → `deferred: Phase 2.1 named provider key ring`
  - `oc.hiddenProviderTemplates.v1` → `deferred: Phase 2.1 hidden provider templates`
  - `oc.claudeGateway.v1.` → `deferred: Phase 2.2 Claude gateway provider binding`
  Phase 2 实现真实 reader 后才能把这些行改为 `READ` 并填入存在的 `native/...kt` 路径；不要把 key 明文留在 prefs 的 reader 写成已安全迁移（旧 `oc.providerKeys.v1.` 从 prefs 读出后要写入 Native secret store 并从 prefs 清除/迁移标记按框架处理，见 `PHASE2_HANDOFF.md` 2.1）。
- 风险/未决: 跨包数据桥（4.1.2/4.1.3 `.mini` → 5.0 `.go`）的核心验收压在 2.3 backup v2 上；明文凭据警告、zip 安全上限、路径穿越/符号链接拒绝、冲突分 secrets/settings 分开、写后回读、临时目录 `finally` 清理都是硬性验收点。
- 证据: 待 Phase 2 接手人补充。

---

## Phase 3–7 — 未开始

- **Phase 3（Shizuku、字体、Lucent/Claude 主题、MT SAF、日志镜像）**：未开始；台账对应行已标 `DEFERRED`（Shizuku 5 项、字体 3 项、主题 1 项、SAF 1 项、logs 1 项）。注意 `oc.appFonts`/`oc.chatFont` 字体文件目录 `chat_fonts` 也在 `DEFERRED` 中，Phase 3.2 一起处理。
- **Phase 4（Telegram / QQ 官方 / OneBot 11 三通道 + Manager agent）**：未开始；台账 15 个通道相关 `pref`/`secret` 行已标 `DEFERRED`（指向 Phase 4）。`M2Secrets` 中对应 token 已登记为 `Deferred` 而非裸 `Other`。
- **Phase 5（长期记忆、用量仪表盘、过程卡/统计、精确压缩）**：未开始；`oc.longTermMemory.v1`（secret）、`oc.longTermMemory.present.v1`（pref）、`mobile.long-term-memory`（name）标 `DEFERRED`（Phase 5.1），`oc.compactionBackups.v1.` 标 `DEFERRED`（Phase 5.4）。旧 `oc.appLaunchStatistics.v1`/`oc.requestLog.v1`/`oc.taskTrace.` 已 `DROPPED`（Phase 5 若做新用量仪表盘需用 Native 自己的数据源，不假装旧键已迁移）。
- **Phase 6（发布 hardening：Termux/A2A/ACP/桌面路径裁剪、许可证声明补齐、隐私复核、candidate lane、tag `v5.0.0+2000000`、正式签名与分支切换 `main`）**：未开始。特别注意：
  - 分支改名（brief Phase 6 第 8 项写的是把旧 `main` 改名 `flutter-final`、`native/reboot` 改名 `main`）在**本仓库**执行前必须先核对远端实际分支（本仓库当前没有 `main` 分支，旧 `main` 在另一个仓库 `Azx8788/opencode-plus`！）。切勿在 `Azx8788/opencode-Go` 上误改不存在的旧 `main` 或碰 `Azx8788/opencode-plus` 的 `main`；切默认分支/建 `main` 的具体操作在 Phase 6 由 Owner 确认后执行。
  - Termux 终端库 `:android:terminal` 的裁剪/保留按 brief Phase 6 第 1 项评估；当前 `secTest` 的 `NoTermuxApp` 门禁仍然生效（除 `andr_termuxRetiredNotice` 外不得新增含 Termux 字样的字符串）。
- **Phase 7（最终验收：干净安装、跨包数据桥验收、逐项 smoke、回滚、48h–7d soak、最终报告 §11）**：未开始。设备矩阵（API 26 / 31-32 / 34 / 36，en/zh，至少一台真机）需要 Owner 提供真机或带 KVM 的环境。
