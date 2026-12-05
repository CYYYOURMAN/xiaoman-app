# 小满 App 鲁棒性测试清单（P0-3）

- 角色：`subagent:xiaoman-robust`（只写测试脚本与清单，不碰 `app/src/`、`assets/`）
- 工程：`/srv/aicode/repos/xiaoman-app`｜真机：nubia NX721J / Android 16 / KernelSU root
- 入口脚本：`scripts/tests/robust.sh`（`--list` / `--case` / `--all` / `--repair`，见 `scripts/tests/README.md`）
- 用例与实测结果：`docs/reports/2026-12-03-xiaoman-robust.md`

一句话：**9 类故障每条都写清「故障怎么造 / 预期降级 / 恢复判据 / 影响面」，并落成 38 个可单跑的 adb 用例；
能真跑的已跑出 PASS/FAIL（见报告），需引擎/打包能力的标「待引擎集成」并给出补跑方法。**

> **本轮实测状态（2026-12-03T16:38Z 全量跑，16:51Z 按 lead 指令暂停）**：38 个用例中已执行 28 个（27 PASS、1 FAIL「RESTART-03 旋转」），
> UI-01 起 10 个未执行（4 个可跑 + 6 个待引擎/受限）；设备已还原。逐用例结果与证据见
> `docs/reports/2026-12-03-xiaoman-robust.md`。清单本身是「可持续跑的契约」，不随某轮暂停失效——重跑 `--all` 即可补齐。

---

## 1. 范围与硬约束

### 1.1 范围

| 覆盖对象 | 说明 |
|---|---|
| App 四页（登录/对话/设置/日记） | 进程存活、UI 可操作、人话提示、无崩溃/ANR |
| 内置引擎（Termux + Node + DSH，127.0.0.1:3082，前台服务保活） | 启动/失败/自愈/不启动半截引擎/离线可用 |
| App 私有数据（`/data/data/com.xiaoman.app/**`） | 设置持久化、安装 marker、日志、安装树完整性 |
| 系统级异常（网络/显示/旋转/权限/内存回收/进程死亡） | 降级行为与恢复路径 |

### 1.2 硬约束（违反 = 交付无效）

1. **只动手机与 App 私有数据**：不启动/不重启/不 kill 任何服务器进程（`/srv/aihub`、dsh-web、aihub、`systemctl` 一概不碰），不写 `/srv/aihub`。
2. **造故障不能破坏生产服务**：所有注入都落在手机侧；结束一律还原（飞行模式/显示尺寸/旋转/通知权限/夜间/临时挂载）。
3. **不写 `app/src/`、`assets/`**：引擎集成/资产由其他 agent 负责，本任务只写 `scripts/tests/`、本文件、`docs/reports/`。
4. **恢复判据必须可验证**：不以「没报错」当通过；每类故障都有「故障态断言 + 恢复态断言」两段。

### 1.3 允许 / 需 root / 禁止的注入手段

| 手段 | 分级 | 用在哪 |
|---|---|---|
| 飞行模式（`cmd connectivity airplane-mode enable/disable`） | 允许 | 断网类 |
| `am force-stop` / `kill -9 <app pid>` / `kill -9 <node pid>` / `am stopservice` | 允许（kill 需 root） | 杀进程类 |
| `am send-trim-memory` / `am kill-all` / `am kill` / 熄屏 | 允许 | 内存压力类 |
| `wm size` / `wm density` / `settings put system user_rotation` | 允许（用完 reset） | 小屏/旋转类 |
| `cmd appops set <pkg> POST_NOTIFICATION ignore/allow` | 允许（用完还原） | 权限类 |
| `chmod` 私有目录 / `truncate` 安装树文件 / 删 marker | 需 root + 破坏性 | 资产/磁盘类 |
| 私有目录挂 16MB `tmpfs` 模拟 ENOSPC | 需 root + 破坏性（结束必 umount） | 磁盘满类 |
| **真实打满 `/data`** | **禁止**（影响整机） | 用私有目录 tmpfs 等价覆盖 |
| **重启/停止服务器服务、改 APK 内 assets** | **禁止** | 前者越界；后者需重打包，标待补 |

---

## 2. 测试环境基线

