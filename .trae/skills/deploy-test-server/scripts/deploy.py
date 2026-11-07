"""MemoRemind 测试服务器一键部署脚本。

流程:
  本机 git push server main(走 SSH, 服务器无需持有 gitee 凭据)
    -> 服务器 git fetch . main + reset --hard FETCH_HEAD
    -> 服务器 docker compose -f docker-compose.ci.yml pull && up -d
    -> 健康检查(经 SSH 在服务器本地发起)

镜像来源为 CI 构建的阿里云 ACR 镜像, 服务器不再本地构建。
用法: 用项目 .venv 的 python 运行(依赖 paramiko):
  .venv\\Scripts\\python.exe .trae\\skills\\deploy-test-server\\scripts\\deploy.py
退出码: 0 成功, 非 0 失败。
"""

import json
import os
import subprocess
import sys
import time
from pathlib import Path

import paramiko

SSH_USER = "root"
KEY_PATH = Path.home() / ".memoremind" / "deploy_key"
REPO_ROOT = Path(__file__).resolve().parents[4]


def load_config() -> tuple[str, str, str]:
    """读取部署目标(服务器地址 / 仓库路径 / 推送远程名)。

    安全约定: 局域网 IP 与服务器路径属于敏感信息, 不写入入库文件。
    优先级: 环境变量 > 脚本同目录 deploy.local.json(已被 .gitignore 忽略)。
    """
    host = os.environ.get("MEMOREMIND_DEPLOY_HOST", "")
    repo_dir = os.environ.get("MEMOREMIND_DEPLOY_REPO_DIR", "")
    remote = os.environ.get("MEMOREMIND_DEPLOY_REMOTE", "")
    local_file = Path(__file__).with_name("deploy.local.json")
    if local_file.exists():
        data = json.loads(local_file.read_text(encoding="utf-8"))
        host = host or data.get("host", "")
        repo_dir = repo_dir or data.get("repo_dir", "")
        remote = remote or data.get("remote", "")
    if not host or not repo_dir:
        raise SystemExit(
            "缺少部署目标配置。请二选一:\n"
            "  1) 设置环境变量 MEMOREMIND_DEPLOY_HOST 与 MEMOREMIND_DEPLOY_REPO_DIR\n"
            f"  2) 新建 {local_file}, 内容如:\n"
            '     {"host": "<服务器IP>", "repo_dir": "/code/MemoRemind"}'
        )
    return host, repo_dir, remote or "server"


def push_code(remote: str) -> None:
    """把本机 main 推到服务器仓库。

    服务器上不存放 gitee 凭据(只读副本无法自行 fetch), 因此改由本机推送,
    服务器只需本地 reset 对齐。用 GIT_SSH_COMMAND 指定与 SSH 部署同一把私钥。
    """
    env = dict(os.environ)
    if KEY_PATH.exists():
        key = str(KEY_PATH).replace("\\", "/")
        env["GIT_SSH_COMMAND"] = (
            f"ssh -i {key} -o IdentitiesOnly=yes -o StrictHostKeyChecking=accept-new"
        )
    print(f"\n推送代码到服务器 (remote={remote}) ...", flush=True)
    subprocess.run(
        ["git", "push", remote, "main"],
        cwd=str(REPO_ROOT),
        env=env,
        check=True,
    )


def ssh_run(client: paramiko.SSHClient, cmd: str, timeout: int = 600) -> str:
    print(f"\n$ {cmd}", flush=True)
    _, stdout, stderr = client.exec_command(cmd, timeout=timeout)
    out = stdout.read().decode("utf-8", "replace")
    err = stderr.read().decode("utf-8", "replace")
    code = stdout.channel.recv_exit_status()
    if out.strip():
        print(out.strip(), flush=True)
    if code != 0:
        if err.strip():
            print(err.strip(), file=sys.stderr, flush=True)
        raise SystemExit(f"命令失败(exit={code}): {cmd}")
    return out


def main() -> None:
    if not KEY_PATH.exists():
        raise SystemExit(
            f"缺少部署私钥 {KEY_PATH}。请先生成密钥并把公钥加入服务器 /root/.ssh/authorized_keys。"
        )

    host, repo_dir, remote = load_config()
    compose_dir = f"{repo_dir}/backend-python/docker"

    # 0. 本机把 main 推到服务器仓库(服务器不持有 gitee 凭据, 无法自行 fetch)
    push_code(remote)

    client = paramiko.SSHClient()
    client.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    client.connect(host, username=SSH_USER, key_filename=str(KEY_PATH), timeout=15)

    try:
        # 1. 服务器对齐到刚推送的 commit(纯本地操作, 无需联网)
        ssh_run(
            client,
            f"cd {repo_dir} && git fetch . main && git reset --hard FETCH_HEAD"
            " && git log --oneline -1",
        )
        # 2. 拉取 CI 镜像并重启容器(镜像已由 GitHub Actions 构建推送到 ACR, 不在服务器本地构建)
        ssh_run(client, f"cd {compose_dir} && docker compose -f docker-compose.ci.yml pull")
        ssh_run(client, f"cd {compose_dir} && docker compose -f docker-compose.ci.yml up -d")
        # 3. 容器状态
        ssh_run(
            client,
            "docker ps --filter name=memoremind --format '{{.Names}} {{.Status}}'",
        )
        # 4. 健康检查(最多等 40 秒, 等 healthcheck 通过)
        #    服务端口只监听 127.0.0.1, 部署机无法直连, 必须经 SSH 在服务器侧发起
        print("\n健康检查 http://127.0.0.1:8066/health ...", flush=True)
        last_err = None
        for _ in range(8):
            try:
                _, stdout, _ = client.exec_command(
                    "curl -sS -m 5 -w '\\n%{http_code}' http://127.0.0.1:8066/health",
                    timeout=15,
                )
                out = stdout.read().decode("utf-8", "replace").strip()
                body, _, code = out.rpartition("\n")
                if code.strip() == "200":
                    print(f"OK: {body}", flush=True)
                    print("\n部署完成。", flush=True)
                    return
                last_err = RuntimeError(f"HTTP {code.strip() or '?'}")
            except Exception as e:  # noqa: BLE001
                last_err = e
            time.sleep(5)
        raise SystemExit(f"健康检查失败: {last_err}")
    finally:
        client.close()


if __name__ == "__main__":
    main()
