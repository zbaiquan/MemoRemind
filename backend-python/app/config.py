"""
应用配置模块
从环境变量读取配置，支持 .env 文件
"""
import os
from pathlib import Path
from dotenv import load_dotenv

# 加载 .env 文件
env_path = Path(__file__).parent.parent / '.env'
if env_path.exists():
    load_dotenv(env_path)


class Settings:
    """应用全局配置"""

    # ---------- MySQL ----------
    MYSQL_HOST: str = os.getenv("MYSQL_HOST", "127.0.0.1")
    MYSQL_PORT: int = int(os.getenv("MYSQL_PORT", "3306"))
    MYSQL_USER: str = os.getenv("MYSQL_USER", "reminder_user")
    MYSQL_PASSWORD: str = os.getenv("MYSQL_PASSWORD", "")
    MYSQL_DATABASE: str = os.getenv("MYSQL_DATABASE", "ai_reminder")

    @property
    def DATABASE_URL(self) -> str:
        return (
            f"mysql+pymysql://{self.MYSQL_USER}:{self.MYSQL_PASSWORD}"
            f"@{self.MYSQL_HOST}:{self.MYSQL_PORT}/{self.MYSQL_DATABASE}?charset=utf8mb4"
        )

    # ---------- Redis ----------
    REDIS_HOST: str = os.getenv("REDIS_HOST", "127.0.0.1")
    REDIS_PORT: int = int(os.getenv("REDIS_PORT", "6379"))
    REDIS_DB: int = int(os.getenv("REDIS_DB", "0"))
    REDIS_PASSWORD: str = os.getenv("REDIS_PASSWORD", "")

    @property
    def REDIS_URL(self) -> str:
        if self.REDIS_PASSWORD:
            return f"redis://:{self.REDIS_PASSWORD}@{self.REDIS_HOST}:{self.REDIS_PORT}/{self.REDIS_DB}"
        return f"redis://{self.REDIS_HOST}:{self.REDIS_PORT}/{self.REDIS_DB}"

    # ---------- FastAPI ----------
    APP_HOST: str = os.getenv("APP_HOST", "0.0.0.0")
    APP_PORT: int = int(os.getenv("APP_PORT", "8066"))
    APP_SECRET_KEY: str = os.getenv("APP_SECRET_KEY", "change-me-please")
    TIMEZONE: str = os.getenv("TIMEZONE", "Asia/Shanghai")

    # ---------- LLM ----------
    LLM_PROVIDER: str = os.getenv("LLM_PROVIDER", "doubao")
    LLM_API_KEY: str = os.getenv("LLM_API_KEY", "")
    LLM_API_URL: str = os.getenv("LLM_API_URL", "")
    LLM_MODEL: str = os.getenv("LLM_MODEL", "doubao-pro-32k")
    LLM_TIMEOUT: int = int(os.getenv("LLM_TIMEOUT", "30"))

    # ---------- WebHook ----------
    WEBHOOK_URL: str = os.getenv("WEBHOOK_URL", "")
    WEBHOOK_TYPE: str = os.getenv("WEBHOOK_TYPE", "dingtalk")
    WEBHOOK_SECRET: str = os.getenv("WEBHOOK_SECRET", "")
    WEBHOOK_KEYWORDS: str = os.getenv("WEBHOOK_KEYWORDS", "")
    WEBHOOK_MAX_RETRIES: int = int(os.getenv("WEBHOOK_MAX_RETRIES", "3"))
    WEBHOOK_RETRY_INTERVAL: int = int(os.getenv("WEBHOOK_RETRY_INTERVAL", "60"))

    # ---------- Celery ----------
    # 默认复用 Redis 配置（DB1=broker, DB2=result），可通过环境变量单独覆盖
    CELERY_BROKER_URL: str = os.getenv(
        "CELERY_BROKER_URL",
        f"redis://:{REDIS_PASSWORD}@{REDIS_HOST}:{REDIS_PORT}/1" if REDIS_PASSWORD
        else f"redis://{REDIS_HOST}:{REDIS_PORT}/1",
    )
    CELERY_RESULT_BACKEND: str = os.getenv(
        "CELERY_RESULT_BACKEND",
        f"redis://:{REDIS_PASSWORD}@{REDIS_HOST}:{REDIS_PORT}/2" if REDIS_PASSWORD
        else f"redis://{REDIS_HOST}:{REDIS_PORT}/2",
    )
    CELERY_WORKER_CONCURRENCY: int = int(os.getenv("CELERY_WORKER_CONCURRENCY", "2"))

    # ---------- 漏提醒补推 ----------
    # 服务重启时回溯的天数，超过该窗口的过期提醒不再补推（避免补发太久远的提醒）
    MISSED_REMINDER_LOOKBACK_DAYS: int = int(os.getenv("MISSED_REMINDER_LOOKBACK_DAYS", "7"))
    # 单次启动补推的最大数量，防止极端情况下批量推送风暴
    MISSED_REMINDER_MAX_BATCH: int = int(os.getenv("MISSED_REMINDER_MAX_BATCH", "50"))

    # ---------- Admin ----------
    ADMIN_USERNAME: str = os.getenv("ADMIN_USERNAME", "admin")
    ADMIN_PASSWORD: str = os.getenv("ADMIN_PASSWORD", "")

    # ---------- 启动数据库等待 ----------
    # 容器编排下 MySQL 可能晚于本服务就绪：启动时按指数退避重试连接，
    # 超过最长等待时间仍不可用则终止启动，避免在平台配置未加载时对外服务。
    DB_STARTUP_MAX_WAIT_SECONDS: int = int(os.getenv("DB_STARTUP_MAX_WAIT_SECONDS", "180"))
    DB_STARTUP_INITIAL_BACKOFF_SECONDS: float = float(
        os.getenv("DB_STARTUP_INITIAL_BACKOFF_SECONDS", "2")
    )
    DB_STARTUP_MAX_BACKOFF_SECONDS: float = float(
        os.getenv("DB_STARTUP_MAX_BACKOFF_SECONDS", "15")
    )


settings = Settings()
