# 待办与路线图

> 记录已知问题与后续计划。优先级：P0 > P1 > P2 > P3。

## 手机端 ↔ 电脑端 会话衔接（重要约定）

TRAE 手机版与电脑版**会话不互通**。解决办法：**以 Git 为准绳，所有进展落到仓库**。

1. **每次改动都 commit + push 到 gitee + github 双远程**（小改动也建议提交，便于回溯）。
2. **服务器部署走 `.trae/skills/deploy-test-server`**：服务器是 gitee/main 的只读副本
   （`git fetch + reset --hard origin/main`），所以"代码是否已推到 gitee" 直接决定服务器行为。
3. **新需求 / 诊断结论 / 决策** 写入本文件（`docs/todo.md`）或 `docs/` 下的文档并提交；
   换设备后从 `git pull` 拉到的最新文档即可接续，不依赖聊天记录。
4. 手机端新建分支（如 `trae/agent-*`）开发完后，由电脑端合入 main 并推送双远程 + 部署。
5. 当前后端与服务器状态以 `gitee/main` HEAD 为准；部署后用 `GET /api/auth/me` 验证（401=已更新，404=未更新）。

## P0 · 当前阻塞

### 0. App 登录报 "not found" —— 服务器后端版本过旧 · **已解决（2026-10-15 晚）**

**根因**：App 登录后请求 `GET /api/auth/me`，旧后端无此路由返回 404。
该接口与 `/api/reminders`、`/api/timeline` 列表接口均由手机端分支新增。

**修复**：手机端分支 `trae/agent-49Z5km` 已合入 main（merge commit `e9e86bc`），
并通过 `deploy-test-server` 部署到测试服务器。

**验证**：`GET http://<服务器IP>:8066/api/auth/me` 现已返回 `401 {"detail":"未登录"}`
（不再是 404），App 登录后可正常拉取用户信息。

---

## P1 · 待专项处理

### 1. 飞书提醒重复推送 · **已修复，待线上验证**

