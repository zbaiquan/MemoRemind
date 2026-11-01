"""
认证相关路由
"""
import logging
import re
from fastapi import APIRouter, Request, Depends, Form, HTTPException
from fastapi.responses import RedirectResponse, JSONResponse
from sqlalchemy.orm import Session

from app.database import get_db
from app.services import (
    authenticate_user,
    create_session,
    destroy_session,
    register_user,
    get_user_by_token,
    get_user_by_id,
    get_user_by_username,
    get_user_by_email,
    mark_email_verified,
    create_email_verification_token,
    verify_email_token,
    get_registration_config,
)
from app.utils.email_sender import send_email
from app.utils.common import extract_session_token

router = APIRouter(tags=["认证"])
logger = logging.getLogger(__name__)

EMAIL_RE = re.compile(r"^[^@\s]+@[^@\s]+\.[^@\s]+$")


def _json_request(request: Request) -> bool:
    accept = request.headers.get("accept", "")
    return "application/json" in accept or request.headers.get("x-requested-with") == "XMLHttpRequest"


@router.post("/login")
async def login(
    request: Request,
    username: str = Form(...),
    password: str = Form(...),
    db: Session = Depends(get_db),
):
    """登录接口"""
    user = authenticate_user(db, username, password)
    if not user:
        if _json_request(request):
            raise HTTPException(status_code=400, detail="用户名或密码错误")
        return RedirectResponse(url="/login?error=1", status_code=303)

    # 邮箱验证拦截
    reg_cfg = get_registration_config(db)
    if reg_cfg["require_email_verification"] and not user.is_verified:
        if _json_request(request):
            raise HTTPException(status_code=403, detail="请先验证邮箱后再登录")
        return RedirectResponse(url="/login?error=unverified", status_code=303)

    token = create_session(user.id)

    if _json_request(request):
        # SPA 场景：同时下发 Cookie，保证后续请求可直接鉴权
        response = JSONResponse({"success": True, "token": token})
        response.set_cookie(key="session_token", value=token, httponly=True, max_age=86400 * 7, samesite="lax")
        return response

    response = RedirectResponse(url="/", status_code=303)
    response.set_cookie(key="session_token", value=token, httponly=True, max_age=86400 * 7)
    return response


@router.post("/register")
async def register(
    request: Request,
    username: str = Form(...),
    email: str = Form(...),
    password: str = Form(...),
    db: Session = Depends(get_db),
):
    """用户注册"""
    reg_cfg = get_registration_config(db)
    if not reg_cfg["allow_public_registration"]:
        if _json_request(request):
            raise HTTPException(status_code=403, detail="系统已关闭公开注册")
        return RedirectResponse(url="/register?error=closed", status_code=303)

    username = username.strip()
    email = email.strip()

    # 校验
    if len(username) < 3 or len(username) > 50:
        raise HTTPException(status_code=400, detail="用户名长度需 3-50 个字符")
    if not EMAIL_RE.match(email):
        raise HTTPException(status_code=400, detail="邮箱格式不正确")
    if len(password) < 6:
        raise HTTPException(status_code=400, detail="密码至少 6 位")

    if get_user_by_username(db, username):
        raise HTTPException(status_code=400, detail="用户名已被占用")
    if get_user_by_email(db, email):
        raise HTTPException(status_code=400, detail="邮箱已被注册")

    user = register_user(db, username=username, email=email, password=password)

    # 如果需要邮箱验证，发送验证邮件
    if reg_cfg["require_email_verification"]:
        token = create_email_verification_token(user.id)
        verify_url = f"{request.base_url}verify-email?token={token}"
        html = f"""
        <p>你好 {username}，</p>
        <p>请点击下方链接完成邮箱验证：</p>
        <p><a href="{verify_url}">{verify_url}</a></p>
        <p>链接 24 小时内有效。</p>
        """
        ok, msg = send_email(db, email, "AI 提醒系统 - 邮箱验证", html)
        if not ok:
            logger.warning(f"验证邮件发送失败: {msg}")
        return JSONResponse({
            "success": True,
            "need_verify": True,
            "message": "注册成功，请查收验证邮件完成邮箱验证",
        })

    # 不需要验证，直接登录
    token = create_session(user.id)
    if _json_request(request):
        response = JSONResponse({"success": True, "token": token})
        response.set_cookie(key="session_token", value=token, httponly=True, max_age=86400 * 7, samesite="lax")
        return response
    response = RedirectResponse(url="/", status_code=303)
    response.set_cookie(key="session_token", value=token, httponly=True, max_age=86400 * 7)
    return response


@router.get("/verify-email")
async def verify_email(
    request: Request,
    token: str,
    db: Session = Depends(get_db),
):
    """邮箱验证回调"""
    user_id = verify_email_token(token)
    if user_id is None:
        return RedirectResponse(url="/login?error=verify_expired", status_code=303)

    mark_email_verified(db, user_id)
    return RedirectResponse(url="/login?verified=1", status_code=303)


@router.post("/logout")
async def logout(request: Request):
    """退出登录"""
    token = extract_session_token(request)
    if token:
        destroy_session(token)

    if _json_request(request):
        return JSONResponse({"success": True})

    response = RedirectResponse(url="/login", status_code=303)
    response.delete_cookie("session_token")
    return response


@router.get("/api/auth/me")
async def get_current_user_info(
    request: Request,
    db: Session = Depends(get_db),
):
    """获取当前登录用户信息"""
    token = extract_session_token(request)
    user_id = get_user_by_token(token)
    if not user_id:
        raise HTTPException(status_code=401, detail="未登录")

    user = get_user_by_id(db, user_id)
    if not user:
        raise HTTPException(status_code=401, detail="未登录")

    return JSONResponse({
        "success": True,
        "data": {
            "id": user.id,
            "username": user.username,
            "email": user.email,
            "is_admin": user.is_admin,
            "is_verified": user.is_verified,
            "is_active": user.is_active,
        }
    })


@router.get("/api/auth/config")
async def get_auth_config(
    db: Session = Depends(get_db),
):
    """获取认证相关配置（无需登录）"""
    reg_cfg = get_registration_config(db)
    return JSONResponse({
        "success": True,
        "data": {
            "allow_public_registration": reg_cfg["allow_public_registration"],
            "require_email_verification": reg_cfg["require_email_verification"],
        }
    })
