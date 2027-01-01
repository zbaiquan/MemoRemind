# MemoRemind Android JKS签名证书生成 + GitHub CI签名配置全流程文档

> 适用项目：MemoRemind（Flutter Android，包名 `com.zbaiquan.memoremind`）
> 适用环境：GitHub Actions CI（`.github/workflows/build-android-release.yml`）
> 文档目标：从「CI 每次随机自签名、无法覆盖升级」切换到「固定开发者 JKS 签名、可覆盖升级」

---

## 0. 前置说明 & 环境要求

**环境要求**：Java 8 / Java 17 / Java 25 均可，只要系统 PATH 能找到 `keytool` 命令即可（keytool 是 JDK 自带工具，三个版本的命令参数完全兼容）。不强制要求 Java 25。

**区分概念**：Android App 签名是**开发者自签名证书**，不是第三方 CA 证书，**不需要花钱申请**，不需要向任何机构提交材料。它的作用只有一个：证明「这个 APK 出自同一位开发者」。

**目标收益**：同一套 JKS 打包出来的 APK，只要包名不变（`com.zbaiquan.memoremind`），新版本可以**直接覆盖安装升级**，无需卸载旧包、无需重新配置服务器地址和账号。

**两套方案现状**：

- 当前 CI 兜底方案（rc7 及之前在用）：CI 没配齐 Secrets 时，工作流现场用 keytool 生成一份**一次性临时自签名 keystore**。该证书每次 CI 运行都是全新随机生成的，所以每次的包签名都不一样，安卓判定为「不同开发者的应用」，拒绝覆盖安装。
- 本次配置目标：本地生成一份固定 JKS，上传到 GitHub Secrets，CI 每次都用这同一份 JKS 签名，签名永远一致，可覆盖升级。

> [!CAUTION]
> ⚠️【高危重点】**JKS 文件 + 两个密码一旦丢失，这个包名（com.zbaiquan.memoremind）将永久无法更新升级**，只能改包名重新发布（老用户数据无法迁移）。生成后务必至少做 **2 份异地备份**（本地电脑 + 私有云盘/U盘），密码与文件分开存放！

---

## 1. 检查本地 keytool 是否可用

打开终端（PowerShell / CMD 均可），执行：

```powershell
keytool -version
```

**输出示例**（只要能看到版本号即可继续，版本号不同无所谓）：

```text
keytool 17.0.12
```

**如果提示 `不是内部或外部命令` / `command not found`**，两种解法任选：

1. 找到 JDK 安装目录下的 `bin` 文件夹（例如 `C:\Program Files\Java\jdk-17\bin`），用完整路径调用：`"C:\Program Files\Java\jdk-17\bin\keytool.exe" -version`
2. 把该 `bin` 目录加入系统环境变量 `PATH`，重开终端后再执行 `keytool -version`

> ⚠️【重点】Flutter 开发机一定装过 JDK（Android Studio 自带 JBR，路径一般在 `C:\Program Files\Android\Android Studio\jbr\bin`），找不到 keytool 时优先去这个目录看。

---

## 2. 本地生成 .jks 密钥库文件

### 2.1 keytool 完整命令（适配 Java 8 / 17 / 25）

在终端执行（Windows / macOS / Linux 命令完全相同）：

```bash
keytool -genkeypair -v -keystore memoremind.jks -alias memoremind -keyalg RSA -keysize 2048 -validity 10000 -storetype JKS
```

**参数逐项说明**：

| 参数 | 含义 |
| --- | --- |
| `-genkeypair` | 生成一对密钥（私钥+公钥证书） |
| `-v` | 输出详细过程 |
| `-keystore memoremind.jks` | 生成的密钥库文件名（当前目录下） |
| `-alias memoremind` | 密钥别名（**这就是后面的 KEY_ALIAS**，自己起名，记住它） |
| `-keyalg RSA` | 密钥算法 RSA |
| `-keysize 2048` | 密钥长度 2048 位（安卓官方推荐下限） |
| `-validity 10000` | 证书有效期 10000 天（约 27 年） |
| `-storetype JKS` | 强制使用 JKS 格式（见下方重点） |

执行后会**交互式提问**，依次要求输入：

```text
输入密钥库口令:            ← store 密码（JKS 文件本身的密码）
再次输入新口令:
您的名字与姓氏是什么?      ← 随便填，例如 MemoRemind Dev
您的组织单位名称是什么?    ← 随便填
您的组织名称是什么?        ← 随便填
您所在的城市或区域名称是什么? ← 随便填
您所在的省/市/自治区名称是什么? ← 随便填
该单位的双字母国家/地区代码是什么? ← 例如 CN
...是否正确? [否]:         ← 输入 y 回车
输入 <memoremind> 的密钥口令
        (如果和密钥库口令相同, 按回车):   ← key 密码，建议直接回车与 store 密码保持一致
```

