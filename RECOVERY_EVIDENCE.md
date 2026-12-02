# 源码恢复证据 / Source-Recovery Evidence

本文件是 2026-12-02 那次「PowerShell 编码事故 → 源码恢复」的**证据留存**，
随基线提交一起进入版本库。它只记录事实与验证方法，不参与构建。

> 结论先说：**恢复后的源码与原始 APK 在功能与字符串层面一致，没有功能丢失。**
> 但有 1 处「旧包有、新代码没有」的 UI 分支是恢复过程中被换掉的，
> 另有若干条文案是恢复期间重新措辞的（不是逐字复原）。下面逐条列清楚。

---

## 1. 事故与恢复经过

| 项 | 内容 |
| --- | --- |
| 时间 | 2026-12-02 凌晨（源码最后一次被破坏），当日下午完成恢复 |
| 触发操作 | PowerShell 5.1 `(Get-Content -Raw) -replace ... \| Set-Content -NoNewline` |
| 根因 | 该管线经代码页 936 往返，3 字节 UTF-8 的尾字节被写成 `0x3F`，部分 CJK 字节对被重编码成非法续字节；随后的修复脚本又把文件截断成 0 字节 |
| 受影响文件 | `app/src/main/java/com/dshpet/service/PetService.kt`（主）、`app/src/main/java/com/dshpet/service/BootReceiver.kt:25` |
| 恢复后 | `PetService.kt` 63,109 B / 1,356 行；UTF-8 非法字节 0，U+FFFD 0；`BootReceiver.kt:25` 的 `一\ufffd\ufffd重启` 修回 `一旦重启` |

**恢复工具规则（沿用至今）**：绝不用 PowerShell 写源码；一律用 Python
`open(..., encoding='utf-8')` 或编辑工具；中文控制台输出是乱码，结果一律写进
UTF-8 文件再用读文件工具查看。

## 2. 原始 APK（恢复期的“真值”来源）

| 项 | 值 |
| --- | --- |
| 文件 | `build-output/DSH-Pet-android-v1.0.0-release.apk`（`build-output/app-release.apk` 为同一份拷贝） |
| 大小 | 79,528,127 B |
| SHA-256 | `157BDEB79A0561CF22DCDA5F1546947FED1B20469C3595FEFD239F5F85F10C7B` |
| 构建时间 | 2026-12-02 00:54:02 |
| 状态 | **未改动、未重新签名、未覆盖**。按 `.gitignore` 不进版本库，但保留在磁盘上 |

事故期间生成的中间件也原样留在 `build-output/`，作为过程证据：

- `PetService.broken.kt`（60,576 B，被 0x3F 污染）
- `PetService.before_repair.kt`（60,576 B，修复脚本执行前）
- `PetService.repaired.kt`（61,045 B，修复脚本执行后、换行恢复前）

## 3. 关键时间线（决定“旧包有、源码没有”该不该算丢失）

```
12-02 00:54   原始 Release APK 构建完成          ← 真值
12-02 凌晨    PowerShell 事故，源码被破坏
12-02 白天    恢复源码，并在此后继续改功能        ← 源码比 APK 新
12-02 18:18   最后一次 Kotlin 源码修改（PetService.kt）
```

因为源码在 APK 之后又被继续编辑过 18 个小时，**“旧 APK 有、当前源码没有”
的字符串绝大多数是后续改版措辞，不能直接当作丢失**。判定必须逐条做。

## 4. 字符串对比（编译器级，排除文本搜索的三类假阳性）

文本层比对会被三件事误导，所以两次比对都走编译器：

1. 源码里的 `"\n"` 在运行时是真正的换行符；
2. Kotlin 会把相邻常量字面量在编译期拼接；
3. 字符串模板 `${...}` 运行时才成形。

工具与产物：

| 脚本 | 作用 | 产物 |
| --- | --- | --- |
| `build-output/apk_old_strings.py` | 直接解析原始 APK 的 DEX 字符串表 | `apk_old_strings.json`（52,793 条） |
| `build-output/apk_vs_source.py` | 原始 APK 中文串 vs 当前源码文本 | `apk_vs_source.txt`（328 条中文串，305 命中，23 未命中） |
| `build-output/dex_diff_apk.py` | **原始 Release APK vs 当前源码重编的 debug APK**，比 DEX 字符串集合 | `dex_diff_report.txt`、`dex_diff.json` |
| `build-output/context_probe2.py` | 把每条“旧有新无”定位到旧包里的类与方法 | `olddex_context.txt` |
| `build-output/probe_anim.py` | 导出旧包 `PetService.onMenuAction` 的全部字符串常量 | `olddex_anim_menu.txt`（112 条） |

