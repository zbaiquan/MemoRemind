---
name: deploy-test-server
description: Deploy latest MemoRemind code to the LAN test server via SSH git sync and docker rebuild. Use when the user says 部署, 发布, 上线到测试服务器, 更新服务器, deploy to test server, or asks to rebuild containers on the LAN server. Do not use for production deploys or other projects.
---

# 部署到测试服务器（局域网）

把 gitee main 最新代码同步到测试服务器并重建重启 Docker 容器。

> 安全约定：服务器 IP、SSH 细节、服务器路径**不写入本文件**（见根目录 AGENTS.md）。
> 部署目标通过 `scripts/deploy.local.json`（已被 .gitignore 忽略）或环境变量提供。

## 执行顺序

1. **先确认代码已提交并推送**: 检查 `git status` 与 `git log gitee/main..HEAD`。
   有未推送的改动时, 先 commit 并 `git push gitee main`(项目规则: 原则上每次更新都要提交推送)。
   未提交/未推送就直接部署会导致服务器与本地不一致, 必须提醒用户。
2. **确认部署目标配置存在**: `scripts/deploy.local.json`（与 deploy.py 同目录，不入库），内容如：

   ```json
   {"host": "<服务器IP>", "repo_dir": "/code/MemoRemind"}
   ```

   或用环境变量 `MEMOREMIND_DEPLOY_HOST` / `MEMOREMIND_DEPLOY_REPO_DIR` 替代。缺配置时脚本会报错提示。
3. **运行部署脚本**(用项目 venv 的 python, 依赖 paramiko):

   ```powershell
   & .venv\Scripts\python.exe .trae\skills\deploy-test-server\scripts\deploy.py
   ```

   脚本自动完成: **本机 `git push server main`**(走 SSH) -> 服务器 `git fetch . main + reset --hard FETCH_HEAD`
   -> `docker compose -f docker-compose.ci.yml pull && up -d`(镜像取自 CI 构建的 ACR 仓库, 不在服务器本地构建)
   -> 容器状态 -> HTTP 健康检查。
   退出码 0 即成功。

   > 代码推送由**本机**发起: 服务器不存放 gitee 凭据(只读副本无法自行 fetch),
   > 服务器侧只做本地 reset 对齐。`server` remote 需存在于本机 git 配置
   > (`ssh://root@<服务器IP>/<仓库路径>`), 远程名可用 deploy.local.json 的 `remote` 字段覆盖。
4. **汇报结果**: 部署的 commit 号、容器状态、健康检查结果。失败时把脚本输出中的失败命令原样带给用户。

## 环境事实(不要重新探测)

- 服务器: Anolis OS 8.10, Docker 26.1.3, root 登录; 项目路径见 deploy.local.json 的 `repo_dir`
- 免密: 本机私钥 `%USERPROFILE%\.memoremind\deploy_key`, 公钥已在服务器 authorized_keys(备注 memoremind-deploy)
- 远程源: 代码由本机推送到服务器的 `server` remote(SSH); 服务器不再从 gitee 自行 fetch
  (服务器上未配置 gitee 凭据, `git fetch origin` 会失败); gitee 为主远程, GitHub 仅作备份
- 编排: `<repo_dir>/backend-python/docker/docker-compose.ci.yml`(从 ACR 拉取镜像), 项目名 memoremind,
  镜像 `registry.cn-shenzhen.aliyuncs.com/<ACR_NAMESPACE>/memoremind:main`, 容器
  memoremind-fastapi / memoremind-celery-beat / memoremind-celery-worker
- 端口映射只写 `"127.0.0.1:8066:8066"`: 服务只对宿主机回环开放, 公网访问统一走
  Nginx Proxy Manager 反代(NPM 与本服务同在 1panel-network, 代理目标写容器名
  `memoremind-fastapi:8066`)。若写回 `"8066:8066"`, Docker 会自动同时绑定
  IPv4+IPv6, 公网 IPv6 可直达本服务, 已收敛, 勿改回
- 健康检查经 SSH 在**服务器本地**执行 `curl http://127.0.0.1:8066/health`
  (部署机无法直连回环端口); 脚本已改为在 SSH 会话内发起, 不要改回本机 urllib
- `APP_SECRET_KEY` 从服务器 `.env` 读取(不入库); 改动该值会使各端 JWT 失效, 需重新登录
- IPv6 公网地址为运营商动态分配, 健康检查只走 IPv4; 若需 v6 验证先 SSH 查 `ip -6 addr show scope global`

## 何时不要用

- 改了 docker-compose.yml 端口/网络结构或 .env: 脚本会照跑, 但需额外人工核对防火墙(ip6tables ONEPANEL_INPUT 放行)
- 改了 `APP_SECRET_KEY`: 会导致各端已登录令牌全部失效, 部署后必须提醒用户重新登录
- 数据库结构变更: 部署后提醒用户执行对应迁移/初始化 SQL
