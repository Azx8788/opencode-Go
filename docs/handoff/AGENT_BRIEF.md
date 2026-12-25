# OpenCode Plus Native 接管工程任务书

**版本**：1.0  
**日期**：2026-12-24  
**执行者**：一个从空白工作区开始的工程 Agent  
**所有者**：Azx8788  
**目标仓库**：`https://github.com/Azx8788/opencode-Go`  （这个仓库还没建，你要自己建一下）
**上游仓库**：`https://github.com/Eslamasabry/opencode-mobile-next`

0，包名 `com.azx8788.opencode.go`，只发 arm64-v8a版本，主要是移植旧项目自定义的功能到新项目中
---
## 1. 项目背景（你必须知道的事实）

### 1.1 旧项目

- 旧项目是 Flutter/Dart Android 应用，包名 `com.azx8788.opencode.mini`，只发 arm64-v8a。
- 最新正式 Release：`v4.1.2+68`，2026-12-24 13:48 UTC，tag 提交 `fd7cfcfbd22cea446db8ddf79f233dbd1dbfc239`。
- `main` 在 2026-12-24 14:31 UTC 已合并 `4.1.3+69`（PR #19），但当时没有 `v4.1.3` tag/Release。
- 仓库 `archived=false`，还有打开的 PR #20（proot）和 #14（只保留 OpenCode 2 + Codex）。
- 旧项目是上游 `2.1.0+57` 的裁剪衍生版，不是持续 merge 的 fork。
- 旧项目内置 OpenCode 2.1.1、内置 Ubuntu（proot）、Claude/Codex/Gemini 等 agent、聊天/终端/审批/diff/小组件/定时/语音/AI Team。
- 旧项目自己加了很多功能：Providers 管理套件、Claude Code 网关、整机备份/恢复、Telegram/QQ/OneBot 三通道、Shizuku、长期记忆、应用字体/主题、用量仪表盘、精确压缩、MT SAF 私有存储、日志镜像。

### 1.2 上游 Native 项目

- 上游已删除 Flutter 根目录，唯一主线是 `native/` 下的 Kotlin Multiplatform + Compose。
- 最新正式 Release：`v3.0.8+10210`，2026-12-09，tag 提交 `5b3fd1743dac63ec0aabeee1e91d3ee03946cd9c`。
- `master` HEAD：`c9ef9ec15ebe5d4c4f1e3cdf6c82680f388adeb4`，2026-12-16。
- `master` 是 3.0.9 的候选：`native/version.properties` 为 `3.0.9 / 10211`，有 `docs/releases/v3.0.9+10220.md`，但**没有 3.0.9 tag、Release 或 10220 构建记录**。
- `v3.0.8..master`：536 个提交、501 个文件、+35,899/-1,887 行；包含 FGS 超时崩溃、长会话内存、SSE 停滞重连、Compose 选区崩溃等关键修复。
- Native 模块：`core` 9、`protocol` 4、`engine` 34、`ui` 8、`feature` 42、`android` 13、`tools` 2，加上 `androidApp`、`desktopApp`、`quality`、`benchmark`、`build-logic`、`third_party`、`spikes`。共约 116 个 app/library 模块。
- 代码规模：约 6,427 个 Kotlin 文件、2,609 个测试源文件、14,237 条 UI 字符串、10 个非英语语言资源。
- 上游 Runbook 记录 3,470 个测试、3,469 通过、1 个 live-server skip（不是你在本机复跑的结果）。

### 1.3 关键结论

1. **起点用 `master c9ef9ec1`，按 3.0.9-rc 验证。** 不要用 3.0.8 再逐个 cherry-pick；那会得到一个既不是 3.0.8 也不是 3.0.9 的私有基线。如果 3.0.9 在你执行期间正式发布，切换到 3.0.9 tag。
2. **必须保持旧包名和旧签名证书。** 否则 Android 不会覆盖安装，旧数据、服务器、Ubuntu、会话、组件全部丢失。
3. **不要把 Flutter/Dart UI、状态、旧 Rust 引擎整体搬过去。** 只移植行为、数据格式和测试契约。
4. **Native 已覆盖大部分基础能力，本地差异才是工作量。** 不要重复实现 Native 已有的连接、聊天、Linux、agents、终端、Git、小组件、定时、语音、AI Team。
5. **旧线还没有真正冻结。** 你先在旧仓库打 `flutter-final` tag、关闭已过时的 PR #20，并记录 #14；不要修改旧线源码。

---

## 2. 绝对约束（违反任何一条都算失败）

1. **只在 `/root/projects/opencode-plus-native` 工作。**
2. **绝不修改 `/root/projects/opencode`**，它是只读参考。唯一允许的写操作是 §5 Phase 0 的 tag/PR 操作。
3. **绝不把 `secrets.env` 的内容提交、打印、写入日志、写入提交信息、写入远程 URL。**
4. **绝不 force push、绝不删除 tag、绝不删除 Release、绝不改写旧 `main` 历史。**
5. **不合并上游 git 历史。** 使用“固定 commit 的 vendored 基线”，在自己的仓库里新建 Native 分支。
6. **不复制 Flutter UI/Dart 状态。** 用 Native `ui/kit*`、engine、ViewModel、StateFlow 重写。
7. **每个 Phase 结束必须跑测试并留下证据。** 未跑测试不得声称完成。
8. **先测试、再构建、再发布。** CI 失败或取消时，不得继续发布。
9. **发布只发 arm64-v8a。** x86_64 只用于 emulator 测试，不进正式 Release。
10. **不主动开启遥测。** 默认不配置 Firebase；无配置时保持 no-op。若保留代码，必须 opt-in 并在隐私页披露。
11. **保留 MIT 版权、NOTICE、第三方许可证。** 分发前必须补齐 proot/talloc/shmem 的 GPL/LGPL/BSD 声明。
12. **任何密钥、token、密码不得进入日志、异常文案、通知、测试输出、截图。**
13. **每个 profile 的键必须是 `oc.<what>.<profileId>`，并注册 `ProfileScope`。**
14. **UI 只能由 `ui/kit*` 提供；feature 只组装 kit。** 缺组件就加到 kit，不在 feature 里画。
15. **UI 只能按 `ServerCapabilities` / `PlatformCapabilities` 分支，不能按 `BackendKind`。**
16. **不新增 `Dispatchers.*`、`GlobalScope`、`runBlocking`、`Clock.System` 到 engine 外。** 用注入的 `AppDispatchers` / `Clock`。
17. **不把异常文本直接显示给用户。** 用 Failure/Outcome 和普通文案。
18. **不为了通过测试而删除测试、放宽断言、加无理由 `@Suppress`。**
19. **不破坏旧仓库的 Release、tag、issue、PR 历史。**
20. **所有提交信息用英文，格式 `type(scope): summary`，不要包含密钥、私人路径、设备序列号。**

