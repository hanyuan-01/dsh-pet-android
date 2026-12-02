# DSH-Pet Android 移植 — 工程状态

> 原项目（只读基准）：`D:\dsh-pet\dsh-pet-standalone-webm-chat`
> 工程目录：`D:\dsh-pet\android-port` · 交付目录：`D:\dsh-pet\android-port\build-output`
> 最后更新：2026-12-02 20:50（Git 基线 + 安全收尾）

## 零、当前状态一句话

源码已恢复到完整、可通过编译的状态；**1.0.1 的 106 段动画重构尚未出正式包**，正式交付物仍是 1.0.0。工程**可以继续开发**，但恢复过程是全手工的，需要先把下面的「待人工复核」清掉。

## 一、源码事故与恢复（必须先读）

### 事故
1. 我使用 PowerShell 5.1 做文本替换时用了
   `(Get-Content -Raw) -replace ... | Set-Content -NoNewline`。
   该写法经由 ANSI 代码页（GBK/936）往返，破坏了两类多字节字符：
   - 多数 3 字节中文字符丢掉尾字节，变成 `?`（`0x3F`）；
   - 部分中文字节对恰好凑成合法 GBK 字符，被重新编码成非法 UTF-8 续字节。
2. 修复脚本在失败前先写文件，把 `PetService.kt` 一度截断为 0 字节。

### 恢复结果
| 项 | 结果 |
|---|---|
| `service/PetService.kt` | 已恢复，**1339 行 / 62 KB**，0 个非法 UTF-8 字节、0 个 U+FFFD |
| `service/BootReceiver.kt` | 修复 1 处（`一\ufffd\ufffd重启` → `一旦重启`） |
| 其余 49 个 Kotlin 文件 | 全部为合法 UTF-8，结构检查（括号配平、空文件、尾部截断）0 问题 |
| 资源 | 83 个文本/配置文件 0 问题；**106 段动画 / 25423 帧文件完整** |
| 备份 | `build-output\PetService.broken.kt`（原始损坏件）、`before_repair.kt`、`dex_escaped.txt`（63992 条 dex 字符串，用于比对原文） |

### 逐字符串差异校验（最有力的证据）
把「损坏前的 APK 的 dex 字符串」与「恢复后重新编译的 APK 的 dex 字符串」做了全集比对（`build-output\lost_check.py`）：

| 项 | 结果 |
|---|---|
| 旧字符串总数 | 63,988 |
| 新字符串总数 | 64,005 |
| 旧有新无 | **1 条**（`" 深深：肥鱼图鉴…"`，见下） |
| 新有旧无 | 4 条，全部是本轮**新增**的调试入口：`ACTION_SEED_TODO` / `com.dshpet.action.SEED_TODO` / `自检待办` / 带 🐋 前缀的同一句问候 |

结论：**恢复没有丢任何字符串**。唯一那条「旧有新无」是我把编译期已被常量折叠的
`"🐋 " + "深深：…"` 合并成了一个字面量（语义完全相同，dex 里合并成了带 🐋 的那条）。

另外用 `verify_strings.py` 反向校验：源码里 68 条含中文的字面量，65 条在 dex 中逐字命中，其余 3 条经确认是注释。

### 恢复的可靠部分与不可靠部分（重要）
- **可靠**：所有字符串字面量都是拿「上次成功构建的 APK 的 dex」逐字比对出来的，不是凭记忆写的。校验脚本 `build-output\verify_strings.py`：68 条含中文的字面量全部在 dex 中找到（其余 3 条为注释）。
- **不可靠**：**注释（javadoc / `//`）不在 dex 里**，恢复的 93 行中有约 12 行注释是按上下文重新撰写的。代码逻辑没有丢，但措辞可能和原文不同。需要人工过一遍的位置：`PetService.kt` 721–723、775–779、850–853、910、975、990、1044 附近。
- **不可靠**：被吞掉的 31 个换行是按语句结构推断插回去的，虽然编译通过、行为正常，但如果原文在某处是折行写的长字符串，合并方式可能与原文不同。

### 已加防再犯措施
- 后续所有文件读写一律走 Python（`open(..., encoding='utf-8')`）或 `write`/`edit` 工具，**不再用 PowerShell 改写源码**。
- 新增 `build-output\integrity_check.py`（UTF-8 + 括号配平 + 尾部截断 + U+FFFD 扫描）和 `assets_check.py`（资源完整性），每个阶段可复跑。

## 二、编译状态

| 命令 | 结果 |
|---|---|
| `:app:compileDebugKotlin` | **BUILD SUCCESSFUL**（2026-12-02 18:12） |
| `:app:compileReleaseKotlin` | **BUILD SUCCESSFUL**（2026-12-02 18:13） |
| `:app:assembleDebug` | **BUILD SUCCESSFUL**，`app\build\outputs\apk\debug\app-debug.apk` = 413,727,709 B（18:19） |

