# OpenCode Plus Native — Baseline & Phase 0 记录
> **2026-12-30 工作流更新（Owner）**：当前交接入口已变为 `docs/handoff/PHASE3_HANDOFF.md`（提示词 `docs/handoff/PHASE3_AGENT_PROMPT.md`）。`main` 已建立（2026-12-30，`1683478a8`），三个大分支已快进合并入 `main`，之后 Phase 4–7 与全部修复统一在 `main` 提交，不再长期并行分叉；本文中的 Phase 2 分叉步骤仅作为历史记录。不 force push、不碰旧仓库 `Azx8788/opencode-plus`。


> 本文记录接管起点、旧线冻结、上游镜像、凭据准备和 Phase 1 之前的基线测试/扫描证据。
> 所有数字均来自真实命令输出或 GitHub API 返回；日志原件保存在本机 `/root/projects/native-handoff/logs/`（不在 git 内，不在仓库里的机器可按本文命令复跑）。

## 1. 时间与仓库坐标

- 任务开始（用户上传 `go.zip` 并发来第一条指令）：`2026-12-24T15:24:59Z`（UTC）
- Owner 补充签名规则（`"你使用测试签名不就好了，只有正式版我才会签名"`）：`2026-12-24T15:31:46Z`
- 旧线冻结完成（PR #20 / #14 冻结说明评论）：`2026-12-24T15:32:32Z` – `15:32:33Z`
- Phase 1 实现与本地门禁完成、交接文档整理：`2026-12-25`（UTC，详见 `docs/handoff/REPORT.md`）

| 项 | 实际值 |
|---|---|
| 新 Native 仓库（`origin`） | `https://github.com/Azx8788/opencode-Go`（`private=false`，PUBLIC；`default_branch=native/reboot`；创建于 `2026-12-24T15:30:46Z`） |
| 上游 Native 仓库（`upstream`） | `https://github.com/Eslamasabry/opencode-mobile-next`（本地 push URL 设为 `DISABLED-READ-ONLY`，只读） |
| 旧 Flutter 仓库（只读参考） | `https://github.com/Azx8788/opencode-plus`（`default_branch=main`，`archived=false`；本地 `/root/projects/opencode` push URL 设为 `DISABLED-READ-ONLY`） |
| 本机工作区 | `/root/projects/opencode-plus-native`（分支 `native/reboot`） |
| 凭据/签名/日志目录（不进 git） | `/root/projects/native-handoff/`（`secrets.env` chmod 600、`test-signing/`、`old-apks/`、`logs/`、`reference-docs/`） |

## 2. 上游 Native 基线（未改代码前的树）

- 上游 `master` HEAD：**`c9ef9ec15ebe5d4c4f1e3cdf6c82680f388adeb4`**（提交日期 `2026-12-16`）。
- 上游最新正式 Release 仍是 **`v3.0.8+10210`**（tag 提交 `5b3fd1743dac63ec0aabeee1e91d3ee03946cd9c`，发布于 `2026-12-09`）；执行时上游**没有** `3.0.9` tag、Release 或 `10220` 构建记录。
- `native/version.properties`（在 `c9ef9ec1`）原值：

```properties
versionName=3.0.9
versionCode=10211
```

- 本地分支：`native/reboot` 从 `c9ef9ec1` 切出，保留上游完整 git 历史（用于审计和许可证归属），未做 squash/未合并上游后续分支。
- 远端分支：
  - `native/reboot`（默认分支，主工作分支）
  - `baseline/c9ef9ec1`（`c9ef9ec1` 基线快照分支，用于 CI 基线对照）
  - `baseline/c9ef9ec1-qa`（`c9ef9ec1` 基线 QA lane 对照分支）
  - **没有 `main` 分支**：brief §4.5 要求 `不要碰 main`，分支切换是 Phase 6 第 8 项的最终 gate。
- `origin/native/reboot` 在 Phase 1 之前的提交链：`c9ef9ec1` → `42af1ca611`（`ci(dependabot): remove Dependabot config on native reboot`，删除 `.github/dependabot.yml`）。此前 GitHub 自动开出的 5 个 Dependabot PR（#1–#5）已关闭，残留的 `dependabot/*` 远端分支已删除，仍在排队/运行的 Dependabot 触发的旧 workflow 已取消。

