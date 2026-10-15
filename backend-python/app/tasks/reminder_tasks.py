"""
提醒任务 - Celery Worker 执行的任务
包含主提醒、前置提醒、推送重试逻辑
"""
import logging
from datetime import datetime

from celery import Task
from sqlalchemy.orm import Session

from app.tasks.celery_app import celery_app
from app.database import SessionLocal
from app.models import ReminderTask, PushLog, SysConfig, User
from app.utils.webhook_pusher import WebhookPusher, get_webhook_pusher_for_user, format_reminder_content
from app.utils.common import get_timezone
from app.utils.redis_client import get_redis
from app.config import settings

logger = logging.getLogger(__name__)


def _as_aware(dt: datetime):
    """将无时区的数据库时间转换为配置时区的 aware 时间，确保 Celery ETA 按时触发"""
    if dt is None:
        return None
    if dt.tzinfo is None:
        return dt.replace(tzinfo=get_timezone())
    return dt


def _get_retry_config(db: Session) -> dict:
    """从 sys_config 读取重试策略"""
    keys = ["webhook_max_retries", "webhook_retry_interval"]
    configs = db.query(SysConfig).filter(SysConfig.config_key.in_(keys)).all()
    config_dict = {c.config_key: c.config_value or "" for c in configs}
    return {
        "max_retries": int(config_dict.get("webhook_max_retries", str(settings.WEBHOOK_MAX_RETRIES))),
        "retry_interval": int(config_dict.get("webhook_retry_interval", str(settings.WEBHOOK_RETRY_INTERVAL))),
    }


# 幂等领取的租期（秒）：领取后若执行者异常退出未释放，到期自动失效，允许后续接管。
# 取值需大于一次推送 + 全部重试的总耗时（默认 3 次 × 60s ≈ 3 分钟）。
DELIVERY_LEASE_SECONDS = 900


def _delivery_key(task: ReminderTask, remind_type: str) -> str:
    """
    幂等键：任务 + 提醒类型 + 该类型的提醒时间。

    带上提醒时间，是为了让"改了时间后重新调度"仍能正常投递，
    而"同一提醒时间的重复派发"被识别为同一次投递。
    """
    when = task.pre_remind_time if remind_type == "pre" else task.main_remind_time
    return f"reminder:delivery:{task.id}:{remind_type}:{when.isoformat() if when else '-'}"


def _claim_delivery(task: ReminderTask, remind_type: str) -> bool:
    """
    尝试领取本次投递权。已被其它执行者领取则返回 False。

    重复派发的来源有多条：编辑时旧调度未被真正撤销、worker 重启导致 ETA 消息重新投递、
    同一任务被排队了多条消息。它们都无法用 task.status 拦截——前置提醒与主提醒
    共用同一 status，改状态会把主提醒挡在门外，所以用 (任务, 类型, 提醒时间) 维度的
    原子 SETNX 领取。
    """
    key = _delivery_key(task, remind_type)
    try:
        return bool(get_redis().set(key, "1", nx=True, ex=DELIVERY_LEASE_SECONDS))
    except Exception as e:
        # Redis 不可用时不能阻断正常提醒，退化为不幂等并告警
        logger.warning(f"领取投递权失败，本次退化为不幂等: task_id={task.id}, err={e}")
        return True


def _release_delivery(task: ReminderTask, remind_type: str) -> None:
    """释放投递权：推送失败且还会重试时调用，否则重试会被自己的租期挡住。"""
    try:
        get_redis().delete(_delivery_key(task, remind_type))
    except Exception as e:
        logger.warning(f"释放投递权失败: task_id={task.id}, err={e}")


class DBSessionTask(Task):
    """
    带数据库会话的 Celery 任务基类
    每个任务执行完毕后自动关闭会话
    """
    _db = None

    @property
    def db(self) -> Session:
        if self._db is None:
            self._db = SessionLocal()
        return self._db

    def after_return(self, status, retval, task_id, args, kwargs, einfo):
        """任务执行完毕后关闭数据库会话"""
        if self._db is not None:
            self._db.close()
            self._db = None


