# DSH-Pet Android 移植 — 工程状态

> 原项目（只读基准）：`D:\dsh-pet\dsh-pet-standalone-webm-chat`
> 工程目录：`D:\dsh-pet\android-port` · 交付目录：`D:\dsh-pet\android-port\build-output`
> 最后更新：2026-12-03 13:25（1.0.1 真机测试包出包）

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
| 多宠碰撞 | `pet/collision.py` + `pet/sprite_collision.py`，圆链扫掠 + 冲量求解 + 位置分离 | **已移植并在模拟器验证**，见第十二节 | A-（静态岛成员未接，Android 尚无岛 UI） |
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

### 安全待办（需人工决定）

- [x] ~~基线提交 `bf5d605e` 的历史中仍含明文口令~~ —— **已通过轮换使其失效**（见下节）。历史里那串字符串仍然存在，但已无法解开当前密钥库；是否重写历史属于洁癖问题，不再是风险问题。
- [ ] **签名密钥离线双备份尚未执行**。`keystore/dshpet.jks` 与 `keystore/keystore.properties` 目前只存在于本机单一位置，一旦磁盘损坏将永久失去升级签名能力。建议：一份离线介质（U 盘/移动硬盘）+ 一份异地/离线加密存档，两份都需包含 `.jks` 与 `keystore.properties`，并记录 alias `dshpet`。**不要删除或覆盖原始 `.jks`。**
- [ ] **GitHub Token 权限偏大**：当前为 classic token，scope `repo, user, workflow`。`workflow` 与 `user` 对本仓库并非必需。建议改为 Fine-grained token 并仅授予该仓库的 `Contents: Read and write`，或至少去掉 `workflow`。令牌无过期头（不过期），泄露即长期有效。注：Fine-grained token **无法通过 API 创建**，只能在网页手动建。
- [ ] **真机测试未做**：全部验证仅在模拟器 emulator-5554（API 29）完成。

## 十、口令轮换记录（2026-12-02）

### 做了什么

| 项目 | 结果 |
|---|---|
| 新口令 | 35 位，字母+数字，`secrets.SystemRandom` 生成，未打印 |
| 轮换方式 | 副本导出（`keytool -importkeystore` + `-deststorepass`），**原库只被读取，未被就地修改** |
| 原库完整性 | 操作前后 SHA-256 均为 `0BB4A5A0…570B`，未变 |
| 证书指纹对比 | 原库 `6E:13:02:2C:55:B9:…:65:D5` / 新库 **完全相同** |
| 证书字段对比 | DN、Owner、Issuer、有效期（2026-11-29 → 2056-11-21）、算法（SHA256withRSA / 2048-bit RSA）逐项一致 |
| Release 签名验证 | `apksigner verify` exit=0，`Verified using v2 scheme: true`，签名者证书 SHA-256 `6e13022c…865d5` |
| 升级兼容性 | 与已发布 1.0.0 包签名证明**同一张证书**，覆盖升级不受影响 |

### 一个必须知道的 PKCS12 限制

keytool 明确警告：

```
Different store and key passwords not supported for PKCS12 KeyStores.
Ignoring user-specified -destkeypass value.
```

尽管扩展名是 `.jks`，该密钥库实际是 **PKCS12** 格式，store 口令与 key 口令**必须相同**。当前两者都设为同一个新口令。

### 保留的备份（均在 `keystore/backup/`，已被忽略）

| 文件 | 大小 | SHA-256 |
|---|---|---|
| `dshpet-ORIGINAL-20261202-213306.jks` | 2,696 B | `0BB4A5A08EFF1BFEF636AD551BED5EC7F7C3FD714D0ED7C05BE1832E7E60570B` |
| `keystore-OLD-20261202-213306.properties` | 282 B | `28023A854ADABE031FFA3C062275FD3B936872819C5C9A2BA20EA595E18509D8` |

当前使用的库：`F9B50EA0D3D4A3381E47AE79AEE4E3EC965432260848DD654A9F31F16832161C`（口令不同故哈希不同于原库，但**证书相同**）。