//项目地址等使用实际为准
---

## 3. 凭据与环境

### 3.1 凭据文件

```bash
source /root/projects/native-handoff/secrets.env
```

它提供：

- `GITHUB_USER` = `Azx8788`
- `GITHUB_TOKEN` = 已在本机验证，登录为 `Azx8788`，对 `Azx8788/opencode-plus` 有 admin/push 权限
- `GIT_AUTHOR_NAME` = `Azx8788a`
- `GIT_AUTHOR_EMAIL` = `Azx8788a@qq.com`
- `REPO_URL`、`UPSTREAM_URL`、`UPSTREAM_BASE`、`LOCAL_FINAL_RELEASE`

**不要 `cat` 这个文件。不要 `echo $GITHUB_TOKEN`。不要把它写进 `.git/config`。**

### 3.2 GitHub CLI 登录

```bash
if ! command -v gh >/dev/null 2>&1; then
  sudo apt-get update
  sudo apt-get install -y gh
fi
printf '%s' "$GITHUB_TOKEN" | gh auth login --with-token
gh auth setup-git
gh api user --jq .login
```

预期输出 `Azx8788`。如果失败，停止并报告“token 无效/无权限”。

### 3.3 Git 身份

```bash
git config --global user.name "$GIT_AUTHOR_NAME"
git config --global user.email "$GIT_AUTHOR_EMAIL"
git config --global init.defaultBranch main
```

### 3.4 保密

- 不把 `secrets.env` 复制进工作区。
- 不把 token 放进 remote URL；用 `gh auth setup-git`。
- 不在 CI 日志里打印 secret；GitHub Actions 用 `${{ secrets.* }}`。
- 如果发现 token 泄漏到提交/日志，立即停止、撤销 token、报告。

---

## 4. 工作区初始化（从空白开始）

### 4.1 安装工具链

```bash
sudo apt-get update
sudo apt-get install -y git curl unzip python3 openjdk-17-jdk openjdk-21-jdk gh

# Android SDK command-line tools
export ANDROID_HOME="$HOME/android-sdk"
mkdir -p "$ANDROID_HOME/cmdline-tools"
cd /tmp
curl -fL -o cmdline-tools.zip https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip
unzip -q cmdline-tools.zip -d "$ANDROID_HOME/cmdline-tools"
mv "$ANDROID_HOME/cmdline-tools/cmdline-tools" "$ANDROID_HOME/cmdline-tools/latest"
yes | "$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" --licenses >/dev/null || true
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" \
  "platform-tools" "platforms;android-37.1" "build-tools;37.0.0"
```

要求：

- Gradle 跑在 **JDK 21**。
- 字节码 target 17，所以 **JDK 17 也必须安装**。
- `compileSdk 37.1`、`targetSdk 36`、`minSdk 26`、`build-tools 37.0.0`。

### 4.2 克隆上游并建立工作分支

```bash
mkdir -p /root/projects
cd /root/projects
rm -rf opencode-plus-native
git clone "$UPSTREAM_URL" opencode-plus-native
cd opencode-plus-native
git checkout "$UPSTREAM_BASE"
git switch -c native/reboot
git remote rename origin upstream
git remote add origin "$REPO_URL"
```

此时 `native/reboot` 是上游 `c9ef9ec1` 的完整树。保留上游历史，便于审计和许可证归属。

### 4.3 记录基线

创建 `docs/handoff/BASELINE.md`，写：

- 上游 URL、commit、日期、版本文件内容。
- 本地旧线最新 Release/tag/main。
- 本任务开始/结束时间。
- 所有后续偏离基线的 commit。

### 4.4 第一次构建（未改代码）

```bash
cd native
./gradlew -p build-logic test
./gradlew :quality:test
./gradlew compileAllTests
./gradlew :androidApp:assemblePreviewBenchmark
```

如果 `third_party` 缺 AAR：

```bash
native/tools/vendor/fetch.sh
```

**Phase 1 的门槛是：未改业务代码前，上游树能在你的 CI/本机构建。** 如果本机内存不够，改在 GitHub Actions 上跑；不要用“本机构建不了”当作跳过测试的理由。

### 4.5 推送分支

```bash
git add -A
git commit -m "chore(native): vendor upstream baseline c9ef9ec1"
git push -u origin native/reboot
```

不要碰 `main`。

---

## 5. 阶段计划（连续执行，不要停）

### Phase 0 — 冻结旧线（只读 + 非破坏性 API）

目标：让旧线不再漂移，记录迁移输入。

1. 读旧仓库最新 Release：

```bash
gh release view --repo Azx8788/opencode-plus --json tagName,targetCommitish,publishedAt
gh api repos/Azx8788/opencode-plus/commits/main --jq '.sha'
```

2. 在最新正式 Release 的 commit 上创建 `flutter-final` tag（如果不存在）：

```bash
SHA="$(gh api repos/Azx8788/opencode-plus/git/ref/tags/v4.1.2+68 --jq '.object.sha')"
gh api --method POST repos/Azx8788/opencode-plus/git/refs \
  -f ref="refs/tags/flutter-final" -f sha="$SHA"
```

如果 tag 已存在，跳过。**不要删除/移动任何已有 tag。**

