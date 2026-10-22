"""MemoRemind MCP 服务器（stdio 传输）。

架构: MCP 客户端(TRAE) -> 本脚本 -> HTTP -> MemoRemind 后端 -> MySQL/Redis
鉴权: 通过环境变量自动登录后端换取会话 token, 过期(401)自动重登。

环境变量 / 本地配置（后者的优先级低于环境变量）:
  MEMOREMIND_BASE_URL  后端地址, 默认 http://127.0.0.1:8066
  MEMOREMIND_USERNAME  登录用户名（必填）
  MEMOREMIND_PASSWORD  登录密码（必填）

真值推荐写入同目录的 config.local.json（已被 .gitignore 忽略）:
  {"base_url": "http://<服务器地址>:8066", "username": "...", "password": "..."}

注意: stdio 传输下绝对不要 print 调试信息, 会污染 JSON-RPC 通道。
"""

import json
import logging
import os
from pathlib import Path
from typing import Any, Optional

import httpx
from mcp.server.fastmcp import FastMCP

# httpx 默认在 INFO 级别打印每个请求, stdio 下会刷屏, 精简掉
logging.getLogger("httpx").setLevel(logging.WARNING)
logging.getLogger("httpcore").setLevel(logging.WARNING)

_LOCAL_CONFIG = Path(__file__).with_name("config.local.json")


def _load_local_config() -> dict:
    """读取本地配置文件; 不存在或解析失败时返回空字典（不阻断启动）。"""
    if not _LOCAL_CONFIG.exists():
        return {}
    try:
        return json.loads(_LOCAL_CONFIG.read_text(encoding="utf-8"))
    except Exception:
        return {}


_CFG = _load_local_config()

BASE_URL = (
    os.environ.get("MEMOREMIND_BASE_URL")
    or _CFG.get("base_url")
    or "http://127.0.0.1:8066"
).rstrip("/")
USERNAME = os.environ.get("MEMOREMIND_USERNAME") or _CFG.get("username") or ""
PASSWORD = os.environ.get("MEMOREMIND_PASSWORD") or _CFG.get("password") or ""

mcp = FastMCP(
    "memoremind",
    instructions=(
        "MemoRemind（AI 提醒与时间线记事系统）工具集。"
        "可检查后端健康、AI 解析提醒文本、创建/查询/取消/删除提醒任务、读写时间线记录。"
        "用户给出自然语言提醒需求时，建议先用 parse_reminder_text 解析出结构化字段，再调用 create_reminder。"
    ),
)

_client: Optional[httpx.AsyncClient] = None
_token: Optional[str] = None


async def _get_client() -> httpx.AsyncClient:
    """复用同一个连接池, 避免每次调用都新建 TCP 连接。"""
    global _client
    if _client is None or _client.is_closed:
        _client = httpx.AsyncClient(base_url=BASE_URL, timeout=30.0)
    return _client


async def _login(client: httpx.AsyncClient) -> None:
    """用户名密码登录, 换取 session_token 缓存到模块变量。"""
    global _token
    if not USERNAME or not PASSWORD:
        raise RuntimeError(
            "缺少登录凭证: 请在 MCP 配置的 env 中设置 "
            "MEMOREMIND_USERNAME 和 MEMOREMIND_PASSWORD"
        )
    resp = await client.post(
        "/login",
        data={"username": USERNAME, "password": PASSWORD},
        headers={"Accept": "application/json"},
    )
    resp.raise_for_status()
    data = resp.json()
    if not data.get("success"):
        raise RuntimeError("后端登录失败: 用户名或密码错误")
    _token = data["token"]


async def _api(method: str, path: str, **kwargs: Any) -> dict:
    """带会话 cookie 的请求; 遇 401 自动重新登录并重试一次。"""
    global _token
    client = await _get_client()
    if not _token:
        await _login(client)

    headers = {"Accept": "application/json", "Cookie": f"session_token={_token}"}
    resp = await client.request(method, path, headers=headers, **kwargs)
    if resp.status_code == 401:
        _token = None
        await _login(client)
        headers["Cookie"] = f"session_token={_token}"
        resp = await client.request(method, path, headers=headers, **kwargs)
    resp.raise_for_status()
    return resp.json()


