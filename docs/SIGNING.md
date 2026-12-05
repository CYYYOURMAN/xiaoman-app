# 小满 App · 正式签名

> 2026-12-04 配置。发布 APK 用正式 keystore（不是 debug 签名）。

## 文件位置
- keystore：`/srv/aicode/xiaoman-secrets/xiaoman-release.keystore`（PKCS12，2.7K）
- 密码：`/srv/aicode/xiaoman-secrets/xiaoman-release.pass`（600，32 hex）
- alias：`xiaoman`
- 有效期：10000 天

## 备份（重要！keystore 丢了就不能升级，只能换包名）
- 服务器：`/srv/aicode/xiaoman-secrets/`（源）
- 备份到：NAS `/srv/nas/backups/code/secrets/`（加密）
- 密码单独保管（不要和 keystore 放一起）

## build.gradle.kts 配置
- 从 `local.properties` 读（keystore 路径/密码/alias）→ **不进 git**
- 有配置才启用 release 签名（没配置仍用 debug）

## 打 release 包
```bash
cd /srv/aicode/repos/xiaoman-app
/srv/aicode/gradle/gradle-8.11.1/bin/gradle :app:assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
# 验证签名：
/srv/aicode/android-sdk/build-tools/*/apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
```

## 注意
- release 包才能在用户手机正常安装（debug 包不能发布）
- versionCode/versionName 每次发版要加
- 签名校验（apksigner verify）必须过