3. 关闭 PR #20（proot）：Native 已打包 `5.1.107.102`，该 PR 对 Native 无意义。

```bash
gh pr close 20 --repo Azx8788/opencode-plus \
  --comment "Superseded by the native baseline, which already ships proot 5.1.107.102. Closed during the Flutter freeze."
```

4. PR #14（只保留 OpenCode 2 + Codex）：**不要合并**。留一条评论，说明 Native 已有 Paseo/Codex/Team，待 parity 后再决定；保持打开或由 owner 决定。

5. 不改旧 `main`，不归档仓库（等最终发布后再归档）。

**Phase 0 验收**：`flutter-final` tag 存在；旧线最新 Release 可查；PR #20 已关闭；没有修改旧源码。

---

### Phase 1 — Native 基线、身份、CI、迁移框架

目标：得到一个**能覆盖安装旧版、能保留数据、能跑 CI、能签名**的 Native APK。此阶段不做功能迁移。

#### 1.1 品牌与包名

在 `native/androidApp/build.gradle.kts`：

- `applicationId = "com.azx8788.opencode.mini"`
- 保留 Kotlin `namespace` 为上游包名，**不要重命名 6,427 个 Kotlin 文件的 package**。
- 删除/停用 `preview`、`switch`、`dev` 多 flavor，改成单一 `release`/`debug` 构建（或保留 debug 后缀，但 release 必须用旧包名）。
- 应用名：`OpenCode Plus`。
- 移除 Firebase 配置要求：没有 `google-services.json` 时保持 no-op；release workflow 不再强制 `FIREBASE_GOOGLE_SERVICES_B64`。
- Release 只打 `arm64-v8a`；x86_64 仅用于 emulator 测试。

在 `native/androidApp/src/main/kotlin/.../graph/MigrationWiring.kt`：

- `FLUTTER_PACKAGE = "com.azx8788.opencode.mini"`
- 相关测试里的 `SWITCH_PACKAGE` 同步改。

#### 1.2 签名

- 使用旧仓库的 release keystore（CI secrets `RELEASE_KEYSTORE_BASE64`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`）。
- 本机没有 keystore 时，从 GitHub Actions secrets 读取；不要在仓库里生成新 key。
- 计算证书 SHA-256，写入 release workflow 的 `PUBLIC_CI_CERT_SHA256`。
- `identity_gate.sh` 必须通过。

#### 1.3 版本

旧正式 APK 的 `versionCode` 由 CI 设为 `100000 + run_number`，不是 pubspec 的 68。Native 的 10211 会低于它。

设置：

```properties
versionName=5.0.0
versionCode=2000000
```

- 更新 `native/BUILD_NUMBERS.md` 的 ledger。
- 不要复用旧版本号。
- 新线从 `5.0.0` 开始，避免用户看到 4.1.2 → 3.0.9 的“降级”。

#### 1.4 CI 改造

逐项修改：

| 文件 | 改动 |
|---|---|
| `.github/workflows/native-ci.yml` | base 默认 `native/reboot` 或 `main`；push 加 `main`；强制 GitHub-hosted（不要 `oc-native` 自托管）；更新 `native/screens-merge41` 引用 |
| `.github/workflows/native-release.yml` | `origin/master` → `origin/main`；证书指纹改本仓库；Firebase 改为可选；ABI 只 arm64；release notes 规则 |
| `.github/workflows/byo-host-bundle.yml` | 仓库 guard 改 `Azx8788/opencode-plus` 或禁用 |
| `native/gradle/wrapper/gradle-wrapper.properties` | distribution 镜像到本仓库 Release，避免上游删除 |
| `scripts/native-release.sh` | 检查上游 slug/ref；改本仓库 |
| `native/version.properties` / `BUILD_NUMBERS.md` | 5.0.0 / 2000000 |
| `native/androidApp/build.gradle.kts` | applicationId、flavor、Firebase、signing、ABI |

CI 必须按顺序：**测试 → 构建 → 发布**。任何阶段失败/取消，不得继续。

#### 1.5 数据迁移扩展

Native 已有 Flutter 迁移框架：S0 备份、M1 census、M2 secrets、M3 legacy transforms、M4/M5 audit。它按上游 Flutter 2.1.5 的 396 行 ledger 工作。

本地旧线有 **至少 226 个 `oc.*` pref 字面量**，其中 **29 个家族**不在上游 ledger：

- 字体/主题：`oc.appFonts`、`oc.chatFont`、`oc.applicationTheme`
- 通道：`oc.channels.inbox`、`oc.channels.manager.apiKey`、`oc.channels.manager.config`、`oc.channels.onebot11`、`oc.channels.outbox`、`oc.channels.qqOfficial`、`oc.channels.session`、`oc.channels.tasks`、`oc.telegramBot.{chat,directory,enabled,offset,session,token,workspace}`
- 记忆：`oc.longTermMemory.v1`、`oc.longTermMemory.present.v1`
- Provider：`oc.providerKeys.v1.*`、`oc.hiddenProviderTemplates.v1`、`oc.claudeGateway.v1.*`、`oc.providerRuntimeRefresh.*`
- 压缩：`oc.compactionBackups.v1.*`
- 统计/内部：`oc.appLaunchStatistics.v1`、`oc.requestLog.v1`、`oc.taskTrace.*`
- 会话：`oc.launchSession.v1`

任务：

1. 在 `native/tools/flutter-migration-readers` 的 ledger 中为每个家族加一行：`READ`、`DEFERRED`、`DROPPED` 或 `NOT_STORED`，并写清 reader 或 fallback。
2. 在 `:android:migration` 的 `CredentialLedger`/`M2Secrets` 中为本地 secure key 加处理：Telegram token、通道 token、记忆、provider key。未知 secret 目前会按 `Other` 复制；显式登记更安全。
3. 加测试：每个本地键必须有 ledger 行；每个 `READ` 的 reader 文件必须存在。
4. 验证 rootfs `files/linux/ubuntu`、`files/projects`、OpenCode DB、agent homes 保留。
5. 造种子数据并跑同包升级。

**Phase 1 验收**：

- `assemblePreviewBenchmark` 和 `assembleSwitchRelease` 成功。
- `:quality:test`、`compileAllTests`、相关 `desktopTest` 通过。
- APK 的 applicationId 是 `com.azx8788.opencode.mini`，versionCode > 旧 CI 的 102000，signer 是旧证书。
- 能覆盖安装 4.1.2，数据计数一致。
- `flutter-final` tag 已存在。
- 许可证声明已并入本地 GPL/LGPL/proot/talloc/shmem。
- 没有 Firebase 配置也能 release build。

---

### Phase 2 — 核心 parity：Providers、Claude 网关、备份/恢复

目标：把旧用户最常用的差异补齐。

#### 2.1 Providers 高级能力

在 Native 现有 `engine:integrations-catalog`、`feature:settings`、`feature:integrations` 基础上补：

1. **每个 provider 多个命名 key**：key 名、创建/重命名/删除、选中状态、旧单 key 兼容；key 存 Native secret store，不存明文 prefs。
2. **余额查询**：endpoint + JSON path；只读；失败显示未知；不把 key 发到日志。
3. **TLS pin**：按 profile+origin 存证书 SHA-256；只接受用户确认的指纹；证书变化拒绝并提示；不自动接受。
4. **`prompt_cache_key` 开关**：Chat 默认关，Responses 默认开；写入 `compatibility.supportsPromptCacheKey`；识别 `unsupported_feature` 错误并给文案。
5. **每模型 context window**：读 endpoint 的 `context_length`/`context_window`/`limit.context` 等；写 `limit {context, output}`；保存/回读。
6. **TokenRouter 模板**：`https://api.tokenrouter.com/v1`，OpenAI Chat Completions；不要把已移除的 AiHubMix/Vercel/302.AI 等行重新加回。
7. **自定义 header 预设**：配置保留原文；app 请求丢弃平台不能发送的 header；不因此让保存失败。

