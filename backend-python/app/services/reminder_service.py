"""
提醒任务服务
处理提醒任务的 CRUD、AI 解析、调度管理
"""
import logging
from datetime import datetime
from typing import Optional, List
from sqlalchemy.orm import Session

from app.models import ReminderTask, PushLog, User
from app.utils.llm_client import get_llm_client_for_user
from app.utils.common import parse_datetime_str
from app.tasks.reminder_tasks import schedule_reminder_task, revoke_reminder_task

logger = logging.getLogger(__name__)


def ai_parse_reminder(text: str, user: Optional[User] = None) -> dict:
    """
    使用 AI 解析自然语言为提醒任务结构
    优先使用用户自己的 LLM 配置，否则回退平台默认模型。
    """
    llm = get_llm_client_for_user(user)
    result = llm.parse_reminder(text)
    return result


def create_reminder_task(
    db: Session,
    user_id: int,
    title: str,
    main_remind_time: datetime,
    pre_remind_time: Optional[datetime] = None,
    location: Optional[str] = None,
    materials: Optional[str] = None,
    remark: Optional[str] = None,
    original_text: Optional[str] = None,
) -> ReminderTask:
    """
    创建提醒任务并调度
    """
    task = ReminderTask(
        user_id=user_id,
        title=title,
        main_remind_time=main_remind_time,
        pre_remind_time=pre_remind_time,
        location=location,
        materials=materials,
        remark=remark,
        status="pending",
        original_text=original_text,
    )
    db.add(task)
    db.flush()  # 获取 ID

    # 调度 Celery 任务
    main_task_id, pre_task_id = schedule_reminder_task(task)
    task.celery_task_id = main_task_id
    task.pre_celery_task_id = pre_task_id

    db.commit()
    db.refresh(task)
    logger.info(f"创建提醒任务: id={task.id}, title={task.title}")
    return task


def get_reminder_task(db: Session, task_id: int, user_id: int) -> Optional[ReminderTask]:
    """获取单个提醒任务"""
    return (
        db.query(ReminderTask)
        .filter(ReminderTask.id == task_id, ReminderTask.user_id == user_id)
        .first()
    )


def list_reminder_tasks(
    db: Session,
    user_id: int,
    status: Optional[str] = None,
    page: int = 1,
    page_size: int = 20,
) -> tuple[List[ReminderTask], int]:
    """
    获取提醒任务列表（分页）
    返回: (任务列表, 总条数)
    """
    query = db.query(ReminderTask).filter(ReminderTask.user_id == user_id)

    if status:
        query = query.filter(ReminderTask.status == status)

    total = query.count()
    tasks = (
        query.order_by(ReminderTask.main_remind_time.desc())
        .offset((page - 1) * page_size)
        .limit(page_size)
        .all()
    )
    return tasks, total


def update_reminder_task(
    db: Session,
    task_id: int,
    user_id: int,
    title: Optional[str] = None,
    main_remind_time: Optional[datetime] = None,
    pre_remind_time: Optional[datetime] = None,
    location: Optional[str] = None,
    materials: Optional[str] = None,
    remark: Optional[str] = None,
) -> Optional[ReminderTask]:
    """
    更新提醒任务（会重新调度）
    """
    task = get_reminder_task(db, task_id, user_id)
    if not task:
        return None

    # 如果任务已完成或已取消，不允许修改时间
    if task.status in ("completed", "cancelled"):
        # 只允许修改非时间字段
        if title is not None:
            task.title = title
        if location is not None:
            task.location = location
        if materials is not None:
            task.materials = materials
        if remark is not None:
            task.remark = remark
        db.commit()
        db.refresh(task)
        return task

    # 撤销旧的调度任务
    revoke_reminder_task(task)

    # 更新字段
    if title is not None:
        task.title = title
    if main_remind_time is not None:
        task.main_remind_time = main_remind_time
    if pre_remind_time is not None:
        task.pre_remind_time = pre_remind_time
    if location is not None:
        task.location = location
    if materials is not None:
        task.materials = materials
    if remark is not None:
        task.remark = remark

    # 重置状态为待执行
    task.status = "pending"

    # 重新调度
    main_task_id, pre_task_id = schedule_reminder_task(task)
    task.celery_task_id = main_task_id
    task.pre_celery_task_id = pre_task_id

    db.commit()
    db.refresh(task)
    logger.info(f"更新提醒任务: id={task.id}")
    return task


def cancel_reminder_task(db: Session, task_id: int, user_id: int) -> bool:
    """
    取消提醒任务
    """
    task = get_reminder_task(db, task_id, user_id)
    if not task:
        return False

    if task.status in ("completed", "cancelled"):
        return True

    # 撤销调度
    revoke_reminder_task(task)

    task.status = "cancelled"
    db.commit()
    logger.info(f"取消提醒任务: id={task_id}")
    return True


def delete_reminder_task(db: Session, task_id: int, user_id: int) -> bool:
    """
    删除提醒任务
    """
    task = get_reminder_task(db, task_id, user_id)
    if not task:
        return False

    # 撤销调度
    revoke_reminder_task(task)

    # 删除关联的推送日志（可选，保留日志）
    # db.query(PushLog).filter(PushLog.task_id == task_id).delete()

    db.delete(task)
    db.commit()
    logger.info(f"删除提醒任务: id={task_id}")
    return True


def get_push_logs(db: Session, task_id: int, user_id: int) -> List[PushLog]:
    """
    获取任务的推送日志
    """
    task = get_reminder_task(db, task_id, user_id)
    if not task:
        return []

    logs = (
        db.query(PushLog)
        .filter(PushLog.task_id == task_id)
        .order_by(PushLog.push_time.desc())
        .all()
    )
    return logs