@celery_app.task(
    base=DBSessionTask,
    bind=True,
    max_retries=10,  # 硬上限，实际重试次数由数据库配置控制
    default_retry_delay=60,
    name="app.tasks.reminder.send_reminder",
)
def send_reminder(self, task_id: int, remind_type: str = "main"):
    """
    发送提醒任务（支持失败重试）

    Args:
        task_id: 提醒任务 ID
        remind_type: 提醒类型 - "main" 主提醒, "pre" 前置提醒
    """
    db = self.db
    task = db.query(ReminderTask).filter(ReminderTask.id == task_id).first()

    if not task:
        logger.error(f"提醒任务不存在: task_id={task_id}")
        return {"success": False, "error": "任务不存在"}

    if task.status == "cancelled":
        logger.info(f"任务已取消，跳过推送: task_id={task_id}")
        return {"success": True, "message": "任务已取消，跳过"}

    # 粗粒度状态门：已完成/已取消的任务不再推送。
    # 注意这里只是"读到就判断"，不具备原子性，真正的并发去重由下面的投递权领取负责。
    if task.status != "pending":
        logger.info(f"任务状态非 pending，跳过推送: task_id={task_id}, status={task.status}")
        return {"success": True, "message": f"任务状态为 {task.status}，跳过"}

    # 获取当前重试次数
    retry_count = self.request.retries if hasattr(self, 'request') else 0

    # 格式化消息内容
    if remind_type == "pre":
        title, content = format_reminder_content(task)
        title = f"⏰ 前置提醒: {task.title}"
        content = f"**这是提前提醒**\n\n" + content
    else:
        title, content = format_reminder_content(task)

    # 按用户配置推送
    user = db.query(User).filter(User.id == task.user_id).first()
    if not user:
        logger.error(f"任务所属用户不存在: user_id={task.user_id}")
        return {"success": False, "error": "用户不存在"}

    try:
        pusher = get_webhook_pusher_for_user(user)
    except ValueError as e:
        logger.warning(f"用户未配置 WebHook，跳过推送: user_id={user.id}, task_id={task_id}")
        return {"success": False, "error": str(e)}

    # 幂等领取：同一 (任务, 提醒类型, 提醒时间) 只允许投递一次。
    # 重复派发的 ETA 消息到这里会被挡下，不再出现"同一时刻推两条"。
    if not _claim_delivery(task, remind_type):
        logger.info(f"该提醒已由其它执行者投递，跳过重复推送: "
                    f"task_id={task_id}, remind_type={remind_type}")
        return {
            "success": True,
            "task_id": task_id,
            "remind_type": remind_type,
            "message": "重复派发，已跳过",
        }

    # 执行推送
    success, error_msg, response_body = pusher.push(title, content)

    # 记录推送日志
    push_log = PushLog(
        task_id=task_id,
        remind_type=remind_type,
        push_time=datetime.now(),
        push_content=f"{title}\n{content}",
        webhook_url=user.webhook_url,
        status="success" if success else "failed",
        error_message=error_msg if not success else None,
        retry_count=retry_count,
        response_body=response_body,
    )
    db.add(push_log)
    db.commit()

    if success:
        # 推送成功
        if remind_type == "main":
            # 主提醒成功，任务标记为已完成
            task.status = "completed"
            db.commit()
            logger.info(f"主提醒推送成功: task_id={task_id}, title={task.title}")
        else:
            logger.info(f"前置提醒推送成功: task_id={task_id}, title={task.title}")

        return {
            "success": True,
            "task_id": task_id,
            "remind_type": remind_type,
            "retry_count": retry_count,
        }
    else:
        # 推送失败，触发重试
        logger.warning(
            f"提醒推送失败 (第{retry_count + 1}次): "
            f"task_id={task_id}, remind_type={remind_type}, error={error_msg}"
        )

        # 判断是否还有重试次数（使用平台重试策略）
        retry_cfg = _get_retry_config(db)
        max_retries = retry_cfg["max_retries"]
        retry_interval = retry_cfg["retry_interval"]
        if retry_count < max_retries:
            # 释放投递权，否则本次重试会被自己刚领取的租期挡住
            _release_delivery(task, remind_type)
            # 还有重试次数，抛出重试
            raise self.retry(exc=Exception(error_msg), countdown=retry_interval)
        else:
            # 重试次数耗尽
            if remind_type == "main":
                task.status = "failed"
                db.commit()
            logger.error(
                f"提醒推送最终失败 (已重试{retry_count}次): "
                f"task_id={task_id}, remind_type={remind_type}"
            )
            return {
                "success": False,
                "task_id": task_id,
                "remind_type": remind_type,
                "error": error_msg,
                "retry_count": retry_count,
            }


def schedule_reminder_task(task: ReminderTask) -> tuple[str, str]:
    """
    调度提醒任务
    为主提醒和前置提醒分别创建 Celery 任务

    Args:
        task: 提醒任务对象

    Returns:
        (主任务ID, 前置任务ID) 前置任务ID可能为空字符串
    """
    main_task_id = ""
    pre_task_id = ""

    # 调度主提醒（ETA 必须是 aware 时间，否则部分 Celery 版本不触发）
    if task.main_remind_time:
        result = send_reminder.apply_async(
            args=[task.id, "main"],
            eta=_as_aware(task.main_remind_time),
        )
        main_task_id = result.id
        logger.info(f"已调度主提醒任务: task_id={task.id}, celery_id={main_task_id}, "
                    f"eta={task.main_remind_time}")

    # 调度前置提醒（ETA 必须是 aware 时间，否则部分 Celery 版本不触发）
    if task.pre_remind_time:
        result = send_reminder.apply_async(
            args=[task.id, "pre"],
            eta=_as_aware(task.pre_remind_time),
        )
        pre_task_id = result.id
        logger.info(f"已调度前置提醒任务: task_id={task.id}, celery_id={pre_task_id}, "
                    f"eta={task.pre_remind_time}")

    return main_task_id, pre_task_id


def revoke_reminder_task(task: ReminderTask):
    """
    撤销提醒任务（编辑/删除/取消时调用）

    Args:
        task: 提醒任务对象
    """
    from celery.result import AsyncResult

    if task.celery_task_id:
        try:
            async_result = AsyncResult(task.celery_task_id, app=celery_app)
            async_result.revoke(terminate=True)
            logger.info(f"已撤销主提醒任务: celery_id={task.celery_task_id}")
        except Exception as e:
            logger.warning(f"撤销主提醒任务失败: {e}")

    if task.pre_celery_task_id:
        try:
            async_result = AsyncResult(task.pre_celery_task_id, app=celery_app)
            async_result.revoke(terminate=True)
            logger.info(f"已撤销前置提醒任务: celery_id={task.pre_celery_task_id}")
        except Exception as e:
            logger.warning(f"撤销前置提醒任务失败: {e}")
