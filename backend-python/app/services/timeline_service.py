"""
时间线记事服务
处理时间线记录的 CRUD、AI 解析
"""
import logging
import json
from datetime import datetime
from typing import Optional, List
from sqlalchemy.orm import Session

from app.models import TimelineRecord, User
from app.utils.llm_client import get_llm_client_for_user
from app.utils.common import parse_datetime_str, now_local_naive

logger = logging.getLogger(__name__)


def ai_parse_timeline(text: str, user: Optional[User] = None) -> list[dict]:
    """
    使用 AI 解析自然语言为时间线事件列表
    优先使用用户自己的 LLM 配置，否则回退平台默认模型。
    """
    llm = get_llm_client_for_user(user)
    result = llm.parse_timeline(text)
    events = result.get("events", [])
    return events


def create_timeline_record(
    db: Session,
    user_id: int,
    event_time: datetime,
    event_description: str,
    key_metrics: Optional[str] = None,
    category: str = "general",
    original_text: Optional[str] = None,
) -> TimelineRecord:
    """
    创建时间线记录
    """
    record = TimelineRecord(
        user_id=user_id,
        event_time=event_time,
        event_description=event_description,
        key_metrics=key_metrics,
        category=category,
        original_text=original_text,
    )
    db.add(record)
    db.commit()
    db.refresh(record)
    logger.info(f"创建时间线记录: id={record.id}")
    return record


def batch_create_timeline_records(
    db: Session,
    user_id: int,
    events: list[dict],
    original_text: Optional[str] = None,
) -> List[TimelineRecord]:
    """
    批量创建时间线记录
    """
    records = []
    for event in events:
        try:
            event_time_str = event.get("event_time", "")
            event_time = parse_datetime_str(event_time_str)
        except ValueError:
            # 解析失败则使用当前时间
            event_time = now_local_naive()

        description = event.get("event_description", "").strip()
        if not description:
            continue

        key_metrics = event.get("key_metrics")
        # 如果 key_metrics 是列表，转为逗号分隔字符串
        if isinstance(key_metrics, list):
            key_metrics = ", ".join(str(m) for m in key_metrics)

        category = event.get("category", "general")

        record = TimelineRecord(
            user_id=user_id,
            event_time=event_time,
            event_description=description,
            key_metrics=key_metrics,
            category=category,
            original_text=original_text,
        )
        db.add(record)
        records.append(record)

    db.commit()
    for record in records:
        db.refresh(record)

    logger.info(f"批量创建时间线记录: {len(records)} 条")
    return records


def get_timeline_record(db: Session, record_id: int, user_id: int) -> Optional[TimelineRecord]:
    """获取单条时间线记录"""
    return (
        db.query(TimelineRecord)
        .filter(TimelineRecord.id == record_id, TimelineRecord.user_id == user_id)
        .first()
    )


def list_timeline_records(
    db: Session,
    user_id: int,
    category: Optional[str] = None,
    start_date: Optional[datetime] = None,
    end_date: Optional[datetime] = None,
    page: int = 1,
    page_size: int = 50,
) -> tuple[List[TimelineRecord], int]:
    """
    获取时间线记录列表（分页，按时间倒序）
    返回: (记录列表, 总条数)
    """
    query = db.query(TimelineRecord).filter(TimelineRecord.user_id == user_id)

    if category:
        query = query.filter(TimelineRecord.category == category)

    if start_date:
        query = query.filter(TimelineRecord.event_time >= start_date)

    if end_date:
        query = query.filter(TimelineRecord.event_time <= end_date)

    total = query.count()
    records = (
        query.order_by(TimelineRecord.event_time.desc())
        .offset((page - 1) * page_size)
        .limit(page_size)
        .all()
    )
    return records, total


def update_timeline_record(
    db: Session,
    record_id: int,
    user_id: int,
    event_time: Optional[datetime] = None,
    event_description: Optional[str] = None,
    key_metrics: Optional[str] = None,
    category: Optional[str] = None,
) -> Optional[TimelineRecord]:
    """
    更新时间线记录
    """
    record = get_timeline_record(db, record_id, user_id)
    if not record:
        return None

    if event_time is not None:
        record.event_time = event_time
    if event_description is not None:
        record.event_description = event_description
    if key_metrics is not None:
        record.key_metrics = key_metrics
    if category is not None:
        record.category = category

    db.commit()
    db.refresh(record)
    logger.info(f"更新时间线记录: id={record_id}")
    return record


def delete_timeline_record(db: Session, record_id: int, user_id: int) -> bool:
    """
    删除时间线记录
    """
    record = get_timeline_record(db, record_id, user_id)
    if not record:
        return False

    db.delete(record)
    db.commit()
    logger.info(f"删除时间线记录: id={record_id}")
    return True