| 项 | 值 |
|---|---|
| 设备 | nubia NX721J（`NX721J`），Android 16 / API 36，物理 1116x2480 @480dpi |
| root | KernelSU（`adb shell su -c id` → `uid=0(root)`） |
| adb | `/srv/aicode/android-sdk/platform-tools/adb`（USB，飞行模式不影响 adb） |
| 包名 / 版本 | `com.xiaoman.app`，versionName 0.0.1，targetSdk 28 |
| 引擎 | Termux bootstrap + Node v26.14.0 + DSH 0.2.2-rc.5，`127.0.0.1:3082`，前台服务 `EngineService` + PARTIAL_WAKE_LOCK |
| 私有目录 | `files/usr`（Termux 前缀）、`files/engine`（DSH 依赖树）、`files/home`、`files/logs/engine.log`、marker `files/.engine-install` |
| 关键静态约定 | 引擎失败态：`phase=Failed`、UI「引擎启动失败 · 设置里看详情」、设置页「启动失败：<原因>（点开看日志）」；只有端口监听才 Ready，不假装成功 |
| 引擎 error 文案（断言用） | 「node --version 失败，详见日志」/「启动异常：<message>」/「DSH 入口不存在：<path>」/「DSH 进程提前退出（exit=<code>）」/「引擎端口 3082 在 180s 内未就绪」/「引擎进程反复退出（已重启 2 次）」/「引擎端口 3082 无响应」 |
| 引擎自愈参数 | monitor 每 5s 探活；node 退出自动重启最多 2 次（每次间隔 3s）；正常冷启动 marker 命中约 6–9s 回 Ready |
| App 已知限制 | 导航/草稿不持久化（纯 `remember`，配置变更回登录页）；对话是 mock 数据；附件/拍照未接 |

---

## 3. 通用判据（所有用例共用）

| 判据 | 定义（脚本实现） |
|---|---|
| **PASS** | 故障态断言 + 恢复态断言都满足；无崩溃类退出；用例结束设备已还原 |
| **崩溃判定** | `dumpsys activity exit-info` 新记录 reason ∈ {CRASH(5), CRASH_NATIVE(6), ANR(7), INIT_FAILURE(8), LOW_MEMORY(4)} 即失败；SIGNALED(3) 仅在 kill 类用例允许；USER_REQUESTED/PACKAGE_UPDATED 属预期 |
| **引擎 Ready** | 端口 3082 监听 **且** 存在 node 子进程（不只看 UI 文案） |
| **不启动半截引擎（fail-closed）** | 引擎 Failed 时：3082 不监听、无 node 子进程、UI 有人话失败提示；不能「部分可用假装成功」 |
| **人话** | 错误文案 = 原因 + 下一步（如「还没写内容。下一步：打一句再点发送」「引擎启动失败 · 设置里看详情」），不许白屏/转圈/原始堆栈 |
| **恢复判据** | 故障解除后：引擎 ≤60–120s 回 Ready（按用例）、进程/FGS 在、App 四页可用、设置项不变 |
| **影响面** | 每个用例标注「只降引擎能力 / 只降 App 某页 / 无影响」 |

---

## 4. 九类故障清单

> 每条：**故障怎么造 → 预期降级行为 → 恢复判据 → 影响面**；ID 与 `scripts/tests/robust.sh --list` 一一对应。
> 状态：✅ 可跑 = 脚本 + 真机可执行；⏳ 待引擎集成/待实现 = 依赖尚未就绪或超出本任务边界，脚本里 SKIP 并说明。

### 4.1 断网（NET）

**故障怎么造**：`cmd connectivity airplane-mode enable`（无 root；开/关都验证 `settings get global airplane_mode_on` 0/1）；恢复用 disable。adb 走 USB，不受影响。

| ID | 用例 | 预期降级行为 | 恢复判据 | 影响面 | 状态 |
|---|---|---|---|---|---|
| NET-01 | 断网时本地引擎照跑 | 飞行模式下：3082 仍监听、node 子进程在、能发消息、UI 不白屏；**本地引擎不依赖外网**（只 127.0.0.1） | 关飞行模式后引擎仍在、airplane_mode_on=0 | 只影响云端能力（当前未接）；本地对话/日记无损 | ✅ |
| NET-02 | 断网冷启动（离线不白屏） | 飞行模式 force-stop 冷启动：登录/对话页可达、引擎仍能就绪、能发消息 | 联网后引擎仍 Ready | 启动链路不依赖外网 | ✅ |
| NET-03 | 断网时 AI Hub/云端能力提示「离线」 | 预期：云端能力不可用给人话「离线/连不上」，本地对话不白屏、不反复转圈 | 联网后恢复、无脏状态 | 云端能力 | ⏳ 当前引擎纯本地、云端未接入，无可断言对象 |

