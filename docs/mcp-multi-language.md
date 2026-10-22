# MCP 服务多语言实现对比（Python / Java / Go）

> 背景：`backend-python/mcp_server/server.py` 用 Python 官方 SDK 实现了 MemoRemind 的 MCP 服务端。
> 本文整理同一服务在三种语言下的写法、生态现状与选型对比，供学习参考。
> 整理日期：2026-10-22

---

## 一、先说结论：MCP 本身就是 RPC

MCP 协议的底层是 **JSON-RPC 2.0**，传输层支持 stdio（子进程标准输入输出）与 Streamable HTTP。
所以无论用哪种语言实现，客户端（如 TRAE）与服务端之间跑的都是同一种 JSON-RPC 消息：

```json
{"jsonrpc": "2.0", "id": 1, "method": "tools/call", "params": {"name": "list_reminders", "arguments": {"status": "pending"}}}
```

三种语言的差别**不在协议**，而在「工具 schema（参数描述）从哪里来」：

| 语言 | schema 生成方式 | 原因 |
| --- | --- | --- |
| Python | 运行时反射**类型注解 + docstring** | 语言特性：函数签名自带元数据 |
| Java | 运行时反射**注解（@Tool）+ 参数注解** | 同上，注解是 Java 惯用法 |
| Go | **显式 builder 声明** | Go 没有注解/装饰器语法，静态编译期拿不到运行时描述，声明式是 Go 惯用法 |

因此 Go 版"手写 schema"不是偷工减料，而是 Go 生态的正统写法；三者最终产出的 MCP 协议报文完全一致。

---

## 二、Python 官方 SDK（FastMCP）——当前项目实际使用

依赖：`mcp`（官方 SDK，2026-10 时 1.x 稳定线），独立 venv 隔离（与后端 fastapi 依赖冲突）。

```python
from mcp.server.fastmcp import FastMCP

mcp = FastMCP("memoremind", instructions="MemoRemind 工具集...")

@mcp.tool()
async def list_reminders(status: str = "", page: int = 1, page_size: int = 20) -> dict:
    """分页查询提醒任务列表。status 可选: pending/done/cancelled，留空查全部。"""
    return await _api("GET", "/api/reminders",
                      params={"status": status, "page": page, "page_size": page_size})

if __name__ == "__main__":
    mcp.run(transport="stdio")
```

要点：

- `@mcp.tool()` 装饰器在**函数定义时**执行：注册工具表 + 反射类型注解生成 JSON Schema + 提取 docstring 作为工具描述
- 参数**必须写类型注解**，否则 schema 生成不出来；docstring 是给大模型看的说明
- stdio 传输下严禁 print 调试（会污染 JSON-RPC 通道）

---

## 三、Java（Spring AI）

### 3.1 Java AI 生态现状（2026）

| 框架 | 状态 | 说明 |
| --- | --- | --- |
| **Spring AI** | 1.0 GA（2025-05）→ 2.0 线已推进 | Spring 官方，MCP Java SDK 的主要贡献者之一，starter 全套 |
| **LangChain4j** | 活跃 | 受 LangChain 启发的社区主流框架，也有 MCP 支持 |
| **Spring AI Alibaba** | 1.0 GA | 阿里基于 Spring AI 的增强（接通灵积/DashScope 生态），含 JManus Agent 平台 |
| **Quarkus MCP Server** | 活跃 | Red Hat Quarkus 框架的 MCP 扩展，GraalVM 原生编译后启动快、内存小 |
| 官方 MCP Java SDK | 1.0.x | Spring 团队参与共建，是所有 Java 框架的底层 |

**结论：Java 的 AI/MCP 生态是 2025 年才正式 GA 的新事物，现在上手不算落伍，恰恰是赶上第一波成熟期。**

### 3.2 Spring Boot 写法示例

```xml
<!-- pom.xml -->
<dependency>
    <groupId>org.springframework.ai</groupId>
    <artifactId>spring-ai-starter-mcp-server</artifactId> <!-- stdio 版 -->
    <!-- 若走 HTTP 传输: spring-ai-starter-mcp-server-webmvc -->
</dependency>
```