验收：旧 provider 配置可读；切 key 不影响模型；余额/TLS/错误文案；密钥不出现在日志/异常/截图。

#### 2.2 Claude Code 网关转换

旧项目在 Paseo daemon worker 的 `127.0.0.1:4102` 上跑一个转换器：把 OpenAI Chat Completions / Responses 转成 Anthropic Messages，供 Claude Code 使用；原生 Anthropic 供应商直连。

Native `OwnProvider` 目前只写 `ANTHROPIC_BASE_URL` + `ANTHROPIC_AUTH_TOKEN` + 模型，**没有找到转换器**。任务：

1. 在 `engine:agents` 或 `engine:delivery` 增加 profile-scoped 的本机转换器。
2. 只监听 loopback；用独立随机 token；只接受当前 profile 的 Claude agent。
3. 保留上游路径（`/api/v1` → `/api/v1/chat/completions` 或 `/responses`）。
4. 支持文本、工具调用/结果、图片、流式文本/工具参数。
5. 不跟随重定向；上游 key 不进 argv/env 全局；不写日志。
6. 无转换器时，原生 Anthropic 入口仍可用；选择 OpenAI provider 时明确提示转换是否可用。
7. 测试：文本、流式、工具、图片、401/404、上游拒绝、取消、agent 停止后端口释放。

验收：Claude Code 使用 OpenAI Chat/Responses provider 能完成一轮带工具的对话；密钥不泄漏；失败文案可操作。

#### 2.3 整机备份/恢复 v2

旧格式（`opencode-plus-backup` v2）：

```text
manifest.json
config/settings.json      # 所有 prefs 原样
config/secrets.json       # 所有 secure storage 原样，明文
chat/<date>-<title>-<id>.json
README.txt
```

规则：7/30/90/全部；text-only；最多 500 会话/次；zip 最多 20,000 项、512 MB；路径穿越/绝对路径拒绝；逐键冲突；写入后回读；服务器文件合并；恢复后会话导入或只读架；临时目录清理；旧 v1 按名拒绝。

在 Native 中实现：

1. 导入/导出 UI（`feature:settings` 或 `feature:backup`，用 kit）。
2. 读旧 prefs/secrets 的兼容层；不要重写 schema。
3. 逐键冲突：保留本机/使用归档/跳过；秘密与设置分开。
4. 服务器文件：`opencode.json`、OpenCode auth、provider key 文件；只在“本机内置服务器”时包含；合并 provider ID；回读。
5. 会话：优先导入服务器；不支持则只读架。
6. 安全：zip bomb、路径穿越、符号链接、权限、临时目录清理。
7. 测试：round-trip、旧格式拒绝、冲突、损坏、超大、部分成功。

验收：4.1.2 导出的 v2 归档能在 Native 干净安装恢复；计数/回读一致；旧 v1 被明确拒绝；凭据明文警告保留。

---

### Phase 3 — Android 集成：Shizuku、字体、主题、SAF、日志镜像

#### 3.1 Shizuku

旧项目有 14 个 Kotlin 类 + Dart UI + docs。移植到 Native `:android:platform` 或新 `:android:shizuku` + `feature:settings`：

- 绑定 Shizuku UserService，uid 0/2000。
- 未授权/已撤销/未知三态，不能缓存假授权。
- 只读命令直连；写/服务启动黄色；删除/停止/卸载/提权红色，系统 overlay 确认；Advanced 只跳过非红。
- 取消/超时杀进程组；`setsid`；确认进程消失才算取消。
- 每条命令先写 journal；Binder 死亡/重启报“未确认”，不重试。
- 内置 Ubuntu 通过私有 Unix socket 访问，只有本 app UID 可开；有界帧；无网络监听。
- 文案中英；真机验收清单按旧 docs。

#### 3.2 应用字体/聊天字体

- 导入 TTF/OTF/TTC，最多 16 个、32 MB/个。
- 预览、选择、删除；应用字体全局，聊天字体只作用于消息正文。
- Compose 用 `FontFamily(Font(file))` 或平台 Typeface；缺失文件回退默认。
- 旧 `oc.appFonts`/`oc.chatFont` 迁移；字体文件保留。
- 360dp、en/zh 截图。