为什么用 debug 包去比 release 包：debug 变体只会比 release 多东西
（`BuildConfig.DEBUG` 分支、调试日志），正常情况下是 release 的超集，
所以“旧 release 有、新 debug 没有”一定真丢。

**编译器级结果：旧包 52,793 串，新包 64,005 串，旧有新无（中文）14 条，
新有旧无（中文）124 条。**

## 5. 14 条「旧有新无」的逐条判定

旧包反汇编（`dexdump -d`）给出的归属类/方法，以及当前源码里的对应位置：

| # | 旧包字符串 | 旧包归属 | 当前源码对应 | 判定 |
| --- | --- | --- | --- | --- |
| 1 | `表演一个！` | `PetService.onMenuAction` | 无 | **UI 分支被换掉**（详见第 6 节） |
| 2 | `暂时没有其他动画～` | `PetService.onMenuAction` | 无 | 同上，是该分支的 else 文案 |
| 3 | `当前版本 1.0.0，已是最新` | `PetService.onMenuAction` | `PetService.kt:644-646` 改为读 `BuildConfig.VERSION_NAME/VERSION_CODE` | 有意的去硬编码，非丢失 |
| 4 | `主动看屏幕：开` | `PetService.onMenuAction` | `PetService.kt:671` `"主动看屏幕：开（只在画面变了才说话）"` | 文案加长，非丢失 |
| 5 | `悬浮窗 ` | `SettingsActivity.build` | `SettingsActivity.kt:323` `statusLine("悬浮窗权限", overlay)` | 文案改写，非丢失 |
| 6 | `    通知使用权 ` | `SettingsActivity.build` | `SettingsActivity.kt:347` `outlineButton("打开通知使用权")` | 文案改写，非丢失 |
| 7 | `    电池白名单 ` | `SettingsActivity.build` | `SettingsActivity.kt:331` `statusLine("电池白名单", battery)` | 文案改写，非丢失 |
| 8 | `打开通知使用权（音乐控制需要）` | `SettingsActivity.build` | `SettingsActivity.kt:347` `"打开通知使用权"` | 去掉括号说明，非丢失 |
| 9 | `打开应用信息（检查权限）` | `SettingsActivity.build` | `SettingsActivity.kt:362` `"打开应用信息"` | 去掉括号说明，非丢失 |
| 10 | `每天提醒次数（1–6，按次数模式生效）` | `SettingsActivity.build` | `SettingsActivity.kt:233` `labelled("每天提醒次数", "1–6 次，均匀分布在 09:00–21:00")` | 改成标题+副标题，非丢失 |
| 11 | `自定义提醒时间（如 08:00, 20:30）` | `SettingsActivity.build` | `SettingsActivity.kt:238` `labelled("自定义提醒时间", "多个时间用逗号分隔，如 08:00, 20:30")` | 同上，非丢失 |
| 12 | `自定义时间点（仅「自定义时间点」生效，如 09:30, 18:00）` | `SettingsActivity.build` | `SettingsActivity.kt:173` `labelled("自定义时间点", "仅选择「自定义时间点」时生效，格式 09:30, 18:00")` | 同上，非丢失 |
| 13 | `（还没有待办）` | `TodoActivity.render` | `TodoActivity.kt:177` `itemDesc("还没有待办。")` | 去掉括号与省略号，非丢失 |
| 14 | `添加一条待办…` | `TodoActivity.onCreate` | `TodoActivity.kt:96` `field("", "要做的事…")` | 输入框占位文案改写，非丢失 |

**结论：13 条是恢复之后的有意改版（去硬编码、标题+副标题化、去掉括号说明），
只有第 1、2 条涉及一个被替换掉的 UI 分支。**

## 6. 唯一一处行为差异：`animations_hub` 的分支

旧包 `PetService.onMenuAction` 里，`animations_hub` 是这样处理的
（`olddex_anim_menu.txt` 第 8–12 行，顺序即字节码顺序）：

```kotlin
"animations_hub" -> {
    val names = /* 从动画库里取的名单 */
    if (names.isEmpty()) showBubble("暂时没有其他动画～", 2500)
    else showBubble("表演一个！", 1800).also { /* 播一个随机动画 */ }
}
```