```java
@Service
public class MemoRemindTools {

    // 复用带登录态（session_token cookie）的 HTTP 客户端转发后端 API
    private final MemoRemindHttpClient http;

    @Tool(description = "分页查询提醒任务列表。status: pending/done/cancelled，留空查全部")
    public Map<String, Object> listReminders(
            @ToolParam(description = "任务状态筛选") String status,
            @ToolParam(description = "页码") Integer page) {
        return http.get("/api/reminders", Map.of("status", status, "page", page));
    }

    @Tool(description = "创建提醒任务，返回 task_id")
    public Map<String, Object> createReminder(
            @ToolParam(description = "标题") String title,
            @ToolParam(description = "主提醒时间，如 2026-01-15 09:30") String mainRemindTime,
            @ToolParam(description = "前置提醒时间", required = false) String preRemindTime) {
        ...
    }
}

@Configuration
class McpConfig {
    @Bean
    ToolCallbackProvider memoRemindTools(MemoRemindTools tools) {
        return MethodToolCallbackProvider.builder().toolObjects(tools).build();
    }
}
```

```yaml
# application.yml
spring:
  ai:
    mcp:
      server:
        name: memoremind
        version: 1.0.0
```

Java 版痛点：

- **stdio 模式与日志打架**：Spring 启动横幅、logback 输出走 stdout 会破坏 JSON-RPC 通道，必须把日志重定向到文件
- 运行时重：JVM 启动 2~5 秒、常驻内存 200-400MB、需要 JRE 环境
- 价值场景：工具逻辑本来就在 Spring 单体里时，可**原地暴露** MCP 不起新进程

---

## 四、Go

生态：官方 SDK `github.com/modelcontextprotocol/go-sdk`（已发布 1.0），社区主流 `mark3labs/mcp-go`。

```go
package main

import (
    "github.com/mark3labs/mcp-go/mcp"
    "github.com/mark3labs/mcp-go/server"
)

func main() {
    s := server.NewMCPServer("memoremind", "1.0.0")

    listTool := mcp.NewTool("list_reminders",
        mcp.WithDescription("分页查询提醒任务列表。status: pending/done/cancelled"),
        mcp.WithString("status", mcp.Description("任务状态筛选")),
        mcp.WithNumber("page", mcp.Description("页码")),
    )
    s.AddTool(listTool, listRemindersHandler) // handler 里转发后端 API

    server.ServeStdio(s) // stdio 传输，阻塞运行
}
```

Go 版特点：

- schema 显式声明（builder 模式），啰嗦但直观
- **单文件静态二进制**：编译出 `memoremind-mcp.exe` 拷走就跑，无解释器无依赖
- 启动毫秒级、内存 10-20MB，是三种语言里部署形态最轻的

---

## 五、横向对比与选型建议

| | Python FastMCP | Java Spring AI | Go |
| --- | --- | --- | --- |
| 代码量 | 最少（本项目 ~250 行） | 与 Python 相近 | 略多（schema 手工声明） |
| 产物形态 | 脚本 + venv | fat jar + JRE | 单文件二进制 |
| 启动 | <1s | 2-5s | 毫秒级 |
| 常驻内存 | 40-60MB | 200-400MB | 10-20MB |
| schema 来源 | 类型注解反射 | 注解反射 | 显式声明 |
| 生态成熟度 | MCP 一等公民，文档最全 | 2025 GA，快速追赶 | 官方 SDK 已 1.0 |

选型建议：

1. **学习/快速验证** → Python（官方 SDK 示例最多，改起来最快）
2. **分发给别人用的独立工具** → Go（零依赖单二进制，接手人无需配环境）
3. **已有 Spring 单体想原地暴露 MCP** → Spring AI（不起新进程）；从零写则不推荐，运行时负担不划算
4. 学习路径：Python 吃透协议与工具设计 → Go 重写感受部署优势 → Java 知道 `@Tool` 与 `@mcp.tool()` 是同构概念即可

---

## 六、与本项目相关的实现细节备忘

- 本项目 MCP 服务端只做 **HTTP 转发**（MCP → 后端 REST API），不直连数据库：避免把 MySQL 暴露给本机进程，复用后端既有鉴权与业务校验
- 鉴权：环境变量/`config.local.json` 提供账号密码 → 登录换 `session_token` → 缓存 → 401 自动重登
- 依赖隔离：`mcp` 会把 starlette 顶到 1.x、pydantic 顶到 2.14，与后端 `fastapi==0.115.0` 冲突，因此 `mcp_server/.venv` 独立于后端 `.venv`
- TRAE 项目级 MCP 配置：`.trae/mcp.json`（不入库凭据，真值在已 gitignore 的 `backend-python/mcp_server/config.local.json`）
