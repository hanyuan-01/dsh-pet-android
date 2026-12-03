# 公开发布范围清单

本文件用于提交前审阅，记录本次 Android 移植项目拟公开的文件范围和明确排除项。它不是许可证，也不替代各文件及依赖的原始许可证。

## 拟公开内容

- Android 移植源码：`app/src/main/java/`、`app/src/main/res/`、`app/src/main/AndroidManifest.xml`。
- 构建和项目配置：`settings.gradle.kts`、根目录及 `app/` 下的 Gradle 配置、Gradle Wrapper 文件，以及公开构建所需的非敏感配置。
- 已脱敏的项目文档、测试代码和静态检查脚本。
- 已由维护者确认可公开再分发的角色动画、WebP 帧和相关原版运行素材，主要位于 `app/src/main/assets/anim/`。
- 与移植运行相关、且不含凭据或用户数据的项目资源，例如项目数据文件和已获确认的音效。
- `LICENSE-MERZLIN.md`、`ASSET_LICENSE.md` 及 README 中的来源、署名和授权说明。

当前审计记录中，`app/src/main/assets/anim/` 包含 25,423 个动画资源；完整逐文件清单应以提交前的 `git ls-files` 和最终暂存区 diff 为准。

## 需要单独核查的内容

- 不属于原版角色动画或明确相关原版素材的第三方资源，不能仅凭本项目维护者确认自动推定获得授权。
- `app/src/main/assets/sounds/duck/` 的来源和再分发许可目前没有在本地工程中找到独立证明；在证明补齐前，不纳入已确认公开范围，提交前应单独决定保留或排除。
- AndroidX、Kotlin、ML Kit 及其他外部依赖继续适用各自许可证和服务条款；本项目不替第三方重新授权。

## 明确排除内容

- APK、AAB、构建目录、缓存、临时产物和本机恢复文件：`*.apk`、`app/build/`、`build-output/`、`local-m2/` 等。
- 签名私钥、keystore、密码、API Key、Token、账号信息和本机敏感配置；包括 `KEYSTORE_BACKUP.md` 及同类恢复记录。
- 用户数据、设备截图、设备 dumps、运行日志和仅用于本机验收的诊断文件。
- 未能确认来源或许可证的第三方素材。
- 含本机绝对路径、设备序列号、历史 APK 指纹或内部恢复细节的交接/验收记录，例如当前的 `AI_HANDOVER.md`、`TASK_STATE.md`；如需公开，应先单独脱敏重写。

已有历史文件不会从本机删除；提交时仅会在 Git 索引中排除不应公开的内容，并在提交前再次审阅暂存区 diff。
