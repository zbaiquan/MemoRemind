"""
认证服务
处理用户登录、密码哈希、会话管理
"""
import logging
import secrets
from typing import Optional
from passlib.context import CryptContext
from sqlalchemy.orm import Session

from app.models import User
from app.config import settings

logger = logging.getLogger(__name__)

# 密码哈希上下文
pwd_context = CryptContext(schemes=["bcrypt"], deprecated="auto")

# 会话存储 (简单实现: token -> user_id)
# 生产环境可改用 Redis 存储
_sessions: dict[str, int] = {}


def hash_password(password: str) -> str:
    """密码哈希"""
    return pwd_context.hash(password)


def verify_password(plain_password: str, hashed_password: str) -> bool:
    """验证密码"""
    return pwd_context.verify(plain_password, hashed_password)


def create_session(user_id: int) -> str:
    """创建会话，返回 token"""
    token = secrets.token_hex(32)
    _sessions[token] = user_id
    return token


def get_user_by_token(token: str) -> Optional[int]:
    """根据 token 获取用户 ID"""
    return _sessions.get(token)


def destroy_session(token: str):
    """销毁会话"""
    if token in _sessions:
        del _sessions[token]


def get_user_by_id(db: Session, user_id: int) -> Optional[User]:
    """根据 ID 获取用户"""
    return db.query(User).filter(User.id == user_id).first()


def get_user_by_username(db: Session, username: str) -> Optional[User]:
    """根据用户名获取用户"""
    return db.query(User).filter(User.username == username).first()


def get_user_by_email(db: Session, email: str) -> Optional[User]:
    """根据邮箱获取用户"""
    return db.query(User).filter(User.email == email).first()


def list_users(db: Session) -> list[User]:
    """列出所有用户（按创建时间倒序）"""
    return db.query(User).order_by(User.created_at.desc()).all()


def is_admin_user(db: Session, user_id: int) -> bool:
    """判断用户是否为管理员"""
    user = get_user_by_id(db, user_id)
    return bool(user and user.is_admin)


def register_user(db: Session, username: str, email: str, password: str) -> User:
    """注册新用户"""
    user = User(
        username=username.strip(),
        email=email.strip() if email else None,
        password_hash=hash_password(password),
        is_active=True,
        is_verified=False,
        is_admin=False,
    )
    db.add(user)
    db.commit()
    db.refresh(user)
    logger.info(f"新用户注册: {username} (id={user.id})")
    return user


def mark_email_verified(db: Session, user_id: int):
    """标记用户邮箱已验证"""
    user = get_user_by_id(db, user_id)
    if user:
        user.is_verified = True
        db.commit()
        logger.info(f"用户邮箱已验证: {user.username} (id={user.id})")


def set_user_active(db: Session, user_id: int, active: bool):
    """启用/禁用用户"""
    user = get_user_by_id(db, user_id)
    if user:
        user.is_active = active
        db.commit()


def set_user_admin(db: Session, user_id: int, is_admin: bool):
    """设置/取消管理员"""
    user = get_user_by_id(db, user_id)
    if user:
        user.is_admin = is_admin
        db.commit()


def reset_user_password(db: Session, user_id: int, new_password: str):
    """重置用户密码"""
    user = get_user_by_id(db, user_id)
    if user:
        user.password_hash = hash_password(new_password)
        db.commit()


def create_email_verification_token(user_id: int) -> str:
    """生成邮箱验证 token，存入 Redis（24 小时有效）"""
    import secrets
    from app.utils.redis_client import get_redis
    token = secrets.token_urlsafe(32)
    get_redis().setex(f"email_verify:{token}", 86400, str(user_id))
    return token


def verify_email_token(token: str) -> Optional[int]:
    """校验邮箱验证 token，返回 user_id 或 None（校验后 token 立即失效）"""
    from app.utils.redis_client import get_redis
    r = get_redis()
    key = f"email_verify:{token}"
    user_id_str = r.get(key)
    if user_id_str is None:
        return None
    r.delete(key)
    return int(user_id_str)


def authenticate_user(db: Session, username: str, password: str) -> Optional[User]:
    """
    验证用户登录
    返回用户对象或 None
    """
    user = db.query(User).filter(User.username == username).first()
    if not user:
        logger.warning(f"登录失败 - 用户不存在: {username}")
        return None
    if not user.is_active:
        logger.warning(f"登录失败 - 用户已禁用: {username}")
        return None
    if not verify_password(password, user.password_hash):
        logger.warning(f"登录失败 - 密码错误: {username}")
        return None
    return user


def init_admin_user(db: Session):
    """
    初始化管理员用户
    如果数据库中没有用户，则创建默认管理员
    """
    existing = db.query(User).first()
    if existing:
        # 确保默认管理员具备管理员权限且邮箱已验证
        if existing.username == settings.ADMIN_USERNAME:
            changed = False
            if not existing.is_admin:
                existing.is_admin = True
                changed = True
            if not existing.is_verified:
                existing.is_verified = True
                changed = True
            if changed:
                db.commit()
        return

    # 未配置 ADMIN_PASSWORD 时生成随机密码并打印日志，避免空密码/弱默认密码
    admin_password = settings.ADMIN_PASSWORD
    if not admin_password:
        admin_password = secrets.token_urlsafe(12)
        logger.warning(f"未配置 ADMIN_PASSWORD，已生成随机管理员密码: {admin_password}（请登录后立即修改）")

    admin = User(
        username=settings.ADMIN_USERNAME,
        password_hash=hash_password(admin_password),
        is_active=True,
        is_verified=True,
        is_admin=True,
    )
    db.add(admin)
    db.commit()
    logger.info(f"已初始化管理员用户: {settings.ADMIN_USERNAME}")