仅剩告警：4 处 `stopForeground(Boolean)` / `activeNetworkInfo` 弃用提示，以及若干未使用参数。

## 三、交付物（历史，未改动）

| 项目 | 值 |
|---|---|
| 正式包 | `build-output\DSH-Pet-android-v1.0.0-release.apk`（75.8 MB，已签名） |
| 同字节副本 | `build-output\app-release.apk` |
| 包名 / 版本 | `com.dshpet` / **1.0.0 (versionCode 1)** |
| SHA-256 | `157BDEB79A0561CF22DCDA5F1546947FED1B20469C3595FEFD239F5F85F10C7B` |

⚠ 该包是**旧的 11 段动画版本**，不含 106 段全量动画。本次冻结期间未生成、也未宣称新的正式包。

## 四、与桌面 4.4.0 的差距（真实状态）

| 项 | 桌面 | Android 现状 | 等级 |
|---|---|---|---|
| 动画总数 | 106（random 89 / events 6 / click 5 / move 3 / drag 1 / idle 1 / turn 1） | 资源已全量编码（347.4 MB / 25423 帧），`clips.json` 106 条，`ClipLibrary` 加载 `loaded 106 clips` | A（代码接入完成，待正式包验证） |
| 动画调度覆盖 | 随机池含 89+6 | `SCHED pool=95 draws=400 distinct=95`，无不可达项 | A |
| 播放动画子菜单 | 5 类，随机动作按家族分组 | 5 类 + `AnimationGroups`（吃 17 / 余额 6 / 原地 6 / 工作状态 6 / 放 4 / 更多 49，95 条全放置） | A |
| 主动识屏 | 8 s tick，dwell 45 s，限额器，dHash 判变化 | 15 s tick，同样限额器与 dHash；`HASHSCREEN dist=0 / dist=33` 实测 | A-（缺前台进程名/窗口标题，因此白名单与 agent 占用判定无输入） |
| 待办提醒 | 提前档 + 到点档 + 跨午夜 grace + 一次性过期归档 | 13/13 边界用例通过；真实 30 s tick 链路可驱动 | A |
| 语音报时 | 6 种排程 + 每日洗牌取句 | 完整移植，`现在凌晨 00:29。你若安好，便是晴天。` 实测 | A |
| 节日提醒 | 46 个节日/节气，三类别开关 | 移植完成，`今天没有特别的节日或节气。` 实测 | A |
| 今日一签 | 当日锁定、一轮不重复 | 移植完成，抽签中 → 揭签时长按字数公式 | A |
| 设置界面 | 11 页 ≈ 98 项 | 已重做（浅色默认 + 深色同等可读），**项数仍少于 98，未逐项比对** | B |
| 智能体联动（DSH/Claude/Cursor/OpenCode） | 4 个真实对接 | 目前只是跳转网页并提示，**未真正对接** | B |
| 文件解读 | 有 | **未实现** | C |
| 动态岛 | 有 | **未实现** | C |
| 退出后不再自动复活 | 桌面进程可控 | 已加 `userQuit` 标志 + `START_STICKY` 区分重建/显式启动，**但系统重建路径尚未在真机验证** | B |
| 真机测试 | — | **只做过模拟器（emulator-5554, API 29）**，真机测试未做 | 未完成 |

## 五、冻结期间已完成的检查（不新增功能）

1. 51 个 Kotlin 文件：编码 + 结构完整性全通过。
2. 资源：106 段 / 25423 帧完好。
3. 菜单接入：53 个菜单项逐一对照 `onMenuAction` 分支，**无未处理项**（`look_screen` 与 `screen_capture` 共用分支）。
4. 临时测试入口处理：`ACTION_PLAY_CLIP / SAMPLE_ACTS / TEST_LIMITER / TEST_TODO / SEED_TODO / HASH_SCREEN` 六个动作已用 `if (BuildConfig.DEBUG)` 收口，release 包只记一条 `ignoring debug-only action` 日志后忽略。**没有删除任何功能代码，也没有删除对应的正式路径。**
5. 设备冒烟（重装后）：`ClipLibrary: loaded 106 clips` + `PetService: pet overlay attached`；`PLAYCLIP ok id=random/放烟花 name=放烟花 cat=random frames=241 crop=598x360@22,0 win=861x518 at 67,766`；`menu action: modern_settings` 成功拉起 `SettingsActivity`。
6. 退出链路实测：`menu action: quit` → `user quit: overlay hidden, service stopping` → 4 秒后与 9 秒后 `dumpsys activity services com.dshpet` 里 **`PetService` 已不存在**（只剩系统绑定的 `MusicListenerService`），即主动退出后没有被 `START_STICKY` 复活。

