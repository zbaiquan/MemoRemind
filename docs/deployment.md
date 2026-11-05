# 部署文档

MemoRemind 后端部署指南。

## 部署方式总览

项目提供 4 份 compose 文件，按是否本地构建、是否自带 MySQL/Redis 两两组合：

| 文件 | 镜像来源 | MySQL/Redis | 适用场景 |
| --- | --- | --- | --- |
| `docker/docker-compose.yml` | 本地构建 | 用 1panel 已有的 | 日常开发/临时改代码自测 |
| `docker/docker-compose.ci.yml` | 阿里云 ACR 拉取 | 用 1panel 已有的 | 生产部署，免本地构建 |
| `docker/docker-compose.standalone.yml` | 本地构建 | 自带 | 全新环境自测 |
| `docker/docker-compose.standalone.ci.yml` | 阿里云 ACR 拉取 | 自带 | 全新环境生产部署 |

镜像地址：`registry.cn-shenzhen.aliyuncs.com/<ACR_NAMESPACE>/<LEGACY_ACR_REPO>:main`（或版本号）

## 前置要求

- Docker + Docker Compose
- MySQL 8.0+
- Redis

## 快速部署（1panel 网络模式）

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

4. 构建并启动：

```bash
docker compose -f docker/docker-compose.yml up -d --build
```

5. 查看日志：

```bash
docker compose -f docker/docker-compose.yml logs -f fastapi
```

6. 访问：`http://服务器IP:8066`

镜像与容器命名：三个服务共用镜像 `memoremind-backend:latest`，容器名分别为 `memoremind-fastapi`、`memoremind-celery-beat`、`memoremind-celery-worker`，编排项目名 `memoremind`。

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
```

`docker compose` 会自动加载 compose 文件同目录下的 `.env`。注意 `.env` 中的密码必须与 1panel 中 MySQL 用户 `reminder_user`、Redis 的实际密码一致。

> 备份约定：`.env` 备份放在仓库目录之外（服务器为 `<SERVER_PATH>`，文件名带时间戳、权限 600），不要在仓库内留 `.env.bak*`。

4. 若服务器上存在旧命名容器（ai-reminder-*），先按上文步骤清理，避免容器名和 8066 端口冲突
5. 打开 1panel → 容器 → 编排 → 创建编排
6. 来源选择「路径」，选中 `/code/MemoRemind/backend-python/docker` 目录（内含 docker-compose.yml）
7. 确认后 1panel 自动构建镜像 `memoremind-backend:latest` 并启动 `memoremind-fastapi`、`memoremind-celery-beat`、`memoremind-celery-worker` 三个容器
8. 访问 `http://服务器IP:8066`；IPv6 访问 `http://[IPv6地址]:8066`

IPv6 说明：compose 中只保留 `"8066:8066"` 普通映射即可，Docker（开启 ip6tables 的 Linux 主机）会自动同时绑定 IPv4+IPv6；额外添加 `"[::]:8066:8066"` 会与自动绑定冲突，报 `Bind for :::8066 failed: port is already allocated`。IPv6 外部访问还需在 1panel「防火墙」中放行 8066 端口（容器网络未开 IPv6 时 v6 流量经 docker-proxy 走 INPUT 链）。

后续更新（本地构建版）：服务器上 `git pull` 后在编排页面「重建」，或执行：

```bash
cd /code/MemoRemind/backend-python
git pull
docker compose -f docker/docker-compose.yml up -d --build
```

### 1panel 网络模式（CI 镜像版，免构建）

适合生产部署：直接拉 CI 构建好的镜像，服务器无需装编译环境。

```bash
cd /code/MemoRemind/backend-python
docker compose -f docker/docker-compose.ci.yml pull
docker compose -f docker/docker-compose.ci.yml up -d
```

后续更新（CI 版）：代码合并到 main 后 GitHub Actions 自动构建推送，服务器只需：

```bash
cd /code/MemoRemind/backend-python
docker compose -f docker/docker-compose.ci.yml pull
docker compose -f docker/docker-compose.ci.yml up -d
```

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
docker compose -f docker/docker-compose.yml restart

# 更新代码
git pull
docker compose -f docker/docker-compose.yml up -d --build

# 停止
docker compose -f docker/docker-compose.yml down
```
