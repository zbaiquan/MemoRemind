"""
管理员路由 - 用户管理
"""
import logging
from fastapi import APIRouter, Request, Depends, HTTPException
from fastapi.responses import JSONResponse
from sqlalchemy.orm import Session

from app.database import get_db
from app.services import (
    get_user_by_token,
    is_admin_user,
    list_users,
    get_user_by_id,
    set_user_active,
    set_user_admin,
    reset_user_password,
    get_user_by_email,
    register_user,
)
from app.utils.common import extract_session_token

router = APIRouter(prefix="/api/admin", tags=["管理员"])
logger = logging.getLogger(__name__)


def require_admin(request: Request, db: Session) -> int:
    """校验当前用户是否为管理员，返回 user_id"""
    token = extract_session_token(request)
    user_id = get_user_by_token(token)
    if not user_id:
        raise HTTPException(status_code=401, detail="未登录")
    if not is_admin_user(db, user_id):
        raise HTTPException(status_code=403, detail="需要管理员权限")
    return user_id


def _user_dict(u) -> dict:
    return {
        "id": u.id,
        "username": u.username,
        "email": u.email,
        "is_active": bool(u.is_active),
        "is_verified": bool(u.is_verified),
        "is_admin": bool(u.is_admin),
        "created_at": u.created_at.strftime("%Y-%m-%d %H:%M:%S") if u.created_at else None,
    }


@router.get("/users")
async def admin_list_users(request: Request, db: Session = Depends(get_db)):
    """获取用户列表"""
    require_admin(request, db)
    users = list_users(db)
    return JSONResponse({"success": True, "data": [_user_dict(u) for u in users]})


@router.put("/users/{user_id}/active")
async def admin_toggle_active(
    request: Request, user_id: int, db: Session = Depends(get_db)
):
    """启用/禁用用户"""
    current_id = require_admin(request, db)
    if user_id == current_id:
        raise HTTPException(status_code=400, detail="不能禁用自己")
    user = get_user_by_id(db, user_id)
    if not user:
        raise HTTPException(status_code=404, detail="用户不存在")
    new_value = not user.is_active
    set_user_active(db, user_id, new_value)
    return JSONResponse({"success": True, "is_active": new_value})


@router.put("/users/{user_id}/admin")
async def admin_toggle_admin(
    request: Request, user_id: int, db: Session = Depends(get_db)
):
    """设置/取消管理员"""
    current_id = require_admin(request, db)
    if user_id == current_id:
        raise HTTPException(status_code=400, detail="不能修改自己的管理员身份")
    user = get_user_by_id(db, user_id)
    if not user:
        raise HTTPException(status_code=404, detail="用户不存在")
    new_value = not user.is_admin
    set_user_admin(db, user_id, new_value)
    return JSONResponse({"success": True, "is_admin": new_value})


@router.put("/users/{user_id}/password")
async def admin_reset_password(
    request: Request,
    user_id: int,
    db: Session = Depends(get_db),
):
    """重置用户密码"""
    require_admin(request, db)
    body = await request.json()
    new_password = body.get("new_password", "").strip()
    if len(new_password) < 6:
        raise HTTPException(status_code=400, detail="密码至少 6 位")
    user = get_user_by_id(db, user_id)
    if not user:
        raise HTTPException(status_code=404, detail="用户不存在")
    reset_user_password(db, user_id, new_password)
    return JSONResponse({"success": True})


@router.post("/users")
async def admin_create_user(
    request: Request,
    db: Session = Depends(get_db),
):
    """管理员创建用户"""
    require_admin(request, db)
    body = await request.json()
    username = (body.get("username") or "").strip()
    email = (body.get("email") or "").strip()
    password = body.get("password", "")
    is_admin_flag = bool(body.get("is_admin", False))

    if len(username) < 3:
        raise HTTPException(status_code=400, detail="用户名至少 3 位")
    if len(password) < 6:
        raise HTTPException(status_code=400, detail="密码至少 6 位")
    if get_user_by_email(db, email) if email else None:
        raise HTTPException(status_code=400, detail="邮箱已被注册")

    user = register_user(db, username=username, email=email, password=password)
    if is_admin_flag:
        set_user_admin(db, user.id, True)
    # 管理员创建的用户默认视为已验证邮箱
    from app.services import mark_email_verified
    mark_email_verified(db, user.id)
    return JSONResponse({"success": True, "data": _user_dict(user)})


@router.delete("/users/{user_id}")
async def admin_delete_user(
    request: Request, user_id: int, db: Session = Depends(get_db)
):
    """删除用户"""
    current_id = require_admin(request, db)
    if user_id == current_id:
        raise HTTPException(status_code=400, detail="不能删除自己")
    user = get_user_by_id(db, user_id)
    if not user:
        raise HTTPException(status_code=404, detail="用户不存在")
    db.delete(user)
    db.commit()
    logger.info(f"管理员删除用户: {user.username} (id={user_id})")
    return JSONResponse({"success": True})
