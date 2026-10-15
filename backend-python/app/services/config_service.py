"""
系统配置服务
管理 WebHook、大模型 API 等配置
"""
import logging
from typing import Optional
from sqlalchemy.orm import Session

from app.models import SysConfig

logger = logging.getLogger(__name__)


def _apply_configs_to_runtime(configs: dict[str, str]):
    """将配置字典应用到运行时的 LLM 客户端和 WebHook 推送器"""
    import app.utils.llm_client as llm_module
    import app.utils.webhook_pusher as webhook_module
    from app.utils.llm_client import LLMClient
    from app.utils.webhook_pusher import WebhookPusher

    # 更新 LLM 客户端
    if configs.get("llm_api_key") or configs.get("llm_api_url"):
        llm_module._llm_client = LLMClient(
            api_key=configs.get("llm_api_key") or None,
            api_url=configs.get("llm_api_url") or None,
            model=configs.get("llm_model") or None,
            provider=configs.get("llm_provider") or None,
            timeout=int(configs.get("llm_timeout", "30")) if configs.get("llm_timeout") else None,
        )

    # 更新 WebHook 推送器
    if configs.get("webhook_url"):
        webhook_module._webhook_pusher = WebhookPusher(
            webhook_url=configs.get("webhook_url"),
            webhook_type=configs.get("webhook_type") or "dingtalk",
            webhook_secret=configs.get("webhook_secret") or None,
            webhook_keywords=configs.get("webhook_keywords") or None,
        )


def get_all_configs(db: Session) -> dict[str, str]:
    """获取所有配置项"""
    configs = db.query(SysConfig).all()
    return {c.config_key: c.config_value or "" for c in configs}


def get_config(db: Session, key: str) -> Optional[str]:
    """获取单个配置项"""
    config = db.query(SysConfig).filter(SysConfig.config_key == key).first()
    return config.config_value if config else None


def update_configs(db: Session, config_dict: dict[str, str]) -> bool:
    """
    批量更新配置项
    """
    try:
        for key, value in config_dict.items():
            config = db.query(SysConfig).filter(SysConfig.config_key == key).first()
            if config:
                config.config_value = value
            else:
                # 新增配置项
                new_config = SysConfig(
                    config_key=key,
                    config_value=value,
                    config_desc=key,
                )
                db.add(new_config)
        db.commit()

        # 从数据库重新读取所有配置并应用到运行时
        all_configs = get_all_configs(db)
        _apply_configs_to_runtime(all_configs)

        logger.info(f"配置已更新: {list(config_dict.keys())}")
        return True
    except Exception as e:
        db.rollback()
        logger.error(f"配置更新失败: {e}")
        return False


def get_llm_config(db: Session) -> dict:
    """获取平台默认大模型配置（保留兼容，实际用 get_platform_llm_config）"""
    return get_platform_llm_config(db)


def get_platform_llm_config(db: Session) -> dict:
    """获取平台默认大模型配置（仅管理员）"""
    keys = ["llm_provider", "llm_api_key", "llm_api_url", "llm_model", "llm_timeout"]
    all_configs = get_all_configs(db)
    return {k: all_configs.get(k, "") for k in keys}


def get_webhook_config(db: Session) -> dict:
    """获取 WebHook 相关配置"""
    keys = ["webhook_url", "webhook_type", "webhook_secret", "webhook_keywords",
            "webhook_max_retries", "webhook_retry_interval"]
    all_configs = get_all_configs(db)
    return {k: all_configs.get(k, "") for k in keys}


def get_registration_config(db: Session) -> dict:
    """获取注册相关配置"""
    all_configs = get_all_configs(db)
    return {
        "allow_public_registration": all_configs.get("allow_public_registration", "1") == "1",
        "require_email_verification": all_configs.get("require_email_verification", "0") == "1",
    }


def apply_db_configs_to_runtime(db: Session):
    """
    将数据库中的配置应用到运行时
    系统启动时调用，覆盖环境变量中的默认值
    """
    configs = get_all_configs(db)
    _apply_configs_to_runtime(configs)
    logger.info("运行时配置已从数据库加载")