### 顺带修掉一个忽略规则漏洞

原 `.gitignore` 写的是 `keystore/*.jks`。`*` **只匹配直接子文件**，因此 `keystore/backup/` 下的备份根本没有被忽略——其中既有私钥副本，也有含明文旧口令的配置。若执行 `git add -A`，两者会被一并提交。

已改为 `keystore/**`（并放行 `keystore/README.md`）。验证：`git add -n keystore/` 现在只会新增 `README.md`。

这类"忽略规则写窄了"的漏洞不会报错，只会静默放行，是比口令本身更危险的一类问题。

## 十一、Release 包体积问题（未解决，下一阶段处理）

当前 `:app:assembleRelease` 产出 **393.5 MB**，而历史发布包 `DSH-Pet-android-v1.0.0-release.apk` 只有 **75.8 MB**。原因已查清：

| 项目 | 1.0.0 发布包 | 当前构建 |
|---|---|---|
| 动画目录结构 | `assets/pet/<clip>/f_*.webp` | `assets/anim/<category>/<clip>/f_*.webp` |
| 动画动作数 | 11 | **106** |
| 动画文件数 | 2,652 | **25,423** |
| 动画体积 | 约 45 MB | **347.4 MB** |
| 打包方式 | — | webp 以 `method=0`（stored）存放，未压缩 |

1.0.0 是早期仅含 11 段动画的版本；当前已扩到 106 段（桌面 4.4.0 的完整动作集），体积增长是**内容真实增长**，不是打包缺陷。

不是故障，但 393 MB 对手机安装不友好，后续可考虑：按需分包、降低帧分辨率、或改用视频/图集格式。**本阶段不动资源**（按要求冻结动画资源）。

## 十二、多宠碰撞移植（2026-12-03）

Android 侧此前**完全没有碰撞代码**：多只桌宠可以互相穿模叠在一起。本轮把桌面 4.4.0 的
`pet/collision.py`（纯数学层）与 `pet/sprite_collision.py`（世界/调度层）移植过来。

### 新增文件

| 文件 | 作用 |
|---|---|
| `core/CollisionMath.kt` | `collision.py` 的 1:1 移植：圆链/椭圆检测、扫掠 TOI、冲量求解、位置分离、多体合并 |
| `core/SpriteCollisionWorld.kt` | 世界与调度：成员快照、拖拽速度采样、静态成员、事件、静止豁免 |
| `pet/PetCollisionBody.kt` | 把 `PetController` 适配成碰撞体；含静态岛成员的同步/注销 |
| `app/src/check/.../CollisionCheck.kt` | 73 项断言的纯 JVM 自检（不需要设备） |

### 关键数值（全部由反编译模块**执行**得到，不是读文档）

- `calculate_mass`：`(10,10)=1.0`、`(20,20,base10,10)=2.5`、`(10,10,scale0.5)=0.5`
- `capsule_circles(0,0,400,80,44)` → **18 个圆**，首 `[22,22,22]`，末 `[378,22,22]`
- `soft_clamp_speed`：`(6000,6000)=3792.72`、`(12000,6000)=5187.99` —— 从上限**下方**饱和，不是直接截断到上限
- 冲量探针：宠物→宠物 `546.0`；宠物(普通)→岛 `1380.0`；宠物(被撞飞)→岛 `1092.0`；宠物→被拖拽 `600.0`

### 移植过程中修掉的真实缺陷（每个都由自检或重读代码发现）

