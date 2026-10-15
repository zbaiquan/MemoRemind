"""
WebHook 推送工具类
支持钉钉机器人、飞书机器人、自定义 WebHook
安全机制：自定义关键词 + 签名校验（IP 白名单由服务端限制，无需处理）
"""
import base64
import hashlib
import hmac
import json
import logging
import time
import urllib.parse
from typing import Optional
import httpx

from app.config import settings

logger = logging.getLogger(__name__)


class WebhookPusher:
    """WebHook 推送器"""

    def __init__(
        self,
        webhook_url: Optional[str] = None,
        webhook_type: Optional[str] = None,
        webhook_secret: Optional[str] = None,
        webhook_keywords: Optional[str] = None,
    ):
        self.webhook_url = webhook_url or settings.WEBHOOK_URL
        self.webhook_type = webhook_type or settings.WEBHOOK_TYPE
        self.webhook_secret = webhook_secret or getattr(settings, "WEBHOOK_SECRET", "") or None
        # 关键词：支持逗号分隔多个
        kw = webhook_keywords if webhook_keywords is not None else getattr(settings, "WEBHOOK_KEYWORDS", "")
        self.webhook_keywords = [k.strip() for k in (kw or "").split(",") if k.strip()]

    # ---------- 签名计算 ----------
    @staticmethod
    def _dingtalk_sign(secret: str) -> tuple[str, str]:
        """钉钉签名：hmac(key=secret, msg=timestamp+"\n"+secret)，拼接到 URL"""
        timestamp = str(round(time.time() * 1000))
        string_to_sign = f"{timestamp}\n{secret}"
        hmac_code = hmac.new(
            secret.encode("utf-8"),
            string_to_sign.encode("utf-8"),
            digestmod=hashlib.sha256,
        ).digest()
        sign = urllib.parse.quote_plus(base64.b64encode(hmac_code))
        return timestamp, sign

    @staticmethod
    def _feishu_sign(secret: str) -> tuple[str, str]:
        """飞书签名：hmac(key=timestamp+"\n"+secret, msg="")，放入 JSON body"""
        timestamp = str(int(time.time()))
        string_to_sign = f"{timestamp}\n{secret}"
        hmac_code = hmac.new(
            string_to_sign.encode("utf-8"),
            b"",
            digestmod=hashlib.sha256,
        ).digest()
        sign = base64.b64encode(hmac_code).decode("utf-8")
        return timestamp, sign

    def _apply_keywords(self, title: str, content: str) -> tuple[str, str]:
        """若配置了关键词，确保消息中包含（取第一个关键词前缀到标题）"""
        if not self.webhook_keywords:
            return title, content
        kw = self.webhook_keywords[0]
        if kw not in title and kw not in content:
            title = f"[{kw}] {title}"
        return title, content

    # ---------- 消息体构建 ----------
    def _build_dingtalk_payload(self, title: str, content: str) -> dict:
        """构建钉钉机器人消息体（Markdown 格式）"""
        title, content = self._apply_keywords(title, content)
        return {
            "msgtype": "markdown",
            "markdown": {
                "title": title,
                "text": f"### 🔔 {title}\n\n{content}",
            },
        }

    def _build_feishu_payload(self, title: str, content: str) -> dict:
        """构建飞书机器人消息体（纯文本格式，确保关键词校验命中）"""
        # 关键词前缀到首行，飞书自定义关键词校验扫描文本内容
        title, content = self._apply_keywords(title, content)
        # 组装纯文本：首行标题，空行后正文
        text = f"{title}\n\n{content}"
        payload = {
            "msg_type": "text",
            "content": {"text": text},
        }
        # 飞书签名放入 body
        if self.webhook_secret:
            timestamp, sign = self._feishu_sign(self.webhook_secret)
            payload["timestamp"] = timestamp
            payload["sign"] = sign
        return payload

    def _build_custom_payload(self, title: str, content: str) -> dict:
        """构建自定义 WebHook 消息体"""
        return {"title": title, "content": content, "timestamp": ""}

    def _build_payload(self, title: str, content: str) -> dict:
        if self.webhook_type == "dingtalk":
            return self._build_dingtalk_payload(title, content)
        elif self.webhook_type == "feishu":
            return self._build_feishu_payload(title, content)
        return self._build_custom_payload(title, content)

    def _build_url(self) -> str:
        """构建请求 URL，钉钉签名拼接到 query"""
        url = self.webhook_url
        if self.webhook_type == "dingtalk" and self.webhook_secret:
            timestamp, sign = self._dingtalk_sign(self.webhook_secret)
            sep = "&" if "?" in url else "?"
            url = f"{url}{sep}timestamp={timestamp}&sign={sign}"
        return url

    def push(self, title: str, content: str) -> tuple[bool, str, str]:
        """
        推送消息
        返回: (是否成功, 错误信息, 响应内容)
        """
        if not self.webhook_url:
            return False, "WebHook 地址未配置", ""

        url = self._build_url()
        payload = self._build_payload(title, content)

        try:
            with httpx.Client(timeout=15) as client:
                response = client.post(
                    url,
                    json=payload,
                    headers={"Content-Type": "application/json"},
                )
                response_text = response.text
                success = self._check_response_success(response_text)
                if success:
                    logger.info(f"WebHook 推送成功: {title}")
                    return True, "", response_text
                else:
                    logger.warning(f"WebHook 推送失败: {response_text[:200]}")
                    return False, f"推送失败: {response_text[:200]}", response_text
        except httpx.RequestError as e:
            logger.error(f"WebHook 网络错误: {str(e)}")
            return False, f"网络错误: {str(e)}", ""
        except Exception as e:
            logger.error(f"WebHook 推送异常: {str(e)}")
            return False, f"异常: {str(e)}", ""

    def _check_response_success(self, response_text: str) -> bool:
        """判断响应是否成功"""
        try:
            data = json.loads(response_text)
            if "errcode" in data:
                return data.get("errcode") == 0
            if "code" in data:
                return data.get("code") == 0
            if "error" not in data and "err" not in data:
                return True
            return False
        except json.JSONDecodeError:
            text_lower = response_text.lower()
            return "ok" in text_lower or "success" in text_lower


