"""
通用工具函数
"""
import re
import json
import logging
from datetime import datetime, timezone, timedelta
from zoneinfo import ZoneInfo
from app.config import settings

logger = logging.getLogger(__name__)


def extract_session_token(request) -> str:
    """从请求中提取会话令牌。

    优先读取 Cookie ``session_token``（服务端渲染页面与同源 SPA 走这条），
    其次读取 ``Authorization: Bearer <token>``（跨域部署的 SPA 使用）。
    """
    token = request.cookies.get("session_token", "")
    if token:
        return token

    auth_header = request.headers.get("authorization", "")
    if auth_header.lower().startswith("bearer "):
        return auth_header[7:].strip()
    return ""


def get_timezone() -> ZoneInfo:
    """获取配置的时区"""
    try:
        return ZoneInfo(settings.TIMEZONE)
    except Exception:
        return ZoneInfo("Asia/Shanghai")


def now_local() -> datetime:
    """获取当前本地时间（带时区）"""
    return datetime.now(get_timezone())


def now_local_naive() -> datetime:
    """获取当前本地时间（无时区信息，用于MySQL存储）"""
    return datetime.now(get_timezone()).replace(tzinfo=None)


def parse_datetime_str(dt_str: str) -> datetime:
    """
    解析日期时间字符串，支持多种格式
    返回无时区的 datetime 对象
    """
    formats = [
        "%Y-%m-%d %H:%M:%S",
        "%Y-%m-%d %H:%M",
        "%Y-%m-%d",
        "%Y/%m/%d %H:%M:%S",
        "%Y/%m/%d %H:%M",
        "%Y/%m/%d",
        "%Y年%m月%d日 %H:%M",
        "%Y年%m月%d日",
    ]
    for fmt in formats:
        try:
            return datetime.strptime(dt_str.strip(), fmt)
        except ValueError:
            continue
    raise ValueError(f"无法解析日期时间: {dt_str}")


def extract_json_from_text(text: str) -> dict:
    """
    从文本中提取 JSON 对象
    大模型有时会把 JSON 包裹在 markdown 代码块里
    """
    # 尝试直接解析
    try:
        return json.loads(text)
    except json.JSONDecodeError:
        pass

    # 尝试从 ```json ... ``` 中提取
    match = re.search(r'```(?:json)?\s*([\s\S]*?)\s*```', text)
    if match:
        try:
            return json.loads(match.group(1))
        except json.JSONDecodeError:
            pass

    # 尝试从第一个 { 到最后一个 } 提取
    first_brace = text.find('{')
    last_brace = text.rfind('}')
    if first_brace != -1 and last_brace != -1 and last_brace > first_brace:
        try:
            return json.loads(text[first_brace:last_brace + 1])
        except json.JSONDecodeError:
            pass

    raise ValueError(f"无法从文本中提取JSON: {text[:200]}")


def setup_logging():
    """配置日志"""
    logging.basicConfig(
        level=logging.INFO,
        format='%(asctime)s - %(name)s - %(levelname)s - %(message)s',
        datefmt='%Y-%m-%d %H:%M:%S'
    )
