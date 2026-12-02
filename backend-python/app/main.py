"""
FastAPI 主应用入口
"""
import logging
import time
from contextlib import asynccontextmanager
from typing import Optional

from fastapi import FastAPI, Request
from fastapi.responses import JSONResponse
from fastapi.staticfiles import StaticFiles
from sqlalchemy import text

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


def _initialize_database_and_platform_config() -> None:
    """一次完整的数据库初始化 + 平台配置（含大模型 Key）加载。

    任一步失败都会抛出异常，由外层重试逻辑决定是否继续等待数据库就绪。
    """
    db = SessionLocal()
    try:
        # 自动建表（全新部署时无需手动导入 init.sql）
        Base.metadata.create_all(bind=engine)
        # 测试连接
        db.execute(text("SELECT 1"))
        init_admin_user(db)
        apply_db_configs_to_runtime(db)
    finally:
        db.close()


def _init_database_and_platform_config_with_retry(
    initializer=_initialize_database_and_platform_config,
    *,
    max_wait_seconds: Optional[float] = None,
    initial_backoff_seconds: Optional[float] = None,
    max_backoff_seconds: Optional[float] = None,
) -> None:
    """等待数据库就绪并加载平台配置。

    容器编排下 MySQL 可能晚于本服务启动。数据库未就绪时按指数退避重试，
    超过最长等待时间仍失败则抛异常终止启动——绝不能在平台配置（含大模型 Key）
    未加载的情况下带着空配置对外提供服务。
    """
    max_wait = (
        settings.DB_STARTUP_MAX_WAIT_SECONDS
        if max_wait_seconds is None
        else max_wait_seconds
    )
    delay = (
        settings.DB_STARTUP_INITIAL_BACKOFF_SECONDS
        if initial_backoff_seconds is None
        else initial_backoff_seconds
    )
    max_delay = (
        settings.DB_STARTUP_MAX_BACKOFF_SECONDS
        if max_backoff_seconds is None
        else max_backoff_seconds
    )

    deadline = time.monotonic() + max_wait
    attempt = 0
    while True:
        attempt += 1
        try:
            initializer()
        except Exception as e:
            remaining = deadline - time.monotonic()
            if remaining <= 0:
                raise RuntimeError(
                    f"数据库/平台配置在 {max_wait} 秒内仍未就绪，放弃启动"
                    "（避免在平台配置未加载的情况下对外提供服务）"
                ) from e
            sleep_for = min(delay, remaining)
            logger.warning(
                f"数据库/平台配置初始化失败（第 {attempt} 次尝试），"
                f"{sleep_for:.1f} 秒后重试: {e}"
            )
            time.sleep(sleep_for)
            delay = min(delay * 2, max_delay)
        else:
            logger.info(f"数据库初始化与平台配置加载完成（第 {attempt} 次尝试）")
            return


@asynccontextmanager
async def lifespan(app: FastAPI):
    """应用生命周期管理"""
    # 启动时执行
    logger.info("应用启动中...")

    # 等待数据库就绪并加载平台配置；失败则终止启动，而不是静默跳过
    try:
        _init_database_and_platform_config_with_retry()
    except Exception:
        logger.exception("数据库初始化/平台配置加载失败，终止启动")
        raise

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
