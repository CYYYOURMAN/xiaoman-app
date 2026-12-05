
## 2026-12-04 · 隐私泄露（P0，已清理）

- **现象**：GitHub 公开仓库的 docs/reports/*evidence/ 含 130+ 张真机截图（用户聊天内容）+ 6 个文档含内网 IP（<服务器IP> / Tailscale / NAS）
- **根因**：交付证据（截图/日志）直接提交到公开仓库，没做隐私检查；开发期间图省事里内网地址
- **修法**：删除真机聊天截图（保留 proto 模拟数据）；文档 IP 换占位符；装 pre-commit hook（scripts/check-privacy.sh）自动拦截内网 IP/key/密码/聊天截图
- **硬检查点**：提交前 hook 自动跑；`git commit --no-verify` 需说明理由；新证据截图先确认不含真实聊天
- **残留**：git 历史仍含旧截图/IP（用户决定不处理，最新版本已干净）
## 2026-12-04 · lead 自己反复违反刚定的规矩（P0 流程事故，用户指出）

- **现象（用户原话）**：「我发现定的这些规矩好像老是你在犯」。具体事实：
  1) 定「两端统一/不要抢设备」后，我仍多次 force-stop App、切桌面、滑动找图标、跑压测，正好撞在 design-impl 测插件页的时间窗 → 双方证据都被污染；
  2) 我在 10 秒内没看到 App 前台就断言「App 起不来」，实际冷启动要 10–15 秒；
  3) 我压测一过就宣布「崩溃修好了」，15 分钟后 crash.log 又出现同类 StackOverflow（间歇崩溃不能靠单次通过判定）；
  4) 我给子 agent 下过「过程组加图标」后又改「纯文字」、先「去气泡」后「恢复用户气泡」等反复指令，消耗了它的返工。
- **根因**：lead 把自己当「顺手验证者」，而不遵守**自己发布的流程**；规矩只写给子 agent，没有约束 lead；没有「读-验证-写」的强制入口。
- **修法（机制，不是决心）**：
  1) `scripts/tests/xm-device-lock.sh`：**任何人（含 lead）**做写操作前必须持锁；`robust.sh` 全程持锁；
  2) 验证必须走 `scripts/tests/xm-foreground.sh`：**前台断言 + crash.log 增量**，不满足则结论作废；
  3) 崩溃类结论**只能由「重复压测 N 次 + crash.log 为空」支撑**，单次通过不算修好；
  4) lead 只做：评审/接线/独立验收/部署；**实现与真机操作默认整块交给子 agent**，lead 动手机前先在群里声明并持锁。
- **硬检查点**：每次汇报「已验证」时必须附：① 前置校验输出 ② crash.log 前后条数 ③ 证据路径；缺一即视为未验证。
## 2026-12-04 · 死代码行数统计用错配对（P1 · 我已犯并自纠）

- **现象**：我报「`Theme.kt:122 yellowColors()` 可删 172 行，20 个死函数合计 354 行」，用户据此定目标。
- **根因**：扫描脚本用**大括号 `{}` 配对**算函数范围，但 `yellowColors` 是**表达式函数** `= XmColors(...)`，用的是圆括号；大括号配对一直吃到后面的 `LocalXmColors { }` 才归零，把相邻代码算进删除范围。真实值：`yellowColors` **26 行**，20 个死函数合计 **148 行**。
- **后果**：① 任务卡数字虚高 2.4 倍；② 第一次删除把 `LocalXmColors` 一起删了，编译失败（`Unresolved reference XmLight`）。
- **修法（硬检查点）**：
  1) 统计函数行数必须 **圆括号+花括号联合配对**，且脚本先对 2 个已知样本自检（一个块体 `{ }`、一个表达式体 `= f(...)`）；
  2) 删除前必须 **`assembleDebug` 通过 + git diff 人工看首尾**（尤其表达式函数下一行是否变孤行）；
  3) 汇报可删行数前，先随机抽 3 个函数打印原文核对行数，对不上不报。
- **已修复**：按正确值删了 **174 行（新增 0）**，编译通过；`docs/CODE-DISCIPLINE.md` 数字已改正。

## 2026-12-05 · 正常回复被误判成 engine-error（P0，用户反馈「回的是上一条」）

- **现象**：用户说每次发消息她回的是上一条；chat.log 里正常回复被记成 engine-error，例如「需求提交了：t-1796401677-4b91。」「找到了：一千零二十条全铺在页面上…」。
- **根因**：AppStateCore.kt looksLikeError 用裸数字子串匹配 safeText.contains("401")/("429")/("550")；她正常文本里的 ticket 号/时间戳（如 t-1796**401**0、1796**4**0**1**677）命中，整条回复被 addSystemError 当错误处理，下一轮 UI 就错位。
- **修法**：
  1) 删除裸数字匹配，只保留语义短语（request failed / Authentication Fails / invalid api key / rate limit）+ 带上下文状态码 regex：\\b(error|http|status|code)\\s*[:：]?\\s*40[13]\\b；engineErrorText 的 raw 判断同一 regex。
  2) runTurn 超时/异常时先 client.cancelTurn(sessionId)，不留引擎僵尸回合（避免下一条被排队顶掉）。
  3) 固定 150s 总超时改空闲超时：有新事件/新消息就刷新 lastActivity，150s 无新动静才停。
- **硬检查点**：错误判定只允许语义短语或带上下文状态码；chat.log 里 error 标记与用户可见的错误气泡一一对应；超时路径必须能在 engine.log 看到 cancel；回归时发 3 条含长数字/ticket 号的正常需求，不得出现 engine-error。

## 2026-12-05 · 设置页内 LazyColumn 必崩（P0，用户看到崩溃弹窗）

- **现象**：打开「设置 → 更多 → 她提的问题」立即崩溃：IllegalStateException: Vertically scrollable component was measured with an infinity maximum height constraints（CheckScrollableContainerConstraints）。
- **根因**：新页面 TicketsPage 用了 LazyColumn + PullToRefreshBox + fillMaxSize，而 SettingsScreen 的外层是 Column(verticalScroll) + AnimatedContent（无限高度约束），滚动容器不能在这种约束下测量。
- **修法**：页面改普通 Column(fillMaxWidth) + items.forEach 渲染（列表最多 50 条，不需要懒加载）；下拉刷新改显式「刷新」按钮；loading/error/空态用普通 Box(padding vertical=24dp)，不再 fillMaxSize。
- **硬检查点（新增设置页必读）**：设置页（verticalScroll 内）禁止出现 LazyColumn / 自研 LazyVerticalGrid / fillMaxSize 滚动容器；新增设置页 build 通过后必须真机打开一次，crash.log 无 CheckScrollableContainerConstraints。
