# OpenCode Plus Native — 接管执行报告（REPORT）

> 格式遵循任务书 `AGENT_BRIEF.md` §11（原件保存在 `docs/handoff/AGENT_BRIEF.md`）。每个 Phase 用固定字段汇报；所有测试数、commit、CI 链接、日志路径均来自实际运行结果。尚未跑完或未执行的项明确写“进行中”或“未执行”，不用推测措辞。
> 交接给 Phase 2 执行者的主入口文档是 **`docs/handoff/PHASE2_HANDOFF.md`**；起点与 Phase 0 细节见 `docs/handoff/BASELINE.md`。
> **2026-12-26 历史清理提示**：Owner 授权后以 `git-filter-repo` 移除历史中测试不依赖的媒体文件并强推 4 个分支与 `gradle-dist-9.9.0` tag，本文及 `PHASE2_HANDOFF.md` 中此前记录的所有 commit SHA 均属清理前历史（清理后 tip 映射与校验见仓库根目录 `HANDOFF.md` 顶部）；所有源码、测试、契约与 Release 附件保持有效，普通 clone 体积由约 3.5 GB 降至 503 MB。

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
| 签名策略 | Phase 1.2 要求一律使用旧 release keystore；Phase 1 期间曾暂定测试/预发布用测试签名 | **所有安装包（release/benchmark/preview/apk/custom/official/test draft）统一使用正式证书 `6EF379E5…7EFFC`（`6EF379E5E8F4356F2C8F3E0C21290692BE6D94BFBC4B34D3BDF54FF089A7EFFC`，PKCS12 alias `1`）；`verifyProductionLineage` 拒绝 test/preview/upstream 证书** | Owner 后续覆盖要求（优先于早期“只有正式版我才会签名”）；正式 keystore 仅存仓库外 `/root/projects/native-handoff/release-keystore/`，GitHub Secrets 已配置，本地 `native/key.properties` 已 gitignore |
| 旧正式证书 | `PUBLIC_CI_CERT_SHA256` 改本仓库证书 | **`6EF379E5E8F4356F2C8F3E0C21290692BE6D94BFBC4B34D3BDF54FF089A7EFFC`**（旧正式 APK `apksigner` 实测值） | 上游 `1DE5BF…`、`842284…` 与 Legacy CI `2D010C…` 均非旧正式 lineage，已拒绝 |
| ABI | arm64 only（x86_64 仅 emulator） | **release 严格 `arm64-v8a` only**：`splits.abi.include("arm64-v8a")`、`isUniversalApk = false`、release `jniLibs.excludes` 排除 `armeabi-v7a`/`x86`/`x86_64` | Owner 第 10 行 + brief §2.9 |
| `main` 分支 | Phase 6 第 8 项最终切换 | **2026-12-30 已按 Owner 要求建立统一主分支 `main`**：由 `baseline/c9ef9ec1`（`8d317960`）→ `phase2/providers-gateway-backup`（= `native/reboot`，`bd1df967`）→ `phase3/android-integration`（`2e0a4644`、`75c40655`）线性快进合并，再加修复提交 `f7a8271ec`、`00cfc172a`、`1683478a8`；此后修复与 Phase 4–7 统一提交到 `main`。默认分支已于 2027-01-01 切换为 `main`，`native/reboot` 暂留在 `bd1df967` | Owner 2026-12-30 要求 + 2026-12-30 实跑 + 2027-01-01 默认分支切换 |

## 0.1 最终报告汇总（§11 要求的 7 项，当前累计状态）

1. **实际起点/上游 SHA/版本**：上游 `https://github.com/Eslamasabry/opencode-mobile-next` `master` 的 `c9ef9ec15ebe5d4c4f1e3cdf6c82680f388adeb4`（`versionName=3.0.9`, `versionCode=10211`，3.0.9-rc，无 3.0.9 正式 tag/Release；上游最新正式版仍为 `v3.0.8+10210`）。本仓库默认分支 `native/reboot`（2027-01-01 起已切换为 `main`）。详见 `docs/handoff/BASELINE.md`。
2. **各 Phase commit / CI / 测试 / 设备证据**：见下方 Phase 0、Phase 1 小节。设备证据：Phase 0/1 未连接 Android 真机（本机无 `/dev/kvm`，未跑模拟器/真机安装测试），本阶段设备栏如实标“未执行（无设备/KVM）”；跨包与覆盖安装的设备验证归入 Phase 2.3 完成后与 Phase 7 验收。
3. **数据迁移前后计数**：
   - `docs/native/migration/store-ledger.json` 行数：**396 → 436**（新增 40 行：34 `DEFERRED`、5 `DROPPED`、1 `NOT_STORED`，**0 个无 reader 的假 READ**；另修改 1 个既有行的 `aliases`，给 `pref:oc.providerRuntimeRefresh.v1.` 增加 `"oc.providerRuntimeRefresh"` 别名）。
   - 本地旧树 `78fec8f6`（`v4.1.3+69`）在 Phase 1 前扫描（`FlutterKeyRegistryTest` B-MIGR-005）：**38 个未映射名字**；Phase 1 后运行真实 `FlutterStoreScanner.scan(/root/projects/opencode)`：**`SCANNED_TOTAL=365 OC_NAMES_COUNT=251 UNMAPPED_COUNT=0`**（日志 `/root/projects/native-handoff/logs/after-phase1-ledger-scan.txt`）。
   - 真实设备/沙箱迁移前后 prefs/secrets/chat 计数对比：未在真机执行；本机以 Robolectric 种子数据测试（`LocalSecretsAndSeedMigrationTest`）验证迁移逻辑，见 Phase 1 测试表。
4. **未完成/淘汰项及原因**：
   - `DROPPED`（5 行，明确淘汰不迁移，原数据留在旧 app 私有目录不动）：`oc.appLaunchStatistics.v1`（旧启动统计）、`oc.requestLog.v1`（旧请求日志）、`oc.taskTrace.`（旧任务追踪）、`oc.launchSession.v1`（旧启动会话临时态）、`restored-chats`（旧备份恢复暂存目录）。均为旧线内部统计/临时状态，不属于用户资产。
   - `NOT_STORED`（1 行）：`ocPlusClaudeBridge`（旧 Claude 设置里的标记键，Native 用 profile-scoped 配置与转换器端口替代，Phase 2.2 处理）。
   - `DEFERRED`（34 行新增，写明负责 Phase，绝不冒充已读）：Phase 2.1（`oc.providerKeys.v1.`、`oc.hiddenProviderTemplates.v1`）与 Phase 2.2（`oc.claudeGateway.v1.`）已在 Phase 2 落地真实 reader 并翻为 `READ`（见 Phase 2 小节）；其余保持 `DEFERRED`：Phase 3.1（Shizuku 相关 5 项）、Phase 3.2（字体 3 项）、Phase 3.3（主题 1 项）、Phase 3.4（`.InternalStorageProvider` SAF）、Phase 3.5（`logs` 目录）、Phase 4（三通道/Telegram/QQ/OneBot/Manager 共 15 项）、Phase 5.1（长期记忆 3 项）、Phase 5.4（`oc.compactionBackups.v1.` 精确压缩备份 1 项）。