## 六、待人工复核（恢复遗留）

- [ ] `PetService.kt` 中约 12 行重写注释的措辞
- [ ] 31 处换行恢复处的分行方式
- [ ] 建议把此工程纳入 git（当前 `D:\dsh-pet\android-port` **没有版本库**，这是本次无法一键回滚的根因）

## 七、构建方式

```bat
set JAVA_HOME=D:\dsh-pet\_toolchain\jdk\jdk-17.0.21.1+2
set ANDROID_HOME=D:\dsh-pet\_toolchain\android-sdk
set ANDROID_SDK_ROOT=D:\dsh-pet\_toolchain\android-sdk
cd /d D:\dsh-pet\android-port
D:\dsh-pet\_toolchain\gradle\gradle-8.9\bin\gradle.bat --no-daemon :app:assembleDebug
```

签名：`keystore/dshpet.jks`（alias `dshpet`），release 与 debug 同签名。
**口令不写在源码里**，见第八节「签名与凭据」。
版本已升到 `1.0.1 (versionCode 2)`，保证能覆盖 1.0.0 安装。

---

## 八、Git 基线与仓库

| 项 | 值 |
|---|---|
| 仓库 | **https://github.com/hanyuan-01/dsh-pet-android** |
| 可见性 | **Private**（已确认，禁止改为 Public） |
| 默认分支 | `main` |
| 基线提交 | **`bf5d605e303305dd6f600857224a78a2de645220`** |
| 提交信息 | `chore: establish source-recovery baseline` |
| 提交数 | 1（单提交基线，无历史包袱） |
| 跟踪文件 | 25,734 个，最大单文件 4,196,335 B |
| 本地工作区 | 干净（`dirty: 0`） |

远端 `origin` 为不带令牌的干净地址。仓库体积约 377 MB，其中 347 MB 是 106 段动画的 webp 素材（未使用 LFS）。

## 九、签名与凭据（安全收尾）

### 口令已移出源码

`app/build.gradle.kts` 不再含任何明文口令。读取顺序：

1. 环境变量 `DSH_PET_STORE_PASSWORD` / `DSH_PET_KEY_PASSWORD` / `DSH_PET_KEY_ALIAS`
2. 本地文件 `keystore/keystore.properties`（已在 `.gitignore` 中排除）

两者都没有时，构建仍能完成，但产出**未签名包**——刻意让失败明显，而不是把口令写回源码。

已验证：`apksigner verify --print-certs` 显示 `CN=DshPet, OU=Pet, O=DshPet, L=NA, ST=NA, C=CN`，
与 `build-output\DSH-Pet-android-v1.0.0-release.apk` **同一张证书**，升级覆盖路径未被破坏。

### 历史扫描结果

| 检查项 | 结果 |
|---|---|
| 提交历史中的 `.jks` / `.keystore` | 无 |
| 提交历史中的 `.apk` | 无 |
| 提交历史中的 `_olddex` / `_tmp_dex` / `*.dex` | 无 |
| 提交历史中的 GitHub Token（`gho_` / `ghp_` / `github_pat_`） | 无 |
| 提交历史中的 `sk-` API Key | 无 |
| 提交历史中的 PEM 私钥 | 无 |
| 提交历史中的明文口令（原字面量已从本文档移除） | **有**——基线提交 `bf5d605e` 内 `app/build.gradle.kts` 与 `TASK_STATE.md` 各一处，**本次已修复但仍在历史中**，见下方待办 |

### 安全待办（未完成，需人工决定）

- [ ] **基线提交 `bf5d605e` 的历史中仍含明文口令**。本次按要求「不做 amend / reset / rebase / 强制推送」，因此只修复了工作区，历史未改写。该仓库是 Private 且只有 1 个提交，若决定清除，需要重写这唯一一个提交并强制推送（会改变提交哈希）。**在决定之前，该口令应视为已泄露，不要复用到任何其他地方。**
- [ ] **签名密钥离线双备份尚未执行**。`keystore/dshpet.jks` 与 `keystore/keystore.properties` 目前只存在于本机单一位置，一旦磁盘损坏将永久失去升级签名能力。建议：一份离线介质（U 盘/移动硬盘）+ 一份异地/离线加密存档，两份都需包含 `.jks` 与 `keystore.properties`，并记录 alias `dshpet`。**不要删除或覆盖原始 `.jks`。**
- [ ] **GitHub Token 权限偏大**：当前为 classic token，scope `repo, user, workflow`。`workflow` 与 `user` 对本仓库并非必需。建议改为 Fine-grained token 并仅授予该仓库的 `Contents: Read and write`，或至少去掉 `workflow`。令牌无过期头（不过期），泄露即长期有效。
- [ ] **真机测试未做**：全部验证仅在模拟器 emulator-5554（API 29）完成。
