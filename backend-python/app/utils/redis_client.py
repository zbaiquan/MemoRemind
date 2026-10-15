"""
Redis 客户端
用于存储邮箱验证 token 等临时数据（带 TTL）
"""
import redis
from app.config import settings

# 应用数据使用 DB3（broker=DB1, result=DB2，互不干扰）
_redis_client: redis.Redis | None = None


def get_redis() -> redis.Redis:
    global _redis_client
    if _redis_client is None:
        _redis_client = redis.Redis(
            host=settings.REDIS_HOST,
            port=settings.REDIS_PORT,
            password=settings.REDIS_PASSWORD or None,
            db=3,
            decode_responses=True,
        )
    return _redis_client
