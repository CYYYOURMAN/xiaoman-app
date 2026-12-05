# 「能交付」三关（2026-12-04 用户拍板）

> 背景：自用合格，但交付差三关 —— 保活 / targetSdk 合规 / 可观测。
> 原则：一关一关做；每关真机验证 + 独立 agent 复核；不过关不进下一关。

## A. OEM 保活（第一优先，体验杀手）

**问题**：努比亚 MyOS 上「划掉最近任务」≈ force-stop，本地引擎 node 被杀且不自愈 → 用户看到「她不理人」。

**能做（不越权、不 hack）**：
1. **保活引导页**（设置 → 更多 → 保活）：一页说清 4 件事 + 每件事一个按钮直接跳系统页：
   - 电池优化白名单（`ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`）
   - 自启动/后台活动（本机 MyOS 有独立系统页，用 `Intent` 探测；找不到就教用户手动找）
   - 最近任务加锁（`ActivityManager.getRunningTasks` 不可用，改为图示教用户长按卡片上锁）
   - 通知权限已开（已有）
2. **被 kill 检测**：`EngineService` 记录 `lastHeartbeat`；App 下次进前台时若发现「进程重启过且引擎未在跑」→ 顶部一条人话提示「我刚被系统清理了，已自动重启引擎」+ 一键跳保活页。
3. **引擎自愈增强**：`WorkManager` 周期任务（15min 最小间隔）检查引擎端口；掉线且 App 在前台/最近使用 → 自动重启。**注意 Doze**：WorkManager 在 Doze 下延迟，不能承诺实时。
4. **不做的**：伪造前台服务、双进程互拉、JobScheduler 轮询骚扰——过不了商店审核也伤电。

**验收**：真机划掉任务 → 重开 App，提示出现且引擎自动恢复；系统设置里 4 项状态可读。

## B. targetSdk（⚠️ 修正：不是技术债，是硬约束）

**原判断（错）**：targetSdk 28 是「时间炸弹」，计划 28→33→34→35。
**实际**：`app/build.gradle.kts:25` 明确写着——Android 10+（API 29+）**禁止 execve App 私有目录里的文件**，而我们的 node/bash/DSH 引擎全部解包在 `/data/data/com.xiaoman.app/files/`。**升 targetSdk ≥29 → 引擎直接起不来**。这不是懒，是 Termux 系应用的通用约束。

**三条路（需产品拍板，不能擅自选）**：

| 方案 | 做法 | 代价 | 结果 |
|---|---|---|---|
| **B1（推荐，自用/GitHub 分发）** | 保持 targetSdk 28 | 无 | APK 可直装（Android 16 实测可用）；**上不了 Google Play**；未来系统收紧需再评估 |
| **B2（要上架才做）** | 把 node/bash 等可执行文件改打到 `jniLibs/lib*.so` + `extractNativeLibs=true`，exec 从 `nativeLibraryDir`（Termux 官方绕法） | 1-2 天 + 高风险（ABI/符号/启动链所有可执行文件/486MB 资产路径） | 可升 targetSdk 35、可上架 |
| **B3（折中）** | 保持 28，把「上架」从目标移除，交付方式定为「GitHub Release APK 直装 + 安装/更新引导」 | 无 | 交付闭环，但永远 sideload |

**待办**：等用户拍板 B1/B2/B3 后再动手；**在此之前不动 targetSdk**。

### 实测证据（2026-12-04，lead）
实验：临时 `targetSdk=29` 构建装机 → App 进程存活但 **3082 端口 60 秒全程未监听**；engine.log 原文：
```
node --version 异常：Cannot run program "/data/user/0/com.xiaoman.app/files/usr/bin/node" (in directory ".../files/usr"): error=13, Permission denied
FAILED: node --version 失败
```
恢复 `targetSdk=28` 后同路径正常 `node --version -> v26.14.0` 且端口监听。证据：`docs/reports/2026-12-04-targetsdk-experiment/`（README + experiment.log + after-restore.png）。

## C. 崩溃上报（可观测）

**问题**：崩溃只写本地 `files/logs/crash.log`，用户说「坏了」时拿不到现场。

