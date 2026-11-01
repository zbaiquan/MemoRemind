"""
FastAPI 主应用入口
"""
import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse
from fastapi.staticfiles import StaticFiles

from app.config import settings
from app.database import engine, SessionLocal, Base
from app.utils.common import setup_logging
from app.services import init_admin_user, apply_db_configs_to_runtime
from app.routers import (
    auth_router,
    pages_router,
    reminder_router,
    timeline_router,
    config_router,
    admin_router,
    app_update_router,
)

# 配置日志
setup_logging()
logger = logging.getLogger(__name__)


@asynccontextmanager
async def lifespan(app: FastAPI):
    """应用生命周期管理"""
    # 启动时执行
    logger.info("应用启动中...")

    # 等待数据库连接就绪，初始化管理员用户
    try:
        from sqlalchemy import text
        # 自动建表（全新部署时无需手动导入 init.sql）
        Base.metadata.create_all(bind=engine)
        db = SessionLocal()
        # 测试连接
        db.execute(text("SELECT 1"))
        init_admin_user(db)
        apply_db_configs_to_runtime(db)
        db.close()
        logger.info("数据库初始化完成")
    except Exception as e:
        logger.error(f"数据库初始化失败: {e}")

    # 漏提醒补推：服务启动时扫描已过期但未成功推送的 pending 提醒并补推。
    # 用于服务器关机/服务掉线期间漏掉的提醒。失败不影响服务启动。
    try:
        from app.tasks.reminder_tasks import recover_missed_reminders
        result = recover_missed_reminders()
        logger.info(f"启动漏提醒补推完成: {result}")
    except Exception as e:
        logger.error(f"启动漏提醒补推失败: {e}", exc_info=True)

    logger.info("应用启动完成")
    yield
    # 关闭时执行
    logger.info("应用关闭中...")
    engine.dispose()
    logger.info("应用已关闭")


# 创建 FastAPI 应用
app = FastAPI(
    title="AI 定时提醒 + 结构化时间线记事系统",
    description="个人自用 AI 提醒与时间线记事系统",
    version="1.0.0",
    lifespan=lifespan,
)

# 挂载静态文件
app.mount("/static", StaticFiles(directory="app/static"), name="static")

# 注册路由
app.include_router(pages_router)
app.include_router(auth_router)
app.include_router(reminder_router)
app.include_router(timeline_router)
app.include_router(config_router)
app.include_router(admin_router)
app.include_router(app_update_router)


# 全局异常处理
@app.exception_handler(Exception)
async def global_exception_handler(request: Request, exc: Exception):
    """全局异常捕获"""
    logger.error(f"未处理的异常: {exc}", exc_info=True)
    accept = request.headers.get("accept", "")
    if "application/json" in accept:
        return JSONResponse(
            status_code=500,
            content={"success": False, "error": f"服务器内部错误: {str(exc)}"},
        )
    # 页面请求返回 500 页面
    return JSONResponse(
        status_code=500,
        content={"error": f"服务器内部错误: {str(exc)}"},
    )


@app.get("/health")
async def health_check():
    """健康检查接口"""
    return {"status": "ok", "service": "memoremind"}


if __name__ == "__main__":
    import uvicorn

    uvicorn.run(
        "app.main:app",
        host=settings.APP_HOST,
        port=settings.APP_PORT,
        reload=False,
    )
