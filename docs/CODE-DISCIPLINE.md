# 代码纪律（Ponytail 原则，2026-12-04 用户拍板）

> 来源：GitHub `DietrichGebert/ponytail`（「最懒资深开发」）——不是省 token，是**反过度设计**。

## 三问（写任何代码之前）
1. **这需求真需要吗？**（YAGNI：能不做就不做，先质疑）
2. **能复用吗？**（现有代码 → 标准库 → 平台原生能力 → 新写）
3. **能少写吗？**（一行能解决就别写五十行；同样的东西要写第二遍前，先找第一遍在哪）

## 不许省的（少写 ≠ 偷工减料）
- 输入校验、错误处理、安全、可访问性、兼容兜底
- 崩溃/异常路径的人话提示
- 真机验证（build 通过 ≠ 做完）

## 交付规矩
- **必须报「新增 N 行 / 删除 M 行」**；只加不减视为未完成。
- 本仓库历史增删比 **16.3 : 1**（41,596 增 / 2,555 删）→ 需要纠偏。
- 每批改动**净删 ≥100 行**才算有进展；删代码流程：grep 引用 → build → 真机冒烟。
- 拆巨型文件（>1000 行）优先于新增抽象；`AppState.kt` 3170 行是当前最大负担。

## 已知可删清单（2026-12-04 审计；**校正后实为 148 行**，首次上报 354 行是错的——见 ERRORS.md）
| 文件:行 | 内容 | 行数 |
|---|---|---|
| Theme.kt:122 | `yellowColors()` 废弃黄色主题，0 引用 | 26 |
| Components.kt:970 | `XmMiniSwitch`（已被 PluginSwitch 取代） | 25 |
| EngineClient.kt:159/181/194/379 | `commandsList`/`mcpDescribe`/`mcpRestart`/`textOf` | 16 |
| PhoneControl.kt:88/94 | `longPress`/`dumpUi` | 18 |
| EngineConfig.kt:184 | `ensureAttachmentLinkFallback` | 16 |
| EngineProfile.kt:64 | `launchArgs` | 15 |
| AppState.kt 8 处 | `moodText`/`applyPersonaPreferences`/`flatten`/`jobKill`/`removeMoodRule`/`updateDiaryOn`/`disconnectToLogin`/`localStats` | 58 |
| SyncManager.kt:20/22 | `dshHome`/`memoryFile`（与 EngineProfile 重复且 0 引用） | 6 |

## 重复实现（合并）
- `copyExactly`：EngineInstaller.kt:466 + PluginManager.kt:344
- `readFully`：EngineInstaller.kt:445 + PluginManager.kt:334
- `prefs()`：ProactiveAlerts.kt:16 + PluginManager.kt:61

## 已执行（2026-12-04）
- **净删 174 行（新增 0）**，8 个文件，`compileDebugKotlin` + `assembleDebug` 通过；详见 commit。


## 2026-12-04 执行结果（第二批：去重 + 拆 AppState）

| 批次 | 改动 | 行数 | 验证 |
|---|---|---|---|
| 第一批 | 删 20 个零引用死函数 | **净删 174** | compile+assembleDebug；回归 5/5 PASS |
| 第二批① | `FileOps.kt`/`Prefs.kt` 合并 copyExactly/readFully/prefs 三组重复 | 新增 56 / 删除 58（净 -2） | assembleDebug PASS |
| 第二批② | `AppState.kt` 3141→933 行，164 函数迁到 6 个扩展文件 | AppState 净减 2211；全项目净 +274（包/import 结构开销） | **装机回归 6/6 PASS**（INPUT/CONCUR/KILL/RESTART/UI/MEM）+ 页面冒烟 5 项全过 |

**结论**：结构上 AppState 从 3170 行的 God object 降到 ≤950 行；行数净删要靠下一批**真正删东西**（候选：MoreInfoPage、未接功能入口、重复占位页），拆分本身是结构收益不是行数收益，不为凑数硬删。
