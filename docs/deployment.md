# 部署文档

MemoRemind 后端部署指南。

## 部署方式总览

项目提供 4 份 compose 文件，按是否本地构建、是否自带 MySQL/Redis 两两组合：

| 文件 | 镜像来源 | MySQL/Redis | 适用场景 |
| --- | --- | --- | --- |
| `docker/docker-compose.yml` | 本地构建 | 用 1panel 已有的 | 日常开发/临时改代码自测 |
| `docker/docker-compose.ci.yml` | 阿里云 ACR 拉取 | 用 1panel 已有的 | **生产部署（推荐，当前服务器实际使用）** |
| `docker/docker-compose.standalone.yml` | 本地构建 | 自带 | 全新环境自测 |
| `docker/docker-compose.standalone.ci.yml` | 阿里云 ACR 拉取 | 自带 | 全新环境生产部署 |

镜像地址：`registry.cn-shenzhen.aliyuncs.com/<ACR_NAMESPACE>/memoremind:main`（或版本号），由 GitHub Actions 构建推送（同时推送 GHCR `ghcr.io/<OWNER>/memoremind-backend`）；`<ACR_NAMESPACE>` 由部署机 `.env` 中的 `ALIYUN_ACR_NAMESPACE` 注入，不写入仓库。

## 前置要求

- Docker + Docker Compose
- MySQL 8.0+
- Redis

## 快速部署（1panel 网络模式，ACR 拉取）

1. 上传代码到服务器：

```bash
cd /code
git clone https://gitee.com/<OWNER>/memo-remind.git MemoRemind
cd MemoRemind/backend-python
```

2. 配置环境变量：

```bash
# 1panel 模式 compose 已内置 MySQL/Redis 等配置，可跳过本步
cp .env.example .env
# 编辑 .env，填入 MySQL、Redis、LLM 等配置
```

3. 若服务器上存在旧命名容器（ai-reminder-*），先清理避免容器名和端口冲突：

```bash
docker rm -f ai-reminder-fastapi ai-reminder-celery-beat ai-reminder-celery-worker
# 可选：删除旧镜像
docker rmi docker-fastapi docker-celery-beat docker-celery-worker
```

4. 拉取 CI 镜像并启动（服务器无需本地构建）：

```bash
docker compose -f docker/docker-compose.ci.yml pull
docker compose -f docker/docker-compose.ci.yml up -d
```

> 仅当需要本地改代码自测时，才改用 `docker compose -f docker/docker-compose.yml up -d --build`。

5. 查看日志：

```bash
docker compose -f docker/docker-compose.ci.yml logs -f fastapi
```

6. 访问：`http://服务器IP:8066`

镜像与容器命名：三个服务共用镜像 `registry.cn-shenzhen.aliyuncs.com/<ACR_NAMESPACE>/memoremind:main`，容器名分别为 `memoremind-fastapi`、`memoremind-celery-beat`、`memoremind-celery-worker`，编排项目名 `memoremind`。

## 1panel 面板编排（一键部署）

前提：代码已在服务器上（如 `/code/MemoRemind`，按上文 git clone）。

1. 确认 1panel 中 MySQL 容器名为 `mysql`、Redis 容器名为 `redis`，且都已加入 `1panel-network` 网络
2. 在 1panel「数据库」中已创建数据库 `ai_reminder` 和用户 `reminder_user`
3. **配置密码环境变量**：compose 中的 `MYSQL_PASSWORD` / `REDIS_PASSWORD` / `ADMIN_PASSWORD` 均通过环境变量注入。在 `backend-python/docker/` 目录创建 `.env` 文件（已被 .gitignore 忽略，不会入库）：

```bash
# backend-python/docker/.env
MYSQL_PASSWORD=你的MySQL密码
REDIS_PASSWORD=你的Redis密码
ADMIN_PASSWORD=你的管理员密码
ALIYUN_ACR_NAMESPACE=你的ACR命名空间
```

`docker compose` 会自动加载 compose 文件同目录下的 `.env`。注意 `.env` 中的密码必须与 1panel 中 MySQL 用户 `reminder_user`、Redis 的实际密码一致。

> 备份约定：`.env` 备份放在仓库目录之外（服务器为 `<BACKUP_DIR>/`，文件名带时间戳、权限 600），不要在仓库内留 `.env.bak*`。