### 4.2 杀进程（KILL）

**故障怎么造**：`am force-stop`（正常杀）、`kill -9 <app pid>`（非正常杀，需 root）、`kill -9 <node pid>`（杀引擎子进程，需 root）、`am stopservice`（停前台服务）、首次解包中途 force-stop（需 root 清安装树）。

| ID | 用例 | 预期降级行为 | 恢复判据 | 影响面 | 状态 |
|---|---|---|---|---|---|
| KILL-01 | force-stop App | 进程与 3082 一起消失（node 是子进程）；冷启动回登录页；marker 命中**不重新解包** | ≤60s 引擎 Ready；解包计数不变 | 仅引擎短暂不可用；App 数据不丢 | ✅ |
| KILL-02 | kill -9 App 进程 | 系统 START_STICKY 会拉起服务（或手动冷启动）；引擎自愈；SIGNALED 属预期 | 进程回来 + ≤60s Ready | 同 KILL-01 | ✅（需 root） |
| KILL-03 | 杀引擎 node 子进程 | monitor 5s 探活发现退出 → 自动重启（最多 2 次，日志「引擎进程退出」「尝试重启引擎（第 N 次）」） | node pid 变化、3082 重新监听、重启计数 +1；App 进程不崩 | 引擎短暂中断，App 不崩 | ✅（需 root） |
| KILL-04 | 停前台服务 | 停止 EngineService：引擎进程/端口仍在（降级为无前台保活）；这是预期降级不是崩 | 冷启动后 FGS 通知恢复、引擎 Ready | 后台存活能力下降 | ✅ |
| KILL-05 | 首次解包中途强杀 | marker 未写入 → 下次启动**重解**（覆盖写幂等）；中途不会启动半截引擎（端口不监听） | 再启动 ≤120s 重解完成 + Ready + marker 写入 | 仅首次安装/重装 | ✅（需 root + 破坏性） |

### 4.3 资产损坏（ASSET）

**故障怎么造**：root 截断已安装的 `files/usr/bin/node`（已安装树损坏）；root 删 `files/.engine-install`（marker 丢失）；APK 内 assets 损坏需重打包（本任务边界外）。

| ID | 用例 | 预期降级行为 | 恢复判据 | 影响面 | 状态 |
|---|---|---|---|---|---|
| ASSET-01 | 安装树损坏（node 截断） | **fail-closed**：`node --version` 失败 → Failed（「node --version 失败，详见日志」/「启动异常：…」）；3082 不监听、无 node 子进程；设置页/状态条人话「引擎启动失败」；App 四页照常用 | 清损坏安装树 → 重装 → ≤120s Ready | 只降引擎能力；UI/设置/日记可用 | ✅（需 root + 破坏性） |
| ASSET-02 | marker 缺失 | 判定未安装 → 完整重解（日志新增「开始解包」）；不半途启动 | 重解后 Ready；第二次冷启动 marker 命中**不再重解** | 首次启动变慢（约 5s 解包） | ✅（需 root + 破坏性） |
| ASSET-03 | APK 内 assets 损坏 | 预期：解包校验失败 → Failed 人话、不启动半截引擎、提示可重装 | 重装 APK 后恢复 | 安装期 | ⏳ 需重打包 APK（超出「只动手机/私有数据」边界）；已安装树等价场景由 ASSET-01 覆盖 |

### 4.4 磁盘满（DISK）

**故障怎么造**：root `chmod 0550 files`（不可写，等价「无权限/只读」）；root 把 16MB `tmpfs` 挂到 `files` 上（解包 >16MB 必然 ENOSPC）；**真实打满 /data 禁止**。

