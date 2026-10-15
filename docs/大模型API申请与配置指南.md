# 大模型 API 申请与配置指南

> 适用项目：AI 定时提醒 + 时间线记事系统
> 本系统通过 OpenAI 兼容的 `/chat/completions` 接口调用大模型，支持以下三种提供商。**任选一个免费方案即可**，拿到 API Key 后在系统「设置」页填写即可启用 AI 解析。

---

## 一、免费方案对比（2026 年 10 月最新）

| 方案 | 免费额度 | 优点 | 缺点 |
|---|---|---|---|
| **① 火山引擎方舟（豆包）** | 每个模型 50 万 Tokens | 豆包模型质量好，中文强 | 需创建推理接入点 |
| **② 阿里云百炼（通义千问）** | 每个模型 100 万 Tokens，有效期 90 天 | 额度大，模型多 | 仅华北2地域享免费 |
| **③ 硅基流动 SiliconFlow** | 新用户赠 16 元 + 多款模型永久免费 | 免费模型多、一个 Key 通吃所有模型 | 免费模型多为中小参数 |

> 💡 **个人推荐**：先试 **③ 硅基流动**（注册快、免费模型多、一个 Key 调用所有模型），如果效果不够再换 ① 豆包。

---

## 二、方案一：火山引擎方舟（豆包）

### 申请步骤

1. 登录火山引擎方舟控制台：<https://console.volcengine.com/ark>
   - 首次使用需完成**实名认证**（个人即可）。
2. 开通「方舟大模型服务」，同意协议。
3. 进入 **「API Key 管理」** → 点击「创建 API Key」，复制保存（只显示一次）。
4. 进入 **「在线推理」→「推理接入点」** → 创建一个接入点：
   - 选择模型：推荐 `Doubao-Seed-2.1-pro` 或 `doubao-pro-32k`
   - 确认创建后，会得到一个**接入点 ID**，形如 `ep-20241014xxxxx-xxxxx`。

### 配置填写值（复制粘贴到设置页）

| 字段 | 填写内容 |
|---|---|
| 大模型提供商 | `豆包 (火山引擎)` |
| 模型名称 | `接入点 ID`（形如 `ep-20241014xxxxx-xxxxx`） |
| API Key | 你复制的 API Key |
| API 地址 | `https://ark.cn-beijing.volces.com/api/v3/chat/completions` |
| 请求超时 | `30` |

---

## 三、方案二：阿里云百炼（通义千问）

### 申请步骤

1. 登录阿里云百炼控制台：<https://bailian.console.aliyun.com/>
   - 需阿里云账号完成**实名认证**。
2. 首次开通百炼后，系统**自动发放**各模型免费额度（每模型 100 万 Tokens，有效期 90 天）。
3. 进入左侧 **「API-KEY 管理」** → 点击「创建 API-KEY」，复制保存。
4. 模型列表：<https://bailian.console.aliyun.com/#/model-market>
   - 推荐免费额度模型：`qwen-plus`、`qwen-turbo`、`qwen-max`
   - ⚠️ 免费额度仅限**华北2（北京）**地域的模型。

### 配置填写值

| 字段 | 填写内容 |
|---|---|
| 大模型提供商 | `通义千问 (阿里云)`（或选 OpenAI 兼容） |
| 模型名称 | `qwen-plus` |
| API Key | 你复制的 DashScope API Key |
| API 地址 | `https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions` |
| 请求超时 | `30` |

---

## 四、方案三：硅基流动 SiliconFlow（⭐ 推荐先试）

### 申请步骤

1. 注册硅基流动国内站：<https://cloud.siliconflow.cn/>
   - 用手机号/微信注册，完成实名认证。
2. 新用户自动获得 **16 元赠金**，且多款模型**永久免费**（不扣赠金）。
3. 进入 **「API 密钥」** → 「新建密钥」，复制保存。
4. 模型列表：<https://cloud.siliconflow.cn/models>
   - **免费模型**（推荐）：`Qwen/Qwen2.5-7B-Instruct`、`THUDM/glm-4-9b-chat`、`internlm/internlm2_5-7b-chat`
   - 也可用赠金体验 `deepseek-ai/DeepSeek-V3`、`Qwen/Qwen2.5-72B-Instruct` 等大模型。

### 配置填写值

| 字段 | 填写内容 |
|---|---|
| 大模型提供商 | `OpenAI 兼容` |
| 模型名称 | `Qwen/Qwen2.5-7B-Instruct`（或其他免费模型） |
| API Key | 你复制的 SiliconFlow API Key |
| API 地址 | `https://api.siliconflow.cn/v1/chat/completions` |
| 请求超时 | `30` |

---

## 五、在系统中配置 API Key

### 方法 A：在网页设置页配置（推荐，无需重启）

1. 打开系统：<http://127.0.0.1:8000>，用 `admin` 登录。
2. 顶部导航点击 **「设置」**。
3. 在「大模型 API 配置」卡片中，按上表填写 4 个字段：
   - 大模型提供商、模型名称、API Key、API 地址
4. 点击 **「保存大模型配置」**，提示「配置保存成功」即可。
5. 回到首页，在「智能提醒录入」或「时间线记事」输入框输入一句话，点击 **「AI 智能解析」** 验证。

> ⚠️ API Key 字段保存后会被掩码，下次修改时**留空表示不修改**，只有输入新值才会覆盖。

### 方法 B：直接发给我代为配置

如果你不想自己操作，可以把以下信息发给我，我帮你写入数据库：

```
提供商：doubao / qwen / openai
模型名：xxx
API Key：xxx
API 地址：xxx（如不确定，告诉我提供商，我填默认值）
```

> 🔒 API Key 属于敏感信息，会以明文存入本机 MySQL 的 `sys_config` 表（仅你本地可访问）。

---

## 六、验证是否配置成功

在首页「智能提醒录入」输入框输入：

```
明天下午3点提醒我开会，会议室A，带上笔记本
```

点击「AI 智能解析」，如果成功会自动填充标题、时间、地点、材料等字段；失败会有错误提示。

也可直接调接口验证：

```powershell
# 先登录拿 cookie，然后：
curl -X POST http://127.0.0.1:8000/api/reminders/parse \
  -H "Content-Type: application/x-www-form-urlencoded" \
  -d "text=明天下午3点开会" -b "session_token=你的cookie"
```

---

## 七、常见问题

**Q：提示「大模型 API 配置不完整」？**
A：说明 API Key 或 API 地址没填。去设置页确认 4 个字段都已保存。

**Q：提示「401 鉴权失败」？**
A：API Key 错误或已失效。检查是否复制完整（豆包/方舟的 Key 以 `ark-` 开头），是否有多余空格。

**Q：提示「404 model not found」？**
A：模型名称填错。注意豆包方舟要填**接入点 ID**（`ep-xxxx`），不是模型展示名；硅基流动要填完整模型 ID（如 `Qwen/Qwen2.5-7B-Instruct`）。

**Q：API 地址应该填 base URL 还是完整路径？**
A：**填完整路径**，必须以 `/chat/completions` 结尾。本系统直接 POST 到该地址。

**Q：免费额度用完了怎么办？**
A：三家都支持按量付费（很便宜，个人使用通常每月几毛钱到几块钱），也可换另一家的免费额度。豆包/通义的免费额度到期后同一实名主体不能重复领取。

**Q：配置后需要重启服务吗？**
A：**不需要**。配置存入数据库，保存后立即生效（代码会刷新 LLM 客户端单例）。