> ⚠️【重点】**有效期建议 10000 天**。谷歌要求 2033 年后仍需有效的证书期，10000 天足够覆盖 App 生命周期；有效期过短到期后同样无法覆盖升级。
>
> ⚠️【重点】**姓名、组织、城市等信息可以随便填写**，仅用于证书展示，不影响安装、不影响上架、不影响任何功能。
>
> ⚠️【重点】**两个密码**：store 密码（JKS 文件本身）和 key 密码（别名密钥）。可以相同也可以不同，**推荐设为相同**（少记一个），但无论哪种都**必须用密码管理器或离线笔记记录保存**！
>
> ⚠️【重点】**必须显式加 `-storetype JKS`**。Java 9 及以上版本 keytool 默认生成 PKCS12 格式，而本项目 CI 与 Gradle 配置中写死 `storeType=jks`，格式不匹配会导致 CI 构建直接报错。
>
> ⚠️【重点】生成过程中新版 JDK 可能提示「JKS 密钥库使用专用格式，建议迁移到 PKCS12」的警告，**忽略即可**，不要迁移格式。

### 2.2 生成完成后文件说明

当前目录下得到文件：`memoremind.jks`（几 KB 大小）。

- 用途：它是这个 App 的「开发商身份证」，之后每一个正式版 APK 都用它签名；
- **备份要求（高危）**：立即复制至少 2 份到不同物理位置（例如：电脑本地一份 + 私有云盘/加密 U 盘一份）；
- **绝对禁止**：提交进 Git 仓库、发到群聊、邮件明文传输。

---

## 3. 将 jks 文件转为 Base64 字符串（用于 KEYSTORE_BASE64）

GitHub Secrets 只能存文本，需要把二进制的 JKS 转成 Base64 单行字符串。按你的操作系统选一套命令：

**Windows PowerShell**（在 JKS 所在目录执行）：

```powershell
[IO.File]::WriteAllText("$PWD\keystore.b64.txt", [Convert]::ToBase64String([IO.File]::ReadAllBytes("$PWD\memoremind.jks")))
notepad keystore.b64.txt
```

**Linux**：

```bash
base64 -w 0 memoremind.jks > keystore.b64.txt
cat keystore.b64.txt
```

**macOS**：

```bash
base64 -i memoremind.jks | tr -d '\n' > keystore.b64.txt
cat keystore.b64.txt
```

转换后用文本编辑器打开 `keystore.b64.txt`，**全选复制**里面的内容，这就是要粘贴到 GitHub Secret 的值。

> ⚠️【重点】转换结果**必须是单行字符串**，不能带换行、空格。上面的命令已保证单行；复制时用编辑器的「全选」，不要手动拖选，避免引入首尾空格或换行符。CI 端是 `base64 -d` 解码，混入非法字符会导致解码失败、构建报错。
>
> ⚠️【重点】`keystore.b64.txt` 与 `memoremind.jks` **都不要把内容提交到 Git 仓库**！Base64 只是编码不是加密，任何人拿到都能还原出 JKS。它只应该出现在 GitHub Secrets 里。（本项目 `.gitignore` 已忽略 `*.jks` / `key.properties`，但 `keystore.b64.txt` 这类自定义文件名需自行留意。）

---

## 4. 四项 Secret 清单定义

| Secret 名称 | 含义 | 取值来源 |
| --- | --- | --- |
| `KEYSTORE_BASE64` | JKS 文件的 Base64 单行字符串 | 第 3 节生成的 `keystore.b64.txt` 全文 |
| `KEY_ALIAS` | 密钥别名 | 第 2 节命令中 `-alias` 后填的名字，本文示例为 `memoremind` |
| `KEY_PASSWORD` | 密钥条目（别名）的密码 | 第 2 节交互中设置的 key 密码（若按了回车则与 store 密码相同） |
| `STORE_PASSWORD` | JKS 密钥库文件密码 | 第 2 节交互中第一个输入的 store 密码 |

> ⚠️【重点】4 个名称**严格区分大小写**，必须与上表完全一致——它们与本项目 CI 工作流 `.github/workflows/build-android-release.yml` 中的 `secrets.KEYSTORE_BASE64` / `secrets.KEY_ALIAS` / `secrets.KEY_PASSWORD` / `secrets.STORE_PASSWORD` 一一对应。

---

## 5. 在 GitHub 仓库配置 Actions Secrets 详细操作步骤

1. 浏览器打开仓库主页：`https://github.com/<OWNER>/MemoRemind`
2. 点击顶部菜单 **Settings**（仓库设置，不是个人账户设置）
3. 左侧边栏展开 **Secrets and variables** → 点击 **Actions**
4. 点击右上角 **New repository secret** 按钮
5. 在 **Name*** 输入框填写 Secret 名称（如 `KEYSTORE_BASE64`），在 **Secret*** 输入框粘贴对应值
6. 点击 **Add secret** 保存
7. 重复 4-6 步，把第 4 节的 4 个 Secret **逐个添加完成**
8. 添加完成后，列表页应能看到 4 条记录（只能看到名称，看不到值，属正常）