1. **被撞飞宠物撞岛**：`solve_collision_impulse` 的字节码里没有 else 分支，`static_involved && dynamic_thrown` 时恢复系数保持原值。我最初写成 `e = 0.0`，导致撞岛不弹。
2. **速度写入必须原子**：拆成 `velocityX` / `velocityY` 两次赋值时，先写 `vx` 可能落到 `REST_VX` 以下被丢弃，再写 `vy` 会启动一次丢了 `vx` 的飞行。改为 `setVelocity(vx, vy)`。
3. **状态时序**：世界先把 `interactionState` 置为 `THROWN` 再写速度，所以按状态分支会把行走中的宠物送进 `setFlightVelocity`（只更新已在进行的飞行）→ 冲量被吞。改为按 `physics.flying` 分支。
4. **先画后解**：原来每帧先画再解算，分离晚一帧，60 Hz 下能看到抖动。拆成 `advance()` / `draw()` 两段。
5. **隐藏后循环不停**：窗口自带 Runnable 会随窗口消失，服务级循环却在空转。改为 `startTick()` 自停。
6. **静止宠物被推动后不重绘**：`advance()` 对静止宠物永远返回 false，被撞后精灵位移但画面不刷新，表现为一张滑动的静止图。改为用 `lastMovedIds` 强制重绘。
7. **跳过分支留下陈旧 moved 集合**：静止豁免直接 return，`lastMovedIds` 没清空，被推过一次的宠物会永久重绘。自检 W10 覆盖。
8. **单宠时提前 return**：另一只宠物消失后同样留下陈旧集合。世界在单体下本来就不做解算，改为无条件 tick。
9. **设置不传播到子宠物**：`reloadFromConfig()` 只推给主宠物，`禁止走动` 与 `尺寸` 对子宠物无效。模拟器上实测三只全部停止（最大 6 px 抖动）。

### 模拟器验证（emulator-5554, API 29）

拖拽宠物 2 撞向宠物 3，宠物 3 又撞到宠物 4，链式反应日志：

```
collision pet-3a048b9 x pet-993961a j=2495.4 n=(0.64,-0.77)
collision pet-3a048b9 x pet-993961a j=3137.4 n=(0.88,-0.47)
collision pet-993961a x pet-fadc18c j=1376.2 n=(0.91,0.41)
collision pet-3a048b9 x pet-993961a j=2937.5 n=(1.00,0.02)
collision pet-993961a x pet-fadc18c j=1714.3 n=(1.00,0.06)
```

三只最终停在互不重叠的 x=544 / 214 / 925。**仍需真机复验。**

### 尚未移植

- **静态岛成员**（`pet/island/collision.py`）：适配层 `IslandCollision` 已写好并有自检覆盖，但 Android 还没有「岛」这个 UI 元素，无处挂载。
- 碰撞音效复用了 `click` 音包（桌面也没有专门的碰撞 wav，两侧同源）。

### 自检怎么跑（不需要设备）

```powershell
$java='D:\dsh-pet\_toolchain\jdk\jdk-17.0.21.1+2\bin\java.exe'
$kc="$env:USERPROFILE\.gradle\caches\...\kotlin-compiler-embeddable-1.9.24.jar"
# 四个 jar 见 README 里的完整路径；漏掉 trove4j 会 ClassNotFoundException: gnu.trove.THashMap
& $java -cp "$kc;$std;$ann;$trove" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -classpath $std `
  -d $out Catalog.kt Sprite.kt Physics.kt CollisionMath.kt SpriteCollisionWorld.kt PhysicsRuntime.kt CollisionCheck.kt
