# ============================================
# AI 提醒系统 - Dockerfile
# 同一镜像可作为 fastapi / celery-beat / celery-worker 运行
# ============================================

FROM python:3.11-slim

# 设置时区
ENV TZ=Asia/Shanghai
RUN ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo $TZ > /etc/timezone

# 设置工作目录
WORKDIR /app

# 复制依赖文件（利用 Docker 层缓存，改代码不重装依赖）
COPY requirements.txt .

# 安装 Python 依赖（使用清华镜像加速，不缓存）
RUN pip install --no-cache-dir -i https://pypi.tuna.tsinghua.edu.cn/simple \
    --trusted-host pypi.tuna.tsinghua.edu.cn \
    -r requirements.txt

# 复制应用代码
COPY app ./app
COPY sql ./sql

# 创建日志目录
RUN mkdir -p logs

# 暴露端口（FastAPI 服务）
EXPOSE 8066

# 默认启动 FastAPI
CMD ["uvicorn", "app.main:app", "--host", "0.0.0.0", "--port", "8066"]
