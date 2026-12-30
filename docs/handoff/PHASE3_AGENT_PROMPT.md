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

## 分支合并与单一主分支（Owner 明确要求，优先执行）
- 当前仓库默认分支 native/reboot，远端 main 尚不存在；phase3/android-integration（含 Phase 3 代码提交 2e0a464 与本交接文档）尚未合并进主分支。
- 按依赖顺序把 phase3/android-integration 及尚存的其它工作分支合并到统一主分支，保留全部已完成工作，不 force push。若 Owner 已指定主分支名则合并到该分支；否则在 native/reboot 基础上明确建立/切换主分支，并把后续全部 Phase 4–7 与修复统一提交在主分支上，不再长期并行分叉。临时隔离验证可用 worktree，但不改写已有历史。
- 同步更新相关文档以反映新工作流：docs/handoff/REPORT.md（§0、Phase 3 小节与状态）、根目录 HANDOFF.md、docs/handoff/PHASE2_HANDOFF.md、docs/handoff/BASELINE.md、docs/handoff/PHASE3_HANDOFF.md。写清主分支名称、合并来源、验证结论与停止条件。不要修改旧仓库或其它 tag/Release。

## Phase 3 当前真实状态（不要重复已完成的工作）
- 已提交代码：2e0a464，108 文件，覆盖 3.1 Shizuku、3.2 字体、3.3 Lucent/Claude 主题、3.4 SAF 私有存储、3.5 日志镜像；store-ledger.json 10 行翻 READ；MODULE_OWNERS 已登记 4 个新模块；strings_phase3.xml 中英各 80 键。
- 在远程 dal 上实测通过：:android:storage 5、:android:diagnostics 8（含 5 条新回归测试，已修重复回放/权限撤销/符号链接/跨天回放）、:android:fonts 4、:android:shizuku 59、:engine:settings 155、:ui:design 217、:feature:settings 416 passed / 38 skipped（24 条缺 golden 参考 + 14 条 @Ignore）/ 0 failed、:tools:strings:test 90、:quality:scan 133、:ui:kit:compileAndroidMain SUCCESS。
- 尚未取得结论（dal 在两次执行中因宿主机重启中断）：完整 :quality:test 与 :androidApp:compileSwitchDebugKotlin :androidApp:compilePreviewDebugKotlin。先查 dal:/tmp/p3v-*.log 与 ps -C java，再按 /tmp/opencode/p3queue.py 或 AGENTS 里的命令拆分阶段续跑；Dal SSH 频繁在 banner 前断连，必须重试循环，连接细节见 docs/handoff/PHASE3_HANDOFF.md §3。
- 尚未做：360dp en/zh 截图与真机 smoke；未 dispatch GitHub Actions CI；未发布正式版。

## 你的执行顺序
1. 核对 git 状态、分支与 dal 上 p3v-* 日志；若队列仍在运行则等待结果，若容器重启则按哈希校验后续跑 :quality:test 与两个 flavor 的 compileDebugKotlin。失败先修，不跳过门禁。
2. 本地全绿后合并分支到统一主分支并推送（不 force push）；更新上述交接文档；显式 dispatch native-ci.yml 的 fast lane 做真实 CI 验证，读取报告结论而非只看任务颜色，回填实际链接与通过/失败/skip 数到 docs/handoff/REPORT.md。
3. CI 绿后按 docs/handoff/AGENT_BRIEF.md §437 起顺序推进 Phase 4（三消息通道）→ Phase 5（记忆/用量/过程卡/精确压缩）→ Phase 6（发布 hardening）→ Phase 7（最终验收）。每个 Phase 一次只做一个完整产品切片（引擎→UI→持久化/删除→中英 strings→测试→CI），按 REPORT.md 的 §11 格式追加真实结果；遇到 Owner 决策项（发布、签名、默认分支切换、上游 workflow 改动、设备资源）时停止并汇报，不擅自发布或改旧仓库。
4. 每完成一个可交付切片就提交并推送到主分支（带 [skip ci] 与 Change-Class: feature），保持交接文档与 REPORT.md 同步。

## 汇报要求
只写实际执行的命令、实际输出与实际链接；不要用“应该”“大概”“已经通过”描述未跑的测试或未拿到的 CI。未通过或未完成时如实写进行中/未执行。
```