当前源码把它换成了**子菜单**：`animationMenu()`（`PetService.kt:483-517`）
按桌面的五个分类（待机 / 转向 / 移动 / 点击回应 / 随机动作）列出全部 106 个动画，
由 `MenuBuilder` 展开，点具体名字才播。也就是说：

- 能力**没有减少**——现在能点名播放任意一个动画，而旧包只能随机播一个；
- 但旧的“随机播一个 + 气泡”这条快捷路径**确实没了**；
- 这是恢复之后、在 `12-02 14:48` 重写菜单时有意做的替换（`MenuModel.kt`、`MenuBuilder.kt`、`MenuBuilder` 的子菜单支持都是那次加的），不是恢复事故造成的。

判定：**不是恢复丢失，是后续改版**。按本次任务「不做新功能」的要求，
这里只记录事实，不擅自恢复旧分支；是否补回随机播放入口，留给后续决策。

## 7. 不是逐字复原的部分（必须如实标注）

| 类别 | 数量 | 说明 |
| --- | --- | --- |
| 代码逻辑、全部字符串字面量 | — | **精确一致**，由上面的 DEX 比对背书 |
| 被吞掉的换行 | 31 处 | 恢复时按上下文**推断**补回（`PetService.kt` 内） |
| 注释文字 | 约 12 处 | 按上下文**重写**，不是原文（`PetService.kt` 约 721-723、775-779、850-853、910、975、990、1044 附近） |

所以：**不能把恢复后的源码称作“逐字复原”**。准确说法是
「代码与文案精确一致，注释与部分空行是重写的」。

## 8. 恢复后的验证结果（全部通过）

| 检查 | 命令/脚本 | 结果 |
| --- | --- | --- |
| 源码完整性 | `build-output/integrity_check.py` | `files 51 bad 0`（UTF-8 合法、括号配平、无空文件、无截断尾巴） |
| 动画资源完整性 | `build-output/assets_check.py` | `checked 83 problems 0`；`clips 106 frames 25423` |
| 中文串落地 | `build-output/verify_strings.py` | `CJK literals checked: 68`，`unverified: 3`（3 条全是注释） |
| 编译 | `:app:compileDebugKotlin :app:compileReleaseKotlin` | `BUILD SUCCESSFUL in 29s`，仅 4 条 deprecation 警告 |
| Release 开关真的生效 | 读 `BuildConfig.java` | release 变体 `DEBUG = false`，debug 变体 `parseBoolean("true")` |

`verify_strings.py` 里 3 条 “未验证” 是注释不是字面量，逐条已核对：
`PetService.kt:99` 的 `再出现一只`、`PetService.kt:626` 的 `已是最新`、
`PetService.kt:865` 的 `grace 外静默盖戳`。

## 9. 尚未在真机上验证的项（如实列出）

以下都只在 **emulator-5554（Android 10 / API 29，1080x2280，可用区 1080x2148）**
上跑过，**没有在真实手机上验证**：

1. 悬浮窗在真机厂商 ROM（MIUI / EMUI / ColorOS 等）上的存活能力与后台保活；
2. 通知使用权在真机上的授予流程（各厂商入口不同）；
3. 电池白名单在真机上的实际效果；
4. 屏幕录制（`MediaProjection`）在真机上的授权弹窗与失败回退；
5. ML Kit 中文识别在真机上的模型下载与首帧耗时；
6. 真机上的触屏拖拽手感、长按呼出菜单的时序（长按阈值 380 ms + 100 ms 容差）。

## 10. 复现本文件所有结论的方法

```powershell
$py = 'D:\dsh-pet\_toolchain\python311\python.exe'
cd D:\dsh-pet\android-port

# 1) 原始 APK 的字符串表
& $py build-output\apk_old_strings.py

# 2) 原始 APK vs 当前源码（文本层）
& $py build-output\apk_vs_source.py

# 3) 原始 APK vs 当前源码重编的 debug 包（编译器层，最权威）
& $py build-output\dex_diff_apk.py

# 4) 把“旧有新无”定位到旧包的类/方法（需要先解出 classes.dex 并 dexdump -d）
& $py build-output\context_probe2.py
& $py build-output\probe_anim.py
```

`dexdump.exe` 在 `D:\dsh-pet\_toolchain\android-sdk\build-tools\34.0.0\dexdump.exe`。
注意它的输出是 **UTF-16LE**，Python 侧必须用 `encoding='utf-16-le'` 打开，
否则每条 `const-string` 都会被误判成没匹配上。