& $java -cp "$out;$std" com.dshpet.check.CollisionCheckKt   # -> OK: 73 checks passed
```

## 十三、点击桌宠行为修复（2026-12-03）

### 现象
Android 版点击桌宠会**原地转圈**；电脑端 4.4.0 不是这个行为。

### 电脑端原版点击到底做什么（反编译取证）

`PetWindow._on_click` 的真实分发顺序：

1. `_just_dragged` 为真 → 直接 return（刚拖完不响应点击）
2. `_effects_consume_click()`（边缘探头，开启时消费点击）
3. `on_restore_fun_windows()`（恢复被「乐趣」挪走的窗口）
4. `_effects_route_click_golden_spin()` 返回 True → return
5. `self.clicks` 为空 → return
6. `_pick(self.clicks)` → `_cancel_move()` → `_start_squash()` → `_switch(click_name)`
7. 解析并延时播放点击音效；`click_show_balance` / `click_show_self_talk` 可选触发

即：**点击 = 从 click 素材池里随机播一段「点击回应」动画，可以打断任何正在进行的
行为，播完自动回待机。** 这是 `BehaviorController.on_sprite_clicked` 的语义，
它会 `_pick(cats.clicks, 排除当前 anim)`、置 `STATE_CLICK`、清零速度。

`golden_spin`（转圈）是可选彩蛋，`_effects_route_click_golden_spin` 三路分流：

| 条件 | 行为 |
|---|---|
| `golden_spin_on_click` 关闭 | 返回 False，走普通点击链路 |
| `golden_spin_direct` 开启 **或** 角色没有 click 素材 | `spin_direct()`，返回 True，不播 click |
| 其余（armed） | `arm_after_click()`，返回 False → **先播 click 动画，播完再接一圈** |

### 桌面默认值（`Config._initial_data()` 字节码常量表）

```
golden_spin_on_click = False      # 转圈默认关闭
golden_spin_direct   = False
edge_probe_enabled   = False
no_move              = False
click_sound_enabled  = True
```

`assets/clips.json` 共 106 clips（click 5 / drag 1 / events 6 / idle 1 / move 3 /
random 89 / turn 1），click 池非空。所以**默认态点击一定走普通 click 动画**。

### Android 真实根因

1. **默认值写反**（`core/PetConfig.kt`）：`goldenSpinOnClick` 默认 `true`、
   `edgeProbeEnabled` 默认 `true`，桌面都是 `false`。于是每次点击直接进
   `goldenSpin.spin()`，click 动画根本没机会播 —— 这就是「点击就转圈」。
2. **缺两段式路由**（`pet/PetWindow.kt`）：原 `handleTap` 是无条件
   `if (config.goldenSpinOnClick) goldenSpin.spin()`，没有 direct/armed 分流，
   也没有「click 动画播完再接旋转」的钩子，`goldenSpinDirect` 配置项在 Android
   侧根本不存在。就算只改默认值，用户一开开关仍会立刻转圈而跳过 click 动画。

### 修改文件（本轮全部改动）

| 文件 | 改动 |
|---|---|
| `core/PetConfig.kt` | 两个默认值 `true→false`；新增 `goldenSpinDirect`（key `pet.golden_spin_direct`）并入 `toJson()` |
| `pet/GoldenSpin.kt` | 新增 `armAfterClick()` / `consumeClickFinished()` / `cancelPending()` 与 `pendingAfterClick` |
| `pet/PetController.kt` | 新增 `clickPoolEmpty()`、`onClickClipFinished` 回调；`advance()` 里检测 `CLICK→IDLE` 自然结束才回调 |
| `pet/PetWindow.kt` | `handleTap` 重写为「边缘探头 → `routeClickGoldenSpin` → `onClick()`」；新增 `routeClickGoldenSpin()`、`onClickClipFinished()` |

### 修复前后对照

| 场景 | 修复前 | 修复后 |
|---|---|---|
| 默认点击 | 立刻原地转圈，click 动画不播 | 播 click 池随机动画，播完回待机 |
| 开启转圈彩蛋 | 立刻转圈，跳过 click | 先播 click，播完再接一圈 |
| 开启 `direct` | 无此配置 | 立刻转圈（与桌面一致） |
| 角色无 click 素材 | 转圈 | 转圈（与桌面一致） |
| 长按 / 拖拽 / 碰撞 / 待机 | — | 均未受影响 |

### 构建与测试证据（emulator-5554, API 29）

- `:app:assembleDebug` → `BUILD SUCCESSFUL in 42s`（复建 39s / 32s），无 error。
- 默认态点击日志：`click: onClick=false direct=false empty=false` →
  `click: spin off -> click clip`，截图差分 bbox `(632,1634)-(898,1859)`、
  40317 像素变化 → click 动画确实在播。
- armed 态（临时把 `golden_spin_on_click` 写进设备 prefs）：`click: spin armed ->
  click clip, spin after it ends`，约 10 s 后 `click: clip finished -> consume
  armed spin` → 两段式成立。
- 回归：长按出菜单（`MenuWindow: shown at x=216 y=860`）✓；拖拽位移
  `670,1632 → 100,1378` ✓；碰撞链式反应
  `j=2522.7 / 5229.0 / -5279.9 / 3354.6`，三只最终互不重叠 ✓；待机动画
  49922 像素变化 ✓。
- 纯 JVM 自检仍 `OK: 73 checks passed`。

测试用的临时 prefs 已全部还原为出厂默认。**仍需真机复验。**

### 测试时踩到的坑（下次别再踩）

- 改设备 prefs 必须 `am force-stop` 后重启，否则内存旧值会在退出时覆盖回去。
- 写回 xml 要用无 BOM 的 UTF-8，`>` 重定向带 BOM 会让读取端
  `UnicodeDecodeError: 'utf-8' codec can't decode byte 0xff in position 0`。