#### 3.3 Lucent / Claude 主题

- 把旧 `theme_lucent.dart`、`theme_claude.dart` 的色板/字体/形状转成 Native design tokens，不复制 Flutter `ThemeData`。
- 主题与 Appearance 分离；切换主题暂停颜色包/字体/背景；切回恢复。
- 亮/暗、字号、动效、触感独立。
- 360dp en/zh 截图；与 Native 现有 Solid/Glass 风格不冲突。

#### 3.4 MT SAF 私有存储

- 实现 `DocumentsProvider`，根为 app 私有目录；`FLAG_SUPPORTS_IS_CHILD`；tree URI 严格 canonical 校验；拒绝兄弟前缀、`..`、symlink。
- 首次打开警告包含服务器 key、API key、登录 token。
- 只读/读写按需；不改包名/权限。
- 测试：roots/documents/children、tree URI、越界、重命名/删除。

#### 3.5 日志镜像

- 私有日志始终写；授予 All files access 后追加公共目录，一天一文件，7 天/8 MB 上限；尽力而为，不影响私有日志。
- 诊断页显示路径、授权入口。

验收：设备/模拟器测试；安全测试；截图；无密钥泄漏。

---

### Phase 4 — 三消息通道

这是最大的一块。按旧 `lib/channels/*` 的架构在 Native 重建：

```text
ChannelProvider (Telegram / QQ official / OneBot 11)
  → ChannelEngine
    ├─ ChannelPolicy (allowlist)
    ├─ ChannelInbox (dedupe)
    ├─ conversation key
    ├─ ChannelTask (new/supplement/queue)
    ├─ ChannelAgentPort (the app's prompt path)
    └─ ChannelOutbox (durable retry)
  → provider.send back to the same conversation
```

要求：

1. **Telegram**：long polling；启动时删除旧 webhook、发布命令菜单；token 冲突提示；`/status`、`/stop`、`/new`、`/model`；只接受 allowlist 私聊。
2. **QQ 官方**：WebSocket、heartbeat、seq/resume；被动回复 5 分钟/5 条窗口，第 5 条留给最终答案；私聊/群/频道；权限未授予明确提示。
3. **OneBot 11**：正向/反向 WS；token 只在 Authorization header，不进 URL；`self_id` 不匹配断开；segment 校验 status/retcode；群列表选择；LLBot/NapCat/SnowLuma 端口提示。
4. **统一策略**：allowlist、一 chat 一会话、去重、任务账本、投递账本（planned/sending/delivered/deferred/failed/unknown）、不重复发送、unknown 不重试。
5. **Manager agent**：可选、默认关；模型从 Providers 选；工具 `submit_task`、`send_message`、`get_task_status`、`get_task_result`、`cancel_task`、`list_tasks`、`stay_silent`；不接受 recipient；不能审批权限；失败回退普通 relay。
6. **安全**：token 存 secure storage；删除 profile 删除配置；不出现在日志/通知/测试输出。
7. **UI**：Settings → Conversations → Message channels；每个通道独立页；状态、测试、移除、能力表。
8. **测试**：mock Telegram/QQ/OneBot；allowlist、去重、断线重连、反向 WS token、5 条窗口、投递账本、manager 工具、fallback；中英 UI。

验收：三通道 mock 全链路；无重复发送；token 安全；任务/投递状态可区分；UI 完整。

---

### Phase 5 — 记忆、用量、过程卡、精确压缩

#### 5.1 长期记忆

- 全局/项目 scope；项目按 server id + address + project id 隔离。
- secure storage 存正文；prefs 只存 present 标记。
- 每条最多 1024 UTF-8 字节；一次最多 8 条；最多 100 条；编码后最多 7168 字节。
- `oc-ui` MCP `memory_write` 只提交候选；UI 预览、编辑、勾选、保存。
- 发送时同步到独立指令键 `mobile.long-term-memory`；失败不发送。
- 不后台提取、不自动保存；删除/停用后不再发送。
- 损坏/失败不当空库；不替换快照。
- 不支持 MCP 的 agent 明确提示。

#### 5.2 本地用量仪表盘

- heatmap、7/30/90/全部、token 卡片、模型排行、请求时间线。
- 输入含 cached input 一次；reasoning 计入 output；缺失显示未知；不发明请求来源/消息数。
- 有界聚合读取，最多 2 个并发；缓存与 stale guard。
- 复用 Native usage/limits/cost 数据源；不要复制 Dart 聚合器。

#### 5.3 过程卡、回复统计、任务时间线

- 正文与过程分离；连续思考/工具放一个可折叠卡；运行中展开；手动折叠/展开保留。
- 每条回复：耗时、步骤、生成速度、上下文、缓存命中率；只用服务端时间戳；缺失未知。
- 任务树/Gantt：用户任务、消息轮次、子 agent、模型步骤分开；未关联保持 pending。
- 用 Native transcript/kit；不要复制 Flutter 自绘。

#### 5.4 精确压缩

- 先调查 Native 的 OpenCode 2.5.1 是否支持 exact turns/undo。
- 支持：实现“先复制/验证，再压缩；长按撤销；回滚两段确认”。
- 不支持：**淘汰**，在迁移报告/发布说明写清；不要移植 2.1.1 补丁。
- 保留标准压缩的确认流程。

验收：记忆上限/并发/损坏；dashboard 数字与服务器一致；过程卡不猜时间；压缩决策有记录。

---

### Phase 6 — 发布 hardening

1. 删除/停用：Termux、A2A、ACP 独立客户端、桌面路径、x86_64/universal release、旧备份 v1、内部/派生键。
2. 只发 arm64；`minSdk 26`；`targetSdk 36`；`compileSdk 37.1`。
3. en/zh 文案完整；Native 其他语言可保留但不作为发布门槛。
4. 第三方声明：
   - 并入本地 `LICENSES/GPL-2.0.txt`、`LGPL-3.0.txt`。
   - 加 PRoot/talloc/libandroid-shmem 声明、版本、源码链接。
   - 把 Flutter 包表替换成 Native 依赖表（Kotlin/Compose/Ktor/Room/Firebase 若保留/CameraX/zxing/Termux/sherpa/backdrop 等）。
   - About 页可打开。