5. **许可证/隐私状态**：
   - 未改上游 LICENSE/MIT 版权与 NOTICE；上游 vendored 基线完整历史保留。proot/talloc/libandroid-shmem 的 GPL/LGPL/BSD 声明补齐与 Flutter 包表替换为 Native 依赖表属于 **Phase 6 第 4 项，尚未执行**。
   - 隐私：默认无 Firebase（`FIREBASE_GOOGLE_SERVICES_B64` 未配置，所有 workflow 的 Firebase 注入均改为可选，无配置时插件不应用、遥测 no-op）；`androidApp/src/main/AndroidManifest.xml` 保留 `firebase_*_collection_enabled="false"`。测试 keystore、`secrets.env`、`local.properties` 均未进入 git；已用正则扫所有改动文件，无 `ghp_`/private key 等模式。
6. **Release 链接、APK SHA256、signer**：
   - **未发布任何正式 Release**（正式版留给 Owner 用 `RELEASE_KEYSTORE_*` 签名）。仓库当前唯一的 Release 是非草稿 prerelease 的 Gradle 镜像 `gradle-dist-9.9.0`（非应用 APK），以及历史基线阶段外无应用 tag/release。
   - `native-release.yml` 的 official/test 名称模式均已改为正式证书签名，不再出现 test-signed draft 语义；定向 CI `51799319331` 已实测 `verifyProductionLineage` 与 `assembleSwitchRelease` 等正式证书链路。未触发正式 tag（tag 创建属于发布动作），因此仍**未发布任何正式 Release**。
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

- 分支/commit: `origin/native/reboot`（Phase 1 初始提交 SHA：`f3371da61c`；修复 Phase 1 CI 两个失败的提交 SHA：`6e8de6a3bcc117bbac1dfb59f7e9fd42ad157789`，`fix(release): escape signer literal and materialize ABI sequence`）
- CI run:
  - 修复后全绿基线（headSha 均为 `6e8de6a3bcc117bbac1dfb59f7e9fd42ad157789`，均一次通过 `attempt=1`）：
    - Push `native/reboot` 触发的 `Native CI` full lane：https://github.com/Azx8788/opencode-Go/actions/runs/51793909458 （run ID `51793909458`，`status=completed`、`conclusion=success`，2026-12-25T13:40:45Z → 2026-12-25T14:15:29Z；`runner`、`plan`、`detekt`、`android unit tests`、`compile`（含 `compileAllTests`）、`apk`、8 个 `desktop tests`（分片 0–7）、`summary` 全部 `success`）
    - 手动 `workflow_dispatch` 定向 custom tasks 验证：https://github.com/Azx8788/opencode-Go/actions/runs/51793923240 （run ID `51793923240`，`status=completed`、`conclusion=success`，2026-12-25T13:40:52Z → 2026-12-25T13:46:05Z；任务串 `:androidApp:assembleSwitchRelease :androidApp:proveFirebaseAbsent :androidApp:testPreviewDebugUnitTest --tests ...ReleaseShapeTest --tests ...ReleaseScriptContractTest --tests ...AppEntryContractTest`；`custom tasks` 日志 `BUILD SUCCESSFUL in 2m 57s`，`OC-VERDICT` 记录 `testPreviewDebugUnitTest` 23 tests / 0 failed / 0 skipped，`task_status` 中 `:androidApp:assembleSwitchRelease`、`:androidApp:verifySwitchReleaseNativeLibraries`、`:androidApp:proveFirebaseAbsent`、`:androidApp:verifySwitchReleaseIdentity` 均为 `RAN`；`summary` 为 `success`）
  - 历史失败 run（headSha `f3371da61c`，已由上方 `6e8de6a3bc` 修复）：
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

  以下三行为 CI 修复提交 `6e8de6a3bc` 前的本地实测与预检（执行环境：重新分配的 Ubuntu Linux 沙箱，重新克隆 `origin/native/reboot` 至 `/root/projects/opencode-plus-native`，新装 Temurin JDK 21.0.13（Gradle 启动用）、JDK 17.0.21（`jvmToolchain(17)`）、Android SDK `platforms;android-37.1` 与 `build-tools;37.0.0` 至 `/root/android-sdk`，并拉取 hash-pinned `tools/vendor/fetch.sh` AAR；本机日志位于 `/root/projects/native-handoff/logs/phase1-fix/`）：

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
    - CI 一行级修复提交 `6e8de6a3bcc117bbac1dfb59f7e9fd42ad157789`（仅 2 文件各改 1 行，未删测试、未放宽断言）：① `ReleaseShapeTest.kt:180` 改为 `\"\\$PUBLIC_CI_CERT_SHA256\"`；② `androidApp/build.gradle.kts` 的 `VerifyNativeLibraries` 中 `presentAbis` 末尾加 `.toList()` 物化（保留 `val abis = listOf("arm64-v8a")` 与 `"an arm64-v8a split also carries"` 字面量不变）。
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

## Phase 2 — Providers 高级能力、Claude Code OpenAI→Anthropic 转换器、备份/恢复 v2 — 已完成（已合回 `native/reboot`）

