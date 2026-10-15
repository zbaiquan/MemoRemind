"""
SQLAlchemy 数据模型
"""
from datetime import datetime
from sqlalchemy import Column, BigInteger, String, Text, DateTime, Integer, Boolean, Index

from app.database import Base


class User(Base):
    """用户表"""
    __tablename__ = "users"

    id = Column(BigInteger, primary_key=True, autoincrement=True, comment="用户ID")
    username = Column(String(50), unique=True, nullable=False, comment="用户名")
    email = Column(String(100), unique=True, nullable=True, comment="邮箱")
    password_hash = Column(String(255), nullable=False, comment="密码哈希")
    is_active = Column(Boolean, default=True, comment="是否启用")
    is_verified = Column(Boolean, default=False, comment="邮箱是否已验证")
    is_admin = Column(Boolean, default=False, comment="是否管理员")
    # ---------- 用户独立 WebHook 推送配置（必填，各用户隔离）----------
    webhook_url = Column(String(500), comment="用户WebHook地址（飞书/钉钉/自定义）")
    webhook_type = Column(String(20), default="dingtalk", comment="WebHook类型: dingtalk/feishu/custom")
    webhook_secret = Column(String(255), comment="WebHook签名密钥")
    webhook_keywords = Column(String(255), comment="WebHook自定义关键词，逗号分隔")
    # ---------- 用户独立 LLM 配置（选填，为空时使用平台默认模型）----------
    llm_api_url = Column(String(500), comment="用户LLM API地址（OpenAI兼容）")
    llm_api_key = Column(String(255), comment="用户LLM API Key")
    llm_model = Column(String(100), comment="用户LLM模型名称")
    # ---------- 预留扩展字段（暂不实现业务逻辑）----------
    app_webhook_token = Column(String(64), comment="APP接收Webhook消息的接入令牌（预留）")
    created_at = Column(DateTime, default=datetime.now, comment="创建时间")
    updated_at = Column(DateTime, default=datetime.now, onupdate=datetime.now, comment="更新时间")


class SysConfig(Base):
    """系统配置表"""
    __tablename__ = "sys_config"

    id = Column(BigInteger, primary_key=True, autoincrement=True, comment="配置ID")
    config_key = Column(String(100), unique=True, nullable=False, comment="配置键")
    config_value = Column(Text, comment="配置值")
    config_desc = Column(String(255), comment="配置描述")
    created_at = Column(DateTime, default=datetime.now, comment="创建时间")
    updated_at = Column(DateTime, default=datetime.now, onupdate=datetime.now, comment="更新时间")


class ReminderTask(Base):
    """提醒任务表"""
    __tablename__ = "reminder_tasks"

    id = Column(BigInteger, primary_key=True, autoincrement=True, comment="任务ID")
    user_id = Column(BigInteger, nullable=False, index=True, comment="所属用户ID")
    title = Column(String(255), nullable=False, comment="任务标题")
    main_remind_time = Column(DateTime, nullable=False, index=True, comment="主提醒时间")
    pre_remind_time = Column(DateTime, index=True, comment="前置提醒时间")
    location = Column(String(255), comment="地点")
    materials = Column(String(500), comment="所需材料")
    remark = Column(Text, comment="备注")
    status = Column(String(20), default="pending", index=True, comment="任务状态: pending/completed/cancelled/failed")
    celery_task_id = Column(String(100), comment="Celery主任务ID")
    pre_celery_task_id = Column(String(100), comment="Celery前置任务ID")
    original_text = Column(Text, comment="原始输入文本")
    created_at = Column(DateTime, default=datetime.now, comment="创建时间")
    updated_at = Column(DateTime, default=datetime.now, onupdate=datetime.now, comment="更新时间")

    __table_args__ = (
        Index('idx_user_status', 'user_id', 'status'),
    )


class PushLog(Base):
    """推送日志表"""
    __tablename__ = "push_logs"

    id = Column(BigInteger, primary_key=True, autoincrement=True, comment="日志ID")
    task_id = Column(BigInteger, nullable=False, index=True, comment="关联任务ID")
    remind_type = Column(String(20), nullable=False, comment="提醒类型: main/pre")
    push_time = Column(DateTime, nullable=False, index=True, comment="推送时间")
    push_content = Column(Text, nullable=False, comment="推送内容")
    webhook_url = Column(String(500), nullable=False, comment="推送WebHook地址")
    status = Column(String(20), nullable=False, index=True, comment="推送状态: success/failed")
    error_message = Column(Text, comment="错误信息")
    retry_count = Column(Integer, default=0, comment="重试次数")
    response_body = Column(Text, comment="响应内容")
    created_at = Column(DateTime, default=datetime.now, comment="创建时间")


class TimelineRecord(Base):
    """时间线记事表"""
    __tablename__ = "timeline_records"

    id = Column(BigInteger, primary_key=True, autoincrement=True, comment="记录ID")
    user_id = Column(BigInteger, nullable=False, index=True, comment="所属用户ID")
    event_time = Column(DateTime, nullable=False, index=True, comment="事件时间")
    event_description = Column(String(500), nullable=False, comment="事件描述")
    key_metrics = Column(String(500), comment="关键指标(JSON格式)")
    category = Column(String(50), default="general", index=True, comment="分类")
    original_text = Column(Text, comment="原始输入文本")
    created_at = Column(DateTime, default=datetime.now, comment="创建时间")
    updated_at = Column(DateTime, default=datetime.now, onupdate=datetime.now, comment="更新时间")
