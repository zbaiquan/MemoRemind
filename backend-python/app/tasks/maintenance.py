"""
系统维护任务 - 由 Celery Beat 周期性触发
"""
import logging
from datetime import datetime, timedelta

from celery import Task

from app.tasks.celery_app import celery_app
from app.database import SessionLocal
from app.models import PushLog, ReminderTask
from app.tasks.reminder_tasks import recover_missed_reminders

logger = logging.getLogger(__name__)


class DBSessionTask(Task):
    """带数据库会话的任务基类"""
    _db = None

    @property
    def db(self):
        if self._db is None:
            self._db = SessionLocal()
        return self._db

    def after_return(self, status, retval, task_id, args, kwargs, einfo):
        if self._db is not None:
            self._db.close()
            self._db = None


@celery_app.task(base=DBSessionTask, name="app.tasks.maintenance.cleanup_old_push_logs")
def cleanup_old_push_logs():
    """
    清理 30 天前的推送日志
    """
    db = cleanup_old_push_logs.db
    cutoff_date = datetime.now() - timedelta(days=30)

    try:
        deleted = db.query(PushLog).filter(PushLog.push_time < cutoff_date).delete()
        db.commit()
        logger.info(f"清理过期推送日志完成，删除 {deleted} 条记录")
        return {"success": True, "deleted_count": deleted}
    except Exception as e:
        db.rollback()
        logger.error(f"清理过期推送日志失败: {e}")
        return {"success": False, "error": str(e)}


@celery_app.task(base=DBSessionTask, name="app.tasks.maintenance.check_expired_tasks")
def check_expired_tasks():
    """
    检查过期但未完成的任务，执行补推与状态修正。

    作为「启动时补推」之外的兜底机制，每小时运行一次：
      1. 调用 recover_missed_reminders() 对漏发的 pending 提醒执行补推；
      2. 对超出补推回溯窗口的过期 pending 任务，按推送日志修正状态
         （有成功日志→completed，有失败日志→failed），避免长期悬而未决。
    """
    # 1) 补推漏发提醒（幂等，内部有 push_log 判重）
    try:
        recovery = recover_missed_reminders()
    except Exception as e:
        logger.error(f"补推漏提醒失败: {e}")
        recovery = {"success": False, "error": str(e)}

    # 2) 修正超出回溯窗口的过期任务状态
    db = check_expired_tasks.db
    now = datetime.now()
    # 超过回溯窗口仍 pending 的，不再补推，只按日志修正状态
    from app.config import settings
    cutoff = now - timedelta(days=settings.MISSED_REMINDER_LOOKBACK_DAYS)

    try:
        stale_tasks = (
            db.query(ReminderTask)
            .filter(
                ReminderTask.status == "pending",
                ReminderTask.main_remind_time < cutoff,
            )
            .all()
        )

        updated_count = 0
        for task in stale_tasks:
            success_log = (
                db.query(PushLog)
                .filter(
                    PushLog.task_id == task.id,
                    PushLog.remind_type == "main",
                    PushLog.status == "success",
                )
                .first()
            )
            if success_log:
                task.status = "completed"
                updated_count += 1
            else:
                failed_log = (
                    db.query(PushLog)
                    .filter(
                        PushLog.task_id == task.id,
                        PushLog.remind_type == "main",
                        PushLog.status == "failed",
                    )
                    .order_by(PushLog.push_time.desc())
                    .first()
                )
                if failed_log:
                    task.status = "failed"
                    updated_count += 1

        if updated_count > 0:
            db.commit()

        logger.info(
            f"检查过期任务完成: 补推={recovery}, 状态修正 {updated_count} 条, "
            f"扫描超期任务 {len(stale_tasks)} 条"
        )
        return {
            "success": True,
            "recovery": recovery,
            "status_updated": updated_count,
            "stale_scanned": len(stale_tasks),
        }
    except Exception as e:
        db.rollback()
        logger.error(f"检查过期任务失败: {e}")
        return {"success": False, "error": str(e)}