- 分支/commit: 工作分支 `phase2/providers-gateway-backup`（从 `origin/native/reboot` 切出，尚未合回；全程无 force push、未碰 `main`/旧 Flutter 仓库/tag/Release）。按时间顺序的提交：
  - `c41a151dc8` `feat(signing): use release key for all install packages`、`017af86dea` `fix(ci): avoid secrets context in custom step condition`、`5646eb3923` `style(release): keep signing configuration within detekt limits`（Owner 覆盖：所有安装包用正式证书 `6EF379E5…7EFFC`）
  - `3f38c7334e` `feat(providers): implement Phase 2.1 advanced provider capabilities`、`230fd076e1` `feat(providers): route provider advanced settings from the app host`、`8cd1173b38` `fix(providers): import Outcome.map in provider advanced wiring`（Phase 2.1）
  - `9691e46661` `feat(claude-gateway): implement Phase 2.2 conversion engine and SSE state machine`、`99dd22c5e4` `feat(claude-gateway): add loopback HTTP server and upstream client module`（Phase 2.2 引擎与 loopback 模块）
  - `fad7d0cf44` `docs(handoff): record Phase 2.1-2.2 progress and release signing policy [skip ci]`、`02443eff07` `feat(claude-gateway): wire loopback lifecycle into Claude own-provider settings`、`38fa9dfc46` `docs(handoff): record Phase 2.2 app wiring completion [skip ci]`（Phase 2.2 app 层接线与设置入口；CI 验证见下方追加记录）
  - `fc0127da41` `fix(quality): clear detekt findings in Phase 2.2 wiring`（9 条新告警全清：`AppPhoneOwnProviders.save` 抽 `resolveKey`/`settingsInput`/`stopGatewayFor`，`AppClaudeGateway` 把 `hex` 与常量移到顶层，`ClaudeGatewayProtocols.resolve` 收敛为单个 `when`，`ProviderAdvancedScreen` 拆出 `ProviderAdvancedGatewaySection`/`ProviderAdvancedPinConfirm` 消除文件级 `TooManyFunctions` 跨文件签名碰撞）
  - `5411ea044e` `feat(backup): add Phase 2.3 v2 backup policy and streaming ZIP IO`（新模块 `:android:backup`，`MODULE_OWNERS` 登记 `S`/`backup-owner`/`phase-2`；纯策略与 ZIP IO 7 个 main 文件 + 2 个 test 文件，13 个测试全绿、detekt 0 告警）
  - `537abfe471` `docs(handoff): record Phase 2.2 detekt cleanup and Phase 2.3 backup core [skip ci]`、`ecce6cf21a` `docs(handoff): add root HANDOFF.md and wire Phase 2.3 backup settings entry [skip ci]`、`00418cd809` `docs(handoff): record repository history cleanup and new branch tips [skip ci]`（历史媒体清理与新 tip 记录，纯文档）
  - `e7c11a52ee` `feat(backup): wire Phase 2.3 Android backup port and read-only shelf`（SAF 导出/导入、真实 prefs/secrets/server-file 适配器、旧键转换、本机服务器重启、只读架浏览页与 en/zh 字符串、端口层单测 B-BACK-214…225）
  - `4d11c129c0` `fix(backup): resolve Kotlin compile errors in Phase 2.3 wiring`（修复 8 处新接线编译错误及 Phase 2.2 遗留 `AppPhoneOwnProviders.resolveKey` 非 suspend 调用 suspend `store.key`）
  - `fbe5ddb5ec` `fix(backup): fix androidApp unit test compilation errors`（`FakeServerTarget` 改 `MutableMap`；`OwnProviderLinkTest` 补 `AppClaudeGateway` 构造参数）
  - `84032bf9f7` `fix(backup): handle suffix without separator in legacy key mapping`（`splitLegacySuffix` 对无 `.` 后缀返回 null，修复 B-BACK-221）
  - `f291eeb285` `chore(security): track Phase 2 known K-SEC detections`（将 Phase 2.1 provider 模板 19 个 KnownHosts 域名与 Phase 2.2 网关 3 处 secret 命中选择性登记到 `tracked-security.txt`，精确计数 22 条，`quality/config/sec/tracked-security.txt` 记录的既有机制）
  - `715273acfb` `Merge remote-tracking branch 'origin/native/reboot' into native/reboot`（Owner 已通过 PR #12 将 `phase2/providers-gateway-backup` 合至 `7d926cb812`，随后把本分支剩余 4 个修复提交并入 `native/reboot`，无 force push）
  - `89db814c45` `fix(l10n): add Arabic phase2 strings and fix zh glossary terms`（补齐 `values-ar/strings_phase2.xml` 100 条阿拉伯语译文与 zh 术语表用词，`:tools:strings:test` 全绿）
  - 完整执行手册、红线与规格见 **`docs/handoff/PHASE2_HANDOFF.md`**。
- CI run（均为 `workflow_dispatch` 定向 custom，`attempt=1`，`conclusion=success`，未跑与改动无关的全量 35 分钟审查链路）：
  - 正式签名覆盖：`https://github.com/Azx8788/opencode-Go/actions/runs/51799319331`（head `017af86dea`；确认 `ReleaseShapeTest`、`verifyProductionLineage`、`assemblePreviewBenchmark`、`assembleSwitchRelease` 真实执行通过）
  - Phase 2.1：`https://github.com/Azx8788/opencode-Go/actions/runs/51807187238`（`:engine:integrations-catalog:desktopTest` + `:quality:scan`）、`https://github.com/Azx8788/opencode-Go/actions/runs/51807200847`（detekt）。`51807193667` 曾因缺少 `Outcome.map` import 失败，由 `8cd1173b38` 修复；后续重验 `https://github.com/Azx8788/opencode-Go/actions/runs/51810792945`（`:androidApp:testPreviewDebugUnitTest`）、`https://github.com/Azx8788/opencode-Go/actions/runs/51810799923`（`:engine:agents:desktopTest`）均 success（head `9691e46661`）
  - Phase 2.2 引擎 + loopback：`https://github.com/Azx8788/opencode-Go/actions/runs/51895804722`（`:android:claude-gateway:testDebugUnitTest` + `:androidApp:testPreviewDebugUnitTest` 含 `ReleaseShapeTest`）、`https://github.com/Azx8788/opencode-Go/actions/runs/51895810344`（`:android:migration:testQaUnitTest` 含 `Phase2SecretsKindTest` + `:quality:scan`）、`https://github.com/Azx8788/opencode-Go/actions/runs/51895815989`（`detekt :android:claude-gateway :android:migration :androidApp`，0 新告警），head 均为 `99dd22c5e4`
  - Phase 2.2 app 接线首次定向验证 `51906716389` 被 runner cancelled、`51906724298`（detekt）报 9 条新告警；整改后重跑（head `5411ea044e`）：`https://github.com/Azx8788/opencode-Go/actions/runs/51912034507`（`detekt :androidApp :feature:settings :engine:agents :feature:agents :ui:words :android:backup`）、`https://github.com/Azx8788/opencode-Go/actions/runs/51912040503`（`:android:backup:testDebugUnitTest :feature:settings:desktopTest :engine:agents:desktopTest :androidApp:testPreviewDebugUnitTest :quality:scan`），实查 `conclusion=cancelled`（head `70a529ba8e` 已随历史清理失效），已在清理后新 SHA 上重跑，真实 run URL 与结论见下方 Phase 2.3 记录。
  - Phase 2.3 迭代记录：detekt 定向 `https://github.com/Azx8788/opencode-Go/actions/runs/51939893681`（head `e7c11a52ee`，`conclusion=success`，0 新告警）；首次编译/单测 `51940244015`（head `e7c11a52ee`）与 fast lane `51939896293` 报 9 个 Kotlin 编译错误（8 处新增接线 + 1 处 Phase 2.2 遗留），`4d11c129c0` 修复后 `51941217557` 暴露 2 处单测编译错误，`fbe5ddb5ec` 修复后 `51942209396` 的 640 项 `:androidApp:testPreviewDebugUnitTest` 中 1 项失败（`B-BACK-221`：`splitLegacySuffix("nobody")` 调用 `take(-1)` 抛 `IllegalArgumentException`），`84032bf9f7` 修复；最终 head `84032bf9f7` 定向编译/单测 `https://github.com/Azx8788/opencode-Go/actions/runs/51942878991`（`conclusion=success`，`:androidApp:compilePreviewDebugKotlin` + `:androidApp:testPreviewDebugUnitTest` 640 tests / 0 failed / 0 skipped，含 `AndroidBackupMappingTest` 12 项）、detekt 定向 `https://github.com/Azx8788/opencode-Go/actions/runs/51943944152`（`conclusion=success`，0 新告警）；fast lane `51942881740` 在 `:quality:secTest` 暴露 Phase 2.1/2.2 既有的 K-SEC-10（19 条 provider 模板 URL）与 K-SEC-4（3 条网关 String 凭据），`f291eeb285` 精确登记后最终 fast lane `https://github.com/Azx8788/opencode-Go/actions/runs/51946572902`（head `f291eeb285`，`conclusion=success`，`plan`/`detekt`/`android unit tests`/`compile`/`apk`/`desktop tests 0`/`summary` 全绿；`:quality:test` 169/0/0、`:quality:secTest` 63/0/0、Android unit tests 总计 2275 项 0 失败）。
