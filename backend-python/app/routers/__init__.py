"""
路由模块
"""
from app.routers.auth import router as auth_router
from app.routers.pages import router as pages_router
from app.routers.reminder import router as reminder_router
from app.routers.timeline import router as timeline_router
from app.routers.config import router as config_router
from app.routers.admin import router as admin_router
from app.routers.app_update import router as app_update_router

__all__ = [
    "auth_router",
    "pages_router",
    "reminder_router",
    "timeline_router",
    "config_router",
    "admin_router",
    "app_update_router",
]
