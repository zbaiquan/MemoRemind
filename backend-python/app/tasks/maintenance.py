"""
系统维护任务 - 由 Celery Beat 周期性触发
"""
import logging
from datetime import datetime, timedelta

from celery import Task

from app.tasks.celery_app import celery_app
from app.database import SessionLocal
from app.models import PushLog, ReminderTask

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
    检查过期但未完成的任务，标记状态
    用于防止 Celery 任务丢失导致任务一直处于 pending 状态
    """
    db = check_expired_tasks.db
    now = datetime.now()

    try:
        # 查询主提醒时间已过但状态仍为 pending 的任务
        expired_tasks = (
            db.query(ReminderTask)
            .filter(
                ReminderTask.status == "pending",
                ReminderTask.main_remind_time < now,
            )
            .all()
        )

        updated_count = 0
        for task in expired_tasks:
            # 检查是否有成功的推送记录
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
                # 检查是否有失败的推送记录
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

        logger.info(f"检查过期任务完成，更新 {updated_count} 条任务状态")
        return {"success": True, "updated_count": updated_count, "checked_count": len(expired_tasks)}
    except Exception as e:
        db.rollback()
        logger.error(f"检查过期任务失败: {e}")
        return {"success": False, "error": str(e)}
