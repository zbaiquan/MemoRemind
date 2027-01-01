---
name: release-android-app
description: Release a new MemoRemind Android APK by merging to main, pushing both gitee and github remotes, tagging v*, then verifying GitHub Actions builds and APK signing. Use when the user says 发版, 发新版本, 打tag, release APK, 发布安卓包, or publish a new Android version. Do not use for LAN server container deploys, that is deploy-test-server.
---

# 安卓 App 发版与构建验证（GitHub Actions）

把代码合并到 main、推双远程、打 `v*` tag 触发 CI，然后验证 APK 构建结果与签名。
APK 是正式发版渠道；同一 tag 还会顺带触发后端镜像构建（GHCR + 阿里云 ACR）。

> 安全约定：不在本文件记录任何密码/密钥/内网地址/个人账号名（见根目录 AGENTS.md）。
> 签名 JKS 只存在于开发者本地与 GitHub Secrets，脚本只读取 APK 内的公开证书做指纹比对。
> 本地运行校验脚本前需设置环境变量 `GITHUB_OWNER`（仓库内不写死账号名）。

## 执行顺序

1. **确认工作区状态**：`git status` 干净；若改动在功能分支（如 `debug/*`、`feature/*`），
   先 `git checkout main && git merge --no-ff <分支>`（用 merge commit，保留分支轨迹）。
2. **推送 main 到双远程**：
   - `git push gitee main`
   - `git push github main`；直连失败（SSL/超时）时不改配置，改用
     `git -c http.proxy=http://127.0.0.1:7897 push github main`（Clash 代理未必常开，失败可重试）
3. **打 tag 并推送双远程**（tag 名即版本号来源，必须 `v` 开头）：

   ```powershell
   git tag v1.0.5
   git push gitee v1.0.5
   git -c http.proxy=http://127.0.0.1:7897 push github v1.0.5
   ```

4. **轮询两个 workflow 直到完成**（APK 构建约 5-8 分钟，镜像约 2-4 分钟）。用脚本：

   ```powershell
   $env:GITHUB_OWNER="<你的GitHub账号名>"
   python .trae/skills/release-android-app/scripts/check-builds.py --tag v1.0.5 --wait
   ```

   关注两条：`Build & Release Android APK`（必须 success）与 `Build and Push Docker Image`（tag 构建，
   ACR 跨境偶尔失败，main 镜像构建成功即可更新服务器，不阻塞 APK 发版）。
5. **验证 APK 产物与签名**（关键，防止静默走了兜底临时自签名）：

   ```powershell
   python .trae/skills/release-android-app/scripts/verify-apk.py --tag v1.0.5
   ```

   脚本从 GitHub Release 下载 APK，解析签名者证书并输出 Subject、有效期、SHA-256/SHA-1 指纹。
   - 输出 **检测到 CI 兜底临时自签名（CN 含 MemoRemind CI）→ 失败**：说明 4 个签名 Secret 没配齐，
     去仓库 Settings → Secrets 排查名称大小写，重打/移动 tag 重跑。
   - 输出固定 JKS 证书 → 让用户与本地 `keytool -list -v -keystore memoremind.jks` 的 SHA-256 比对确认。
   - 本机 GitHub 不通时脚本支持 `--proxy http://127.0.0.1:7897`，也支持 `--apk <本地路径>` 离线解析。
6. **汇报**：APK 的 versionName/versionCode、签名者指纹、Release 链接
   （`https://github.com/<OWNER>/MemoRemind/releases/tag/<tag>`）、Gitee 发行版是否同步成功、
   镜像构建结果。提示用户覆盖安装注意事项（见下）。

## 版本规则（不要重新探测）

- 工作流：`.github/workflows/build-android-release.yml`（APK）、`build-docker-image.yml`（镜像）
- versionName：tag 去掉 `v` 前缀（`v1.0.3-rc6` → `1.0.3-rc6`）；手动触发可输入覆盖
- versionCode = `VERSION_CODE_BASE`(当前 10) + `github.run_number`，每次运行必自增；
  workflow 被删除重建导致 run_number 归零时才需要调大基数
- CI 已内置校验步骤：`Verify APK versionName/versionCode`（aapt badging）与
  `Verify APK signature`（apksigner，v2 必须 true，适配 Android 16），任一失败构建直接红
- Release 资产命名：`memoremind-<tag>-release.apk`、`SHA256SUMS.txt`、`mapping-<tag>.txt`
- Gitee 发行版上传是 best-effort（跨境常超时），不阻塞发版，以 GitHub Release 为准

## 签名事实

- 4 个仓库级 Secret：`KEYSTORE_BASE64` / `KEY_ALIAS` / `KEY_PASSWORD` / `STORE_PASSWORD`，缺一即兜底
- 兜底路径 CI 现场生成一次性 keystore，日志标志 `generating temporary self-signed keystore`，
  证书 CN 为 `MemoRemind CI`；固定 JKS 路径日志标志 `Using configured release keystore`
- 同一 JKS 签名 + versionCode 更大 → 可直接覆盖安装；切换签名证书的当次必须卸载重装
- 详细签名配置文档：`docs/android-signing-jks.md`

## 何时不要用

- 只更新局域网服务器容器：用 `deploy-test-server`（服务器拉 main 镜像即可，不必发版）
- 改了签名 Secret/JKS 本身：先发一个 tag，用 verify-apk.py 确认指纹后再通知用户安装
- tag 打错需要删除：本地 `git tag -d <tag>`，双远程
  `git push <remote> :refs/tags/<tag>`，GitHub/Gitee 的 Release 页面残留需用户手动删
