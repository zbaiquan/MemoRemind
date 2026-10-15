"""
邮件发送服务
通过 SMTP 发送邮件（如邮箱验证）。
未配置 SMTP 时进入开发模式：把验证链接打印到日志，不真实发信。
"""
import logging
import smtplib
from email.mime.text import MIMEText
from email.mime.multipart import MIMEMultipart
from typing import Optional

from sqlalchemy.orm import Session

from app.services import get_all_configs

logger = logging.getLogger(__name__)


def _get_smtp_config(db: Session) -> dict:
    """从数据库读取 SMTP 配置"""
    configs = get_all_configs(db)
    return {
        "host": configs.get("smtp_host", ""),
        "port": int(configs.get("smtp_port", "465")),
        "user": configs.get("smtp_user", ""),
        "password": configs.get("smtp_password", ""),
        "from_addr": configs.get("smtp_from", ""),
        "use_ssl": configs.get("smtp_use_ssl", "1") == "1",
    }


def is_smtp_configured(db: Session) -> bool:
    """SMTP 是否已配置（有 host 和 user 才算配置好）"""
    cfg = _get_smtp_config(db)
    return bool(cfg["host"] and cfg["user"])


def send_email(db: Session, to_addr: str, subject: str, html_body: str) -> tuple[bool, str]:
    """
    发送邮件。
    返回 (成功与否, 消息)。
    未配置 SMTP 时走开发模式：日志输出内容，返回成功但提示未真实发送。
    """
    cfg = _get_smtp_config(db)

    # 开发模式：未配置 SMTP
    if not is_smtp_configured(db):
        logger.info(f"[开发模式-未发信] 收件人={to_addr} 主题={subject}\n内容: {html_body[:300]}")
        return True, "开发模式：SMTP 未配置，邮件内容已输出到日志"

    try:
        msg = MIMEMultipart("alternative")
        msg["From"] = cfg["from_addr"] or cfg["user"]
        msg["To"] = to_addr
        msg["Subject"] = subject
        msg.attach(MIMEText(html_body, "html", "utf-8"))

        if cfg["use_ssl"]:
            server = smtplib.SMTP_SSL(cfg["host"], cfg["port"], timeout=30)
        else:
            server = smtplib.SMTP(cfg["host"], cfg["port"], timeout=30)
            server.starttls()

        server.login(cfg["user"], cfg["password"])
        server.sendmail(msg["From"], [to_addr], msg.as_string())
        server.quit()
        logger.info(f"邮件发送成功: {to_addr} - {subject}")
        return True, "发送成功"
    except Exception as e:
        logger.error(f"邮件发送失败: {e}")
        return False, str(e)