- 测试（本机实测 + 上述 CI 真 JVM 验证）：

  | 范围 | 命令 | 通过 | 失败 | skip |
  |---|---|---:|---:|---:|
  | 正式签名契约 | `:androidApp:testPreviewDebugUnitTest --tests *ReleaseShapeTest` + `verifyProductionLineage` + CI `51799319331` | 通过 | 0 | 0 |
  | Phase 2.1 纯逻辑 | `:engine:integrations-catalog:desktopTest`（含 `B-PROV-*`） | 169 | 0 | 0 |
  | Phase 2.1 架构门禁 | `:quality:scan`（含 `LocalStoreLedgerCoverageTest`、`FlutterKeyRegistryTest`） | 通过 | 0 | 0 |
  | Phase 2.2 转换引擎 | `:engine:agents:desktopTest`（`ClaudeGatewayConverterTest` / `ClaudeGatewaySseTest` / `ClaudeGatewayRoutingTest`） | 21 | 0 | 0 |
  | Phase 2.2 loopback | `:android:claude-gateway:testDebugUnitTest`（`ClaudeGatewayServerTest`） | 通过（CI `51895804722`） | 0 | 0 |
  | Phase 2.2 secret 分类 | `:android:migration:testQaUnitTest --tests *Phase2SecretsKindTest`（B-MIGR-103） | 通过（CI `51895810344`） | 0 | 0 |
  | Phase 2.2 协议判定 | `:engine:agents:desktopTest --tests *ClaudeGatewayProtocolsTest*`（B-CLGW-150…153） | 4 | 0 | 0 |
  | Phase 2.2 app 接线门禁 | `:androidApp:compilePreviewDebugKotlin` + `:quality:scan` | 通过 | 0 | 0 |
  | Phase 2.2 detekt 整改 | `bash native/tool/qa/detekt.sh --new-against origin/native/reboot :androidApp :feature:settings :engine:agents :feature:agents :ui:words` | 0 新告警 | 0 | 0 |
  | Phase 2.2 settings 桌面测试 | `:feature:settings:desktopTest`（Xvfb `:0`） | 452 | 0 | 38 |
  | Phase 2.3 纯策略/ZIP IO | `:android:backup:testDebugUnitTest`（B-BACK-201…213） | 13 | 0 | 0 |
  | Phase 2.3 detekt | `bash native/tool/qa/detekt.sh --new-against origin/native/reboot :android:backup` | 0 告警 | 0 | 0 |
  | Phase 2.3 架构门禁与策略测试 | `:quality:scan` + `:android:backup:testDebugUnitTest`（B-BACK-201…213） | 133 + 13 | 0 | 0 |
  | Phase 2.3 端口层单测 | `:androidApp:testPreviewDebugUnitTest`（CI `51942878991`，含 `AndroidBackupMappingTest` B-BACK-214…225 12 项） | 640 | 0 | 0 |
  | Phase 2.3 detekt ratchet | `bash native/tool/qa/detekt.sh --new-against origin/native/reboot :androidApp :feature:settings :engine:settings :android:backup :ui:routes :ui:words` + CI `51943944152` | 0 新告警 | 0 | 0 |
  | Phase 2 安全与架构门禁 | `:quality:test` + `:quality:secTest`（CI fast lane `51946572902`，Xvfb） | 169 + 63 | 0 | 0 |

