"""
页面路由 - 渲染 HTML 模板
"""
from fastapi import APIRouter, Request, Depends, HTTPException
from fastapi.responses import HTMLResponse, RedirectResponse
from fastapi.templating import Jinja2Templates
from sqlalchemy.orm import Session

from app.database import get_db
from app.services import (
    get_user_by_token,
    get_user_by_id,
    is_admin_user,
    list_reminder_tasks,
    list_timeline_records,
    get_all_configs,
    get_registration_config,
)

router = APIRouter(tags=["页面"])

templates = Jinja2Templates(directory="app/templates")


def get_current_user_id(request: Request) -> int:
    """获取当前登录用户 ID，未登录则重定向"""
    token = request.cookies.get("session_token", "")
    user_id = get_user_by_token(token)
    if not user_id:
        raise HTTPException(status_code=303, detail="未登录")
    return user_id


def _ctx(request: Request, db: Session, user_id: int, **extra) -> dict:
    """统一模板上下文：注入 is_admin"""
    ctx = {"request": request, "is_admin": is_admin_user(db, user_id)}
    ctx.update(extra)
    return ctx


@router.get("/login", response_class=HTMLResponse)
async def login_page(request: Request, db: Session = Depends(get_db)):
    """登录页面"""
    token = request.cookies.get("session_token", "")
    if token and get_user_by_token(token):
        return RedirectResponse(url="/", status_code=303)
    error = request.query_params.get("error", "")
    verified = request.query_params.get("verified", "0") == "1"
    reg_cfg = get_registration_config(db)
    return templates.TemplateResponse(
        "login.html",
        {"request": request, "error": error, "verified": verified,
         "allow_registration": reg_cfg["allow_public_registration"]},
    )


@router.get("/register", response_class=HTMLResponse)
async def register_page(request: Request, db: Session = Depends(get_db)):
    """注册页面"""
    token = request.cookies.get("session_token", "")
    if token and get_user_by_token(token):
        return RedirectResponse(url="/", status_code=303)
    reg_cfg = get_registration_config(db)
    if not reg_cfg["allow_public_registration"]:
        return RedirectResponse(url="/login?error=closed", status_code=303)
    return templates.TemplateResponse(
        "register.html",
        {"request": request, "require_verify": reg_cfg["require_email_verification"]},
    )


@router.get("/", response_class=HTMLResponse)
async def home_page(request: Request, db: Session = Depends(get_db)):
    """首页 - 提醒任务录入"""
    try:
        user_id = get_current_user_id(request)
    except HTTPException:
        return RedirectResponse(url="/login", status_code=303)

    return templates.TemplateResponse(
        "index.html",
        _ctx(request, db, user_id, active_page="home"),
    )


@router.get("/reminders", response_class=HTMLResponse)
async def reminders_page(
    request: Request,
    page: int = 1,
    status: str = "",
    db: Session = Depends(get_db),
):
    """提醒任务管理页面"""
    try:
        user_id = get_current_user_id(request)
    except HTTPException:
        return RedirectResponse(url="/login", status_code=303)

    tasks, total = list_reminder_tasks(db, user_id, status=status or None, page=page, page_size=20)

    return templates.TemplateResponse(
        "reminders.html",
        _ctx(request, db, user_id,
             active_page="reminders", tasks=tasks, total=total,
             current_page=page, current_status=status, page_size=20),
    )


@router.get("/timeline", response_class=HTMLResponse)
async def timeline_page(
    request: Request,
    page: int = 1,
    category: str = "",
    db: Session = Depends(get_db),
):
    """时间线记事页面"""
    try:
        user_id = get_current_user_id(request)
    except HTTPException:
        return RedirectResponse(url="/login", status_code=303)

    records, total = list_timeline_records(
        db, user_id, category=category or None, page=page, page_size=50
    )

    return templates.TemplateResponse(
        "timeline.html",
        _ctx(request, db, user_id,
             active_page="timeline", records=records, total=total,
             current_page=page, current_category=category, page_size=50),
    )


@router.get("/my/settings", response_class=HTMLResponse)
async def my_settings_page(request: Request, db: Session = Depends(get_db)):
    """用户个人设置页"""
    try:
        user_id = get_current_user_id(request)
    except HTTPException:
        return RedirectResponse(url="/login", status_code=303)

    user = get_user_by_id(db, user_id)
    return templates.TemplateResponse(
        "my_settings.html",
        _ctx(request, db, user_id, active_page="my_settings", user=user),
    )


@router.get("/settings", response_class=HTMLResponse)
async def settings_page(request: Request, db: Session = Depends(get_db)):
    """平台配置页面（仅管理员）"""
    try:
        user_id = get_current_user_id(request)
    except HTTPException:
        return RedirectResponse(url="/login", status_code=303)

    if not is_admin_user(db, user_id):
        raise HTTPException(status_code=403, detail="需要管理员权限")

    configs = get_all_configs(db)

    return templates.TemplateResponse(
        "settings.html",
        _ctx(request, db, user_id, active_page="settings", configs=configs),
    )


@router.get("/admin/users", response_class=HTMLResponse)
async def admin_users_page(request: Request, db: Session = Depends(get_db)):
    """用户管理页面（仅管理员）"""
    try:
        user_id = get_current_user_id(request)
    except HTTPException:
        return RedirectResponse(url="/login", status_code=303)

    if not is_admin_user(db, user_id):
        raise HTTPException(status_code=403, detail="需要管理员权限")

    return templates.TemplateResponse(
        "admin_users.html",
        _ctx(request, db, user_id, active_page="admin"),
    )
