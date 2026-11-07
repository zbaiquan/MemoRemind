# 容器镜像仓库迁移：ACR 专属仓库 + 编排安全修复

日期：2026-11-07

## 背景

MemoRemind 的 CI 曾误把镜像推送到另一个项目的阿里云 ACR 仓库
`registry.cn-shenzhen.aliyuncs.com/<ACR_NAMESPACE>/<LEGACY_ACR_REPO>`，与 MemoRemind 无关的
镜像共用一个仓库，既难管理也存在误删他人镜像的风险。

## 决策

1. MemoRemind 镜像统一推送到专属仓库 **`<ACR_NAMESPACE>/memoremind`**（阿里云 ACR 深圳个人版，私有）。
2. 服务器改为**拉取 CI 镜像**运行，不再在服务器本地构建。
3. 修正 `docker-compose.ci.yml` 两处与生产配置不一致的安全回退。

## 变更清单

| 文件 | 变更 |
| --- | --- |
| `.github/workflows/build-docker-image.yml` | ACR 推送目标 `<registry>/<namespace>/memoremind` |
| `.github/workflows/acr-cleanup.yml` | 清理目标同步改为 `memoremind`；移除其他项目 tag 的硬保护 |
| `backend-python/docker/docker-compose.ci.yml` | 镜像改为 `<ACR_NAMESPACE>/memoremind:main`；`APP_SECRET_KEY=${APP_SECRET_KEY}`；端口收敛为 `127.0.0.1:8066:8066` |
| `backend-python/docker/docker-compose.standalone.ci.yml` | 镜像改为 `<ACR_NAMESPACE>/memoremind:main` |
| `.trae/skills/deploy-test-server/scripts/deploy.py` | 部署流程改为 `docker compose -f docker-compose.ci.yml pull && up -d`，去掉本地 `--build` |
| `docs/deployment.md`、`docs/ci-cd-options.md` | 镜像地址与默认部署方式同步更新 |

## CI 与凭据的实际配置

- **仓库名不在任何 GitHub 变量里**：`memoremind` 是 workflow 内的硬编码字符串，
  因此迁移无需用户改动 GitHub 配置；如以后改名，需同步修改 workflow ×2、compose ×2 与文档。
- 凭据为 Environment 级 secrets，Environment 名为「阿里云Docker镜像仓库」：
  `ALIYUN_ACR_REGISTRY`、`ALIYUN_ACR_NAMESPACE`、`ALIYUN_ACR_USERNAME`、`ALIYUN_ACR_PASSWORD`。
  ACR 固定密码凭据是**命名空间级通用**的，对新仓库天然具备 pull/push 权限，无需重建。
- 标签规则不变：`main` 分支 → `main` + `日期-SHA`；`v*` 标签 → 版本号 + `latest`。
  ACR 推送直接复用 GHCR metadata 的 tag 列表，不手工推导。
- GHCR 仍保留：`ghcr.io/<owner>/memoremind-backend`。

## 服务器编排终态

- 编排文件：`backend-python/docker/docker-compose.ci.yml`，项目名 `memoremind`
- 镜像：`registry.cn-shenzhen.aliyuncs.com/<ACR_NAMESPACE>/memoremind:main`（滚动 tag）
- 容器：`memoremind-fastapi`、`memoremind-celery-beat`、`memoremind-celery-worker`
- 端口：仅 `127.0.0.1:8066:8066` 回环映射，公网统一走 Nginx Proxy Manager 反代
- 日志卷：`../logs:/app/logs`（bind mount，与本地构建版一致）
- 环境变量：compose 同目录 `.env`（已 gitignore），含 `MYSQL_PASSWORD`、`REDIS_PASSWORD`、
  `ADMIN_PASSWORD`、`APP_SECRET_KEY`

日常更新：

```bash
cd /code/MemoRemind/backend-python
docker compose -f docker/docker-compose.ci.yml pull
docker compose -f docker/docker-compose.ci.yml up -d
```

或使用 `.trae/skills/deploy-test-server/scripts/deploy.py`（本机推送代码 → 服务器 reset → pull → up -d → 健康检查）。

回退：`docker-compose.ci.yml` 的 `image:` 临时改为上一可用 tag（如 `1.2.2-rc2`）后 `up -d`。

## 遗留事项

- 旧仓库 `<ACR_NAMESPACE>/<LEGACY_ACR_REPO>` 仍残留 MemoRemind 的历史 tag（`main`、`latest`、`1.2.2-rc2`
  及若干 `2026xxxx-<sha>`），需在 ACR 控制台手工删除。
  **该仓库内 `8-jdk-alpine-custom` 属其他项目，绝对不能删。**
- 服务器上旧的本地构建镜像 `memoremind-backend:*` 与悬空镜像可清理，但须保留至少一个可用回退镜像。