- 设备: 未执行（本机无 Android 设备、无 `/dev/kvm`；loopback server 以 JVM socket 单测验证，跨包验收留 Phase 7）。
- 合回 `native/reboot` 后 CI（head `89db814c45`）：`:tools:strings:test :quality:scan` `https://github.com/Azx8788/opencode-Go/actions/runs/51950862384`（`conclusion=success`）；fast lane（`base=native/reboot`）`https://github.com/Azx8788/opencode-Go/actions/runs/51953049112`（`conclusion=success`，`plan`/`detekt`/`android unit tests` 2275/`compile`/`apk`/9 个 desktop 分片（5077 项，0 新增失败，6 项为已知噪声）/`summary` 全绿）；推送自动 full lane `https://github.com/Azx8788/opencode-Go/actions/runs/51950808981` 仅因历史清理导致的 golden 参考图缺失而 `summary=failure`（见风险 1）。
- 变更:
  - **签名（Owner 覆盖）**：`native/androidApp/build.gradle.kts` release/benchmark 统一正式签名 lineage，`verifyProductionLineage` 拒绝 test/preview/upstream 证书，`package*Release` 与已配正式 key 的 `package*Benchmark` 挂载 lineage 校验；`.github/workflows/native-ci.yml` `apk` job 用正式证书并校验 `6EF379E5…`、`custom` job 写临时 `key.properties` 并在任务结束后清理；`.github/workflows/native-release.yml` official/test 模式都使用正式证书；`ReleaseShapeTest.kt` 增加契约断言。
  - **Phase 2.1**：`:engine:integrations-catalog` 新增 `provideradv/` 9 个文件（命名 key ring + 旧 `oc.providerKeys.v1` JSON 导入、余额查询与 JSON path/跨 origin 保护、TLS leaf SHA-256 pin fail-closed、`prompt_cache_key` 兼容开关与 `unsupported_feature` 提示、`context_length` 覆盖、TokenRouter 模板与隐藏模板迁移、受限 header 过滤与 `toString()` masking）；UI/路由接线 `SettingsRoute.ProviderAdvanced`、`ProviderAdvancedViewModel`/`Port`/`Screen`、`SettingsEntries`/`SettingsStructure`/`SettingsPages`/`SettingsWords`/`HubPage`/`SettingsWiring`、`ProviderAdvancedWiring.kt`、`SecurityFeatureBindings.kt`、`ProviderAdvancedSweep`、`strings_phase2.xml` en/zh。
  - **Phase 2.2 已完成部分**：`:engine:agents` 新增 `claude/gateway/` 8 个纯逻辑文件（Anthropic Messages ↔ OpenAI Chat Completions/Responses 请求与响应转换、错误映射脱敏、任意 chunk 切分 SSE 增量状态机、旧 `oc.claudeGateway.v1` 配置解析与 binding/token 存储）；新建 `:android:claude-gateway` 模块（`MODULE_OWNERS` 已登记）实现仅 `127.0.0.1` 的 loopback HTTP server、per-profile 随机本地 token 与 constant-time Bearer/`x-api-key` 校验、Host header loopback 检查、上游 key 仅来自 SecretStore、不跟随 3xx、经 `HttpClientFactory` + `TransportSpec` 的流式增量 UTF-8 上游客户端；`M2Secrets.kt` 分类 `oc.claudeGatewayToken.`→`AppMade`、`oc.providerRingKey.`→`Deferred`，`ClaudeGatewaySweep.kt` 注册进 `SecurityFeatureBindings`，`Phase2SecretsKindTest`（B-MIGR-103）与 `strings_phase2.xml` en/zh 错误文案。
  - **Phase 2.2 app 层接线（已完成）**：新增 `androidApp/.../graph/AppClaudeGateway.kt`（单实例、单活动 loopback server；`ClaudeGatewayStore` 管理 per-profile 随机本地 token，`SecureRandom` 32 字节；`ClaudeGatewayProtocols` 纯函数按显式 binding → legacy native → 内置模板 → `/anthropic` 地址启发式决定协议，拒绝 Gemini 等不支持协议；同 profile/协议/端点/密钥复用端口，其余切换时停止旧 server 释放端口）；`AppPhoneOwnProviders.save/remove` 接入 `ClaudeGatewayPreparation`：Claude + OpenAI Chat/Responses 写 `ANTHROPIC_BASE_URL=http://127.0.0.1:<实际端口>` 与 `ANTHROPIC_AUTH_TOKEN=<gateway token>`（真上游 key 只由 loopback server 注入），原生 Anthropic 直连并停掉网关，网关不可用时返回 `OwnProviderProblem.GatewayUnavailable` 而不写 settings，写 settings 失败时停止网关；`OwnProviderSheets` 显示 `claudeGwNotRunning` 可操作提示；`ProviderAdvancedPort`/`Snapshot`/`Ui`/`ViewModel`/`Screen` 与 `AndroidProviderAdvancedPort` 增加网关状态展示与显式停止按钮，en/zh `strings_phase2.xml` 加 `claudeGwStop`。
  - **Phase 2.3 app 接线（已完成）**：新增 `AndroidBackupPort`（`@SingleIn(AppScope)` + `@ContributesBinding(AppScope, binding = binding<BackupPort>())`）、`BackupSafHost`（`CreateDocument`/`OpenDocument` + `attach/activate/detach`）、`BackupExporter`（分页 `sessionPage` + `exportSession` → planner → staging 写+回读 → SAF 原子复制/失败清理）、`BackupPreflightRunner`（缓存预检、`BackupReadFailure` → `BackupProblem` 映射、v1/损坏/空归档/Device/Storage）、`BackupApplyRunner`（逐键真实回读、server 文件合并、旧 `oc.providerKeys.v1.*` 经 `ProviderKeyRingStore.importLegacy` 进 secret store + Native key ring、旧 `oc.claudeGateway.v1.*` 建 binding 并补本地 token、会话优先 `importSession` 否则落 `BackupChatShelf.persist(filesDir/restored-v2)`、本机服务器 `BuiltinRuntime.restartOwned` 重启）、`BackupChatTransfer`、`AndroidBackupStores`（`BackupPrefsStore` 走 `migrationReader()` / `commit(lanes.app)` 并 `@OptIn(MigrationOnly::class)`，`BackupSecretsStore` 写读均登记 `Redactor`，`AndroidServerFileTarget` 直读 rootfs `/root` 并做 allowlist + canonical 边界校验）、`BuiltinServerBackupBridge`、`AndroidBackupShelfPort`、`BackupShelfPort`（`:engine:settings`）；`AndroidAppGraph.androidBackupPort` 与 `MainActivity` 生命周期接线；settings 批量冲突选择、只读架浏览页 `SettingsRoute.BackupShelf` 与 en/zh `strings_phase2.xml`（100 键对齐）；端口层单测 `B-BACK-214…225` 12 项。
  - **Phase 2.3 纯策略/ZIP IO（已完成）**：新建 `:android:backup`（`MODULE_OWNERS` 已登记）。`BackupFormat`/`BackupEntryPaths` 负责 v2 manifest 编解码、v1/tooNew/foreign/damaged 拒绝、ZIP 路径与 symlink mode 校验、碰撞规范化与旧版 `chatFileLabel` 移植；`BackupExportPlanner` 负责 7/30/90/all 窗口、500 会话上限、text-only 过滤与 `README.txt` 明文凭据警告；`BackupConflictMerge` 负责 settings/secrets 分组逐键 `KEEP_LOCAL`/`USE_ARCHIVE`/`SKIP` 与掩码冲突预览、server config 按 provider ID 合并保留非 provider 字段；`BackupArchiveIo` 流式写/读 ZIP（20,000 条目、512 MiB 压缩/未压缩、8 MiB 单条目硬上限，central directory Unix mode 审计、staging 边界检查）；`BackupRestoreEngine` 负责预检拒绝、逐键写后回读、部分失败不回滚、server 文件仅内置 server 合并、staging `finally` 清理；`BackupChatShelf` 只读架 `restored-v2` 按 session id 幂等去重。测试 `B-BACK-201…213` 共 13 项。
- 数据迁移: 台账 3 行已翻 `READ` 且 `nativeReader` 均指向真实文件：
  - `pref:oc.providerKeys.v1.` → `native/engine/integrations-catalog/.../provideradv/LegacyProviderKeyRingReader.kt`（key 值只进 SecretStore，prefs 仅元数据）
  - `pref:oc.hiddenProviderTemplates.v1` → `native/engine/integrations-catalog/.../provideradv/ProviderVisibility.kt`
  - `pref:oc.claudeGateway.v1.` → `native/engine/agents/.../claude/gateway/ClaudeGatewayStore.kt`（上游 key 只进 SecretStore）
  - `LocalStoreLedgerCoverageTest` 与 `FlutterKeyRegistryTest` 已验证。
- 风险/未决:
  1. **full lane 图片基准受历史清理影响**：`native/reboot` 推送自动触发的 full lane `51947939346`（head `715273acfb`）与 `51950808981`（head `89db814c45`）中 `plan`/`detekt`/`android unit tests`/`compile`/`apk`/8 个 desktop 分片全部 `success`，但 `summary` 为 `failure`：Owner 的一次性 `git-filter-repo` 历史清理同时清掉了 `fetch_all_goldens.sh` 从历史 ref 提取 Flutter 参考图片的来源，`51950808981` 的 1045 个失败均为 `reference picture ... is missing`（另 7 项为已知噪声/quarantine，无 `tools/strings` 失败）。按红线未恢复历史、未动 tag/Release，图片基准问题需 Owner 决策。
  2. **跨包真机验收未执行**：备份/恢复 v2 的纯策略、ZIP IO、app 接线、SAF、真实 prefs/secrets/server-file 适配器与只读架浏览页均已完成，明文凭据警告、zip 安全上限、路径穿越/符号链接拒绝、冲突分 secrets/settings、写后回读、staging `finally` 清理已实现并单测覆盖；旧版 `.mini` 真实导出 zip 的跨包导入留 Phase 7 真机验收。
  2. **分支合并**：Phase 2 已合回 `native/reboot`（`89db814c45`，`phase2/providers-gateway-backup` 与 `native/reboot` 指向同一提交），未 force push、未打 tag/Release。
  3. 本机无真机/KVM，Claude Code 与跨包设备验收留 Phase 7；本机 8GB 内存下 `:androidApp:compilePreviewDebugKotlin` 在 `:ui:words:compileAndroidMain` 触发 Kotlin 编译器 GC 抖动，改由 GitHub 16GB runner 定向 CI 验证。
  4. 历史清理前的 CI run 引用的 commit SHA 已失效，`51912034507`/`51912040503` 实查为 `cancelled`，不把它们计为绿色证据；Phase 2 结论以清理后新 SHA 的 run 为准。
