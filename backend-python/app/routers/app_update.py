"""
App 版本更新策略 API 路由

客户端（免登录）冷启动时查询「强制更新策略」：最低支持版本、最新版本、下载地址与更新文案。
策略数据存放于 sys_config 键值表（见 sql/migration_v3_app_update.sql），不单独建版本表。

安全说明：本接口只回显上面 6 个非敏感策略键，不涉及任何密钥。
"""
import logging

from fastapi import APIRouter, Depends
from fastapi.responses import JSONResponse
from sqlalchemy.orm import Session

from app.database import get_db
from app.services import get_all_configs

router = APIRouter(prefix="/api/app", tags=["App 更新"])

logger = logging.getLogger(__name__)


@router.get("/version")
async def get_app_version_policy(db: Session = Depends(get_db)):
    """获取 App 更新策略（免登录只读）。

    客户端冷启动调用；请求失败/超时由客户端静默降级，绝不阻塞 App 业务。
    """
    cfg = get_all_configs(db)
    return JSONResponse({
        "success": True,
        "data": {
            "latest_version": cfg.get("app_latest_version", ""),
            "min_support_version": cfg.get("app_min_support_version", ""),
            "title": cfg.get("app_update_title", ""),
            "content": cfg.get("app_update_content", ""),
            "download_url": cfg.get("app_update_url", ""),
            "force_enabled": cfg.get("app_force_update", "0") == "1",
        },
    })