5. 隐私：默认无 Firebase 配置；若保留遥测，必须 opt-in，隐私页列全字段/接收方。
6. 跑完整 candidate lane；detekt/quality/lint/compileAllTests；真机 smoke。
7. 发布：
   - tag `v5.0.0+2000000`（或实际版本）。
   - 签名旧证书；identity gate；SHA256SUMS；mapping。
   - Release notes + CHANGELOG。
   - 先 draft，再按 owner/CI 规则 publish。**不要在上游 release workflow 未改造前自动 publish。**
8. 分支切换（最终 gate 后）：
   - 确保 `native/reboot` 全绿。
   - 创建/确认 `flutter-final` tag。
   - 用 GitHub API 把默认分支切到 `native/reboot`，把旧 `main` 改名 `flutter-final`，把 `native/reboot` 改名 `main`。
   - 如果分支保护/权限阻止，停止并报告，不要 force push。
9. 归档旧仓库/旧分支前，确认 Release、tag、issue 保留。

---

### Phase 7 — 最终验收

- 干净安装 Native 5.0.0。
- 从 4.1.2 覆盖安装：服务器/密码/Ubuntu/会话/草稿/定时/组件/通道/记忆/字体全部保留。
- 每个 Phase 的功能逐项 smoke。
- 回滚：旧 APK 可安装/读取旧数据；S0 备份可用。
- 7 天 soak（至少 48 小时）：聊天/流式/审批/小组件/定时/重启/升级。
- 生成最终报告（§11）。

---

## 6. 功能迁移矩阵（执行优先级）

### A. Native 已有，不要重复开发

- OC2/Codex/Paseo 连接、profiles、TLS/证书信任、QR、Tailscale、内置服务器。
- 内置 Linux/proot/OpenCode 2.5.1、setup/recovery、agents 安装/登录、Claude/Codex/Gemini/Antigravity。
- 聊天/流式/工具/审批/diff/steering/草稿/搜索/全屏会话/模型选择。
- 终端/预览/文件/Git/Review/项目。
- 小组件/磁贴/通知/定时/后台/live。
- 语音/相机/媒体。
- AI Team/BYO host/FactsBook。
- Providers/Integrations/MCP/搜索 provider/本地模型/订阅登录基础。
- Usage/limits/cost 基础。
- 外观/设计系统/多语言基础。
- 更新/诊断/隐私/崩溃。
- Flutter 迁移框架（你只扩展，不重写）。

### B. 必须移植

- B1 本地数据迁移扩展（29 家族 + secure + 文件）。
- B2 Provider 高级能力（命名 key、余额、TLS pin、prompt_cache_key、context、TokenRouter、headers）。
- B3 Claude OpenAI→Anthropic 转换。
- B4 整机备份/恢复 v2。
- B5 三通道 + manager。
- B6 Shizuku。
- B7 长期记忆。
- B8 应用/聊天字体。
- B9 用量 dashboard。
- B10 过程卡/统计/Gantt。
- B11 SAF/日志镜像（可后置，但不要删数据）。
- B12 精确压缩（先调查；不支持则淘汰）。

### C. 按 Native 重设计

- 设置页/通道页/Provider 页/备份页/字体页/记忆页/Shizuku 页。
- Lucent/Claude 主题 → design tokens。
- 通知/小组件/磁贴/定时文案与行为。
- 备份格式/冲突模型（可兼容 v2 导入）。
- Provider key 存储（secret store + ProfileScope）。
- 用量数据采集/聚合。
- 聊天卡/统计表现层。

### D. 淘汰

- Flutter UI/状态/Dart API/xterm/桌面代码。
- Shorebird/桌面目标/x86_64/universal。
- Termux。
- A2A；ACP 独立客户端。
- 精确压缩 2.1.1 预览（若 Native 不支持）。
- 旧备份 v1。
- 内部/派生键（providerRuntimeRefresh/requestLog/taskTrace/secure.probe）。
- 旧 FGS/RECON/MEM/SEL/proot 补丁（Native 已有）。
- Flutter 测试/QA/截图工具。

### E. 先调查

- 起点 3.0.8 vs c9ef9ec1。
- 同包 vs 新包（默认同包）。
- Native OwnProvider 转换器差距。
- Native chat/usage 与本地 dashboard/process cards 的精确差距。
- 4.1.x rootfs/DB/opencode.json/agent homes 迁移。
- Firebase/遥测。
- 语言范围。
- 旧 release key 接入 identity gate。
- CI 成本。
- 第三方声明范围。
- 备份 v2 作为导入格式。
- 通道放 app 进程还是独立 service。

---

## 7. 数据迁移规格

### 7.1 原则

- **同包 + 同签名**：Android 保留 UID、private data、Keystore、rootfs。
- Native 的 migration 直接读 `FlutterSharedPreferences.xml`；未知 prefs 键不会被主动删除。
- Native M2 会把未知 secret 当 `Other` 复制；但你必须为本地 secure key 显式登记，避免“复制了但功能不读”。
- 不重建旧 schema；只做 reader/映射。
- 数据迁移先于功能迁移；功能未移植时数据也要保留。

### 7.2 29 个本地 pref 家族的处理