| ID | 用例 | 预期降级行为 | 恢复判据 | 影响面 | 状态 |
|---|---|---|---|---|---|
| DISK-01 | 私有目录不可写 | `installer` 的 `check(filesDir.canWrite())` 失败 → 「启动异常：filesDir 不可写」→ Failed；3082 不监听；App 页面照常、无崩溃 | chmod 还原 → 重装 → ≤120s Ready | 只降引擎 | ✅（需 root + 破坏性） |
| DISK-02 | 私有目录写满（ENOSPC） | 解包中途写失败 → Failed 人话；不崩、不启动半截引擎；**不弹原始异常** | umount（原安装数据仍在）→ 引擎 Ready | 只降引擎 | ✅（需 root + 破坏性） |
| DISK-03 | 真实打满 /data | 不执行：会波及整机与其他 agent；用 DISK-02 的私有目录 ENOSPC 等价覆盖 | — | — | ⏳ 禁止执行 |

### 4.5 内存压力（MEM）

**故障怎么造**：`am send-trim-memory <pkg> COMPLETE`（通知系统回收）；`am kill-all`（杀后台）；Home 后 `am kill <pkg>`（只杀可安全回收的，FGS 应保活）；熄屏 45s。真 OOM 压力注入本机无工具且会波及整机，标待补。

| ID | 用例 | 预期降级行为 | 恢复判据 | 影响面 | 状态 |
|---|---|---|---|---|---|
| MEM-01 | trim + kill-all | 前台服务不被秒杀；进程/FGS/引擎都在；UI 仍响应 | 无（在线验证） | 无 | ✅ |
| MEM-02 | 退后台系统回收 | FGS 保活：`am kill` 不杀带前台服务的进程；回前台页面可用 | 回前台 ≤12s 可用 | 无 | ✅ |
| MEM-03 | 真 OOM 压力注入 | 预期：FGS 不先被杀、被杀后自愈 | — | 整机风险 | ⏳ 待补（需压测包/受控 cgroup） |
| MEM-04 | 熄屏 45s 保活 | PARTIAL_WAKE_LOCK + FGS：熄屏后进程/FGS/引擎都在 | 亮屏后页面可用 | 无 | ✅ |

### 4.6 输入边界（INPUT）

**故障怎么造**：真机 UI 输入——空输入点发送；`adb shell input text` 注入 500 字符 / 特殊字符怪串；点未接附件入口；emoji/中文受 adb 限制（见未验证清单）。

| ID | 用例 | 预期降级行为 | 恢复判据 | 影响面 | 状态 |
|---|---|---|---|---|---|
| INPUT-01 | 空输入发送 | 人话「还没写内容。下一步：打一句再点发送」，2.2s 自动消失；不产生空消息、不崩 | 可继续正常发消息 | 对话页 | ✅ |
| INPUT-02 | 超长文本 500 字符 | 输入/发送不卡死（dump ≤6s）、气泡完整、mock 回复正常；不崩/ANR | 可继续输入 | 对话页 | ✅ |
| INPUT-03 | 怪串/乱码（`<script>`/引号/SQL 片段） | 原样显示与上屏、不执行、不注入、不截断；不崩 | 可继续输入 | 对话页 | ✅ |
| INPUT-04 | emoji/中文等非 ASCII | 预期不崩、可发送、回显正确；**当前 adb `input text` 对非 ASCII 实测 NPE**，需 ADBKeyboard/IME 注入 | — | 对话页 | ⏳ 受限（见 §6） |
| INPUT-05 | 未接附件入口（拍照/发文件/位置） | 动作面板可开；点「拍照」给「『拍照』还没接，先打字吧」人话；不崩 | 可继续输入 | 对话页 | ✅ |
| INPUT-06 | 超大图片附件 | 当前 UI 无真实附件上传（拍照为 mock），无对象可测；接附件功能后补：大图不 OOM、失败人话、可取消 | — | 附件链路 | ⏳ 功能未实现 |

### 4.7 权限拒绝（PERM）

**故障怎么造**：`cmd appops set com.xiaoman.app POST_NOTIFICATION ignore`（通知被拒，结束还原）；放行 `allow` 作对照。存储/网络权限说明见 PERM-03。

