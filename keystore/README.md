# keystore/ —— 签名材料（不进版本库）

此目录下的**全部文件**都已被 `.gitignore` 中的 `keystore/**` 排除，
不会进入 Git 历史，也不会被推送到远端。

## 内容

| 文件 | 作用 |
|---|---|
| `dshpet.jks` | APK 签名私钥（PKCS12 格式，虽扩展名是 `.jks`） |
| `keystore.properties` | 本地签名配置，含 store / key 口令 |
| `backup/` | 轮换前后的私钥与配置副本 |

## 口令轮换记录

- 2026-12-02：口令已轮换为 35 位随机串（字母数字）。
  - 轮换在副本上完成，原库仅被读取，未被就地修改。
  - 新旧库证书 SHA-256 指纹完全一致（见下），因此签名身份未变，
    已发布的 1.0.0 包仍可被新包正常覆盖升级。
  - 原库与旧配置备份于 `backup/`。

## 证书指纹（用于核对备份是否一致）

```
SHA-256: 6E:13:02:2C:55:B9:6B:C9:7C:4E:BE:1C:BF:F1:78:6D:D1:10:EA:D5:F4:3D:7C:E2:DE:1A:9F:01:32:B8:65:D5
DN     : CN=DshPet, OU=Pet, O=DshPet, L=NA, ST=NA, C=CN
算法   : SHA256withRSA / 2048-bit RSA
有效期 : 2026-11-29 → 2056-11-21
```

核对命令：

```powershell
keytool -list -v -keystore keystore\dshpet.jks -storepass <口令> |
  Select-String "SHA256:"
```

## 绝对禁止

1. **不要删除 `dshpet.jks`** —— 删除等于永久失去升级能力。
2. **不要用 keytool 重新生成同名 `.jks`** —— 会得到一张新证书，
   旧包将无法被新包覆盖，用户必须卸载重装。
3. **不要把本目录任何文件复制进版本库** —— 即使临时提交后删除，
   它们仍然留在 Git 对象库里。
4. **PKCS12 限制**：store 口令与 key 口令必须相同，
   keytool 会忽略单独的 `-destkeypass`。