## 3. Gradle 发行版镜像（防止上游 Release 删除导致 CI 无法启动）

上游 `gradle-wrapper.properties` 原本指向 `Eslamasabry/opencode-mobile-next` 的 `gradle-dist-9.9.0` Release。本仓库已做独立镜像：

- Mirror Release：[`gradle-dist-9.9.0`](https://github.com/Azx8788/opencode-Go/releases/tag/gradle-dist-9.9.0)
  - **非草稿**（`draft=false`）、`--prerelease`、`--latest=false`，target 为 `c9ef9ec15ebe5d4c4f1e3cdf6c82680f388adeb4`。
  - 资产：`gradle-9.9.0-bin.zip`
  - SHA-256：`0b00b0ffe07c4d4789c12d4935a44a7057d55774b7540bd4a3f76f336deb177a`
  - 下载地址：`https://github.com/Azx8788/opencode-Go/releases/download/gradle-dist-9.9.0/gradle-9.9.0-bin.zip`（已用 `curl -fsSL` 实测 200 且 sha256 匹配）
- **踩坑记录**：最初创建 mirror release 时留成了 draft（draft release 的匿名资产 URL 404），导致 CI run [`51767548823`](https://github.com/Azx8788/opencode-Go/actions/runs/51767548823) 在 wrapper 下载阶段失败；随后重新发布为非草稿 prerelease 并用 `./gradlew` 实测通过。
- 当前 `native/gradle/wrapper/gradle-wrapper.properties` 的 `distributionUrl` 已指向本仓库上述镜像。

## 4. 旧 Flutter 线冻结事实（Phase 0 实际核对）

`AGENT_BRIEF.md` §1.1 / §5 Phase 0 写于 `v4.1.2+68` 刚发布时；实际执行时旧仓库已经往前走了一格。以下是 2026-12-25 用 `gh api` 实时查到的真实状态：

| 项 | 实际状态（API 核对） |
|---|---|
| 旧 `main` HEAD | `78fec8f6e029573ac2f1cbfafda4a5a0a2b0732b`（`Merge pull request #20 ... proot 5.1.107.102`） |
| 最新正式 Release | **`v4.1.3+69`**（tag `v4.1.3+69` → `78fec8f6`，发布于 `2026-12-24T14:51:26Z`，标题 `OpenCode Plus 4.1.3+69`，标记 Latest） |
| 上一正式 Release | `v4.1.2+68`（tag `v4.1.2+68` → `fd7cfcfbd22cea446db8ddf79f233dbd1dbfc239`，发布于 `2026-12-24T13:48:46Z`） |
| PR #20（`fix(builtin-linux): upgrade bundled proot to 5.1.107.102`） | 在任务开始前（`2026-12-24T14:32:21Z`）已由 owner 账号 `azx8788a` **MERGED**（合入提交 `78fec8f6`）。因此 brief 中“关闭 PR #20”的前提已不存在：它的 proot 5.1.107.102 改动已经在 `78fec8f6` 中。我们未改动其 merged 状态，只追加了冻结说明评论（issuecomment-8037988509）。 |
| PR #14（`Keep only OpenCode 2 and Codex on the phone`） | 在任务开始前（`2026-12-24T14:32:56Z`）已由 `azx8788a` **CLOSED（未合并）**。我们未重开/未合并，只追加冻结说明评论（issuecomment-8037988957）。 |
| `flutter-final` tag | **已创建**，指向 **`78fec8f6e029573ac2f1cbfafda4a5a0a2b0732b`**（即 `v4.1.3+69` 与当前 `main` HEAD）。与 brief 字面“打在 v4.1.2+68”的偏离原因：执行时 `4.1.3+69` 已正式发布且为 `main` HEAD，冻结点取旧线真实终点。tag 一旦创建不再移动或删除。 |
| 旧仓库 `main` 与源码 | **零改动**；`archived=false`（按 brief 要求最终发布后再考虑归档）；未删除/移动任何已有 tag、Release、issue、PR。 |

### 旧 APK 实测元数据（`aapt2 dump badging` + `apksigner verify --print-certs`）

下载自旧仓库 GitHub Releases，存放于 `/root/projects/native-handoff/old-apks/`（不进 git）：

| 文件 | package (`applicationId`) | versionName | versionCode | label | V2 signer SHA-256 |
|---|---|---|---|---|---|
| `opencode-plus-4.1.2+68-android-arm64-v8a.apk` | `com.azx8788.opencode.mini` | `4.1.2` | `100277` | `OpenCode Plus` | `6ef379e5e8f4356f2c8f3e0c21290692be6d94bfbc4b34d3bdf54ff089a7effc` |
| `opencode-plus-4.1.3+69-android-arm64-v8a.apk` | `com.azx8788.opencode.mini` | `4.1.3` | `100281` | `OpenCode Plus` | `6ef379e5e8f4356f2c8f3e0c21290692be6d94bfbc4b34d3bdf54ff089a7effc` |

结论：

- 旧正式 APK 的 `versionCode` 确实由 CI 注入（`100000 + run_number`，见旧 `android/app/build.gradle.kts` 的 `OC_VERSION_CODE`），不是 `68`/`69`；Native 新线 `versionCode=2000000` 高于 `100277` 与 `100281`。
- 旧正式证书指纹（大写无冒号）：**`6EF379E5E8F4356F2C8F3E0C21290692BE6D94BFBC4B34D3BDF54FF089A7EFFC`**。
  - 上游 Native 的证书 `1DE5BF08...` / `842284B2...` **不是** OpenCode Plus 旧线 lineage；旧上游 Flutter 时期的 `2D010C21...`（Legacy CI）也**拒绝**作为 Native 签名。
- 旧正式 keystore **不在仓库中**，只以 GitHub Actions secrets 形式存在于旧仓库（API 不可读；不去旧仓库 CI 提取 secret）。旧仓库使用的 secret 名是 `RELEASE_KEYSTORE_BASE64`、`RELEASE_KEYSTORE_PASSWORD`（注意不是 `RELEASE_STORE_PASSWORD`）、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`。新仓库的 `native-release.yml` 对密码同时兼容 `RELEASE_STORE_PASSWORD` 与 `RELEASE_KEYSTORE_PASSWORD`（`secrets.RELEASE_STORE_PASSWORD || secrets.RELEASE_KEYSTORE_PASSWORD`）。

## 5. 本仓库签名与 Secrets 现状

- **测试 keystore**（本机生成，符合 owner“先用测试签名，正式版 owner 才签”的要求）：
  - 路径：`/root/projects/native-handoff/test-signing/test-release.jks`
  - 格式：**PKCS12**（`keytool -list -v -storetype PKCS12` 实测 `Keystore type: PKCS12`）
  - Alias：`opencodego-test`
  - 证书 SHA-256：**`FDEB941FD30E315FAAFCDFD1C2CAC376D34A65592EC099B6EEDD65358168A134`**
  - 密码文件（chmod 600，不进 git）：`test-signing/store.pass`；指纹记录：`test-signing/cert.env`
- 本仓库 `Azx8788/opencode-Go` 已配置 Actions secrets（`gh secret list` 实测名称存在）：
  - `TEST_KEYSTORE_BASE64`, `TEST_STORE_PASSWORD`, `TEST_KEY_ALIAS`, `TEST_KEY_PASSWORD`, `TEST_CERT_SHA256`
  - `SIGNING_KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`, `SIGNING_CERT_SHA256`（内容同样指向上述测试 keystore / `FDEB941F...A134`）
  - **未配置** `RELEASE_KEYSTORE_*`：因此 `native-release.yml` 的 `signing=official` 目前会按设计在 preflight 阶段拒绝构建（缺正式 key 时报缺哪些 secret 名，绝不打印值），`signing=test`（默认）使用上面的测试 keystore。
  - **未配置** `FIREBASE_GOOGLE_SERVICES_B64`：按 brief §2.10 默认无 Firebase，遥测保持 no-op。

## 6. 本机环境与资源限制

- 机器：Ubuntu 22.04 容器，**5 CPU，8.2 GiB RAM，无 swap（overlayfs 上 swapon 失败），无 `/dev/kvm`（无法跑本机 KVM 模拟器）**。磁盘可用约 119 GB。
- JDK 17 与 JDK 21 均已 apt 安装：Gradle 启动用 `JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64`，字节码 target 17。
- Android SDK：`ANDROID_HOME=/root/android-sdk`（`platform-tools`、`platforms;android-37.1`、`platforms;android-36`、`build-tools;37.0.0`；`apksigner` 与 `aapt2` 直接在 `/root/android-sdk/build-tools/37.0.0/` 下，不在 `bin/` 子目录）。
- `native/local.properties` 已写入 `sdk.dir=/root/android-sdk`（gitignored）。
- vendored AAR：`native/tools/vendor/fetch.sh` 已拉取 sherpa-onnx AAR（49 MB，SHA256SUMS 校验通过）；Termux 终端库 AAR 走 `third_party/SHA256SUMS` 对应的 Maven/JitPack 依赖解析。
- `/root/.gradle/gradle.properties`（本机 8 GB 保护配置，不进 git）：
  - `org.gradle.jvmargs=-Xmx2560m -XX:MaxMetaspaceSize=768m -XX:+UseParallelGC -Dfile.encoding=UTF-8`（Gradle 日志显示实际 daemon 拿到 `-Xmx2560m` / 个别任务进程 `-Xmx1.6g`，运行大编译时曾出现 Metaspace 过期自动重启 daemon 的提示，构建仍成功）
  - `org.gradle.workers.max=2`、`kotlin.compiler.execution.strategy=in-process`、`oc.test.forks=1`
  - `ocTestCertSha256=FDEB941FD30E315FAAFCDFD1C2CAC376D34A65592EC099B6EEDD65358168A134`
- **重要**：沙箱预置的 `/root/.gradle/init.gradle` 原本是语法错误的 Groovy（`allprojects {` 报错），已移至 `/root/projects/native-handoff/init.gradle.sandbox-bak`。**不要把它恢复回 `/root/.gradle/init.gradle`**。
- 重型任务（R8 全量 `assembleSwitchRelease` 需要 `-Xmx6g`、全模块 `compileAllTests`、全量 desktop 分片测试）放到 **GitHub-hosted `ubuntu-latest`（4 CPU / 16 GB RAM）** 执行，与 brief §4.4 允许的方式一致。

## 7. Phase 1 之前的基线测试与扫描结果（未改业务代码）

日志目录：`/root/projects/native-handoff/logs/`

| 项目 | 命令 | 实际结果 | 日志文件 |
|---|---|---|---|
| build-logic 测试 | `cd native && ./gradlew --no-daemon --console=plain -p build-logic test` | **PASS**，`BUILD SUCCESSFUL in 52s` | `baseline-build-logic-test.log` |
| Release 工具自测 | `bash native/tool/release/test/run_tests.sh` | **PASS**，`112 passed, 0 failed` | `baseline-release-tools-test.log` |
| CI release gate Python 自测 | `python3 -I native/tool/ci/test_release_gate.py` | **PASS**，`Ran 29 tests ... OK`（11.191s） | `baseline-release-gate-test.log` |
| 迁移 reader 基线测试 | `cd native/tools/flutter-migration-readers && ./gradlew --no-daemon --console=plain test` | **曾失败一次（非断言失败）**：当时两个基线 Gradle 命令并发写同一 `build/test-results/test/binary/` 目录，日志记录 `NoSuchFileException: .../in-progress-results-generic.bin`（2m05s）。后续**串行单跑通过**（Phase 1 开始时同一 standalone 套件复跑 97 tests / 0 fail / 0 error / 2 skip，跳过的是未传 `-PflutterTree` 时的两个实机树扫描用例）。 | `baseline-migration-readers-test.log`（记录了并发冲突那次） |
| 基线 ledger 对本地旧树的扫描 | `cd native/tools/flutter-migration-readers && ./gradlew test -PflutterTree=/root/projects/opencode --tests "*rescanning a Flutter checkout*"` | **按预期 RED（失败）**：`FlutterKeyRegistryTest > B-MIGR-005 rescanning a Flutter checkout finds the snapshot and nothing unmapped() FAILED`，报 `names the Flutter app writes with no row in docs/native/migration/store-ledger.json: [...]`，列表共 **38** 个名字。 | `baseline-local-flutter-rescan.log` |

基线扫描补充说明（数字口径，避免后续对不上账）：

- 上游 ledger 原有 **396 行**。
- `baseline-local-flutter-rescan.log` 失败断言列表中未映射的扫描名字是 **38 个**（`local-keys-scan.json` 的 `unmapped_writers` 字典长度也是 **38**）。
  - 早期口头摘要里出现过“42 个 unmapped”的说法，以实测日志/JSON 的 **38** 为准；多出来的计数来自把已被 ledger 其它行覆盖/重复口径的名字混进原始 writer 表。
- 此外，源码里有两个通过字符串拼接写出的 secure storage 键不会被字面量扫描器直接抓到，但旧代码确实会写：
  - `oc.channels.qqOfficial.clientSecret`（`lib/channels/channel_config.dart`：`_qqPrefix + 'clientSecret'`）
  - `oc.channels.onebot11.accessToken`（`lib/channels/channel_config.dart`：`_oneBotPrefix + 'accessToken'`）
  - 所以 Phase 1 台账与测试覆盖的总本地键名集合是 **38 + 2 = 40 个**（外加 `oc.providerRuntimeRefresh` 家族走既有行的 alias 映射）。
- brief §1.5 提到“至少 226 个 `oc.*` pref 字面量，其中 29 个家族不在上游 ledger”：我们本地脚本抽取到 125 个去重后的 `oc.` 字面量（`local-keys-scan.json` 的 `oc_literals`），族级核对以 brief 列出的 **29 个家族**为准，并已由 `LocalStoreLedgerCoverageTest` 固定断言 29 个家族全有独立非 catch-all 行。
- 完整的原始 38 个未映射名字、writer 文件路径映射保存在 `/root/projects/native-handoff/local-keys-scan.json`（不在 git 内，但 40 个受测名字已全部写进仓库的 `LocalStoreLedgerCoverageTest.kt`，所以接手人不依赖该 JSON 也能验证）。

## 8. 基线 GitHub CI 运行记录（真实 run ID 与结论）

2026-12-25 用 `gh run list --repo Azx8788/opencode-Go` / `gh run view` 核实：

| Run ID | 分支 / 触发 | 状态与结论 | URL |
|---|---|---|---|
| `51618360697` | `baseline/c9ef9ec1` · `workflow_dispatch` | `completed` / **success** | https://github.com/Azx8788/opencode-Go/actions/runs/51618360697 |
| `51618235998` | `baseline/c9ef9ec1-qa` · `workflow_dispatch` | `completed` / **success** | https://github.com/Azx8788/opencode-Go/actions/runs/51618235998 |
| `51618231779` | `baseline/c9ef9ec1` · 较早一次 dispatch | `completed` / `cancelled`（被后续 dispatch 的同组 concurrency 取消） | https://github.com/Azx8788/opencode-Go/actions/runs/51618231779 |
| `51617719236` / `51617714828` | `baseline/c9ef9ec1` · 最早基线尝试 | `completed` / `cancelled` | https://github.com/Azx8788/opencode-Go/actions/runs/51617719236 |
| `51767548823` | `native/reboot`（`42af1ca61` 删除 Dependabot 配置 push） | `completed` / **failure** —— 失败原因是当时 `gradle-dist-9.9.0` mirror release 仍是 draft，wrapper zip 下载 404；镜像改为非草稿后已修复，与业务代码无关 | https://github.com/Azx8788/opencode-Go/actions/runs/51767548823 |

说明：

- 基线绿证 `51618360697` 和 `51618235998` 跑在**未改业务代码的上游树 `c9ef9ec1`** 上，满足 brief §4.4“未改代码前上游树能在 CI 构建”的门槛；它们是在 wrapper 改用本仓库镜像或镜像可用阶段通过的（基线 dispatch 运行在独立分支 ref 上）。
- Phase 1 代码的 GitHub CI 结果记录在 `docs/handoff/REPORT.md` 与 `docs/handoff/PHASE2_HANDOFF.md`，不在本文混写。

## 9. 相对基线的提交记录（持续追加）

- `42af1ca611` — `ci(dependabot): remove Dependabot config on native reboot`（在 `native/reboot` 上，移除 Dependabot 配置）
- `336ec25bc8ad` — `feat(native): Phase 1 identity, signing, CI and migration ledger`（Phase 1 代码/测试/台账/workflow/契约改动）
- 紧随其后的 `docs(handoff): ... [skip ci]` 提交加入 `docs/handoff/` 四份交接文档（含本文）。Phase 1 CI 链接见 `docs/handoff/REPORT.md`。