| ID | 用例 | 预期降级行为 | 恢复判据 | 影响面 | 状态 |
|---|---|---|---|---|---|
| PERM-01 | 通知权限被拒 | 不在通知权限上崩：FGS 仍 `isForeground=true`、引擎 Ready、对话可用（通知被系统抑制属预期） | 还原 appops 后冷启动通知恢复（由 PERM-02 验） | 仅通知可见性 | ✅ |
| PERM-02 | 通知放行（对照） | `dumpsys notification` 出现 `xiaoman-engine` 前台通知、FGS 正常 | 用例结束还原原 appops | 通知可见性 | ✅ |
| PERM-03 | 存储/网络权限拒绝 | N/A：App 未申请存储权限（私有目录不需要运行时授权）；`INTERNET` 是 normal 权限、无法运行时撤销 | 等价覆盖：NET-01（断网）/ DISK-01、DISK-02（私有目录不可写/满） | — | ⏳ N/A 说明 |

### 4.8 重启恢复（RESTART）

**故障怎么造**：连续 force-stop + 冷启动 ×2；对话页有消息时异常退出重进；切横屏（配置变更）。

| ID | 用例 | 预期降级行为 | 恢复判据 | 影响面 | 状态 |
|---|---|---|---|---|---|
| RESTART-01 | 连续冷启动幂等 | 每次 ≤60s Ready；marker 命中不重解；node 子进程 1 个、3082 监听 1 个（无重复实例） | 两次都一致 | 无 | ✅ |
| RESTART-02 | 异常退出重进 | 回登录页可继续用；SharedPreferences（夜间等）保留；对话消息为 mock 初始态（**对话不持久化 = 已知限制**，待引擎接入后验证真持久化） | 重进后页面可用、无崩溃 | App 全页 | ✅ |
| RESTART-03 | 旋转（配置变更） | 横屏后 Activity 重建：不崩、可拉起回登录页（**导航状态丢失 = 已知限制**，建议后续用 rememberSaveable/ViewModel 修） | 恢复竖屏后正常 | App 全页 | ✅ |

### 4.9 并发（CONCUR）

**故障怎么造**：UI 连点（发送/连接/切页）；`adb forward` 后 20 个并发 curl 打引擎端口。

| ID | 用例 | 预期降级行为 | 恢复判据 | 影响面 | 状态 |
|---|---|---|---|---|---|
| CONCUR-01 | 空输入连点发送 15 次 | 不产生重复消息；提示只按 hint 机制出现；不卡死 | UI ≤6s 响应、无 ANR | 对话页 | ✅ |
| CONCUR-02 | 连点「连接」12 次 | `connect()` 的 `connecting` 守卫：只进一次对话页；不重复导航 | 对话页可用 | 登录页 | ✅ |
| CONCUR-03 | 引擎端口 20 并发请求 | 引擎不挂：≥18 个请求拿到 HTTP 响应；App UI 仍响应、3082 仍监听、进程在 | 并发后 UI 正常 | 引擎/对话 | ✅ |
| CONCUR-04 | 快速切页 5 轮 | 导航稳定、无崩溃/ANR | 回到对话页 | App 导航 | ✅ |

### 4.10 UI 层补充（UI）

| ID | 用例 | 预期 | 状态 |
|---|---|---|---|
| UI-01 | 冷启动四页可达 + 返回链路 | 四页关键文本正确、返回正确、无崩溃 | ✅ |
| UI-02 | 夜间开关 + 强杀重进持久化 | 文案「深色底，夜里不刺眼」；prefs night=true；重进仍是夜间；可关回米白底 | ✅ |
| UI-03 | 小屏（wm size 720x1600） | 配置变更回登录页但不崩；滚动后「连接」可达；对话页「发送」在屏内 | ✅ |
| UI-04 | 大字体 + 小屏组合 | 不崩、页面可用；结束还原字体档位「正常」 | ✅ |
| UI-05 | 连续前后台切换 6 次 | 进程/FGS 存活、回前台回对话页 | ✅ |

---

## 5. 与脚本的对应 / 怎么跑

