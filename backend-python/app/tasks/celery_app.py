"""
Celery 应用配置
"""
from celery import Celery
from celery.schedules import crontab

from app.config import settings

# 创建 Celery 应用
celery_app = Celery(
    "ai_reminder",
    broker=settings.CELERY_BROKER_URL,
    backend=settings.CELERY_RESULT_BACKEND,
)

# 配置时区
celery_app.conf.timezone = settings.TIMEZONE
celery_app.conf.enable_utc = False

# 任务序列化配置
celery_app.conf.task_serializer = "json"
celery_app.conf.result_serializer = "json"
celery_app.conf.accept_content = ["json"]

# 任务可靠性配置
celery_app.conf.task_acks_late = True
celery_app.conf.task_reject_on_worker_lost = True

# Worker 并发数
celery_app.conf.worker_concurrency = settings.CELERY_WORKER_CONCURRENCY

# 自动发现任务
celery_app.autodiscover_tasks(["app.tasks"])

# Beat 周期性任务（用于系统维护）
celery_app.conf.beat_schedule = {
    # 每天凌晨 2 点清理 30 天前的推送日志
    "cleanup-old-push-logs": {
        "task": "app.tasks.maintenance.cleanup_old_push_logs",
        "schedule": crontab(hour=2, minute=0),
    },
    # 每小时检查一次过期任务状态
    "check-expired-tasks": {
        "task": "app.tasks.maintenance.check_expired_tasks",
        "schedule": crontab(minute=0),
    },
}
