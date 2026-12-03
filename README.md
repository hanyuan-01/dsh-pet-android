# DSH Pet Android

DSH Pet Android 是 DSH Pet 4.4.0 桌面项目的 Android 移植版，由「漢元」负责 Android 适配、开发与维护。

## 项目来源与版权

本项目源自桌面版 DSH Pet。桌面原版代码及其版权声明归 Merzlin 所有，相关 MIT 许可证保留在 [LICENSE-MERZLIN.md](LICENSE-MERZLIN.md)。本项目不把桌面原版成果冒充为 Android 移植原创。

角色动画、WebP 帧、音效及相关原版素材的公开再分发依据，记录在 [ASSET_LICENSE.md](ASSET_LICENSE.md)。该文件是项目维护者确认，不是原作者或第三方签署的许可证。其他第三方依赖和资源仍按各自许可证执行。

## 当前实现

- 106 段动画资源与 Android WebP 解码
- 悬浮窗桌宠、触摸点击、拖动和抛掷
- 大小档位 85%、114%、145%、180%
- 动画调度、边缘探头、碰撞与设置页面
- 待办、语音报时、节日、今日一签等移植功能
- Android instrumentation 测试和资源完整性检查

真机验收仍有明确边界：小米 17 Pro Max 上已验证安装、窗口坐标修复、气泡定位和点击音效条件；四档全部真实边缘移动及重启恢复仍需继续补测。完整设备日志和内部交接记录不随公开源码发布。

## 构建

需要 Android SDK、JDK 17 和 Gradle 8.9。工程使用 `compileSdk 34`、`targetSdk 34`，可用以下命令构建 Debug APK：

```text
gradle.bat :app:assembleDebug --no-daemon
```

签名私钥、API Key、Token、用户数据和本机配置不属于源码仓库内容。动画及音效资源来自授权素材包，构建时从 `app/src/main/assets` 读取。

## 署名

- 桌面原版：Merzlin，许可证见 [LICENSE-MERZLIN.md](LICENSE-MERZLIN.md)
- Android 移植、开发与维护：漢元
