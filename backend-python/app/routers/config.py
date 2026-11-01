"""
系统配置 API 路由
"""
import logging
from fastapi import APIRouter, Request, Depends, HTTPException
from fastapi.responses import JSONResponse
from sqlalchemy.orm import Session

from app.database import get_db
from app.services import (
    get_user_by_token,
    get_user_by_id,
    is_admin_user,
    get_all_configs,
    update_configs,
    get_llm_config,
    get_platform_llm_config,
    get_webhook_config,
)
from app.utils.common import extract_session_token

router = APIRouter(prefix="/api/config", tags=["系统配置"])

logger = logging.getLogger(__name__)


def get_current_user_id(request: Request) -> int:
    """获取当前登录用户 ID"""
    token = extract_session_token(request)
    user_id = get_user_by_token(token)
    if not user_id:
        raise HTTPException(status_code=401, detail="未登录")
    return user_id


def require_admin(request: Request, db: Session) -> int:
    user_id = get_current_user_id(request)
    if not is_admin_user(db, user_id):
        raise HTTPException(status_code=403, detail="需要管理员权限")
    return user_id


@router.get("")
async def get_configs(
    request: Request,
    db: Session = Depends(get_db),
):
    """获取所有配置项（仅管理员）"""
    require_admin(request, db)

    configs = get_all_configs(db)
    return JSONResponse({"success": True, "data": configs})


@router.post("")
async def save_configs(
    request: Request,
    db: Session = Depends(get_db),
):
    """保存配置：平台设置（管理员，_scope=platform）写入系统配置表，个人设置写入用户字段"""
    user_id = get_current_user_id(request)

    try:
        form = await request.form()
        config_dict = {k: v for k, v in form.items()}
        scope = config_dict.pop("_scope", "user")

        # 过滤空密码字段（不修改已有的密钥）
        for secret_key in ("llm_api_key", "webhook_secret", "smtp_password"):
            if secret_key in config_dict and not config_dict[secret_key]:
                del config_dict[secret_key]

        # 平台设置：写入系统配置表（仅管理员）
        if scope == "platform":
            require_admin(request, db)
            if not update_configs(db, config_dict):
                raise RuntimeError("配置写入数据库失败")
            logger.info(f"平台配置已更新: {list(config_dict.keys())}")
            return JSONResponse({"success": True})

        # 个人设置：只允许更新用户自己的字段
        user = get_user_by_id(db, user_id)
        allowed = {
            "webhook_url", "webhook_type", "webhook_secret", "webhook_keywords",
            "llm_api_url", "llm_api_key", "llm_model",
        }
        for key, value in config_dict.items():
            if key in allowed:
                setattr(user, key, value or None)
        db.commit()
        logger.info(f"用户 {user_id} 个人配置已更新: {[k for k in config_dict if k in allowed]}")
        return JSONResponse({"success": True})
    except HTTPException:
        raise
    except Exception as e:
        db.rollback()
        logger.error(f"保存配置失败: {e}")
        return JSONResponse(
            {"success": False, "error": str(e)},
            status_code=500,
        )


@router.get("/my")
async def get_my_configs(
    request: Request,
    db: Session = Depends(get_db),
):
    """获取当前用户个人配置"""
    user_id = get_current_user_id(request)
    from app.services import get_user_by_id
    user = get_user_by_id(db, user_id)
    if not user:
        raise HTTPException(status_code=404, detail="用户不存在")

    return JSONResponse({
        "success": True,
        "data": {
            "webhook_url": user.webhook_url or "",
            "webhook_type": user.webhook_type or "dingtalk",
            "webhook_secret": "",  # 不回显密钥
            "webhook_keywords": user.webhook_keywords or "",
            "llm_api_url": user.llm_api_url or "",
            "llm_api_key": "",  # 不回显密钥
            "llm_model": user.llm_model or "",
            "has_webhook": bool(user.webhook_url),
            "has_llm": bool(user.llm_api_url and user.llm_api_key),
        },
    })


@router.get("/llm")
async def get_llm_config_endpoint(
    request: Request,
    db: Session = Depends(get_db),
):
    """获取平台默认大模型配置（仅管理员）"""
    require_admin(request, db)

    config = get_platform_llm_config(db)
    return JSONResponse({"success": True, "data": config})


@router.get("/webhook")
async def get_webhook_config_endpoint(
    request: Request,
    db: Session = Depends(get_db),
):
    """获取 WebHook 配置（仅管理员）"""
    require_admin(request, db)

    config = get_webhook_config(db)
    return JSONResponse({"success": True, "data": config})


@router.post("/smtp/test")
async def test_smtp(
    request: Request,
    db: Session = Depends(get_db),
):
    """发送 SMTP 测试邮件（仅管理员）"""
    user_id = require_admin(request, db)
    from app.services import get_user_by_id
    from app.utils.email_sender import send_email, is_smtp_configured

    if not is_smtp_configured(db):
        return JSONResponse({"success": False, "error": "SMTP 未配置"})

    user = get_user_by_id(db, user_id)
    to = user.email if user and user.email else None
    if not to:
        return JSONResponse({"success": False, "error": "当前管理员未设置邮箱，无法发送测试邮件"})

    ok, msg = send_email(
        db, to,
        "AI 提醒系统 - 邮件测试",
        "<p>这是一封来自 AI 提醒系统的测试邮件。</p><p>如果你收到此邮件，说明 SMTP 配置正确。</p>",
    )
    if ok:
        return JSONResponse({"success": True})
    return JSONResponse({"success": False, "error": msg})


@router.post("/webhook/test")
async def test_webhook(
    request: Request,
    db: Session = Depends(get_db),
):
    """测试当前用户 WebHook 推送"""
    user_id = get_current_user_id(request)
    from app.services import get_user_by_id
    from app.utils.webhook_pusher import get_webhook_pusher_for_user

    user = get_user_by_id(db, user_id)
    if not user or not user.webhook_url:
        return JSONResponse(
            {"success": False, "error": "WebHook 地址未配置，请先在设置中填写"},
            status_code=400,
        )

    try:
        pusher = get_webhook_pusher_for_user(user)
        success, error_msg, response_body = pusher.push(
            "🔔 测试消息",
            "这是一条来自 MemoRemind 的测试消息。如果您收到此消息，说明 WebHook 配置正确。",
        )
        if success:
            return JSONResponse({"success": True, "message": "推送成功"})
        else:
            return JSONResponse(
                {"success": False, "error": error_msg, "response": response_body},
                status_code=500,
            )
    except Exception as e:
        logger.error(f"测试 WebHook 失败: {e}")
        return JSONResponse(
            {"success": False, "error": str(e)},
            status_code=500,
        )