| 家族 | 处理 |
|---|---|
| `oc.appFonts` | READ → Native font store；字体文件保留 |
| `oc.chatFont` | READ → Native chat typography；旧值迁移 |
| `oc.applicationTheme` | READ → Native theme；未知值回退 |
| `oc.channels.*` | DEFERRED → Phase 4 READ；先保留 |
| `oc.telegramBot.*` | DEFERRED → Phase 4 READ；token 在 secure |
| `oc.longTermMemory.*` | DEFERRED → Phase 5 READ；正文在 secure |
| `oc.providerKeys.v1.*` | READ/DEFERRED → Provider key 迁移 |
| `oc.hiddenProviderTemplates.v1` | READ → provider 可见性 |
| `oc.claudeGateway.v1.*` | READ → Claude gateway 配置 |
| `oc.providerRuntimeRefresh.*` | DROPPED/内部 |
| `oc.compactionBackups.v1.*` | DEFERRED → Phase 5 决策 |
| `oc.appLaunchStatistics.v1` | READ → usage |
| `oc.requestLog.v1` | DROPPED/内部 |
| `oc.taskTrace.*` | DROPPED/内部 |
| `oc.launchSession.v1` | READ → launch state |

对每个家族在 `flutter-migration-readers` ledger 写：`name`、`shape`、`status`、`nativeReader`、`fallback`。`FlutterKeyRegistryTest` 必须通过。

### 7.3 文件与数据库

- `files/linux/ubuntu`：保留，不重建。
- `files/projects`：保留；旧 `linux/ubuntu/root/projects` 搬到 `files/projects`。
- `/root/.oc-opencode2/config/opencode/opencode.json`：保留；Native 继续读。
- `/root/.oc-opencode2/data/opencode/opencode.db`：保留；OpenCode 2.5.1 做前向迁移；先备份。
- `~/.claude`、`~/.codex`、`~/.local`：保留；登录状态重新验证。
- 字体文件、日志、备份归档、通道附件：保留。
- Shizuku journal：保留，Phase 3 读。

### 7.4 迁移测试

必须覆盖：

- 4.1.2 普通数据。
- 500+ 会话、大工具输出、171 模型 provider、>64KB 配置。
- 坏 `oc.profiles` 行、坏草稿、坏 prefs。
- 本地通道/记忆/字体/主题配置。
- 安装过 CI 高 versionCode APK 的设备。
- 中文/自定义字体。
- 回滚。

通过标准：计数一致；功能能读；无静默丢失；无密钥泄漏；旧 APK 可回滚。

---

## 8. 构建与 CI

### 8.1 命令

```bash
cd native
./gradlew -p build-logic test
./gradlew :quality:test
./gradlew compileAllTests
./gradlew :feature:chat:desktopTest
./gradlew :android:linux:test
./gradlew :androidApp:assemblePreviewBenchmark
./gradlew :androidApp:assembleSwitchRelease
./gradlew :androidApp:lintSwitchRelease
native/tool/qa/detekt.sh <module>... --new-against <ref>
```

### 8.2 流水线

| 层 | 必须通过 |
|---|---|
| PR fast | 改动模块编译/desktopTest、`:quality:scan`、detekt diff、preview APK |
| main full | 全模块 desktop tests 分片、android unit、`:quality:test`、goldens、compileAllTests |
| candidate | 全测试 + 图片 + quality/secTest + release self-tests + detekt all |
| release | 版本 preflight、签名、R8、identity gate、SHA256SUMS、arm64 APK、Release |

### 8.3 发布门禁

- `applicationId = com.azx8788.opencode.mini`
- `versionCode ≥ 2000000`，且高于所有已安装 CI APK
- `versionName = 5.0.0`
- signer = 旧 release cert
- `minSdk 26`，arm64 only
- `apksigner verify --print-certs`
- `identity_gate.sh`
- 同包覆盖 4.1.2
- SHA256SUMS、mapping、release notes、CHANGELOG
- 7 天 soak

### 8.4 缓存

- Gradle User Home、wrapper dist、sherpa AAR、Termux AAR。
- vendor `SHA256SUMS` 校验失败即失败。
- action 固定 commit SHA。
- 不跑 `./gradlew build`。

---

## 9. 测试策略

1. **单元/契约**：每个移植功能先写失败测试，再实现。
2. **迁移测试**：同包升级、计数、回读、回滚。
3. **设备矩阵**：API 26 / 31-32 / 34 / 36；en/zh；至少一台真机。
4. **安全测试**：密钥不进日志/argv/URL；TLS pin；DocumentsProvider 越界；通道 token；Shizuku 权限。
5. **UI**：360dp、text 1.0/1.3、en/zh；kit-only；截图证据。
6. **性能**：长会话 500+、大工具输出、启动、内存；不回归 Native 现有指标。
7. **发布**：candidate lane、lint、detekt、identity、install-over、soak。

---

## 10. Definition of Done

只有以下全部满足才算完成：

- [ ] `native/reboot` 全绿；main full/candidate 通过。
- [ ] APK 同包覆盖 4.1.2，数据完整，可回滚。
- [ ] Native 已有功能未重复实现；本地差异功能全部移植或明确淘汰。
- [ ] 三通道、Shizuku、记忆、备份、字体、主题、用量、过程卡/统计有测试与设备证据。
- [ ] 许可证/第三方声明完整。
- [ ] 无密钥泄漏；无明文 token 进入仓库/日志。
- [ ] en/zh 文案完整；360dp 不截断。
- [ ] arm64 release 签名正确；identity gate 通过。
- [ ] 正式 Release 发布（或按 owner 规则 draft + publish）。
- [ ] 旧线 tag/归档完成；旧 Release/tag 未删除。
- [ ] 最终报告（§11）已提交。

---

## 11. 汇报格式

每个 Phase 结束，在 `docs/handoff/REPORT.md` 追加：

```markdown
## Phase N — <name> — <date>
- 分支/commit:
- CI run:
- 测试: <命令> / <通过数> / <失败数> / <skip>
- 设备: <型号/API/语言>
- 变更: <主要文件/模块>
- 数据迁移: <计数/差异>
- 风险/未决:
- 证据: <截图/日志/artifact>
```

最终报告必须包含：

1. 实际起点/上游 SHA/版本。
2. 所有 Phase 的 commit、CI、测试、设备证据。
3. 数据迁移前后计数。
4. 未完成/淘汰项及原因。
5. 许可证/隐私状态。
6. Release 链接、APK SHA256、signer。
7. 回滚步骤。

