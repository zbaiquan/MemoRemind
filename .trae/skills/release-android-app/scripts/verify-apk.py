#!/usr/bin/env python3
"""验证 GitHub Release 中某 tag 的 APK 签名证书。

用法:
    GITHUB_OWNER=<owner> python verify-apk.py --tag v1.0.5
    GITHUB_OWNER=<owner> python verify-apk.py --tag v1.0.5 --proxy http://127.0.0.1:7897
    python verify-apk.py --apk C:\\path\\to\\app-release.apk

退出码: 0=固定 JKS 签名; 1=CI 兜底临时自签名或解析失败; 2=下载/网络失败
依赖: cryptography (pip install cryptography)
"""
from __future__ import annotations

import argparse
import hashlib
import io
import os
import sys
import tempfile
import urllib.request
import zipfile

# 仓库内不写死个人账号名，运行前通过环境变量 GITHUB_OWNER 注入
OWNER = os.environ.get("GITHUB_OWNER") or "<OWNER>"
REPO = "MemoRemind"
# CI 兜底一次性自签名 keystore 的固定 CN（见 .github/workflows/build-android-release.yml）
FALLBACK_CN_MARKER = "MemoRemind CI"


def fetch(url: str, proxy: str | None, timeout: int = 300) -> bytes:
    handlers = []
    if proxy:
        handlers.append(urllib.request.ProxyHandler({"http": proxy, "https": proxy}))
    opener = urllib.request.build_opener(*handlers)
    req = urllib.request.Request(url, headers={"User-Agent": "memoremind-release-check"})
    with opener.open(req, timeout=timeout) as resp:
        return resp.read()


def resolve_apk_url(tag: str, proxy: str | None) -> str:
    # 直接 URL 最稳（资产命名由 workflow 固定）；API 仅作兜底（未认证有速率限制）
    direct = f"https://github.com/{OWNER}/{REPO}/releases/download/{tag}/memoremind-{tag}-release.apk"
    try:
        import json

        data = fetch(
            f"https://api.github.com/repos/{OWNER}/{REPO}/releases/tags/{tag}", proxy, timeout=60
        )
        assets = json.loads(data.decode("utf-8")).get("assets", [])
        apks = [a["browser_download_url"] for a in assets if a["name"].endswith(".apk")]
        if apks:
            return apks[0]
    except Exception as e:  # noqa: BLE001
        print(f"[warn] GitHub API 查询失败，改用固定下载地址: {e}")
    return direct


def read_signer_certs(apk_bytes: bytes) -> list:
    """从 v1 签名块（META-INF/*.RSA|*.DSA|*.EC）解析签名者证书。"""
    from cryptography.hazmat.primitives.serialization import Encoding
    from cryptography.hazmat.primitives.serialization.pkcs7 import load_der_pkcs7_certificates

    certs: list = []
    with zipfile.ZipFile(io.BytesIO(apk_bytes)) as z:
        sig_files = [
            n
            for n in z.namelist()
            if n.upper().startswith("META-INF/") and n.upper().endswith((".RSA", ".DSA", ".EC"))
        ]
        if not sig_files:
            return certs
        for name in sig_files:
            try:
                certs.extend(load_der_pkcs7_certificates(z.read(name)))
            except Exception:  # noqa: BLE001
                continue
    return certs


def fingerprint(cert, alg) -> str:
    from cryptography.hazmat.primitives.serialization import Encoding

    der = cert.public_bytes(Encoding.DER)
    h = hashlib.new(alg, der).hexdigest()
    return ":".join(h[i : i + 2].upper() for i in range(0, len(h), 2))


def main() -> int:
    parser = argparse.ArgumentParser(description="验证 MemoRemind Release APK 的签名证书")
    parser.add_argument("--tag", help="Release tag，例如 v1.0.5")
    parser.add_argument("--apk", help="本地 APK 路径（给出后忽略 --tag，不联网下载）")
    parser.add_argument("--proxy", default=os.environ.get("HTTPS_PROXY") or os.environ.get("HTTP_PROXY"))
    args = parser.parse_args()

    if not args.apk and not args.tag:
        parser.error("必须提供 --tag 或 --apk")

    if args.apk:
        print(f"[info] 读取本地 APK: {args.apk}")
        with open(args.apk, "rb") as f:
            apk_bytes = f.read()
        source = args.apk
    else:
        url = resolve_apk_url(args.tag, args.proxy)
        print(f"[info] 下载 {args.tag}: {url}")
        try:
            apk_bytes = fetch(url, args.proxy)
        except Exception as e:  # noqa: BLE001
            print(f"[error] APK 下载失败: {e}")
            return 2
        tmp = os.path.join(tempfile.gettempdir(), f"memoremind-{args.tag}.apk")
        with open(tmp, "wb") as f:
            f.write(apk_bytes)
        source = tmp
        print(f"[info] 已缓存到 {tmp}（{len(apk_bytes) // 1024 // 1024} MB）")

    try:
        certs = read_signer_certs(apk_bytes)
    except ImportError:
        print("[error] 缺少依赖 cryptography，请先执行: pip install cryptography")
        return 1

    if not certs:
        print("[error] APK 中未找到 v1 签名块（META-INF/*.RSA|*.DSA|*.EC），文件可能损坏")
        return 1

    cert = certs[0]
    subject = cert.subject.rfc4514_string()
    issuer = cert.issuer.rfc4514_string()
    print("=" * 72)
    print(f"APK       : {source}")
    print(f"Subject   : {subject}")
    print(f"Issuer    : {issuer}")
    print(f"有效期至  : {cert.not_valid_after_utc}")
    print(f"SHA-256   : {fingerprint(cert, 'sha256')}")
    print(f"SHA-1     : {fingerprint(cert, 'sha1')}")
    print("=" * 72)

    if FALLBACK_CN_MARKER in subject:
        print(
            "[FAIL] 检测到 CI 兜底临时自签名证书（CN 含 MemoRemind CI）。\n"
            "       4 个签名 Secret 未配齐，该包无法覆盖升级。请检查 GitHub 仓库\n"
            "       Settings -> Secrets and variables -> Actions 中的\n"
            "       KEYSTORE_BASE64 / KEY_ALIAS / KEY_PASSWORD / STORE_PASSWORD。"
        )
        return 1

    print(
        "[PASS] 非 CI 兜底证书，应为固定 JKS 签名。\n"
        "       请与本地 keytool -list -v -keystore memoremind.jks 的 SHA-256 比对确认。\n"
        "       v2/v3 签名方案以 CI 的 Verify APK signature 步骤日志为准（v2 必须 true）。"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