> ⚠️【重点】GitHub Secrets 的输入框**不回显明文，保存后永远无法再次查看**。粘贴前确保本地已备份原值（JKS 文件 + 密码记录在手，Base64 随时可以重新生成）。
>
> ⚠️【重点】Secret **名称大小写必须完全一致**。如果写错（例如 `Keystore_Base64`），CI 读不到值，不会报错，而是**静默回退到兜底临时自签名**，打出来的包依然无法覆盖升级——这是最隐蔽的坑。
>
> ⚠️【重点】本项目的 4 个签名 Secret 配置在 **仓库级 Secrets** 即可（不是 Environment，不是 Dependabot，不是 Codespaces）。注意区分：阿里云镜像仓库的 Secret 才需要挂在 workflow 声明的 `<ACR_ENVIRONMENT>` Environment 下，签名 Secret 不要挂错位置。

---

## 6. CI Workflow 逻辑说明

本项目的签名逻辑已内置在 `.github/workflows/build-android-release.yml` 与 `app-cross-platform/android/app/build.gradle.kts` 中，**无需修改任何代码**，配好 Secrets 即自动生效。完整逻辑如下：

**第 1 步 · CI 注入 JKS（Setup release signing 步骤）**

CI 运行时先判断 4 个 Secret 是否**全部**配置（`KEYSTORE_BASE64` / `KEY_ALIAS` / `KEY_PASSWORD` / `STORE_PASSWORD` 缺一不可）：

- **4 个全部存在** → 执行 `base64 -d` 还原出 `android/app/upload-keystore.jks`，并生成 `android/key.properties`（内容含 alias、两个密码、storeFile 路径、storeType=jks），日志输出 `Using configured release keystore (release-signed APK)`；
- **任一缺失** → CI 现场执行 `keytool -genkeypair` 生成一次性临时自签名 keystore（别名 `memoremind-ci`），日志输出 `Release signing secrets not fully set, generating temporary self-signed keystore`，自动回退到兜底方案。

**第 2 步 · Gradle 选择签名配置（build.gradle.kts）**

- `android/key.properties` 文件存在（无论来自固定 JKS 还是临时自签名）→ 创建 `release` 签名配置完成签名，已显式启用 v1 + v2 + v3 签名方案；
- CI 两条路径都会生成该文件，因此 release 包一定带有有效签名块，不会再出现「安装包没有签名文件」的错误。

**第 3 步 · 触发方式不变**

打 `v*` 格式 tag 推送即触发构建，版本号逻辑与之前一致（versionName 取 tag，versionCode = 基数 + run_number 自动递增）。

**第 4 步 · 构建后自动校验（Verify APK signature 步骤）**

CI 调用 Android SDK 自带 `apksigner verify --verbose --print-certs` 输出 v1/v2/v3 签名验证结果和证书 SHA-256 指纹；**v2 校验不通过则构建直接失败**（Android 7.0+ 含 Android 16 强制要求 v2 及以上）。日志中的证书指纹可与本地 JKS 指纹比对，确认用的是固定 JKS。

> ⚠️【重点】**判断 CI 是否成功读取了固定 JKS（而非走兜底）的两个方法**：
> 1. 打开 Actions 运行日志，展开 **Setup release signing** 步骤：看到 `Using configured release keystore (release-signed APK)` 即固定签名成功；看到 `generating temporary self-signed keystore` 说明 Secrets 没配齐（检查 4 个名称大小写）。
> 2. 展开 **Verify APK signature** 步骤，复制输出中的 `SHA-256 digest`，与本地执行 `keytool -list -v -keystore memoremind.jks` 输出的 SHA256 指纹对比，**一致即证明是同一证书**。

---

## 7. 测试验证流程

**第 1 步：打新 tag 触发 CI**

```bash
git tag v1.0.4
git push github v1.0.4
git push gitee v1.0.4
```

**第 2 步：等待构建完成并下载 APK**

打开 `https://github.com/<OWNER>/MemoRemind/actions`，等 `Build & Release Android APK` 变绿，然后从 Release 页 `https://github.com/<OWNER>/MemoRemind/releases/tag/v1.0.4` 下载 `memoremind-v1.0.4-release.apk`。

（先在 Actions 日志里按第 6 节的方法确认 `Using release keystore`，再下载。）

**第 3 步：本地 apksigner 验证签名**

`apksigner` 在 Android SDK 的 build-tools 目录下，完整路径示例（按本机实际版本号调整）：

