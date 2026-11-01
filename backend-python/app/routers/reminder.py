"""
提醒任务 API 路由
"""
import logging
from datetime import datetime
from typing import List, Optional
from fastapi import APIRouter, Request, Depends, HTTPException, Form, Query
from fastapi.responses import JSONResponse, RedirectResponse
from pydantic import BaseModel
from sqlalchemy.orm import Session

from app.database import get_db
from app.services import (
    get_user_by_token,
    get_user_by_id,
    ai_parse_reminder,
    create_reminder_task,
    get_reminder_task,
    list_reminder_tasks,
    update_reminder_task,
    cancel_reminder_task,
    delete_reminder_task,
    get_push_logs,
)
from app.utils.common import parse_datetime_str, extract_session_token

router = APIRouter(prefix="/api/reminders", tags=["提醒任务"])

logger = logging.getLogger(__name__)


def get_current_user_id(request: Request) -> int:
    """获取当前登录用户 ID"""
    token = extract_session_token(request)
    user_id = get_user_by_token(token)
    if not user_id:
        raise HTTPException(status_code=401, detail="未登录")
    return user_id


@router.post("/parse")
async def parse_reminder(
    request: Request,
    text: str = Form(...),
    db: Session = Depends(get_db),
):
    """AI 解析提醒任务自然语言"""
    user_id = get_current_user_id(request)

    if not text.strip():
        raise HTTPException(status_code=400, detail="输入文本不能为空")

    try:
        user = get_user_by_id(db, user_id)
        result = ai_parse_reminder(text.strip(), user=user)
        return JSONResponse({"success": True, "data": result})
    except Exception as e:
        logger.error(f"AI 解析提醒失败: {e}")
        return JSONResponse(
            {"success": False, "error": str(e)},
            status_code=500,
        )


@router.post("")
async def create_reminder(
    request: Request,
    title: str = Form(...),
    main_remind_time: str = Form(...),
    pre_remind_time: Optional[str] = Form(None),
    location: Optional[str] = Form(None),
    materials: Optional[str] = Form(None),
    remark: Optional[str] = Form(None),
    original_text: Optional[str] = Form(None),
    db: Session = Depends(get_db),
):
    """创建提醒任务"""
    user_id = get_current_user_id(request)

    try:
        main_dt = parse_datetime_str(main_remind_time)
    except ValueError:
        raise HTTPException(status_code=400, detail="主提醒时间格式不正确")

    pre_dt = None
    if pre_remind_time and pre_remind_time.strip():
        try:
            pre_dt = parse_datetime_str(pre_remind_time)
        except ValueError:
            raise HTTPException(status_code=400, detail="前置提醒时间格式不正确")

    try:
        task = create_reminder_task(
            db=db,
            user_id=user_id,
            title=title.strip(),
            main_remind_time=main_dt,
            pre_remind_time=pre_dt,
            location=location.strip() if location else None,
            materials=materials.strip() if materials else None,
            remark=remark.strip() if remark else None,
            original_text=original_text.strip() if original_text else None,
        )
        return JSONResponse({"success": True, "task_id": task.id})
    except Exception as e:
        logger.error(f"创建提醒任务失败: {e}")
        return JSONResponse(
            {"success": False, "error": str(e)},
            status_code=500,
        )


class ReminderBatchItem(BaseModel):
    title: str
    main_remind_time: str
    pre_remind_time: Optional[str] = None
    location: Optional[str] = None
    materials: Optional[str] = None
    remark: Optional[str] = None


class ReminderBatchRequest(BaseModel):
    tasks: List[ReminderBatchItem]
    original_text: Optional[str] = None


@router.post("/batch")
async def create_reminders_batch(
    request: Request,
    body: ReminderBatchRequest,
    db: Session = Depends(get_db),
):
    """批量创建提醒任务"""
    user_id = get_current_user_id(request)

    if not body.tasks:
        return JSONResponse({"success": False, "error": "任务列表为空"}, status_code=400)

    task_ids = []
    for item in body.tasks:
        try:
            main_dt = parse_datetime_str(item.main_remind_time)
        except ValueError:
            return JSONResponse(
                {"success": False, "error": f"任务「{item.title}」的主提醒时间格式不正确"},
                status_code=400,
            )

        pre_dt = None
        if item.pre_remind_time and item.pre_remind_time.strip():
            try:
                pre_dt = parse_datetime_str(item.pre_remind_time)
            except ValueError:
                return JSONResponse(
                    {"success": False, "error": f"任务「{item.title}」的前置提醒时间格式不正确"},
                    status_code=400,
                )

        try:
            task = create_reminder_task(
                db=db,
                user_id=user_id,
                title=item.title.strip(),
                main_remind_time=main_dt,
                pre_remind_time=pre_dt,
                location=item.location.strip() if item.location else None,
                materials=item.materials.strip() if item.materials else None,
                remark=item.remark.strip() if item.remark else None,
                original_text=body.original_text.strip() if body.original_text else None,
            )
            task_ids.append(task.id)
        except Exception as e:
            logger.error(f"批量创建提醒任务失败（{item.title}）: {e}")
            return JSONResponse(
                {"success": False, "error": f"创建「{item.title}」失败: {str(e)}"},
                status_code=500,
            )

    return JSONResponse({"success": True, "count": len(task_ids), "task_ids": task_ids})


