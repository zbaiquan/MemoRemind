#!/usr/bin/env python3
"""查询（可选轮询）某 tag 触发的 GitHub Actions 构建状态。

用法:
    GITHUB_OWNER=<owner> python check-builds.py --tag v1.0.5
    GITHUB_OWNER=<owner> python check-builds.py --tag v1.0.5 --wait
    GITHUB_OWNER=<owner> python check-builds.py --tag v1.0.5 --proxy http://127.0.0.1:7897

退出码: 0=APK 与镜像构建均 success（或 --wait 前两者都已完成且 APK success）;
       1=有构建失败或 APK 未成功; 2=网络/API 失败
"""
from __future__ import annotations

import argparse
import json
import os
import sys
import time
import urllib.request

# 仓库内不写死个人账号名，运行前通过环境变量 GITHUB_OWNER 注入
OWNER = os.environ.get("GITHUB_OWNER") or "<OWNER>"
REPO = "MemoRemind"
APK_WORKFLOW = "Build & Release Android APK"
IMAGE_WORKFLOW = "Build and Push Docker Image"
DONE = "completed"


def api(path: str, proxy: str | None) -> dict:
    handlers = []
    if proxy:
        handlers.append(urllib.request.ProxyHandler({"http": proxy, "https": proxy}))
    opener = urllib.request.build_opener(*handlers)
    url = f"https://api.github.com/repos/{OWNER}/{REPO}/{path.lstrip('/')}"
    req = urllib.request.Request(
        url, headers={"User-Agent": "memoremind-release-check", "Accept": "application/vnd.github+json"}
    )
    with opener.open(req, timeout=60) as resp:
        return json.loads(resp.read().decode("utf-8"))


def snapshot(tag: str, proxy: str | None):
    """返回该 tag 最新的 APK / 镜像构建 run。"""
    data = api("actions/runs?per_page=15", proxy)
    runs = [r for r in data.get("workflow_runs", []) if r["head_branch"] == tag]
    apk = next((r for r in runs if r["name"] == APK_WORKFLOW), None)
    img = next((r for r in runs if r["name"] == IMAGE_WORKFLOW), None)
    return apk, img


def fmt(r) -> str:
    if r is None:
        return "（未触发，检查 tag 是否 v 开头并已推送到 github）"
    return f"{r['status']}/{r['conclusion'] or '-'} (run {r['run_number']})"


def main() -> int:
    parser = argparse.ArgumentParser(description="查询 MemoRemind tag 的 GitHub Actions 构建状态")
    parser.add_argument("--tag", required=True, help="tag 名，例如 v1.0.5")
    parser.add_argument("--wait", action="store_true", help="轮询直到两个构建都完成")
    parser.add_argument("--interval", type=int, default=30, help="轮询间隔秒数，默认 30")
    parser.add_argument("--timeout", type=int, default=900, help="最长等待秒数，默认 900")
    parser.add_argument("--proxy", default=os.environ.get("HTTPS_PROXY") or os.environ.get("HTTP_PROXY"))
    args = parser.parse_args()

    deadline = time.time() + args.timeout if args.wait else 0
    while True:
        try:
            apk, img = snapshot(args.tag, args.proxy)
        except Exception as e:  # noqa: BLE001
            print(f"[error] GitHub API 请求失败: {e}")
            return 2

        print(f"[{time.strftime('%H:%M:%S')}] APK  : {fmt(apk)}")
        print(f"[{time.strftime('%H:%M:%S')}] 镜像 : {fmt(img)}")

        apk_done = apk is not None and apk["status"] == DONE
        img_done = img is not None and img["status"] == DONE
        if not args.wait or (apk_done and img_done) or time.time() > deadline:
            break
        time.sleep(args.interval)

    apk, img = snapshot(args.tag, args.proxy)
    apk_ok = apk is not None and apk["status"] == DONE and apk["conclusion"] == "success"
    if apk is None or apk["status"] != DONE:
        print(f"[FAIL] APK 构建未完成: {fmt(apk)}")
        return 1
    if not apk_ok:
        print(f"[FAIL] APK 构建失败: {fmt(apk)}，查看 {apk['html_url']}")
        return 1

    if img is None or img["status"] != DONE or img["conclusion"] != "success":
        # 镜像 ACR 跨境失败不阻塞 APK 发版，仅告警
        print(f"[warn] 镜像 tag 构建未成功（不阻塞 APK 发版）: {fmt(img)}")
        print("       服务器更新可用 main 镜像；需要 tag 镜像时去 Actions 页面重跑失败步骤。")

    print(f"[PASS] {args.tag} APK 构建成功: {apk['html_url']}")
    print(f"       Release: https://github.com/{OWNER}/{REPO}/releases/tag/{args.tag}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
