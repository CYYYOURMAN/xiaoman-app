# 小满 · 双引擎同步（App 端）

> 服务器端已上线（xiaoman-sync, 8319），本文是 App 端接入设计。

## 目标
手机小满 ↔ 服务器小满 的会话/记忆/日记互通：
- 备份到服务器（换机/重装不丢）
- 从服务器恢复（新设备/重装后）
- （可选）自动同步

## 服务器 API（已就绪）
- `GET  http://<服务器IP>:8319/api/health`（免鉴权）
- `POST /api/sync/upload?kind=session|memory|diary&name=<name>`（body=文件字节）
- `GET  /api/sync/download?kind=...&name=...`
- `GET  /api/sync/list?kind=...`
- `POST /api/sync/delete?kind=...&name=...`
- 鉴权：`Authorization: Bearer <token>`（token 在服务器 /srv/xiaoman-sync/token.txt）

## App 端设计

### 设置页
设置 → 更多 → **双引擎同步**：
- 服务器地址（默认 http://<服务器IP>:8319，可改）
- Token 输入（一次填好存本地）
- 连接测试（调 /api/health）

### 同步内容
| 内容 | 来源（手机） | 服务器 kind |
|---|---|---|
| 会话 | files/home/.dsh/sessions/（jsonl.zstd） | session |
| 记忆 | files/home/.dsh/xiaoman/memory/MEMORY.md | memory |
| 日记 | files/home/.dsh/xiaoman/memory/diary/*.md | diary |

### 流程
1. **备份到服务器**：遍历上述文件 → 逐个 upload → 显示进度
2. **从服务器恢复**：list → download → 写回手机（覆盖前确认）
3. **自动备份**（可选）：聊天结束后/每天一次 → upload 变化文件

### 冲突策略
- 简单：last-writer-wins（谁最后传谁生效）
- 或者：保留两边（文件名加时间戳）

## 排期
插件完成后做（App 端 UI + 网络）。服务器 8319 已就绪。

## 验收
- 填地址+token → 连接测试通过
- 备份 → 服务器有文件（list 可见）
- 恢复 → 手机会话/记忆回来
- 换机场景：新手机填同样地址+token → 恢复 → 记忆/会话都在