@router.get("")
async def list_reminders(
    request: Request,
    status: str = Query(""),
    page: int = Query(1),
    page_size: int = Query(20),
    db: Session = Depends(get_db),
):
    """提醒任务列表（分页）"""
    user_id = get_current_user_id(request)

    # 分页参数上下限保护
    page = max(1, page)
    page_size = min(max(page_size, 1), 100)

    tasks, total = list_reminder_tasks(
        db,
        user_id,
        status=status or None,
        page=page,
        page_size=page_size,
    )

    return JSONResponse({
        "success": True,
        "data": {
            "items": [
                {
                    "id": task.id,
                    "title": task.title,
                    "main_remind_time": task.main_remind_time.strftime("%Y-%m-%d %H:%M:%S"),
                    "pre_remind_time": task.pre_remind_time.strftime("%Y-%m-%d %H:%M:%S") if task.pre_remind_time else None,
                    "location": task.location,
                    "materials": task.materials,
                    "remark": task.remark,
                    "status": task.status,
                    "original_text": task.original_text,
                    "created_at": task.created_at.strftime("%Y-%m-%d %H:%M:%S"),
                }
                for task in tasks
            ],
            "total": total,
            "page": page,
            "page_size": page_size,
        },
    })


@router.get("/{task_id}")
async def get_reminder(
    request: Request,
    task_id: int,
    db: Session = Depends(get_db),
):
    """获取单个提醒任务详情"""
    user_id = get_current_user_id(request)

    task = get_reminder_task(db, task_id, user_id)
    if not task:
        raise HTTPException(status_code=404, detail="任务不存在")

    return JSONResponse({
        "success": True,
        "data": {
            "id": task.id,
            "title": task.title,
            "main_remind_time": task.main_remind_time.strftime("%Y-%m-%d %H:%M:%S"),
            "pre_remind_time": task.pre_remind_time.strftime("%Y-%m-%d %H:%M:%S") if task.pre_remind_time else None,
            "location": task.location,
            "materials": task.materials,
            "remark": task.remark,
            "status": task.status,
            "original_text": task.original_text,
            "created_at": task.created_at.strftime("%Y-%m-%d %H:%M:%S"),
        }
    })


@router.put("/{task_id}")
async def update_reminder(
    request: Request,
    task_id: int,
    db: Session = Depends(get_db),
):
    """更新提醒任务"""
    user_id = get_current_user_id(request)

    # 读取表单数据
    form = await request.form()
    title = form.get("title")
    main_remind_time = form.get("main_remind_time")
    pre_remind_time = form.get("pre_remind_time")
    location = form.get("location")
    materials = form.get("materials")
    remark = form.get("remark")

    main_dt = None
    if main_remind_time:
        try:
            main_dt = parse_datetime_str(main_remind_time)
        except ValueError:
            raise HTTPException(status_code=400, detail="主提醒时间格式不正确")

    pre_dt = None
    if pre_remind_time and pre_remind_time.strip():
        try:
            pre_dt = parse_datetime_str(pre_remind_time)
        except ValueError:
            raise HTTPException(status_code=400, detail="前置提醒时间格式不正确")

    try:
        task = update_reminder_task(
            db=db,
            task_id=task_id,
            user_id=user_id,
            title=title.strip() if title else None,
            main_remind_time=main_dt,
            pre_remind_time=pre_dt,
            location=location.strip() if location else None,
            materials=materials.strip() if materials else None,
            remark=remark.strip() if remark else None,
        )
        if not task:
            raise HTTPException(status_code=404, detail="任务不存在")
        return JSONResponse({"success": True, "task_id": task.id})
    except HTTPException:
        raise
    except Exception as e:
        logger.error(f"更新提醒任务失败: {e}")
        return JSONResponse(
            {"success": False, "error": str(e)},
            status_code=500,
        )


@router.post("/{task_id}/cancel")
async def cancel_reminder(
    request: Request,
    task_id: int,
    db: Session = Depends(get_db),
):
    """取消提醒任务"""
    user_id = get_current_user_id(request)

    success = cancel_reminder_task(db, task_id, user_id)
    if not success:
        raise HTTPException(status_code=404, detail="任务不存在")

    return JSONResponse({"success": True})


@router.delete("/{task_id}")
async def delete_reminder(
    request: Request,
    task_id: int,
    db: Session = Depends(get_db),
):
    """删除提醒任务"""
    user_id = get_current_user_id(request)

    success = delete_reminder_task(db, task_id, user_id)
    if not success:
        raise HTTPException(status_code=404, detail="任务不存在")

    return JSONResponse({"success": True})


@router.get("/{task_id}/logs")
async def get_task_logs(
    request: Request,
    task_id: int,
    db: Session = Depends(get_db),
):
    """获取任务推送日志"""
    user_id = get_current_user_id(request)

    logs = get_push_logs(db, task_id, user_id)

    return JSONResponse({
        "success": True,
        "data": [
            {
                "id": log.id,
                "remind_type": log.remind_type,
                "push_time": log.push_time.strftime("%Y-%m-%d %H:%M:%S"),
                "status": log.status,
                "error_message": log.error_message,
                "retry_count": log.retry_count,
            }
            for log in logs
        ],
    })
