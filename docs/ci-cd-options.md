# CI/CD 方案对比与建议

> 当前状态：GitHub Actions 构建 Android APK → GitHub Release（稳定）+ 尽力上传 Gitee（跨境常超时）。
> 以下是优化方向的调研结论。

## 一、国内 CI 平台对比（解决 APK 构建 + Gitee 上传的跨境问题）

| 平台 | 背景 | 免费额度 | Android 构建 | Docker 构建 | 国内访问 | 结论 |
| --- | --- | --- | --- | --- | --- | --- |
| **CODING CI** | 腾讯云 | 云原生构建免费额度（核时计费），0 成本上手 | ✅ 有 Flutter 打包实践（需升级 JDK 到 11+） | ✅ 支持 | ✅ 国内机器 | **首推**：成熟、国内快、文档全 |
| **GitCode** | CSDN + 华为云运营 | 需搭配华为云 CodeArts，体验版免费（50人内，构建 1800 分钟/月） | ✅ CodeArts Build 支持 | ✅ 支持 | ✅ 国内机器 | 备选：CodeArts 体验版免费，GitCode 本身 CI 需跳转到华为云 |
| **Gitee Go** | 码云 | 个人免费版**无构建插件** | ❌ | ❌ | ✅ | **放弃**：免费版不支持 |

### 推荐方案：CODING CI 构建 Android APK

1. 代码托管仍在 GitHub/Gitee（双远程）。
2. CODING CI 关联 Gitee 仓库（国内拉取快），推送 `v*` tag 触发。
3. 构建在国内机器执行 → 产物直接上传 Gitee 发行版（同国内网络，秒传）。
4. 同时 GitHub Actions 继续构建 → GitHub Release（两条链路互不干扰）。

好处：
- Gitee 发行版**稳定有包**（国内机器构建+上传，无跨境问题）。
- GitHub Release 也有包（海外用户）。
- CODING 免费额度足够个人项目使用。

## 二、Docker 镜像自动构建方案

当前后端通过服务器本地 `docker compose build` 构建。可改为 CI 构建镜像推送到仓库，1panel 直接拉取。

### 免费镜像仓库对比

| 仓库 | 免费额度 | 国内拉取 | 备注 |
| --- | --- | --- | --- |
| **阿里云 ACR 个人版** | 免费，上传/拉取免费 | ✅ 快 | 国内首选，需阿里云账号 |
| **GitHub Container Registry (GHCR)** | 免费，公开镜像无限 | ❌ 慢/不稳定 | 和 GitHub Actions 无缝集成 |
| **Docker Hub** | 无限公开仓库，1 个私有，100 pulls/小时（登录） | ❌ 慢 | 老牌，但国内需加速器 |
| **CODING 制品库** | 免费 | ✅ 快 | 如用 CODING CI，天然配合 |

### 推荐方案

**GitHub Actions 构建 Docker 镜像 → 推送到两个仓库：**
- `ghcr.io/<OWNER>/memoremind-backend:<tag>`（海外，使用 `GITHUB_TOKEN` 自动登录）
- `registry.cn-shenzhen.aliyuncs.com/<ACR_NAMESPACE>/<LEGACY_ACR_REPO>:<tag>`（国内，1panel 拉取快）

工作流：[.github/workflows/build-docker-image.yml](../.github/workflows/build-docker-image.yml)

部署用 compose：[backend-python/docker/docker-compose.ci.yml](../backend-python/docker/docker-compose.ci.yml)

触发条件：
- 推送 `main` 分支 → 构建 `main` 标签
- 推送 `v*` 标签 → 构建版本号标签 + `latest`

1panel 服务器只需 `docker compose -f docker-compose.ci.yml pull && up -d`，无需本地构建。

## 三、当前状态

1. ✅ **Android APK**：GitHub Actions 构建 → GitHub Release（稳定）+ 尽力上传 Gitee
2. ✅ **Docker 镜像**：GitHub Actions 构建 → GHCR + 阿里云 ACR（`<ACR_NAMESPACE>/<LEGACY_ACR_REPO>`），1panel 用 `docker-compose.ci.yml` 拉取部署
3. ⏳ **Gitee 稳定出包**（后续）：接入 CODING CI 从 Gitee 拉代码构建 APK 并上传 Gitee 发行版