4. 若服务器上存在旧命名容器（ai-reminder-*），先按上文步骤清理，避免容器名和 8066 端口冲突
5. 打开 1panel → 容器 → 编排 → 创建编排
6. 来源选择「路径」，选中 `/code/MemoRemind/backend-python/docker` 目录下的 `docker-compose.ci.yml`
7. 确认后 1panel 拉取 `registry.cn-shenzhen.aliyuncs.com/<ACR_NAMESPACE>/memoremind:main` 并启动 `memoremind-fastapi`、`memoremind-celery-beat`、`memoremind-celery-worker` 三个容器
8. 验证：宿主机内 `curl http://127.0.0.1:8066/health`；对外访问统一走 Nginx Proxy Manager 反代域名

端口说明：compose 只写 `"127.0.0.1:8066:8066"`，服务仅监听宿主机回环，公网访问统一走 Nginx Proxy Manager 反代（NPM 与后端同在 `1panel-network`，代理目标写容器名 `memoremind-fastapi:8066`）。写回 `"8066:8066"` 会让 Docker 在未禁用 IPv6 的主机上同时绑定 IPv4+IPv6，导致公网 IPv6 可直达本服务（已实测并收敛，勿改回）。

后续更新（ACR 拉取版，默认部署方式）：代码合并到 main 后 GitHub Actions 自动构建推送，服务器只需：

```bash
cd /code/MemoRemind/backend-python
git pull            # 或按部署脚本由本机 push 到 server remote 后 reset
docker compose -f docker/docker-compose.ci.yml pull
docker compose -f docker/docker-compose.ci.yml up -d
```

> 本地构建版仅用于开发自测：`docker compose -f docker/docker-compose.yml up -d --build`。

## 独立部署（自带 MySQL/Redis）

本地构建版：

```bash
cd backend-python
docker compose -f docker/docker-compose.standalone.yml up -d --build
```

CI 镜像版（免构建）：

```bash
cd backend-python
docker compose -f docker/docker-compose.standalone.ci.yml pull
docker compose -f docker/docker-compose.standalone.ci.yml up -d
```

## 数据库初始化

- 首次启动时 FastAPI 自动创建表（SQLAlchemy `create_all`）
- 如需手动初始化，执行 `sql/init.sql`
- 用户表字段迁移执行 `sql/migration_v2_user_config.sql`
- App 更新策略键值迁移执行 `sql/migration_v3_app_update.sql`（可选，全部留空即不做任何强制）

## 管理员初始化

- 环境变量 `ADMIN_USERNAME` 和 `ADMIN_PASSWORD` 决定默认管理员
- 首次启动自动创建

## 常用命令

```bash
# 重启
docker compose -f docker/docker-compose.ci.yml restart

# 更新到最新 CI 镜像
docker compose -f docker/docker-compose.ci.yml pull
docker compose -f docker/docker-compose.ci.yml up -d

# 停止
docker compose -f docker/docker-compose.ci.yml down
```

## 服务器只读副本重建与回滚备份

2027-01-01 历史脱敏完成后，部署机上的 `server/main` 仍是含脱敏前敏感历史的平行历史（68 个独有提交，与 gitee/main 无共同祖先），与「服务器是 gitee/main 的只读副本」的定位不符。因服务器未配置 gitee 凭据、无法自行 clone，采用等价流程重建：旧仓库整体改名备份 → 建空仓库 → 本机 `git push --force server main` 对齐清洗版 → 恢复不入库的 `.env` 真值 → 按 deploy skill 重启容器并做健康检查。

重建时发现清洗版 compose 使用 `${ALIYUN_ACR_NAMESPACE}` 插值，而 `backend-python/docker/.env` 缺该键，已从旧 compose 提取真值补入（值不出服务器、不打印、不入库）；其余真值原样恢复。容器重启后 `/health` 返回 200。

**回滚备份目录：`/code/MemoRemind.bak.20270101_133530`（保留，不要删除）**

| 项 | 说明 |
| --- | --- |
| 位置 | 部署机通用部署目录下，与 `/code/MemoRemind` 同级，改名保留而非删除 |
| 内容 | 旧 `.git`（68 个提交）、`backend-python/.env`、`backend-python/docker/.env`、`.venv` |
| 用途 | 后悔药：需回退到重写前历史或恢复旧 `.env` 真值时使用 |
| 风险 | 目录内 `.git` 仍含脱敏前的账号名、ACR 命名空间、内网 IP、旧镜像仓名等文本；位于内网、不对外公开 |
| 约定 | **服务器侧保留不删**；不得拷贝进仓库工作区、不得入库；对应 `.gitignore` 规则 `MemoRemind.bak.*/` |

清理条件：确认不再需要回滚后，由人工在服务器侧删除；删除前先确认新副本运行稳定、`.env` 真值已另行备份。
