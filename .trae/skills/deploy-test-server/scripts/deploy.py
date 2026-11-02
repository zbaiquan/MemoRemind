"""MemoRemind 测试服务器一键部署脚本。

通过 SSH(密钥认证)在测试服务器上执行:
  git fetch + reset --hard origin/main  ->  docker compose up -d --build  ->  健康检查

用法: 用项目 .venv 的 python 运行(依赖 paramiko):
  .venv\\Scripts\\python.exe .trae\\skills\\deploy-test-server\\scripts\\deploy.py
退出码: 0 成功, 非 0 失败。
"""

import json
import os
import sys
import time
from pathlib import Path

import paramiko

SSH_USER = "root"
KEY_PATH = Path.home() / ".memoremind" / "deploy_key"


def load_config() -> tuple[str, str]:
    """读取部署目标(服务器地址 / 仓库路径)。

    安全约定: 局域网 IP 与服务器路径属于敏感信息, 不写入入库文件。
    优先级: 环境变量 > 脚本同目录 deploy.local.json(已被 .gitignore 忽略)。
    """
    host = os.environ.get("MEMOREMIND_DEPLOY_HOST", "")
    repo_dir = os.environ.get("MEMOREMIND_DEPLOY_REPO_DIR", "")
    local_file = Path(__file__).with_name("deploy.local.json")
    if local_file.exists():
        data = json.loads(local_file.read_text(encoding="utf-8"))
        host = host or data.get("host", "")
        repo_dir = repo_dir or data.get("repo_dir", "")
    if not host or not repo_dir:
        raise SystemExit(
            "缺少部署目标配置。请二选一:\n"
            "  1) 设置环境变量 MEMOREMIND_DEPLOY_HOST 与 MEMOREMIND_DEPLOY_REPO_DIR\n"
            f"  2) 新建 {local_file}, 内容如:\n"
            '     {"host": "<服务器IP>", "repo_dir": "/code/MemoRemind"}'
        )
    return host, repo_dir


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

    host, repo_dir = load_config()
    compose_dir = f"{repo_dir}/backend-python/docker"

    client = paramiko.SSHClient()
    client.set_missing_host_key_policy(paramiko.AutoAddPolicy())
    client.connect(host, username=SSH_USER, key_filename=str(KEY_PATH), timeout=15)

    try:
        # 1. 强制对齐 gitee main(服务器视为只读副本, 丢弃服务器本地改动)
        ssh_run(
            client,
            f"cd {repo_dir} && git fetch origin && git reset --hard origin/main"
            " && git log --oneline -1",
        )
        # 2. 重建并重启容器(代码打包进镜像, 必须 --build)
        ssh_run(client, f"cd {compose_dir} && docker compose up -d --build")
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
