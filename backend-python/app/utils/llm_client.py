"""
大模型 API 调用工具类
支持豆包、通义千问等 OpenAI 兼容格式的大模型
"""
import json
import logging
from typing import Optional
import httpx

from app.config import settings
from app.utils.common import extract_json_from_text
from app.models import User

logger = logging.getLogger(__name__)


class LLMClient:
    """大模型 API 客户端"""

    def __init__(
        self,
        api_key: Optional[str] = None,
        api_url: Optional[str] = None,
        model: Optional[str] = None,
        provider: Optional[str] = None,
        timeout: Optional[int] = None,
    ):
        self.api_key = api_key or settings.LLM_API_KEY
        self.api_url = api_url or settings.LLM_API_URL
        self.model = model or settings.LLM_MODEL
        self.provider = provider or settings.LLM_PROVIDER
        self.timeout = timeout or settings.LLM_TIMEOUT

        if not self.api_key:
            logger.warning("LLM API Key 未配置")
        if not self.api_url:
            logger.warning("LLM API URL 未配置")

    def _build_headers(self) -> dict:
        """构建请求头"""
        return {
            "Authorization": f"Bearer {self.api_key}",
            "Content-Type": "application/json",
        }

    def chat_completion(self, system_prompt: str, user_prompt: str) -> str:
        """
        调用大模型对话接口，返回模型回复文本
        """
        if not self.api_key or not self.api_url:
            raise ValueError("大模型 API 配置不完整，请先配置 API Key 和 API 地址")

        payload = {
            "model": self.model,
            "messages": [
                {"role": "system", "content": system_prompt},
                {"role": "user", "content": user_prompt},
            ],
            "temperature": 0.3,
        }

        # 豆包 Seed 系列模型默认开启深度思考，单次调用可达 30s+，
        # 解析结构化数据场景无需思考，显式关闭以保证响应速度。
        if self.provider == "doubao":
            payload["thinking"] = {"type": "disabled"}

        try:
            with httpx.Client(timeout=self.timeout) as client:
                response = client.post(
                    self.api_url,
                    headers=self._build_headers(),
                    json=payload,
                )
                response.raise_for_status()
                result = response.json()

                # OpenAI 兼容格式
                if "choices" in result and len(result["choices"]) > 0:
                    content = result["choices"][0]["message"]["content"]
                    return content
                else:
                    raise ValueError(f"API 返回格式异常: {json.dumps(result, ensure_ascii=False)[:200]}")
        except httpx.HTTPStatusError as e:
            logger.error(f"大模型 API 调用失败 - HTTP {e.response.status_code}: {e.response.text[:200]}")
            raise RuntimeError(f"大模型 API 调用失败: HTTP {e.response.status_code}") from e
        except httpx.RequestError as e:
            logger.error(f"大模型 API 网络错误: {str(e)}")
            raise RuntimeError(f"大模型 API 网络错误: {str(e)}") from e
        except Exception as e:
            logger.error(f"大模型调用异常: {str(e)}")
            raise

    def parse_reminder(self, text: str) -> dict:
        """
        从自然语言中提取提醒任务的结构化字段
        返回: {"tasks": [{title, main_remind_time, pre_remind_time, location, materials, remark}, ...]}
        """
        system_prompt = """你是一个智能提醒助手，擅长从自然语言中提取结构化的提醒信息。
用户的一句话里可能包含多个独立的提醒事项，请把每个事项拆成一条任务，以严格的 JSON 格式返回：

{
    "tasks": [
        {
            "title": "任务标题（简短概括）",
            "main_remind_time": "主提醒时间，格式：YYYY-MM-DD HH:mm:ss，如 2025-01-15 09:00:00",
            "pre_remind_time": "前置提醒时间，格式同上；如果没有提到提前提醒则为 null",
            "location": "地点，没有则为 null",
            "materials": "所需材料/物品，用逗号分隔的字符串，没有则为 null",
            "remark": "备注补充信息，没有则为 null"
        }
    ]
}

重要规则：
1. 文本中每一个不同时间点的事项都要单独拆成一条任务，不要合并。
   例如"明天6点半起床，8点送孩子上学，14点开会"要拆成 3 条任务。
2. 时间必须解析为具体的日期时间。相对时间（如"下个月1号"、"明天下午3点"）需要换算成绝对时间。
3. 如果用户提到"提前X天提醒"，则 pre_remind_time 为 main_remind_time 减去 X 天。
4. 如果某个事项没有具体时间点，默认当天 09:00:00。
5. 只返回 JSON，不要有任何额外说明文字。
"""
        try:
            from app.utils.common import now_local
            now_str = now_local().strftime("%Y-%m-%d %H:%M:%S")
            user_prompt = f"当前时间：{now_str}\n\n待解析文本：{text}"
            result_text = self.chat_completion(system_prompt, user_prompt)
            result = extract_json_from_text(result_text)
            # 兼容模型直接返回数组或单对象的情况
            if isinstance(result, list):
                result = {"tasks": result}
            elif "tasks" not in result:
                result = {"tasks": [result]}
            logger.info(f"AI 解析提醒任务成功，共 {len(result.get('tasks', []))} 条")
            return result
        except Exception as e:
            logger.error(f"AI 解析提醒任务失败: {str(e)}")
            raise

    def parse_timeline(self, text: str) -> dict:
        """
        从自然语言中提取时间线记事的结构化字段
        返回: {events: [{event_time, event_description, key_metrics, category}]}
        """
        system_prompt = """你是一个智能时间线记录助手，擅长从自然语言中提取结构化的事件记录。
请从用户输入的文本中提取所有事件，以严格的 JSON 格式返回：

{
    "events": [
        {
            "event_time": "事件时间，格式：YYYY-MM-DD HH:mm:ss",
            "event_description": "事件描述（简洁清晰）",
            "key_metrics": "关键指标/数值，如体温、血压等，用逗号分隔字符串；没有则为 null",
            "category": "分类：health(健康)/work(工作)/life(生活)/general(通用)，根据内容自动判断"
        }
    ]
}

重要规则：
1. 一条文本可能包含多个事件，请全部提取。
2. 如果用户没有写具体日期，默认使用今天的日期。
3. 时间必须是具体的日期时间格式 YYYY-MM-DD HH:mm:ss。
4. 关键指标只提取可量化的数据。
5. 只返回 JSON，不要有任何额外说明文字。
"""
        try:
            from app.utils.common import now_local
            now_str = now_local().strftime("%Y-%m-%d %H:%M:%S")
            user_prompt = f"当前时间：{now_str}\n\n待解析文本：{text}"
            result_text = self.chat_completion(system_prompt, user_prompt)
            result = extract_json_from_text(result_text)
            logger.info(f"AI 解析时间线成功，提取 {len(result.get('events', []))} 条事件")
            return result
        except Exception as e:
            logger.error(f"AI 解析时间线失败: {str(e)}")
            raise


# 全局平台默认单例
_llm_client: Optional[LLMClient] = None


def get_llm_client() -> LLMClient:
    """获取平台默认 LLM 客户端单例（无用户配置时回退使用）"""
    global _llm_client
    if _llm_client is None:
        _llm_client = LLMClient()
    return _llm_client


def get_llm_client_for_user(user, db=None) -> LLMClient:
    """
    获取用户专属 LLM 客户端。
    用户配置了 api_url + api_key 则使用用户配置，否则回退到平台默认模型。
    """
    if user and user.llm_api_url and user.llm_api_key:
        return LLMClient(
            api_key=user.llm_api_key,
            api_url=user.llm_api_url,
            model=user.llm_model or None,
            timeout=30,
        )
    return get_llm_client()


def refresh_llm_client():
    """刷新 LLM 客户端（配置变更后调用）"""
    global _llm_client
    _llm_client = None
    return get_llm_client()