- 证据: 上述 GitHub Actions run 链接、各模块 `build/test-results/` JUnit XML、`docs/native/migration/store-ledger.json` 对应行与仓库内新增测试源码。

---

## Phase 3 — Shizuku、字体、应用主题、SAF 私有存储、日志镜像 — 2026-12-30（已合并入 `main`，CI 已实跑；detekt 债务未清）

- 分支/commit：`main`（合并链 `baseline/c9ef9ec1` `8d317960` → `phase2/providers-gateway-backup`/`native/reboot` `bd1df967` → `phase3/android-integration` `2e0a4644` + `75c40655` → 修复 `f7a8271ec`、`00cfc172a`、`1683478a8`）；代码提交 `2e0a46445a0`（108 文件 / +7453/-75）；交接文档 `docs/handoff/PHASE3_HANDOFF.md`、`docs/handoff/PHASE3_AGENT_PROMPT.md`。未 force push、未改写历史。
- CI run（全部在 `Azx8788/opencode-Go`，`workflow_dispatch`）：
  - `52785070702`（`phase3/android-integration` @ `75c40655`，custom tasks）：**failure** —— `:quality:secTest` 的 `ExportedSurfaceTest` 报 `SURFACE-SNAPSHOT` 与 `SURFACE-PROVIDER`（Phase 3.4 的 `InternalStorageProvider` 作为 SAF DocumentsProvider 必须 `exported=true`，而门禁当时一律拒绝 exported provider）；同次 `:quality:compileAllTestSources` 跑通（desktop、JVM、Android 全部测试源编译），`:androidApp:compileSwitchDebugKotlin` 与 `:androidApp:compilePreviewDebugKotlin` 均成功。https://github.com/Azx8788/opencode-Go/actions/runs/52785070702
  - `52788265777`（`main` @ `f7a8271ec`，custom tasks）：**success** —— `:quality:test` 171/171、`:quality:secTest` 64/64、`:quality:compileAllTestSources` 运行、双 flavor `compileDebugKotlin` 运行，0 失败 0 跳过。https://github.com/Azx8788/opencode-Go/actions/runs/52788265777
  - `52792098888`（`main` @ `f7a8271ec`，fast lane）：**failure** —— android unit 2351 项中 2 失败：`ManifestHardeningTest`（清单组件数 14→15）与 `ClaudeGatewayServerTest B-CLGW-168`（测试 rebind 未设 `SO_REUSEADDR`，启动探针留下的 TIME_WAIT 造成竞态）；其余 job（compile、apk、9 个 desktop 分片、detekt job）通过。https://github.com/Azx8788/opencode-Go/actions/runs/52792098888
  - `52795326418`（`main` @ `00cfc172a`，fast lane）：**所有 job 通过、summary FAIL** —— compile、apk（72 MB preview-benchmark）、9 个 desktop 分片 7603 项（其中 6 项失败见下）、android unit 2351/2351、detekt job 通过；summary 判 FAIL 的两条原因：① **detekt ratchet 476 条新告警**（Phase 3 代码在 `dal` 上从未跑 detekt）；② `feature/updates` `UpdatesViewModelTest` 6 项失败（既有夹具缺陷，见下）。https://github.com/Azx8788/opencode-Go/actions/runs/52795326418
- 测试（远程 `dal`，XML 实测）：`:android:storage:testDebugUnitTest` 5/5、`:android:diagnostics:testDebugUnitTest` 8/8（`B-LOG-401…408`，含 5 条回归测试先复现后修复重复回放/权限撤销/符号链接/跨天回放）、`:android:fonts:testDebugUnitTest` 4/4、`:android:shizuku:testDebugUnitTest` 59/59、`:engine:settings:desktopTest` 155/155、`:ui:design:desktopTest` 217/217、`:feature:settings:desktopTest` 416 passed / 38 skipped（24 条缺 golden 参考 + 14 条 `@Ignore`）/ 0 failed、`:tools:strings:test` 90/90、`:quality:scan` 133/133、`:ui:kit:compileAndroidMain` BUILD SUCCESSFUL。
- 已修复并推送（`main`）：
  - `f7a8271ec` `fix(quality): allow the MANAGE_DOCUMENTS DocumentsProvider`：`ExportedSurface` 只放行 `exported=true` + `permission=android.permission.MANAGE_DOCUMENTS` + `grantUriPermissions=true` + `android.content.action.DOCUMENTS_PROVIDER` 过滤器的 provider，其余 exported provider 仍报 `SURFACE-PROVIDER`；`quality/config/sec/exported-surface.txt` 增加该组件行；`SecGatesPlantedTest` 新增 4 种拒绝变体的植入用例；`plan/16-security-privacy-release.md` 增加 CR16-20 与组件行。
  - `00cfc172a` `test(android): fix port-reuse race and count the SAF provider`：`ManifestHardeningTest` 组件数改为 15（含 Phase 3.4 的 SAF provider）；`B-CLGW-168` 的 rebind 改用 `SO_REUSEADDR`。
  - `1683478a8` `test(updates): point the release fixture at this repository`：`UpdateFakes.kt` 的 `PAGE_URL`/`FILES` 由上游 `Eslamasabry/opencode-mobile-next` 改为 `Azx8788/opencode-Go`（`isTrustedReleaseFileUrl` 只信任本仓库，原夹具使 `offerable()` 恒为 false，6 项 `UpdatesViewModelTest` 因此拿不到更新）。