> 修复已于本次提交落地：在投递前用 `(任务, 提醒类型, 提醒时间)` 维度的
> Redis 原子领取（SETNX + 租期）做幂等，重复派发被挡下；推送失败仍释放投递权以保留重试。
> 见 [reminder_tasks.py](../backend-python/app/tasks/reminder_tasks.py#L42-L81)。
> 下一步：在服务器上观察下一次到点提醒是否只推一条。

**现象**：2026-10-15 16:30，飞书同时收到 **两条内容完全相同、时间戳相同**的提醒卡片
（任务：`提交测试任务`，提醒时间 `2026-10-15 16:30`，机器人 `ipv6-reporter`）。
用户侧表现为"同一条提醒推了两次"。

**影响**：重复通知打扰用户；也说明推送链路缺少幂等保障。

**关键判断（据证据）**：两条消息时间戳**都是 16:30**，而重试间隔默认 60s
（`WEBHOOK_RETRY_INTERVAL=60`）——若是"推送失败重试"，第二条应落在 16:31 之后。
因此本次重复**不是重试造成的，而是同一提醒被派发/执行了两次**。

**代码级定位（已读码确认）**：

1. `push_logs` 表**没有幂等键**：无 `(task_id, remind_type, 触发时间)` 唯一约束
   （见 [models/__init__.py](../backend-python/app/models/__init__.py#L72-L86)），
   重投无法被识别与拦截。
2. 状态校验**并非原子**：`send_reminder` 里 `task.status != "pending"` 只是
   普通读+比较（[reminder_tasks.py](../backend-python/app/tasks/reminder_tasks.py#L87-L90)），
   没有 `SELECT ... FOR UPDATE`、也没有"带条件的原子 UPDATE"，
   worker 并发为 2（[docker-compose.yml](../backend-python/docker/docker-compose.yml#L56)）
   时两个进程可能同时读到 `pending` 而各推一次。
3. `task_acks_late=True` + `task_reject_on_worker_lost=True`
   （[celery_app.py](../backend-python/app/tasks/celery_app.py#L26-L27)）：
   worker 在未 ack 前重启，ETA 消息会被**重新投递**并再次执行，
   同一时刻（略晚）再推一次。
4. "投递"与"落状态"不原子：先 `pusher.push()`（外部副作用）→ 写 `push_log` →
   才把 `status` 置 `completed`（[reminder_tasks.py](../backend-python/app/tasks/reminder_tasks.py#L116-L139)）。
   中间任一步失败/进程重启，任务仍是 `pending`，会被重投重推。
5. 编辑会重置状态并重排：`update_reminder_task` 把 `status` 重置为 `pending`
   后重新调度（[reminder_service.py](../backend-python/app/services/reminder_service.py#L152-L158)），
   而旧任务靠 `revoke` 撤销（[reminder_tasks.py](../backend-python/app/tasks/reminder_tasks.py#L218-L241)）——
   Redis broker 下 revoke 记录不持久化，旧 ETA 可能仍会到点触发。

**下一步诊断（在服务器上执行，1 条 SQL 即可定性）**：

```sql
-- ① 同一 task_id 是否被投递了两次
SELECT task_id, remind_type, COUNT(*) AS n, MIN(retry_count) AS min_retry, MAX(retry_count) AS max_retry
FROM push_logs
WHERE remind_type = 'main'
GROUP BY task_id, remind_type
HAVING n > 1
ORDER BY task_id DESC
LIMIT 20;

-- ② 是否是"同一条提醒被建成了两条记录"（不同 task_id）
SELECT title, main_remind_time, COUNT(*) AS n
FROM reminder_tasks
GROUP BY title, main_remind_time
HAVING n > 1
ORDER BY main_remind_time DESC
LIMIT 20;
```

- ① 命中且 `min_retry=0` → 同一任务被重复派发，**本次修复已覆盖**；
- ① 命中且 `min_retry≥1` → 走的是重试路径，需再看 webhook 为何失败；
- 只有 ② 命中（即本来就是两条任务） → 重复源在**创建环节**（如确认按钮重复提交），
  本次投递侧修复不覆盖，需在创建处按 `(user_id, title, main_remind_time)` 加去重。

**已实施的修复**：

投递前按 `(任务, 提醒类型, 提醒时间)` 用 Redis `SETNX` + 900s 租期**原子领取投递权**，
领取失败即判定为重复派发直接跳过；推送失败释放投递权，保留原有重试；
Redis 不可用时退化为原行为、不阻断推送。

> 选择 Redis 领取而非 `UPDATE ... WHERE status='pending'`：**前置提醒与主提醒共用同一个
> `task.status`**，用状态做去重键会让前置提醒把主提醒挡在门外。
> 带上"提醒时间"是为了让"改了时间重新调度"仍能正常投递。

**可选加固（本次未做）**：

- `push_logs` 增加唯一键或 `delivery_key` 幂等表（增加 DB 结构变更，收益与 Redis 领取重叠）；
- 编辑分支不再无条件 `status='pending'`，仅在时间真正变化时重排并撤销旧任务；
- 创建入口按 `(user_id, title, main_remind_time)` 去重（仅在诊断 ② 命中时才需要）。

---

## P2 · 待评估

### 2. 安装包交付方式：从「提交进 Git」改为 GitHub Releases

**结论：已采用 GitHub Releases，v1.0.2 已完成迁移。**（APK 已停止入库）

**当前落地情况**

- ✅ `v1.0.2` 已作为 GitHub Release 发布（<https://github.com/<OWNER>/MemoRemind/releases/tag/v1.0.2>），
  附件含 APK + `SHA256SUMS.txt` + 三个架构符号表；
- ✅ `git ls-files releases/android` 仅余 `SHA256SUMS.txt`，APK 与 symbols 已不再被 git 跟踪；
  `.gitignore` 已含 `releases/android/*.apk` 与 `releases/android/symbols/`。历史旧 APK 保留在历史中
  （重写历史属破坏性操作，不建议）。

### 3. 后端启用 HTTPS

后端上 HTTPS 后，可把 App 的明文放行改回 `cleartextTrafficPermitted="false"`，
恢复"默认禁止明文"的安全姿态。前置条件：证书 + 域名（或自签证书 + 客户端信任策略）。

---

## P3 · 可选增强

- 应用图标 / 启动页美化（当前为 Flutter 默认图标）
- 离线缓存；App 侧系统级推送（厂商推送通道或自建长连接）
- iOS 版本（同一套 Flutter 代码，需 macOS + Xcode 环境）

---

## 已完成

- [x] Web 端（FastAPI + 前端页面）
- [x] 移动端 Android（Flutter），功能对齐网页版
- [x] 详见 [docs/mobile-android.md](mobile-android.md)

## 版本状态（2026-11-05）

- `v1.2.2-rc1`、`v1.2.2-rc2` 均为 RC（预发布）：**不转正式版，也不发布 `v1.2.2` 正式版**，按需直接使用 RC 包。
- 真机验证通过（2026-11-05）：记住账号密码（原生 + Flutter）、原生版设置页服务器地址回填。

## 变更记录（移动端）

| 版本 | 变更 |
| --- | --- |
| 1.2.3-rc3 | 语音模型资产托管到独立公开仓库，两版默认下载源改为 raw + Release 双源自动回退；修正 rc2 仍报 404 的部署缺口（2026-11-15，详见 [asr-model-download-fix-2026-11-15.md](asr-model-download-fix-2026-11-15.md) 第七节） |
| 1.2.3-rc2 | 修复两版语音模型下载闪退（Compose 进度条 NPE）与静默失败；下载源支持构建期 / CI 变量覆盖（2026-11-15，详见 [asr-model-download-fix-2026-11-15.md](asr-model-download-fix-2026-11-15.md)） |
| 1.2.2-rc2 | 修复原生版设置页服务器地址不回填（2026-11-05 真机验证通过） |
| 1.2.2-rc1 | 登录页支持记住账号密码（原生 EncryptedSharedPreferences / Flutter 安全存储；2026-11-05 真机验证通过） |
| 1.0.2 | 连接失败提示补充 OS 错误号（errno）与实际请求地址，便于无 adb 时定位 |
| 1.0.1 | 修复登录页输入的服务器地址未生效（IPv6 场景连不上）；错误提示补充实际地址 |
| 1.0.0 | 首个 Android Release 版本 |

## 变更记录（后端）

| 变更 | 说明 |
| --- | --- |
| 提醒投递幂等 | 投递前按 `(任务, 提醒类型, 提醒时间)` 用 Redis `SETNX`+租期原子领取，杜绝重复派发导致的重复推送；推送失败释放投递权以保留重试；Redis 不可用时退化为原行为不阻断推送 |