def format_reminder_content(task) -> tuple[str, str]:
    """格式化提醒消息内容，返回 (标题, 内容)"""
    title = f"⏰ 提醒: {task.title}"
    lines = [f"**任务**: {task.title}"]
    if task.main_remind_time:
        lines.append(f"**提醒时间**: {task.main_remind_time.strftime('%Y-%m-%d %H:%M')}")
    if task.location:
        lines.append(f"**地点**: {task.location}")
    if task.materials:
        lines.append(f"**所需材料**: {task.materials}")
    if task.remark:
        lines.append(f"**备注**: {task.remark}")
    content = "\n\n".join(lines)
    return title, content


# ---------- 平台默认单例（仅测试/兼容用，实际推送按用户配置）----------
_webhook_pusher: Optional[WebhookPusher] = None


def get_webhook_pusher() -> WebhookPusher:
    """获取平台默认 Webhook 推送器单例（仅用于测试/兼容，实际推送按用户配置）"""
    global _webhook_pusher
    if _webhook_pusher is None:
        _webhook_pusher = WebhookPusher()
    return _webhook_pusher


def get_webhook_pusher_for_user(user) -> WebhookPusher:
    """
    获取用户专属 Webhook 推送器。
    用户必须配置 webhook_url，否则抛出 ValueError。
    """
    if not user or not user.webhook_url:
        raise ValueError("用户未配置 WebHook 地址，请先在设置中填写")
    return WebhookPusher(
        webhook_url=user.webhook_url,
        webhook_type=user.webhook_type or "dingtalk",
        webhook_secret=user.webhook_secret or None,
        webhook_keywords=user.webhook_keywords or None,
    )


def refresh_webhook_pusher():
    """刷新平台默认 Webhook 推送器（配置变更后调用）"""
    global _webhook_pusher
    _webhook_pusher = None
    return get_webhook_pusher()
