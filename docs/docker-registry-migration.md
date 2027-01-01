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
- 凭据为 Environment 级 secrets，Environment 名以 `.github/workflows/build-docker-image.yml` 中声明的 `<ACR_ENVIRONMENT>` 为准：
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

回退：把 `docker-compose.ci.yml` 的 `image:` 临时改为上一可用的 ACR tag（如 `20261107-<前一 commit 短 SHA>`，
可用 `docker images --digests` 或 ACR 控制台查看），或临时改回 `memoremind-backend:latest` 后 `up -d`。

## 事故记录：构建依赖漂移导致 celery worker 崩溃

切换当天，CI 新镜像启动后 `celery-worker` 立即退出，日志报
`VersionMismatch('Redis transport requires redis-py versions 6.1.0 or later. You have 5.0.8')`。

排查方法：

1. 先看 worker 日志（`docker logs memoremind-celery-worker`），确认是启动即崩还是运行时异常。
2. 对比新旧镜像的依赖基线：
   `docker run --rm --entrypoint pip <image> freeze`，两份 diff 后定位到差异包。
3. 实测差异：旧可用镜像 `kombu==5.6.2`，新镜像 `kombu==5.7.0`，其余 celery/redis 版本相同。

根因：`requirements.txt` 只钉了 `celery` 与 `redis`，**`kombu` 属于未钉的传递依赖**。
kombu 5.7.0 起强制要求 `redis-py>=6.1`，与项目固定的 `redis==5.0.8` 冲突 → worker 启动即崩。
同一份代码在不同日期构建会得到不同的依赖图，属于构建不确定性问题，与镜像仓库迁移无关。

修复：在 `requirements.txt` 钉死已实测可用的 `kombu==5.6.2`、`amqp==5.4.1`、`billiard==4.3.1`，
不升级 redis 大版本、不改业务代码。

经验：涉及运行时行为的核心传递依赖（celery 栈、ASGI/数据库驱动等）应显式钉版本；
CI 镜像每次构建后若 worker/beat 日志正常才算真正可用，不能只看容器 `Up`。

## 可复现构建：约束文件 constraints.txt

`backend-python/constraints.txt` 锁定全部运行时 Python 包版本，Dockerfile 安装方式为：

```bash
pip install -r requirements.txt -c constraints.txt
```

- `requirements.txt`：人类维护的直接依赖清单（只写"要什么"）。
- `constraints.txt`：锁定"具体装哪个版本"（含全部传递依赖），由验证通过的镜像 `pip freeze` 生成。
- 两者一起 `COPY`，改任一文件都会让安装层缓存失效，不存在"只改 constraints 却被缓存绕过"。

### 以后新增/升级依赖的标准流程（重要）

1. 修改 `backend-python/requirements.txt`（新增或调整直接依赖）。
2. 推送到分支，等在 CI 里构建出镜像（或本地 `docker build`）。
3. 从新镜像导出完整清单：
   ```bash
   docker run --rm --entrypoint pip <镜像> freeze
   ```
4. 用输出**整体覆盖** `constraints.txt` 的包列表部分（去掉 `pip`/`setuptools`/`wheel` 等构建工具），
   同时更新文件头注释里的镜像与 commit 信息。
5. 提交 `requirements.txt` + `constraints.txt` + 业务改动，CI 重建。
6. 切换后在容器内做一次一致性校验（必须无输出差异）：
   ```bash
   docker exec memoremind-fastapi pip freeze > /tmp/freeze.txt
   docker exec memoremind-fastapi pip check
   # 对比约束文件（注意包名大小写不敏感，可用 sort + diff 人工核对）
   ```
7. 服务器 `pull && up -d`，确认 `/health` 200、worker 日志 `ready.` 且无 `VersionMismatch`。

注意：不要用本机 venv 的 `pip freeze` 直接覆盖 `constraints.txt`。本机与镜像的基础镜像、平台轮子
可能不同（例如 `uvloop`、`httptools` 是否有轮子会改变解析结果），以**构建镜像内**的 freeze 为准。

### 可复现性的边界（现状）

已固定：同一 commit + 同一基础镜像 + 同一 pip 版本 → 同一套 Python 包版本。

仍可能漂移：

1. **基础镜像 `python:3.11-slim` 是滚动 tag**，上游更新会带来新的系统库与 pip 版本（当前镜像内 pip 24.0）。
   彻底固定应改为 digest 引用：`FROM python:3.11-slim@sha256:<digest>`。
2. **pip 自身版本**未固定，不同 pip 的解析策略可能变化（有 constraints 时影响很小，但仍非零）。
3. **系统级依赖**（apt 包、时区数据 `tzdata` 等）随基础镜像变化。
4. **PyPI 上的包被撤回（yank）或索引镜像（清华源）同步差异**。
5. 构建机架构差异（当前仅 linux/amd64）导致的轮子差异。

如需更强的可复现性，下一步可考虑：基础镜像改 digest、`pip install "pip==24.0"` 显式钉 pip、
以及 `--require-hashes`（需为每个包生成全量哈希并随平台轮子变化维护，成本较高，本项目暂未采用）。

## 遗留事项

- 旧仓库 `<ACR_NAMESPACE>/<LEGACY_ACR_REPO>` 的 MemoRemind 历史 tag 已于 2026-11-07 通过 ACR API 全部删除，
  该仓库现仅剩其他项目的 `8-jdk-alpine-custom`（**绝对不能删**）。
- 服务器上旧的本地构建镜像已清理，保留 `memoremind-backend:latest` 作为临时回退。