```powershell
# Windows
& "$env:LOCALAPPDATA\Android\Sdk\build-tools\36.0.0\apksigner.bat" verify --verbose --print-certs memoremind-v1.0.4-release.apk
```

```bash
# Linux / macOS
~/Android/Sdk/build-tools/36.0.0/apksigner verify --verbose --print-certs memoremind-v1.0.4-release.apk
```

同时打印本地 JKS 的证书指纹用于比对：

```bash
keytool -list -v -keystore memoremind.jks -alias memoremind
```

**第 4 步：确认输出**

期望 apksigner 输出：

```text
Verified using v1 scheme (JAR signing): true
Verified using v2 scheme (APK Signature Scheme v2): true
Verified using v3 scheme (APK Signature Scheme v3): true
```

> ⚠️【重点】**v2 必须为 true**——这是 Android 7.0+（含 Android 16）允许安装的硬性条件；本项目已在 Gradle 中显式启用 v1 + v2 + v3，所以正式包三项都应输出 true（v1 兼容老设备，v3 支持密钥轮换）。同时核对 apksigner 打印的证书 SHA-256 指纹与本地 JKS 指纹**完全一致**。
>
> ⚠️【重点】**覆盖安装验证**：手机上先装着旧的临时自签名包时，新包因证书不同会提示签名冲突，**这是最后一次需要卸载重装**。卸载旧包装上新包后，之后所有用同一 JKS 签名的版本都可直接覆盖升级。

---

## 8. 两套签名方案对比表

| 方案 | 签名来源 | 升级能力 | 适用场景 |
| ---- | ---- | ---- | ---- |
| CI 临时自签名（兜底，rc7 及之前的方案） | CI 每次运行时现场用 keytool 生成一次性自签名证书（别名 memoremind-ci） | 每次包签名都不一样，**无法覆盖安装，必须卸载重装** | 短期测试、验证 Android 16 安装问题 |
| 固定 JKS 正式签名（本次配置目标） | 开发者本地一次性生成、固定不变的 `memoremind.jks` | 同包名**可直接覆盖升级**，证书指纹永久一致 | 长期内测、正式版本迭代 |

---

## 9. 风险清单 & 踩坑注意事项（重点高亮）

> [!CAUTION]
> ⚠️ **风险 1：JKS 文件丢失 = 包名报废**。至少保留 2 份异地备份（本地电脑 + 私有云盘/加密 U 盘），文件与密码分开存。丢失后没有任何官方找回途径，只能换包名重新发布。

> [!CAUTION]
> ⚠️ **风险 2：密码不要使用简单弱密码**（如 123456、admin 之类），妥善保管，不要发给任何人，不要写进任何会入库的文件。

⚠️ **风险 3：Secret 名称大小写不能写错（4 个缺一不可）**。写错或漏配不会报错，CI 会静默进入兜底临时自签名模式——表现为「构建成功但 APK 装不上/无法覆盖」。排查方法见第 6 节的日志判断法。

⚠️ **风险 4：Base64 字符串不能带换行/空格**，否则 CI 端 `base64 -d` 解码失败，`flutter build apk` 直接报错中断。若 CI 在 Setup release signing 步骤报错，优先怀疑这一点。

⚠️ **风险 5：一旦切换到固定 JKS，旧证书签名的 APK 无法覆盖升级**（含所有临时自签名/debug 签名的历史包）。切换当次需要全量卸载旧包，只此一次。

⚠️ **风险 6：后续若上架 Google Play，会涉及 Play App Signing 托管签名机制**（Google 持有最终分发签名，本地 JKS 变为「上传密钥」），与本方案不是同一个东西，届时单独处理，不影响当前局域网/直链分发场景。

---

## 10. 附录：常用排查命令

**查看 JKS 密钥库信息与证书指纹**（输密码后执行）：

```bash
keytool -list -v -keystore memoremind.jks
```

**查看指定别名的详细信息**：

```bash
keytool -list -v -keystore memoremind.jks -alias memoremind
```

**校验 APK 签名方案并打印证书指纹**：

```bash
apksigner verify --verbose --print-certs memoremind-v1.0.4-release.apk
```

**只看 APK 的签名证书 SHA-256（配合 grep 快速比对）**：

```bash
apksigner verify --print-certs memoremind-v1.0.4-release.apk | findstr SHA-256
```

```bash
# Linux / macOS
apksigner verify --print-certs memoremind-v1.0.4-release.apk | grep SHA-256
```

**查看 APK 的 versionName / versionCode（确认与 CI 预期一致）**：

```bash
aapt dump badging memoremind-v1.0.4-release.apk | head -1
```

> ⚠️【重点】`apksigner` 与 `aapt` 都位于 Android SDK 的 `build-tools/<版本号>/` 目录下（Windows 一般在 `%LOCALAPPDATA%\Android\Sdk\build-tools\`）；命令不在 PATH 时用完整路径调用。