```bash
bash scripts/tests/robust.sh --list                    # 38 个用例清单（含可跑/待引擎集成）
bash scripts/tests/robust.sh --all                     # 跑全部可跑用例（待引擎集成自动 SKIP）
bash scripts/tests/robust.sh --case ASSET-01           # 单跑
bash scripts/tests/robust.sh --category network        # 按类跑
bash scripts/tests/robust.sh --all --include-pending   # 连待补用例一起跑（跑不了会 SKIP 说明）
bash scripts/tests/robust.sh --all --safe              # 跳过破坏性用例
bash scripts/tests/robust.sh --repair                  # 中断后恢复手机状态
```

- 每用例一份完整日志：`docs/reports/2026-12-03-xiaoman-robust-evidence/<ID>.log`；截图同名 `.png`。
- 退出码：`0` 全 PASS/SKIP，`1` 有 FAIL，`2` 环境/参数错误。
- 单跑一个用例也会做设备快照 + 结束还原（含冷启动回登录页），失败不会把手机留在飞行模式/小屏/挂载状态。

---

## 6. 未验证 / 受限清单（必须诚实单列）

| 项 | 原因 | 补跑方式 |
|---|---|---|
| INPUT-04 emoji/中文输入 | adb `input text` 对非 ASCII 实测 `java.lang.NullPointerException`；本机无 ADBKeyboard；IME 面板不在 uiautomator dump 窗口内 | 装 ADBKeyboard（广播 `ADB_INPUT_B64`）或接 `phone type` 无障碍通道后跑 |
| INPUT-06 超大图片 | 附件/拍照功能未实现（点「拍照」只有人话 mock） | 接附件后补：大图不 OOM、失败人话、可取消 |
| ASSET-03 APK 内 assets 损坏 | 需重打包 APK 改 assets（超出「只动手机/私有数据」边界） | 打坏 assets 的测试包 + 重复 ASSET-01 判据 |
| DISK-03 真实打满 /data | 会波及整机/其他 agent，硬约束禁止 | 用 DISK-02 私有目录 ENOSPC 等价覆盖 |
| MEM-03 真 OOM | 无 stress/memcg 压力工具，真打满内存会影响整机 | 用受控压测包或 adb `am set-inactive`/cgroup 限制 |
| NET-03 / AI Hub 离线提示 | 引擎当前纯本地（127.0.0.1），云端能力未接入 | 引擎接 AI Hub 后补：断网时云端能力人话降级、本地不白屏 |
| 服务器侧（部署/密钥/证书） | 本任务只测手机与 App 私有数据；硬约束不碰服务器 | 归引擎/部署 agent |

---

## 7. 已知限制与建议（测试中确认、不阻塞验收）

1. **配置变更丢导航状态**：`wm size`/旋转会重建 Activity，因 AppState 用 `remember` 未用 `rememberSaveable`/ViewModel，页面回登录页。建议后续改为 `rememberSaveable` 或 ViewModel（不崩，但体验有损）。
2. **对话不持久化**：mock 阶段重启即回初始 3 条；引擎接入后需验证真实会话持久化（RESTART-02 已留观测点）。
3. **通知权限基线为 ignore**（真机当前状态）：FGS 仍工作，说明不依赖通知权限；但用户看不到「引擎运行中」通知，建议引擎接入完成后引导用户放行（PERM-01/02 覆盖两种状态）。
4. **引擎端口固定 3082**：被占用会走 Failed（「DSH 进程提前退出」/「端口未就绪」），目前没有自动换端口；本清单未注入端口占用（需先占 3082 再起 App，可用 `adb shell nc -l -p 3082` 补，但会干扰引擎 agent，未做）。
5. **tmpfs 注入仅测试用**：DISK-02 用 16MB tmpfs 覆盖私有目录模拟 ENOSPC，用例清理栈强制 umount；真机上不会保留。

---

## 8. 维护

- **加用例**：`scripts/tests/cases/<类别>.sh` 里 `register_case <ID> <类别> <flags> <描述> <预期判据>` + `case_<ID连字符换下划线>()`，flags 取 `root`/`destructive`/`pending`（逗号分隔）。
- **判据变更**：先改本文件对应条目，再改用例断言（文档与脚本保持一一对应，`--list` 描述即用例名）。
- **失败排查**：看 `<ID>.log` 末 25 行（脚本已自动打印）+ 同目录截图；手机被留在异常状态跑 `--repair`。
- **证据规则**：只追加解释、不改历史结果（见 audit-integrity）；失败用例的日志与截图保留，不删。