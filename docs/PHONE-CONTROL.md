# 小满 · 手机操控能力（root 通道，不走无障碍）

> 2026-12-04 用户定：操控手机不走无障碍（AccessibilityService）「低级路线」，走 root 通道。

## 目标
小满 App 内可直接操控手机（点击/滑动/输入/按键/启动 App/看界面/截图），供：
1. 用户手动用（设置→手机操控 测试/工具页）
2. 未来接入小满的工具（她需要「帮我点一下某个 App」时走这条通道）

## 技术选型
| 方案 | 说明 | 优先级 |
|---|---|---|
| **root 通道（libsu / su -c）** | KernelSU root，最高权限，稳定 | 主 |
| Shizuku（无 root 设备） | adb 授权后执行 shell 命令 | 降级（后续） |
| 无障碍服务 | **不用** | ❌ |

## 通道（只两个，用户明确）
1. root 通道（KernelSU）
2. Shizuku 通道（无 root 设备）

## 命令封装（root 执行，小满内部用，不在菜单列）
| 能力 | 命令 |
|---|---|
| 点击 | input tap x y |
| 长按 | input swipe x y x y 800 |
| 滑动 | input swipe x1 y1 x2 y2 dur |
| 输入文字 | input text（中文先设剪贴板再粘贴） |
| 按键 | input keyevent KEYCODE_BACK/HOME/RECENTS |
| 启动 App | am start -n 包名/Activity |
| 当前 Activity | dumpsys activity activities |
| 界面控件树 | uiautomator dump /sdcard/ui.xml |
| 截图 | screencap -p |

## App 实现
1. **root 执行器**：su -c "cmd"（KernelSU 弹授权）→ 封装 exec(cmd): Result
2. **手机操控页**（设置→更多→手机操控）：只显示两个通道（root 已授权 / Shizuku 未安装）+ 演示按钮；不列具体操作
3. **权限**：首次使用弹 root 请求，失败提示

## 操控时悬浮小窗（用户要求）
- 悬浮小窗实时显示她在做什么：小满图标 + 当前动作 + 步骤进度 + 停止按钮
- **可拖动**；**无操作时自动贴边**（松手吸附左/右边缘，带动画）
- 技术：SYSTEM_ALERT_WINDOW + WindowManager；开始显示、结束/停止/出错消失
- 风格：小满暖色卡片，圆角，可拖动

## 未来：接入小满的工具
- 给引擎加「手机操控」工具（MCP 或自定义）→ 她可以调用
- 危险操作要用户确认

## 验收
- 真机：root 授权 → 点击/输入/启动 App/截图生效（小满自动执行，不列菜单）
- 悬浮窗显示正确动作、可拖动、自动贴边、点停止中断
- 无障碍服务保持关闭（确认未用）
- 硬约束不变（targetSdk28/包名/arm64、不重启服务器）