- 遗留的菜单悬浮窗会盖住宠物吃掉手势，测拖拽前先关掉。

## 十四、1.0.1 真机测试包（2026-12-03）

基于 `49260b03`（点击行为修复）构建，**只出包，未改任何功能代码**。

### 交付物

| 项 | 值 |
|---|---|
| 文件名 | `DSH-Pet-android-v1.0.1-release.apk` |
| 路径 | `D:\dsh-pet\android-port\build-output\DSH-Pet-android-v1.0.1-release.apk` |
| 大小 | 412,657,906 字节（393.54 MB） |
| SHA-256 | `7040FE9709F534616947CDA593C22B33F4C157EF4BE0B9D4904A3D983078D4AD` |
| versionCode / versionName | 2 / 1.0.1 |

旧包 `DSH-Pet-android-v1.0.0-release.apk` 与 `app-release.apk` 原样保留，未覆盖。

### 签名验证

证书指纹与旧正式版**完全一致**（同一把钥匙，可直接覆盖升级）：

```
Signer #1 DN: CN=DshPet, OU=Pet, O=DshPet, L=NA, ST=NA, C=CN
SHA-256: 6e13022c55b96bc97c4ebe1cbff1786dd110ead5f43d7ce2de1a9f0132b865d5
SHA-1:   7386558667730b0959b4ba1263fafb13dc259671
```

签名方案也与旧包一致：v1 false / **v2 true** / v3 false / v3.1 false / v4 false。
`apksigner verify` 返回 `Verifies`。

### 装机实测（emulator-5554，仅验证包本身可用，**不代表真机验收**）

- `adb install -r` 覆盖安装成功，未卸载、未清数据；`firstInstallTime` 仍是
  `2026-11-30 20:16:11`，`lastUpdateTime` 更新为 `2026-12-03 13:22:37`
  → 升级路径正常，数据保留。
- 启动无崩溃，宠物悬浮窗正常出现。
- Release 包里点击行为已生效：`click: onClick=false direct=false empty=false`
  → `click: spin off -> click clip`（不再转圈）。
- dex 内确认含 `golden_spin_direct`、`click: spin armed -> click clip, spin after it ends`
  等本次修复的字符串，产物确实是 `49260b03` 的代码。

### 已知情况：包体积 393 MB

不是本次构建的缺陷。1.0.0 只有 11 段动画（75.8 MB），1.0.1 是桌面 4.4.0 的完整
106 段动作集（25,423 个 webp，其中 `assets/anim/random` 一项就占 295 MB）。
详见第十一节。**本轮按要求不动资源。**

### 出包命令

```powershell
$env:JAVA_HOME='D:\dsh-pet\_toolchain\jdk\jdk-17.0.21.1+2'
$env:ANDROID_HOME='D:\dsh-pet\_toolchain\android-sdk'
cd D:\dsh-pet\android-port
& 'D:\dsh-pet\_toolchain\gradle\gradle-8.9\bin\gradle.bat' --no-daemon :app:assembleRelease
# 产出 app\build\outputs\apk\release\app-release.apk，再复制到 build-output 并改名
```

签名凭据从 `keystore/keystore.properties` 读取（已 gitignore），未写进源码。
