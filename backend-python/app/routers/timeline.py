"""
时间线记事 API 路由
"""
import logging
from datetime import datetime
from typing import Optional
from fastapi import APIRouter, Request, Depends, HTTPException, Form, Query
from fastapi.responses import JSONResponse
from sqlalchemy.orm import Session

from app.database import get_db
from app.services import (
    get_user_by_token,
    get_user_by_id,
    ai_parse_timeline,
    create_timeline_record,
    batch_create_timeline_records,
    get_timeline_record,
    list_timeline_records,
    update_timeline_record,
    delete_timeline_record,
)
from app.utils.common import parse_datetime_str, extract_session_token

router = APIRouter(prefix="/api/timeline", tags=["时间线"])

logger = logging.getLogger(__name__)


def get_current_user_id(request: Request) -> int:
    """获取当前登录用户 ID"""
    token = extract_session_token(request)
    user_id = get_user_by_token(token)
    if not user_id:
        raise HTTPException(status_code=401, detail="未登录")
    return user_id


@router.post("/parse")
async def parse_timeline(
    request: Request,
    text: str = Form(...),
    db: Session = Depends(get_db),
):
    """AI 解析时间线自然语言"""
    user_id = get_current_user_id(request)

    if not text.strip():
        raise HTTPException(status_code=400, detail="输入文本不能为空")

    try:
        user = get_user_by_id(db, user_id)
        events = ai_parse_timeline(text.strip(), user=user)
        return JSONResponse({"success": True, "data": {"events": events}})
    except Exception as e:
        logger.error(f"AI 解析时间线失败: {e}")
        return JSONResponse(
            {"success": False, "error": str(e)},
            status_code=500,
        )


@router.post("")
async def create_timeline(
    request: Request,
    event_time: str = Form(...),
    event_description: str = Form(...),
    key_metrics: Optional[str] = Form(None),
    category: str = Form("general"),
    original_text: Optional[str] = Form(None),
    db: Session = Depends(get_db),
):
    """创建单条时间线记录"""
    user_id = get_current_user_id(request)

    try:
        event_dt = parse_datetime_str(event_time)
    except ValueError:
        raise HTTPException(status_code=400, detail="事件时间格式不正确")

    if not event_description.strip():
        raise HTTPException(status_code=400, detail="事件描述不能为空")

    try:
        record = create_timeline_record(
            db=db,
            user_id=user_id,
            event_time=event_dt,
            event_description=event_description.strip(),
            key_metrics=key_metrics.strip() if key_metrics else None,
            category=category.strip() if category else "general",
            original_text=original_text.strip() if original_text else None,
        )
        return JSONResponse({"success": True, "record_id": record.id})
    except Exception as e:
        logger.error(f"创建时间线记录失败: {e}")
        return JSONResponse(
            {"success": False, "error": str(e)},
            status_code=500,
        )


@router.post("/batch")
async def batch_create_timeline(
    request: Request,
    db: Session = Depends(get_db),
):
    """批量创建时间线记录（从 AI 解析结果）"""
    user_id = get_current_user_id(request)

    try:
        import json
        body = await request.json()
        events = body.get("events", [])
        original_text = body.get("original_text", "")
    except Exception:
        form = await request.form()
        events_json = form.get("events", "[]")
        original_text = form.get("original_text", "")
        try:
            events = json.loads(events_json) if isinstance(events_json, str) else events_json
        except json.JSONDecodeError:
            events = []

    if not events:
        raise HTTPException(status_code=400, detail="事件列表不能为空")

    try:
        records = batch_create_timeline_records(
            db=db,
            user_id=user_id,
            events=events,
            original_text=original_text,
        )
        return JSONResponse({
            "success": True,
            "count": len(records),
            "ids": [r.id for r in records],
        })
    except Exception as e:
        logger.error(f"批量创建时间线记录失败: {e}")
        return JSONResponse(
            {"success": False, "error": str(e)},
            status_code=500,
        )


@router.get("")
async def list_timeline(
    request: Request,
    category: str = Query(""),
    page: int = Query(1),
    page_size: int = Query(50),
    db: Session = Depends(get_db),
):
    """时间线记录列表（分页）"""
    user_id = get_current_user_id(request)

    # 分页参数上下限保护
    page = max(1, page)
    page_size = min(max(page_size, 1), 100)

    records, total = list_timeline_records(
        db,
        user_id,
        category=category or None,
        page=page,
        page_size=page_size,
    )

    return JSONResponse({
        "success": True,
        "data": {
            "items": [
                {
                    "id": record.id,
                    "event_time": record.event_time.strftime("%Y-%m-%d %H:%M:%S"),
                    "event_description": record.event_description,
                    "key_metrics": record.key_metrics,
                    "category": record.category,
                    "original_text": record.original_text,
                    "created_at": record.created_at.strftime("%Y-%m-%d %H:%M:%S"),
                }
                for record in records
            ],
            "total": total,
            "page": page,
            "page_size": page_size,
        },
    })


@router.get("/{record_id}")
async def get_timeline(
    request: Request,
    record_id: int,
    db: Session = Depends(get_db),
):
    """获取单条时间线记录"""
    user_id = get_current_user_id(request)

    record = get_timeline_record(db, record_id, user_id)
    if not record:
        raise HTTPException(status_code=404, detail="记录不存在")

    return JSONResponse({
        "success": True,
        "data": {
            "id": record.id,
            "event_time": record.event_time.strftime("%Y-%m-%d %H:%M:%S"),
            "event_description": record.event_description,
            "key_metrics": record.key_metrics,
            "category": record.category,
            "original_text": record.original_text,
            "created_at": record.created_at.strftime("%Y-%m-%d %H:%M:%S"),
        }
    })


@router.put("/{record_id}")
async def update_timeline(
    request: Request,
    record_id: int,
    db: Session = Depends(get_db),
):
    """更新时间线记录"""
    user_id = get_current_user_id(request)

    form = await request.form()
    event_time = form.get("event_time")
    event_description = form.get("event_description")
    key_metrics = form.get("key_metrics")
    category = form.get("category")

    event_dt = None
    if event_time:
        try:
            event_dt = parse_datetime_str(event_time)
        except ValueError:
            raise HTTPException(status_code=400, detail="事件时间格式不正确")

    try:
        record = update_timeline_record(
            db=db,
            record_id=record_id,
            user_id=user_id,
            event_time=event_dt,
            event_description=event_description.strip() if event_description else None,
            key_metrics=key_metrics.strip() if key_metrics else None,
            category=category.strip() if category else None,
        )
        if not record:
            raise HTTPException(status_code=404, detail="记录不存在")
        return JSONResponse({"success": True, "record_id": record.id})
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"更新时间线记录失败: {e}")
        return JSONResponse(
            {"success": False, "error": str(e)},
            status_code=500,
        )


@router.delete("/{record_id}")
async def delete_timeline(
    request: Request,
    record_id: int,
    db: Session = Depends(get_db),
):
    """删除时间线记录"""
    user_id = get_current_user_id(request)

    success = delete_timeline_record(db, record_id, user_id)
    if not success:
        raise HTTPException(status_code=404, detail="记录不存在")

    return JSONResponse({"success": True})