**方案（最小实现，不引第三方 SDK）**：
1. **服务端**：`xiaoman-sync`（8319）加 `POST /crash`：收 JSON（app 版本 / 机型 / android / 崩溃堆栈 / engine.log 尾部 50 行 / 时间），脱敏后落 `crashes/<date>.jsonl`，保留 30 天；`GET /crash/list` 给管理用。**鉴权**：现有 sync token。
2. **App 端**：启动时检查 crash.log 是否有「上次运行后新增」→ 有则**静默上报一次**（失败重试 3 次后放弃，不骚扰）；设置 → 关于 → 「发送诊断」手动上报（附用户同意）。
3. **脱敏**：不传聊天内容、不传 token/密钥、不传路径中的用户名；`engine.log` 只取错误行 + 最后 50 行。
4. **验收**：故意触发一次 catch 崩溃（debug 开关）→ 服务端 `crashes/` 出现记录且无敏感字段。

## 顺序与依赖
1. A 保活（改 App + 真机验证；最影响体验）
2. C 崩溃上报（改 App + sync 服务；先有可观测，B 阶段出问题能查）
3. B targetSdk（风险最高，放最后；分 3 阶段，每阶段可回滚）

## 进度
- [x] A1 保活引导页（代码完成 741353c，待真机验）
- [x] A2 被 kill 检测 + 提示（代码完成，待真机验）
- [x] A3 WorkManager 周期自愈（代码完成，待真机验；注意 B 关 targetSdk 34 后需改）
- [x] C1 sync /crash 端点（v1.1.0 已上线生产 8319，脱敏验证通过）
- [x] C2 App 静默/手动上报（6d5c770，代码完成，待装机端到端验）
- [ ] B1 targetSdk 33
- [ ] B2 targetSdk 34
- [ ] B3 targetSdk 35

---

## 2026-12-04 验证记录（lead 真机）

### A 保活（PASS）
- **A1 保活页**：设置→更多→保活，4 项状态正确渲染：「电池优化白名单 已允许」「自启动/后台活动 需手动允许」「最近任务加锁 需手动」「通知权限 已允许」；截图 `docs/reports/2026-12-04-gates-ac-evidence/a1-keepalive.png`。
- **A2 被 kill 提示**：注入「心跳旧 5 分钟」→ force-stop → 重开，聊天页顶部出现「我刚被系统清理了一下，已经自己起来了」+「去保活」；截图 `a2-kill-notice.png`。
- **A3 引擎自愈**：只 kill 引擎 node（App 活着）→ 端口 CLOSED → `cmd jobscheduler run -f ... 1` 触发 WorkManager → **6 秒内端口恢复 OPEN**。
- ⚠️ **实测硬限制（重要）**：`am force-stop`（划掉最近任务等价）**会取消 WorkManager/JobScheduler 任务** → 自愈对「划掉任务」场景**无效**；该场景只能靠 A1（用户加白名单）+ A2（提示用户重开）缓解。已写进本节，代码注释也需同步。

### C 崩溃上报（PASS）
- **C1 服务端**：v1.1.0 已上线生产 8319（MainPID 1699551，health ok）；`POST /crash` 200、`GET /crash/list` 200；脏行丢弃 `droppedLines=1`，落盘 `data/crashes/2026-12-04.jsonl`。
- **C2 App 端端到端**：注入假崩溃条目 → 设 sync.url/token → 重启 App 静默上报 → 服务器记录 **1→2 条**；落盘 `crashText` 中 `token=SHOULD_BE_DROPPED` 行被丢弃、路径脱敏为 `/home/<user>/x.kt`；`appVersion=0.0.6 / model=NX721J / android=16 / engineTail 已带`。

### 独立验收 P1 修复（部分 PASS）
- **P1-1 插件已启用行中文名**：PASS —— 已启用区显示「人格预设/压缩命令/目标命令/基础压缩/工具结果裁剪…」+ 灰字描述 + `dsh-*` 小包名。
- **P1-3 引擎来源三项**：PASS —— 页面显示「本地（手机）/服务器/自动（本地优先）」三行及描述。
- **P1-2 滑动删除**：**PASS** —— 左滑越 40% 松手即删（行消失）+ 出现「已删除会话 / 撤销」snackbar；3 秒内点「撤销」→ 行数 3→3 恢复成功。收起动画未逐帧验证（代码 fadeOut180+spring）。
