# 小满（Xiaoman）

> 住在你手机里的 AI 伴侣。手机本地跑完整 DSH 引擎，记得你，有自己的性格。

## 她是什么

- **本地引擎**：APK 里带完整 Node + DSH（引擎三件套 ~99MB），首启解压到手机私有目录；引擎/界面/记忆/历史都在手机本地，**不依赖服务器**（回复生成仍需联网调 DeepSeek API）
- **记得你**：记忆库 + 日记 + 「上次说的那事」
- **有性格**：像猫、会念叨、不瞒你、能拦你
- **自己的界面**：米白 / 气泡 / 心情句 / 设置入口在侧边栏底部（无底部 tab）

## 安装（APK 直发）

1. 从 [Releases](https://github.com/CYYYOURMAN/xiaoman-app/releases) 下载 `xiaoman-latest.apk`
2. 手机允许「安装未知来源应用」
3. 安装（APK ~107MB；首启会解压引擎 ~486MB，需要等几分钟）
4. 打开 → 按引导登录（DSH 登录 / 或设置里填 DeepSeek API key）

## 手机要求

- Android 8+（minSdk 26），**arm64-v8a**
- 剩余空间 1GB+（引擎解压后 ~486MB）
- 内存建议 4GB+（跑 node 引擎）

## 隐私

- **对话只在手机上**：引擎本地跑，不经过服务器（服务器是可选备份/同步）
- 记忆/日记存在手机 App 私有目录，不离开手机
- 只有你自己填的 API 请求会走 DeepSeek（和官方 App 一样）

## 技术

- Kotlin + Jetpack Compose（targetSdk 28，应用内跑 Termux + Node + DSH）
- 内置引擎：Termux bootstrap + Node 26 + @deepseek-ai/dsh（336 个 DSH 包 + 依赖）
- 构建：Gradle 8.11 + AGP 8.7.3 + Kotlin 2.0.21

## 构建（开发者）

```bash
# 1. 准备引擎资产（需网络，生成 assets/ 下的 bin/zip，不入 git）
bash scripts/assets/prepare.sh

# 2. 构建 debug
/srv/aicode/gradle/gradle-8.11.1/bin/gradle assembleDebug

# 3. 构建 release（需 local.properties 配签名，见 docs/SIGNING.md）
/srv/aicode/gradle/gradle-8.11.1/bin/gradle assembleRelease
```

## 文档

- [docs/SIGNING.md](docs/SIGNING.md) 正式签名/打 release
- [docs/PLAN-FULL.md](docs/PLAN-FULL.md) 功能计划
- [docs/HER-LIFE.md](docs/HER-LIFE.md) 她的小日子（设计）
- [docs/STATUS-XIAOMAN.md](docs/STATUS-XIAOMAN.md) 当前状态

## 许可

MIT（引擎/依赖遵循各自许可：DSH、Termux、Node）
## 仓库说明（公开仓）

- 本仓库**只放源码**：不含 `assets/`、`app/src/main/jniLibs/`（引擎/运行时/工具二进制，~120MB）、签名文件、本地配置。
- 二进制与安装包通过 **Releases** 分发（`xiaoman-latest.apk` 正式 / `xiaoman-beta.apk` 测试）。
- 从源码构建需自备：Android SDK 35、Gradle 8.11、Node/引擎归档（可从 Releases 或上游获取）；本地路径/默认值写在 `local.properties`（`local.properties.example` 有模板，**不入库**）。
- 隐私检查：提交前跑 `bash scripts/check-privacy.sh`。
- App 更新源：`https://github.com/CYYYOURMAN/xiaoman-app`。

提交前自动隐私检查：bash scripts/install-hooks.sh（已装则自动生效）；发版：bash scripts/release.sh（隐私不过不出包）