def _error(e: Exception) -> dict:
    """把异常转成结构化错误返回, 让模型能读到原因并自行纠正。"""
    if isinstance(e, httpx.HTTPStatusError):
        try:
            body = e.response.json()
            detail = body.get("detail") or body
        except Exception:
            detail = e.response.text[:200]
        return {"success": False, "error": f"HTTP {e.response.status_code}: {detail}"}
    return {"success": False, "error": str(e)}


@mcp.tool()
async def check_backend_health() -> dict:
    """检查 MemoRemind 后端是否在线（无需登录）。排查连通性时先调用此工具。"""
    try:
        client = await _get_client()
        resp = await client.get("/health")
        resp.raise_for_status()
        return {"success": True, "data": resp.json()}
    except Exception as e:
        return _error(e)


@mcp.tool()
async def parse_reminder_text(text: str) -> dict:
    """用后端 AI 把自然语言解析成提醒任务结构（只解析，不创建）。

    返回的字段可直接作为 create_reminder 的参数使用。
    """
    try:
        return await _api("POST", "/api/reminders/parse", data={"text": text})
    except Exception as e:
        return _error(e)


@mcp.tool()
async def create_reminder(
    title: str,
    main_remind_time: str,
    pre_remind_time: str = "",
    location: str = "",
    materials: str = "",
    remark: str = "",
) -> dict:
    """创建提醒任务，返回 task_id。

    时间格式支持 "2026-01-15 09:30"、"2026-01-15 09:30:00"、"2026-01-15" 等。
    可先用 parse_reminder_text 从自然语言得到结构化字段。
    """
    try:
        data: dict[str, Any] = {
            "title": title,
            "main_remind_time": main_remind_time,
        }
        if pre_remind_time:
            data["pre_remind_time"] = pre_remind_time
        if location:
            data["location"] = location
        if materials:
            data["materials"] = materials
        if remark:
            data["remark"] = remark
        return await _api("POST", "/api/reminders", data=data)
    except Exception as e:
        return _error(e)


@mcp.tool()
async def list_reminders(status: str = "", page: int = 1, page_size: int = 20) -> dict:
    """分页查询提醒任务列表。

    status 可选: pending(待提醒) / done(已完成) / cancelled(已取消)，留空查全部。
    """
    try:
        return await _api(
            "GET",
            "/api/reminders",
            params={"status": status, "page": page, "page_size": page_size},
        )
    except Exception as e:
        return _error(e)


@mcp.tool()
async def cancel_reminder(task_id: int) -> dict:
    """取消指定 ID 的提醒任务（不再推送提醒，记录保留）。"""
    try:
        return await _api("POST", f"/api/reminders/{task_id}/cancel")
    except Exception as e:
        return _error(e)


@mcp.tool()
async def delete_reminder(task_id: int) -> dict:
    """彻底删除指定 ID 的提醒任务（不可恢复；只想停止提醒请用 cancel_reminder）。"""
    try:
        return await _api("DELETE", f"/api/reminders/{task_id}")
    except Exception as e:
        return _error(e)


@mcp.tool()
async def create_timeline_record(
    event_time: str,
    event_description: str,
    key_metrics: str = "",
    category: str = "general",
) -> dict:
    """创建时间线记录。

    event_time 格式同 create_reminder；key_metrics 可填关键量化指标（如 "体重 70kg"）；
    category 常用: general / health / work / study。
    """
    try:
        data: dict[str, Any] = {
            "event_time": event_time,
            "event_description": event_description,
            "category": category,
        }
        if key_metrics:
            data["key_metrics"] = key_metrics
        return await _api("POST", "/api/timeline", data=data)
    except Exception as e:
        return _error(e)


@mcp.tool()
async def list_timeline_records(category: str = "", page: int = 1, page_size: int = 50) -> dict:
    """分页查询时间线记录，可按 category 筛选，留空查全部。"""
    try:
        return await _api(
            "GET",
            "/api/timeline",
            params={"category": category, "page": page, "page_size": page_size},
        )
    except Exception as e:
        return _error(e)


if __name__ == "__main__":
    mcp.run(transport="stdio")