- 未完成/阻塞：
  - **detekt 476 条新告警**（本地 `native/tool/qa/detekt.sh --new-against origin/native/reboot` 复跑计数与 CI 一致）：274 MagicNumber、99 MaxLineLength、28 ReturnCount、14 CyclomaticComplexMethod、10 WildcardImport、9 LongParameterList、9 LongMethod、9 TooGenericExceptionCaught、6 ComplexCondition、6 LoopWithTooManyJumpStatements、5 TooManyFunctions、3 UseCheckOrError、2 ThrowsCount、1 NestedBlockDepth、1 UnusedPrivateMember；分布在 57 个文件，最多的是 `ui/design/.../ApplicationThemes.kt` 92、`android/shizuku/.../ShizukuSafetyOverlay.kt` 70、`ShizukuController.kt` 68、`engine/settings/.../AppFonts.kt` 44、`ShizukuCommandService.kt` 26、`ShizukuNativeBridge.kt` 20、`LogFileMirror.kt` 18。按仓库规则须修复（不得重新基线化或无故 `@Suppress`），尚未开始。
  - 360dp en/zh 截图与真机 smoke 未做；正式发布未执行；`native/reboot` 尚未快进到 `main`（默认分支已于 2027-01-01 切换为 `main`）。
- 变更：4 个新模块 `:android:shizuku`、`:android:fonts`、`:android:storage`、`:android:diagnostics`（已登记 `MODULE_OWNERS`）；`ShizukuLinuxAccess` 桥接在 `:androidApp` 侧接线，`:android:linux` 保持 HEAD；`AppLogMirrorService` 挂入 `OcApplication`/`AndroidAppGraph`/`MainActivity`；新增 en/zh `strings_phase3.xml` 各 80 键，中英键名与占位符一致；`store-ledger.json` 10 行翻 `READ`（`nativeReader` 路径全部存在）。`Drift` 与 `B-L10N-010` 改为要求新增键有中文对应，保留历史其它语言检查。
- 数据迁移：读取旧 `oc.appFonts`、`oc.chatFont`、`oc.applicationTheme`、`shizuku_settings`、私有 `chat_fonts`、`logs` 及对应权限/组件，未改旧包数据。
- 风险/未决：detekt 476 条新告警需清理后才能取得全绿 fast lane；截图与真机证据未做；golden 参考图缺失仍按既有基线风险处理。
- 证据：`dal:/tmp/p3v-kit.log`、`/tmp/p3u-diagnostics.log`、`/tmp/p3r-settings.log`、`/tmp/p3p-strings.log`、`/tmp/p3o-scan.log`；CI 链接见上；详见 `docs/handoff/PHASE3_HANDOFF.md` §2。

## Phase 3 后续 — detekt 债务清零与 fast lane 全绿（2027-01-01）

- 背景：`52795326418`（`main` @ `00cfc172a`）summary FAIL 的 detekt ratchet **476 条新告警**（`--new-against origin/native/reboot`，签名 ratchet）。按仓库规则**未重新基线化、未新增无故 `@Suppress`**，全部通过修代码/拆分模块清理。
- 本地工具链已补齐：JDK 17/21（`JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64`）、Android SDK `/root/android-sdk`（`platform-tools`、`platforms;android-37.1`、`platforms;android-36`、`build-tools;37.0.0`）、`native/local.properties`（git 忽略）、`bash tools/vendor/fetch.sh`；移走损坏的 `/root/.gradle/init.gradle` 到 `/root/.gradle-backup/init.gradle.sandbox-bak`；`/root/.gradle/gradle.properties` 设 `org.gradle.jvmargs=-Xmx5g`、`org.gradle.workers.max=2`、`kotlin.compiler.execution.strategy=in-process`、`oc.test.forks=1`。
- 验证：`bash native/tool/qa/detekt.sh --new-against origin/native/reboot :android:shizuku :ui:shell :ui:design :android:fonts :engine:settings :quality :android:storage :tools:strings :feature:settings :ui:kit :androidApp :android:diagnostics --report-dir /tmp/det_final` → **exit=0，12 个模块全部 `ok (new 0)`**；21 条冻结例外仍按 `tool/ci/detekt_exceptions_301.tsv` 记录，`:ui:kit` 为 0 of 9。
- 主要重构（80 修改 + 10 新增文件，+2693/-3515）：
  - `:android:shizuku` 226 → 0：`ShizukuController` 收敛为 facade，拆出 `ShizukuShared`、`ShizukuBroker`、`ShizukuJournalFiles`；`ShizukuSafetyOverlay` 拆为 `ShizukuSafetyOverlay`、`ShizukuOverlayPanel`、`ShizukuOverlayViews`、`ShizukuOverlayLabels`；降低 `ShizukuCommandService`、`ShizukuCommandPolicy`、`ShizukuOperationJournal`、`ShizukuNativeBridge` 复杂度并命名常量。
  - `:ui:kit` 5 → 0：`KitThemeFonts.kt`（字体经 `LocalKitThemeFonts` 注入，避免主题入口参数膨胀）、`KitThemeResolve.kt`（主题解析/提供器分组）、`KitTheme` 瘦身；`KitTaskMark.drawMiniMark` 按状态拆分。
  - `:feature:settings` 9 → 0：`SettingsPresenterPorts` 收敛 21 个可选端口并迁移全部调用点；`PreferenceChangeMapping.kt` 拆分 `PreferenceMapping.change`；`AppearanceBodyControls.kt`/`AppearanceHelpers.kt` 拆分外观页；`AppThemeScreen`、`ReportProblemPage`、`AppFontsScreen` 按职责拆分。
  - 其余模块清零：`:ui:design`（`ApplicationThemes` 抽出 92 个 Palette 常量）、`:engine:settings`（拆出 `AppFontsCodec`）、`:android:diagnostics`（拆出 `LogFileSink.kt`）、`:android:fonts`、`:android:storage`（拆出 `DocumentPaths.kt`）、`:androidApp`（`AndroidAppFonts` 拆为 `FontFamilies`/`FontImportRun`/`FontDocuments`）、`:ui:shell`（`ShellDisplay` 合并 `ShellFonts`）、`:quality`、`:tools:strings`。
- 推送与复跑（2027-01-01，全部 `workflow_dispatch`，均在 `Azx8788/opencode-Go`）：
  - `53101185941`（`main` @ `3e0f571b02`，fast lane）：**failure** —— `ea6e7fa7e1` 把 `SettingsPresenterPorts` 放进 `...settings.presentation` 时漏加 import，19 个端口测试文件 21 处 `Unresolved reference 'SettingsPresenterPorts'`，`compile`（`compileAndroidMain`）失败（detekt 与其它 job 通过）。已在 `913ce194d4` 修复。
  - `53104676188`（`main` @ `cecfd4f724`，fast lane）：**failure** —— 为清 K1（features arrange kit parts only）违例，`cecfd4f724` 把 Appearance 的 Accent 行 token→Color 转换移入 kit（新增 `kitThemeAccent`/`kitAccentSwatches`），但 `accentWords` 是 `@Composable`，函数引用 `::accentWords` 不能作为普通 `(String) -> String` 传入，`compileAndroidMain` 报 `Inapplicable candidate(s): fun accentWords(id: String)`（`AppearanceBodyControls.kt:356`）。已在 `9f821ab5ae` 修复。
  - `53106273941`（`main` @ `9f821ab5ae`，fast lane）：**所有 job 通过、summary FAIL** —— 唯一原因 detekt ratchet `:ui:kit` **1 条新告警**（`MaxLineLength`）：`kitAccentSwatches` 加 `@Composable` 后签名行 124 字符（限 120），签名 ratchet 记为模块新增。已在 `6ee8071765`（参数逐行换行）修复；本地 `native/tool/qa/detekt.sh :ui:kit --new-against origin/native/reboot` 复现 `new 1` → 修复后 `new 0`。
  - `53108702909`（`main` @ `6ee8071765`，fast lane）：**success（全绿，summary PASS）** —— `compile` ok；9 个 desktop 分片 **7630 run / 0 failed / 0 new**；`apk` ok（artifact `native-previewBenchmark-apk`，`androidApp-preview-benchmark.apk`，72 MB）；`android unit tests` **2351 run / 0 failing**；**detekt 0 new findings**（17 个模块，16589 old，ratchet by signature）；security suite executed；0 guards skipped。https://github.com/Azx8788/opencode-Go/actions/runs/53108702909
