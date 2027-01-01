# AGENTS.md — 项目底层强制约束

> 本文件是 MemoRemind 仓库的**最高优先级约束**，对所有人与所有 AI 协作者生效。
> 适用范围：**一切会被提交到远程仓库（GitHub / Gitee）的内容**——代码、配置、文档、
> skills（.trae/skills/）、CI/CD workflow、脚本、提交信息，无一例外。

## P0 · 安全为首要优先级

安全约束优先于功能实现、交付速度与代码优雅。任何提交前必须过本节检查。

### 1. 禁止入库的内容（红线，零容忍）

- **明文密码**：数据库、Redis、管理员、第三方服务等任何账号口令
- **API Key / Token / Secret**：LLM（豆包等）、飞书、GitHub/Gitee PAT、阿里云 ACR 等
- **私钥与证书**：SSH 私钥、签名 keystore（.p12/.jks/.keystore）、key.properties
- **真实 .env 文件**：只允许入库 `.env.example` 占位模板
- **个人信息**：身份证号、手机号、邮箱、真实姓名、个人账号名与私有命名空间
  （GitHub/Gitee 账号、ACR 命名空间等；Android `applicationId` 因覆盖升级兼容性例外保留）
- **局域网与服务器细节**：内网 IP、公网动态 IPv6、SSH 端口/登录方式细节、
  服务器绝对路径、家庭网络拓扑

### 2. 必须采用的替代方案

| 场景 | 正确做法 |
| --- | --- |
| 密码 / Key | 环境变量引用（`${VAR}`），真值只存于服务器 `.env`（.gitignore）或 CI Secrets |
| 连接串 | `redis://:${REDIS_PASSWORD}@redis:6379/1` 这类变量拼装，禁止内嵌口令 |
| 文档中的服务器 | 写 `<服务器IP>`、`/code/MemoRemind` 这类占位或通用路径，禁止真实内网 IP |
| 个人账号 / 命名空间 | 写 `<OWNER>`、`<ACR_NAMESPACE>` 等占位符；运行时由环境变量、构建参数或 CI Secrets 注入 |
| 自动化脚本需要的敏感目标 | 读取环境变量或**已被 .gitignore 忽略的本地配置文件**（如 deploy.local.json），并在报错信息中引导用户补配置 |
| 示例演示 | 用 `your_api_key_here`、`***`、`<LAN_IP>` 等脱敏占位符 |
| 历史事件记录 | 复盘可以写"曾泄露某密码"，但**不得复述密码原文** |

### 3. 提交前自查（每次 commit 前执行）

```bash
# 暂存区不得命中任何敏感模式（命中即阻断提交）
git diff --cached | grep -iE "password|secret|api[_-]?key|token|private key|PRIVATE KEY" 
git diff --cached | grep -E "192\.168\.|10\.|172\.(1[6-9]|2[0-9]|3[01])\." 
```

命中的每一条都要人工确认：是占位符/变量引用才可放行，是真值必须移除。

### 4. 泄露应急流程（发现即执行，不等排期）

1. **轮换**：立刻改掉泄露的密码/Key（改密优先于一切清理动作）
2. **清历史**：`git filter-repo --replace-text` 或删路径，重写全部历史
3. **强推**：`git push --force` 到 gitee + github **双远程**，确认两边对齐
4. **通知**：所有协作者重新 clone（历史哈希已变）；检查 CI Secrets 是否需同步更新
5. **复盘**：把教训追加进本文件或 project_memory，防止同类复发

### 5. .gitignore 防线维护

- 新增任何"会存真值"的配置文件时，**必须同 commit 把它加入 .gitignore**
- 定期 `git ls-files | grep -E "\.env$|\.p12$|key\.properties"` 确认为空

## 常规约定（安全之外的既有规则）

- 原则上每次代码更新都 commit 并推送 **gitee + github 双远程**；大变动必须执行
- 服务器部署走 `.trae/skills/deploy-test-server`；服务器是 gitee/main 的只读副本
- 新需求、诊断结论、决策写入 `docs/` 并提交，以 Git 为跨设备会话衔接的准绳
- **发版规则**：用户说"发版/发布新版本"但未明确说"发正式版"时，一律打 **RC 版**（如 `v1.1.0-rcN`）。仅当判断为重大功能升级且已完成完整测试验证时，才主动询问用户是否发正式版。
