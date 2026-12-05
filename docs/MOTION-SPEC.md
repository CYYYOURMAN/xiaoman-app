# 小满 App · 动效与触控规范 v1（2026-12-04 用户拍板）

## 气质
**顺滑 · 跟手有弹性**（200–280ms，轻微弹性/减速，不飘不花）
**触感全一点**：按下/开关/滑动/发送/回复完成都给轻微反馈
**原则**：不闪、不跳、不卡；所有过渡都能被打断（跟手）

## 时长与曲线
| 类型 | 时长 | 曲线 |
|---|---|---|
| 微交互（按下/开关/高亮/涟漪） | 120–160ms | FastOutSlowIn / 标准 |
| 进场（消息浮现、卡片展开、浮层出现） | 200–240ms | spring(damping=0.85, stiffness=400) 或 EmphasizedDecelerate |
| 出场（收起、消失） | 160–200ms | FastOutLinearIn |
| 共享轴页面切换（侧边栏/设置页） | 260–300ms | Emphasized（快出慢入） |
| 键盘联动（IME offset） | 跟随系统 | spring(stiffness=350, damping=0.9)，**不用 tween 硬切** |
| 滚动定位 | spring(stiffness=400) | 平滑，不瞬跳 |

## 键盘联动（第一优先）
1. manifest：`adjustNothing`（已完成，保持），**只信一处** ime 处理
2. **只有一处** ime 内边距：根部一个 `Modifier.imePadding()`；输入区不再重复
3. 键盘弹起/收起：**列表底部锚定**——IME 高度变化后 `animateScrollToItem(last)`，不跳屏
4. 输入区用 `BringIntoViewRequester`，光标/候选词不被遮
5. 键盘动画期间**不做布局重排动画**（避免双重动画打架），跟随系统即可

## 消息进出场与滚动（第一优先）
1. **稳定 key**：每条消息 `key = id`；流式更新不重建 item
2. **新消息进场**：`fadeIn(180ms) + slideInVertically(initialOffsetY = +16dp, 220ms, spring)`
3. **流式 token**：只更新文本，**不逐字动画**（防止闪烁/抖动）
4. **自动滚底**：在底部时新消息到达 → `animateScrollToItem(last)`；用户上滑后 → **不抢滚**，右侧出现「↓ 回到底部」小按钮
5. **长列表**：60fps，滚动期间不做重计算（时间戳合并/分组在数据层预先算好）
6. **思考中指示**（三个点）→ 与消息进场的 crossfade，不突然出现

## 触感（haptic）
| 场景 | 强度 |
|---|---|
| 按钮按下 / 图标点击 | 极轻（CLOCK_TICK / TEXT_HANDLE_MOVE） |
| 开关切换 | 轻（KEYBOARD_TAP） |
| 长按菜单 | 轻 |
| 滑动删除 | 轻（到阈值时） |
| 发送成功 | 轻 |
| 她回复完成 | 轻一下（不连续） |
| 错误/失败 | 双击式两下轻震 |
实现：API 26+ 用 `VibrationEffect.createOneShot(6-10ms, amplitude 30-50)`；Compose `LocalHapticFeedback` 兜底。**禁止长时间震动**。

## 验收
- 真机 `adb shell screenrecord` 录 5–8 秒：键盘弹起/收起 + 新消息到达 + 滚到底 → 逐帧看是否跳/闪
- 60fps：`dumpsys gfxinfo com.xiaoman.app` 或 `adb shell dumpsys SurfaceFlinger --latency`
- 每个模块改完：截图 + 录屏 + 前后对比
## 例外记录（真机验证过，别再按字面改回去）

1. **键盘跟手用瞬时 `scrollToItem`，不用 `animateScrollToItem`**
   - 原因：布局每帧跟随 IME 缩放，再叠加一次滚动动画 = 二次位移（真机表现为「先推上去再滚一下」）。
   - 证据：`docs/reports/2026-12-04-motion-verify.md`（发送按钮 y: 1497→1845→2138→2236→2271→2296→2312，单方向减速无回弹）。
   - 结论：用 `snapshotFlow { imeInsets.getBottom(density) }` + 无动画 `scrollToItem(last, MAX)` 逐帧锚底，**不要**改成 animateScrollToItem。

2. **气泡圆角统一 18dp**（主题 `bubbleRadius` 已从 20 → 18，与 MessageBubble 硬编码一致）。

3. **过程组纯文字小灰字（无左图标）**：以 2026-12-04 决策为准（UI-CONSTRAINTS 决策记录），旧规范里的「左图标贴边距」作废。