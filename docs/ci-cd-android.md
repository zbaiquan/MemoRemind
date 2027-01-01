# Android APK 自动化构建与发布（CI/CD）

> 推送 `v*` 标签到 GitHub，GitHub Actions 自动构建 Android Release APK，发布到 **GitHub Release**，并**尽力而为**同步上传到 **Gitee 发行版**。

## 总览

构建只在 GitHub Actions 跑一次（美国 runner），产物同时分发：

| 平台 | 产物位置 | 可靠性 |
| --- | --- | --- |
| GitHub | [GitHub Releases](https://github.com/<OWNER>/MemoRemind/releases) | 主发布，稳定 |
| Gitee | [Gitee 发行版](https://gitee.com/<OWNER>/memo-remind/releases) | 尽力而为，跨境上传失败不阻塞 |

工作流：[.github/workflows/build-android-release.yml](../.github/workflows/build-android-release.yml)

> **为什么不用 Gitee Go？** Gitee 个人免费版不提供构建流水线插件，无法在 Gitee 侧独立构建。故采用 GitHub 构建 + 同步分发方案。Gitee 上传为 best-effort：超时（10 分钟）或失败自动跳过，不影响 GitHub Release。

构建产物：`memoremind-<版本>-release.apk` + `SHA256SUMS.txt` + `mapping-<版本>.txt`（仅 GitHub）。

## 版本号策略（versionName / versionCode）

安卓系统只认 **versionCode（整数）** 判断是否为新版，versionName 仅用于展示。
CI 构建时通过 `flutter build apk --build-name --build-number` 覆盖 pubspec.yaml 的版本字段：

- **versionCode** = `VERSION_CODE_BASE`（工作流顶部常量）+ `github.run_number`。
  每次运行工作流 run_number 自动 +1，**即使代码无改动 versionCode 也必然自增**，
  不会产生同 versionCode 的包。若 workflow 被删除重建导致 run_number 归零，需调大
  `VERSION_CODE_BASE`，保证 versionCode 大于任何已安装 APK。
- **versionName** 优先级：手动触发输入 > tag 去掉 `v` 前缀 > pubspec 版本名。
  例如推 tag `v1.0.3-rc6` → versionName 为 `1.0.3-rc6`。
- 构建后自动执行 `aapt dump badging` 校验，APK 清单内版本与预期不符则构建失败。
- 本地手动 `flutter build apk` 不经过 CI 时，仍取 pubspec.yaml 的 `version: x.y.z+n`。

## 触发方式

```bash
# 1. 确保在 main 且已拉最新
git checkout main && git pull

# 2. 打标签（语义化版本，如 v1.0.3）
git tag v1.0.3

# 3. 推送到 GitHub（Gitee 建议同步推送保持仓库一致）
git push github v1.0.3
git push gitee v1.0.3
```

只要推送到 GitHub 的标签以 `v` 开头即触发。

## 一次性配置

### GitHub 仓库 Secrets
`Settings → Secrets and variables → Actions`：

| Secret | 内容 | 必需 |
| --- | --- | --- |
| `KEYSTORE_BASE64` | 本地 `app-cross-platform/android/app/*.jks` 的 base64 | 否（不配则 debug 签名） |
| `KEY_ALIAS` / `KEY_PASSWORD` / `STORE_PASSWORD` | `key.properties` 中对应值 | 否 |
| `GITEE_TOKEN` | Gitee 私人令牌（`projects` 权限），用于上传 APK 到 Gitee 发行版 | 否（不配则只发 GitHub） |

### GitHub 仓库 Variables
| Variable | 内容 | 必需 |
| --- | --- | --- |
| `GITEE_OWNER` | Gitee 账号名，用于同步发行版到 Gitee（不写入仓库） | 否（不配则跳过 Gitee 同步） |
| `ASR_MODEL_BASE_URL` | 语音模型下载主源；留空则按 `github.repository_owner` 自动派生 | 否 |

> GitHub owner 由 workflow 的 `github.repository_owner` 动态注入到两版 App（`--dart-define=GITHUB_OWNER` / `-PgithubOwner`），仓库内不写死个人账号名。本地打包需对应传 `GITHUB_OWNER`、`ASR_MODEL_BASE_URL`。

生成 keystore base64（PowerShell）：
```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("app-cross-platform\android\app\upload-keystore.jks"))
```

> 完整的 JKS 生成、Secrets 配置、签名校验与风险清单见 [android-signing-jks.md](android-signing-jks.md)。

## 发新版本（自己操作）

1. main 已合并并推送双远程。
2. 打 tag 并推送到 github（gitee 同步）。
3. 等待构建（约 5-10 分钟）。
4. GitHub Release 必有包；Gitee 发行版若跨境上传成功则同步有包，否则仅 GitHub 有。

## 让 AI 发新版本（约定）

直接说：**"发一个新版本 v1.0.4"**，AI 会：

1. 检查本地未提交/未推送改动 → commit + push 双远程。
2. `git pull` 对齐 main。
3. 打 tag `v1.0.4`，推送到 github（+ gitee）。
4. 轮询 GitHub Actions 构建状态，验证 GitHub Release 产物。
5. 检查 Gitee 发行版是否同步成功（失败则说明跨境上传超时，不影响主发布）。

## 手动触发

GitHub Actions 页面 → Run workflow（`workflow_dispatch`），可填写 `version_name`
（如 `1.0.3-rc6`）覆盖 versionName；留空则取 pubspec 版本名。versionCode 始终自动递增。

## 工作流内部步骤

1. JDK 17 + Flutter stable（带缓存）
2. 写 `local.properties`，生成缺失的 Gradle wrapper
3. 可选 release 签名（否则 debug）
4. 解析版本：versionName（输入/tag/pubspec），versionCode = 基数 + run_number
5. `flutter build apk --release --build-name --build-number`
6. `aapt dump badging` 校验 APK 清单版本，不符则失败
7. 创建 GitHub Release 上传 APK + SHA256 + mapping
8. **尽力而为**：调 Gitee API 创建发行版并上传 APK + SHA256（`continue-on-error: true`，超时 10 分钟）

## 常见问题

**Q: GitHub Release 有包但 Gitee 没有？**
A：跨境上传超时或失败，属预期。Gitee 仅作加速镜像，以 GitHub Release 为准。可稍后手动重跑该步骤或手动上传。

**Q: 构建成功但 APK 是 debug 签名？**
A：未配置 `KEYSTORE_BASE64` 等密钥。配置后重新打 tag。

**Q: 安装 APK 提示"解析失败：安装包没有签名文件"？**
A：APK 缺少有效的签名块（通常是 v2/v3 签名），Android 7.0+ 拒绝安装。
- **根因**：CI 中未配置 release 签名密钥，且 debug 签名在 AGP 9.x + targetSdk 36 下未生成 v2 签名。
- **已修复**：CI 工作流在无 release 密钥时会自动生成一次性自签名 keystore，并显式启用 v1/v2/v3 签名。
- **建议**：在 GitHub Secrets 中配置正式的 release 签名密钥（`KEYSTORE_BASE64`、`KEY_ALIAS`、`KEY_PASSWORD`、`STORE_PASSWORD`），避免使用自签名证书。
- **注意**：自签名证书的 APK 无法覆盖安装由其他证书签名的同包名应用（签名不一致），需先卸载旧版。

**Q: 如何删除测试 tag？**
```bash
git tag -d v1.0.3-rc1
git push gitee :refs/tags/v1.0.3-rc1
git push github :refs/tags/v1.0.3-rc1
```
（Release 页面需手动删除对应发行版）
