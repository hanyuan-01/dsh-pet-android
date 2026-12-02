# 签名密钥离线双备份方案

> 本文档**不含任何口令**。口令只存在于 `keystore/keystore.properties`（本机，已 gitignore）。
> 本文档可以安全地纳入版本库。

## 一、为什么必须备份

`keystore/dshpet.jks` 是 `com.dshpet` 的唯一签名私钥。

Android 的规则是：**只有用同一张证书签名的 APK，才能覆盖安装已有版本**。
私钥一旦丢失：

- 已安装的 1.0.0 / 1.0.1 无法再升级（新包会因签名不符被系统拒绝）；
- 只能换新包名重发，用户必须卸载重装，本地数据（对话、待办、设置）全部丢失；
- 没有任何恢复手段——这不是「重新生成一个」能解决的问题。

`keystore/dshpet.jks` 与 `keystore/keystore.properties` 目前**只存在于本机单一位置**。
磁盘损坏 = 永久失去升级能力。这是当前工程最高优先级的单点故障。

## 二、需要备份的对象（两件，缺一不可）

| 文件 | 大小 | 作用 | SHA-256 |
|---|---|---|---|
| `keystore/dshpet.jks` | 2,696 B | 签名私钥本体 | `0BB4A5A08EFF1BFEF636AD551BED5EC7F7C3FD714D0ED7C05BE1832E7E60570B` |
| `keystore/keystore.properties` | 282 B | 打开私钥所需的口令与 alias（`dshpet`） | `28023A854ADABE031FFA3C062275FD3B936872819C5C9A2BA20EA595E18509D8` |

只备份 `.jks` 而丢了 `.properties`，等于有保险箱没钥匙；反之亦然。

## 三、双备份方案（两份，物理隔离）

### 备份 A — 离线介质（U 盘 / 移动硬盘）

1. 准备一个**专用** U 盘或移动硬盘（不要和日常备份混用）。
2. 建目录 `DSH-Pet-Keystore-<日期>/`，放入 `dshpet.jks` 与 `keystore.properties` 两个文件，**原样复制，不要重新打包、不要改名**。
3. 同目录再放一份本文档（`KEYSTORE_BACKUP.md`），这样将来拿到介质的人知道这些文件是什么、怎么校验。
4. 写入后立刻用 `certutil -hashfile <文件> SHA256` 或 `Get-FileHash` 校验，与上面表格逐字节比对。
5. 拔出介质，放在物理安全的位置。

### 备份 B — 加密存档（异地 / 云盘 / 密码管理器附件）

**必须先加密再上传**。`.jks` 本身有口令保护，但 `.properties` 是明文，两者放一起等同明文。

推荐做法（任选其一）：

- 用 7-Zip 打成 AES-256 加密的 `.7z`（勾选「加密文件名」），密码与 `.jks` 口令**不同**，单独记忆或存进密码管理器；
- 或用 `age` / `gpg` 做公钥加密，私钥离线保存。

加密后的存档再上传到云盘或作为密码管理器附件。上传后同样记录加密包的 SHA-256。

> 不要把 `.jks`、`.properties` 或加密包提交到这个 Git 仓库——
> 该仓库虽为 Private，但历史一旦推到远端就难以彻底抹除，而且 GitHub 账号本身也是一个攻击面。

## 四、校验（每次做备份后、以及每年一次）

```powershell
Get-FileHash .\dshpet.jks -Algorithm SHA256
Get-FileHash .\keystore.properties -Algorithm SHA256
```

与第二节表格比对。若 `.jks` 的哈希对不上，说明介质已损坏，立即重做该份备份。

再用 `keytool` 验证私钥确实可用（**这一步会在命令行留下口令，建议在离线机器上做**）：

```powershell
& "$env:JAVA_HOME\bin\keytool.exe" -list -v -keystore dshpet.jks -alias dshpet
```

预期输出包含 `PrivateKeyEntry` 与 `Certificate fingerprint (SHA-256)`。
该证书 DN 应为 `CN=DshPet, OU=Pet, O=DshPet, L=NA, ST=NA, C=CN`，
与已发布的 `DSH-Pet-android-v1.0.0-release.apk` 为同一张证书。

## 五、绝对禁止

- ❌ 删除或覆盖 `keystore/dshpet.jks`（即使已经做了备份）
- ❌ 用 keytool 重新生成同名 `.jks`（会得到一张新证书，旧包永久无法升级）
- ❌ 把 `.jks` / `.properties` / 加密包提交进 Git
- ❌ 把口令写回 `app/build.gradle.kts`、`TASK_STATE.md` 或任何会被提交的文件

## 六、状态

- [ ] 备份 A（离线介质）已完成，哈希已校验
- [ ] 备份 B（加密存档）已完成，上传至异地，哈希已校验

> 这两项需要人工在物理设备上执行，无法由程序代劳。