不要写“应该”“大概”“应该可以”。写实际命令、实际输出、实际链接。

---

## 12. 停止条件（只有这些可以停）

1. `secrets.env` 不存在，或 token 验证失败/无 push 权限。
2. 上游 commit/tag 被删除，无法取得基线。
3. Android SDK/JDK 无法安装，或 CI 无法运行（必须先尝试 GitHub-hosted）。
4. 同包覆盖安装导致签名冲突，且无法用旧 key 解决。
5. 数据迁移出现不可恢复丢失风险。
6. 旧仓库分支保护/权限阻止最终分支切换。
7. 发现 token 泄漏到公开位置。
8. 需要 owner 做产品决策且无法用本文件默认值解决（例如是否保留 Termux/A2A/精确压缩）。

停下来时报告：卡在哪、证据、已尝试的方案、需要 owner 做什么。不要静默跳过。

---

## 13. 前 60 分钟检查清单

- [ ] `source secrets.env`；`gh api user` 输出 `Azx8788`。
- [ ] `git config` 姓名/邮箱。
- [ ] 安装 JDK 17/21、Android SDK 37.1、build-tools 37.0.0。
- [ ] clone 上游到 `/root/projects/opencode-plus-native`，checkout `c9ef9ec1`，建 `native/reboot`。
- [ ] 加 `origin`，推送空分支/基线提交。
- [ ] 跑 `./gradlew -p build-logic test` 和 `:quality:test`。
- [ ] 跑 `assemblePreviewBenchmark`；失败先修工具链，不改业务代码。
- [ ] 记录基线到 `docs/handoff/BASELINE.md`。
- [ ] 读 `native/AGENTS.md`、`native/settings.gradle.kts`、`native/androidApp/build.gradle.kts`、`native-ci.yml`、`native-release.yml`。
- [ ] 读旧项目 `README.md`、`CHANGELOG.md`、`docs/BACKUP.md`、`docs/CHANNELS.md`、`MEMORY.md`、`docs/CLAUDE_GATEWAY.md`、`docs/SHIZUKU_HANDOFF_2026-11-21.md`。
- [ ] 开始 Phase 0。

---

## 14. 已知坑

1. **versionCode**：旧正式 APK 是 `100000 + run_number`，不是 68；Native 10211 会装不上。必须从 2,000,000 起。
2. **包名**：Native 迁移硬编码 `FLUTTER_PACKAGE = io.github.eslamasabry.opencode_mobile`；不改就永远不会迁移你的数据。改 applicationId，不要改 Kotlin package。
3. **签名**：不同 key 不能覆盖安装；必须用旧 release keystore。不要生成新 key 覆盖。
4. **端口**：旧内置服务器 4097，Native 默认 4098；Native 已有 `PhoneProfileAddress` 处理旧 4097，升级测试要覆盖。
5. **rootfs**：`files/linux/ubuntu` 必须保留；项目和 DB 会移动/升级，先备份。
6. **OpenCode 版本**：旧 2.1.1，Native agent-pins 2.5.1；DB 前向迁移要验证；精确压缩预览可能不兼容。
7. **Firebase**：上游 release 强制 secret；你不配置时要把 workflow 改成可选，否则 release 卡住。
8. **自托管 runner**：上游 native-ci 会选 `oc-native`；你没有，强制 GitHub-hosted，否则 job 永远排队。
9. **base 分支**：上游 fast lane 默认 `native/screens-merge41`；改 `main`/`native/reboot`。
10. **release 分支**：上游检查 `origin/master`；你的仓库是 `main`，要改。
11. **Gradle distribution**：指向上游 Release，可能被删；镜像到本仓库。
12. **许可证**：上游 notices 是 Flutter 包表，且漏 proot/talloc/shmem；必须补。
13. **Flutter 迁移 ledger**：有 `oc.` catch-all `NOT_STORED` 行，不要让测试被它骗过；逐家族检查。
14. **M2 secrets**：未知 secret 会按 `Other` 复制，但不会列出来；你要显式登记本地 token。
15. **通道**：不要复用 Telegram 旧 facade；用统一 engine；否则三通道行为会分叉。
16. **Shizuku**：不要用 ADB/root fallback；不要缓存假授权；未确认不能重试。
17. **备份**：明文凭据必须在 UI/README 里说清；临时目录必须清理；zip 路径穿越必须拒绝。
18. **UI**：不要从 Flutter 复制布局；Native kit-only；360dp 不截断。
19. **测试**：不要删除测试通过；先红后绿；命名 `B-AREA-NNN`。
20. **提交**：不要提交 `secrets.env`、`.jks`、`local.properties`、`google-services.json`、构建产物。

---

## 15. 本文件之外的参考

旧项目的详细背景在 `/root/projects/opencode`（只读）：

- `README.md`
- `CHANGELOG.md`
- `UPSTREAM.md`
- `docs/PROJECT_OVERVIEW.md`
- `docs/BACKUP.md`
- `docs/CHANNELS.md`、`docs/QQ_CHANNELS.md`、`docs/CHANNELS_MANAGER.md`
- `MEMORY.md`
- `docs/CLAUDE_GATEWAY.md`
- `docs/SHIZUKU_HANDOFF_2026-11-21.md`
- `LOCAL_USAGE_DASHBOARD.md`
- `TASK_TIMELINE.md`
- `CONVERSATION_PROCESS_CARDS.md`
- `docs/research/upstream-mobile-next-3.0.9-audit-2026-12-23.md`

上游参考：

- `native/AGENTS.md`
- `native/settings.gradle.kts`
- `native/gradle/libs.versions.toml`
- `native/androidApp/build.gradle.kts`
- `.github/workflows/native-ci.yml`
- `.github/workflows/native-release.yml`
- `docs/native/migration/README.md`
- `docs/native/migration/store-ledger.json`

---

**最后一句：不要问“要不要继续”。按 Phase 0 → 7 连续做；只有 §12 的停止条件可以让你停。每次提交前跑测试，每次发布前跑 candidate，每次声称完成都给出链接和证据。**