- 本轮提交（`main` 已推送，均过 `native/tool/check_commits.sh` 与 `native/tool/scan_push.sh`，每个带 `[skip ci]` 与 `Change-Class`）：
  - `ea6e7fa7e1` `refactor(quality): clear all 476 new detekt findings`（见上）。
  - `2599a47f01` `docs(handoff): record the local detekt cleanup commit`、`3e0f571b02` `docs(handoff): record main merge, CI results and detekt debt`（纯文档）。
  - `bdb07424b6` `fix(diagnostics): stop a duplicate public replay and a dated test`：`B-LOG-408` 公开日志重复回放（改回“仅在 sink 刚建空文件、`sink.written == 0` 时回放”，修复 `probePublic` 二次拷贝），`B-LOG-402` 夹具写死 `app-2027-01-01.log` 与当天日志同名、裁剪后又被首次写入重建（两处夹具日期改由注入 `Clock` 派生）。
  - `913ce194d4` `test(settings): import SettingsPresenterPorts in the port tests`：19 个端口测试文件补 `import ...settings.presentation.SettingsPresenterPorts`。
  - `cecfd4f724` `fix(settings): let the kit build the appearance accent row's colours`：按 `Argb` 契约（"the kit turns it into a Compose `Color`"）把 `AppearanceBodyControls.kt` 的 `androidx.compose.ui.graphics.Color`/`Accents`/`Packs`/`withPartner` 依赖移出，kit 新增 `kitThemeAccent`/`kitAccentSwatches`，feature 只传 `PackId`。
  - `9f821ab5ae` `fix(settings): make the kit accent-row helper composable`：`kitAccentSwatches` 标 `@Composable`、`labelFor: @Composable (String) -> String`，调用点由函数引用改 lambda。
  - `6ee8071765` `fix(kit): keep kitAccentSwatches' signature within the limit`：签名参数逐行换行，`MaxLineLength` 归零。
- 状态：detekt 债务清零并已推送 `main`；**fast lane 全绿 `53108702909`**（compile / desktop 7630 / apk / android 2351 / detekt 0 new / security executed / summary PASS）。`native/reboot` 快进到 `main` 仍待 Owner 确认（默认分支已于 2027-01-01 切换为 `main`）；360dp en/zh 截图、真机 smoke 与正式发布均未执行。

## 分支合并与单一主分支要求（Owner，2026-12-30）

- 要求：把 `phase3/android-integration` 及尚存工作分支按依赖顺序合并进统一主分支，保留全部已完成工作，不 force push；之后 Phase 4–7 与修复统一在主分支提交，不再长期并行分叉；同步更新交接文档。
- **2026-12-30 执行结果**：远端五个分支实为线性祖先链（`baseline/c9ef9ec1-qa` = `baseline/c9ef9ec1` `8d317960` ⊂ `phase2/providers-gateway-backup` = `native/reboot` `bd1df967` ⊂ `phase3/android-integration` `75c40655`），因此合并是快进，无冲突、无内容丢失、无历史改写。已新建并推送 `main`（首个提交 `f7a8271ec`，当前 `1683478a8`），包含三个大分支的全部提交与后续修复；`phase3/android-integration`、`phase2/providers-gateway-backup`、`baseline/*` 保持原指针作为历史/基线快照。
- 默认分支已于 **2027-01-01 切换为 `main`**（GitHub API `PATCH default_branch=main`，`origin/HEAD -> origin/main`）；`native/reboot`（`bd1df967`）快进到 `main` 与改名按 Phase 6 规则待 Owner 确认后执行；**绝不碰 `Azx8788/opencode-plus`**。
- 后续所有修复与 Phase 4–7 只在 `main` 提交；每次提交前跑 `bash native/tool/scan_push.sh` 与 `native/tool/check_commits.sh`。

## Phase 4–7 — 未开始
- **Phase 4（Telegram / QQ 官方 / OneBot 11 三通道 + Manager agent）**：未开始；台账 15 个通道相关 `pref`/`secret` 行已标 `DEFERRED`（指向 Phase 4）。`M2Secrets` 中对应 token 已登记为 `Deferred` 而非裸 `Other`。
- **Phase 5（长期记忆、用量仪表盘、过程卡/统计、精确压缩）**：未开始；`oc.longTermMemory.v1`（secret）、`oc.longTermMemory.present.v1`（pref）、`mobile.long-term-memory`（name）标 `DEFERRED`（Phase 5.1），`oc.compactionBackups.v1.` 标 `DEFERRED`（Phase 5.4）。旧 `oc.appLaunchStatistics.v1`/`oc.requestLog.v1`/`oc.taskTrace.` 已 `DROPPED`（Phase 5 若做新用量仪表盘需用 Native 自己的数据源，不假装旧键已迁移）。
- **Phase 6（发布 hardening：Termux/A2A/ACP/桌面路径裁剪、许可证声明补齐、隐私复核、candidate lane、tag `v5.0.0+2000000`、正式签名与分支切换 `main`）**：未开始。特别注意：
  - 分支改名（brief Phase 6 第 8 项写的是把旧 `main` 改名 `flutter-final`、`native/reboot` 改名 `main`）在**本仓库**执行前必须先核对远端实际分支（本仓库当前没有 `main` 分支，旧 `main` 在另一个仓库 `Azx8788/opencode-plus`！）。切勿在 `Azx8788/opencode-Go` 上误改不存在的旧 `main` 或碰 `Azx8788/opencode-plus` 的 `main`；切默认分支/建 `main` 的具体操作在 Phase 6 由 Owner 确认后执行。
  - Termux 终端库 `:android:terminal` 的裁剪/保留按 brief Phase 6 第 1 项评估；当前 `secTest` 的 `NoTermuxApp` 门禁仍然生效（除 `andr_termuxRetiredNotice` 外不得新增含 Termux 字样的字符串）。
- **Phase 7（最终验收：干净安装、跨包数据桥验收、逐项 smoke、回滚、48h–7d soak、最终报告 §11）**：未开始。设备矩阵（API 26 / 31-32 / 34 / 36，en/zh，至少一台真机）需要 Owner 提供真机或带 KVM 的环境。
