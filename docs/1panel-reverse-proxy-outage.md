# 1Panel 反向代理失联排障 + 域名退役 + IPv6 收敛方案

> 适用场景：1Panel 宿主机上跑 Nginx Proxy Manager（下称 NPM）作为反向代理入口，
> 配了一批自建域名经公网 IPv6 对外提供服务。
>
> 文档版本：v3（2026-11-02 修订）
> - v2：新增旧域名退役清理清单、DDNS 凭据泄露修复、IPv6 端口收敛方案；
>   修正 v1 中「必须切换 ip6tables 后端」的错误结论。
> - v3：补齐**本次实际执行记录**、部署链路改造（服务器无 gitee 凭据）、
>   compose 硬编码弱密钥修复、业务 API 改走反代的迁移步骤、
>   以及**仍需人工在控制台完成**的清单。

---

## 一、先分清故障域：拒绝 vs 超时

排障第一分叉点，**不要一上来就改防火墙**：

| 现象 | 含义 | 方向 |
| --- | --- | --- |
| `Connection refused` / `TCP connect ... failed` | 握手收到 RST，**宿主机上没有进程监听该地址:端口** | 查服务监听与端口绑定 |
| 连接**超时**（一直挂住） | 报文被静默丢弃 | 查防火墙 / 安全组 / 路由 |

```bash
# 宿主机本机自测
curl -sS -m 5 -o /dev/null -w 'v4:%{http_code}\n' http://127.0.0.1/
curl -sS -m 5 -o /dev/null -w 'lan:%{http_code}\n' http://<宿主机局域网IP>/

# 看谁在监听、绑在哪个地址
ss -lntp | grep -E ':(80|81|443)\b'
```

**若 `ss` 里只有 `127.0.0.1:80`，没有 `0.0.0.0:80` / `[::]:80`，
问题 100% 在「端口绑到了回环地址」，与防火墙无关。**
防火墙只决定「包到没到」；RST 说明包到了、没人接。

> 复盘教训：本次故障的表现（「改了防火墙之后访问不了」）具有极强误导性。
> 真正的变更是应用端口绑定参数，防火墙全程无辜。
> 排查顺序永远是：**能否 SSH → `ss -lntp` 有没有对外监听 → 才是防火墙规则。**

---

## 二、根因：NPM 的 80/443 被绑定到 `127.0.0.1`

### 症状

- 局域网直连宿主机 `80/443` → Connection refused
- 公网 IPv6 访问所有反向代理域名 → 全部失败
- SSH（22）正常，IPv6 链路正常（IPv6 直连 22 端口可通）

### 机制

1Panel 应用商店安装的应用，`docker-compose.yml` 端口段是模板化的：

```yaml
        ports:
            - ${HOST_IP}:${PANEL_APP_PORT_HTTP1}:80
            - ${HOST_IP}:${PANEL_APP_PORT_HTTP}:81
            - ${HOST_IP}:${PANEL_APP_PORT_HTTP2}:443
```

`HOST_IP` 来自同目录 `.env`。**当在 1Panel 界面把该应用的「监听 IP」参数
误填成 `127.0.0.1` 时**，1Panel 会重写 compose 并重建容器，
容器随即只监听回环地址，对内网和公网 IPv6 一律不可达。

### 验证三连

```bash
# 1) .env 实际值 + 文件修改时间
cat /opt/1panel/apps/<应用名>/<应用名>/.env
stat /opt/1panel/apps/<应用名>/<应用名>/docker-compose.yml

# 2) 容器实际端口绑定（最直接的铁证）
docker port <容器名>

# 3) 内核视角的监听状态
ss -lntp | grep -E ':(80|81|443)\b'
```

### 确认「改动是否真的落到了服务器」

**本次事故中出现过：文档已给出完整命令，但服务器上
`.env` 的 `HOST_IP`、compose 的 mtime、容器创建时间全部停留在旧值，
即命令从未在服务器上执行过。**
改完务必用下面两条确认落地：

```bash
stat -c '%y %n' /opt/1panel/apps/<应用名>/<应用名>/docker-compose.yml \
                /opt/1panel/apps/<应用名>/<应用名>/.env
docker inspect <容器名> --format '{{.CreatedAt}} {{json .HostConfig.PortBindings}}'
```

### 防火墙为何「看起来」是好的

1Panel 自建 iptables 规则链管理放行策略，且明确放行了 80/443：

```
-A INPUT -j ONEPANEL_INPUT
-A ONEPANEL_INPUT -p tcp -m tcp --dport 80  -j ACCEPT
-A ONEPANEL_INPUT -p tcp -m tcp --dport 443 -j ACCEPT
```

规则完好，但**根本没有包能到达这里** —— 宿主机上压根没有对外的监听 socket。

---

## 三、修复步骤（恢复 80/443 对外监听）

### 步骤 0：备份

```bash
cd /opt/1panel/apps/<应用名>/<应用名>
cp docker-compose.yml docker-compose.yml.bak.$(date +%F-%H%M%S)
cp .env .env.bak.$(date +%F-%H%M%S)
```

### 步骤 1：80/443 对外，81 管理端保持回环

> 设计意图：公网只开 80/443；NPM 管理界面留在回环地址，
> 仅通过局域网或 Cloudflare Tunnel 访问。

```bash
cd /opt/1panel/apps/<应用名>/<应用名>

python3 - <<'PY'
import pathlib
p = pathlib.Path('docker-compose.yml')
s = p.read_text()
old = "\n".join([
    "            - ${HOST_IP}:${PANEL_APP_PORT_HTTP1}:80",
    "            - ${HOST_IP}:${PANEL_APP_PORT_HTTP}:81",
    "            - ${HOST_IP}:${PANEL_APP_PORT_HTTP2}:443",
])
new = "\n".join([
    '            - "80:80"',
    '            - "127.0.0.1:81:81"',
    '            - "443:443"',
])
assert old in s, "ports 段与预期不符，请人工打开 docker-compose.yml 核对"
p.write_text(s.replace(old, new))
print("compose ports 已更新")
PY
```

### 步骤 2：清掉 `.env` 里残留的 `HOST_IP`

```bash
cd /opt/1panel/apps/<应用名>/<应用名>
sed -i "s/^HOST_IP=.*/HOST_IP=''/" .env
grep HOST_IP .env
```

**为什么还要改**：`.env` 的 `HOST_IP` 此时已不参与 compose 插值，
但 1Panel 在**升级/重建应用**时会用模板重写 `docker-compose.yml`。
清空 `HOST_IP` 才能保证将来重写后不会又锁回 `127.0.0.1`。
副作用：将来 compose 若被重写回模板，81 端口也会对外暴露 ——
到时按步骤 1 重落一次，或改用下面的兜底做法。

> 兜底做法：把 ports 段硬编码为 `80:80` / `127.0.0.1:81:81` / `443:443`
> （即步骤 1 所做），并接受 1Panel 升级时可能覆盖它。

### 步骤 3：重建容器

```bash
cd /opt/1panel/apps/<应用名>/<应用名>
docker compose up -d
```

端口映射变化会触发容器重建，`up -d` 足够（镜像未变，无需 `--build`）。
状态异常再补 `--force-recreate`。

> **重建后必须等容器完全就绪再验证**：NPM 启动要初始化数据库、
> 拉取 IP 段、拉取证书列表，耗时 20~30 秒。此期间访问会得到
> `Connection reset by peer`（连接已建立但后端未就绪），
> **不是失败信号**，等一会儿再测即可。

### 步骤 4：验证

```bash
# 期望：0.0.0.0:80 + [::]:80 / [::]:443，81 仍是 127.0.0.1:81
docker port <容器名>
ss -lntp | grep -E ':(80|81|443)\b'

# 本机回环：NPM 未配置默认站点时返回 404 属正常（说明端口已通）
curl -sS -m 8 -o /dev/null -w 'loopback:%{http_code}\n' http://127.0.0.1/

# 带 Host 头测真实域名（http 应 301 跳 https）
curl -sS -m 8 -o /dev/null -w 'domain:%{http_code}\n' -H 'Host: <反向代理域名>' http://127.0.0.1/

# 公网 IPv6 自测
V6=$(ip -6 addr show scope global | awk '/inet6/{print $2}' | cut -d/ -f1 | head -1)
curl -sS -m 8 -o /dev/null -w 'v6:%{http_code}\n' "http://[$V6]/"
```

**判定标准：`docker port` 必须出现 `0.0.0.0:80` 和 `[::]:80`（443 同理）。
只看到 `127.0.0.1:80` 就是没改成功。**
`http://127.0.0.1/` 返回 **404 是正常的**（NPM 没配默认站点），
带 Host 头那条应返回 **301**（强制跳 HTTPS）。

> Docker 发布端口时，只要宿主机 IPv6 未被禁用，纯 `端口:端口` 写法会同时
> 监听 IPv4 与 IPv6（`0.0.0.0:X` + `[::]:X`）。显式再写 `[::]:X` 反而会与
> 前一条冲突，报 *port is already allocated*。

### 步骤 5：确认防火墙没拦

```bash
iptables -S ONEPANEL_INPUT | grep -E 'dport (80|443)'
ip6tables -S ONEPANEL_INPUT | grep -E 'dport (80|443)'
```

---

## 四、旧域名退役清理清单

旧域名已过期且不再续费，需把「服务端配置」与「DNS/隧道」两侧一起清干净，
否则会留下指向死域名的悬空配置。

### 4.1 NPM 2.16 的数据结构（与旧版不同）

NPM 2.16 **取消了 `ssl_hostnames` / `certificate_hostname` / `locations` 三张关联表**，
改为单表存储：

| 字段 | 说明 |
| --- | --- |
| `proxy_host.domain_names` | JSON 数组，如 `["a.example.com","b.example.com"]` |
| `proxy_host.certificate_id` | 指向 `certificate.id`；`0` 表示不用证书 |
| `proxy_host.locations` | JSON 数组，本机版本均为 `[]` |
| `proxy_host.forward_host` / `forward_port` / `forward_scheme` | 后端目标 |
| `proxy_host.meta` | JSON，含 `nginx_online` / `nginx_err` |

**删除一个代理站点 = 删 `proxy_host` 一行即可**，不需要连带清理关联表。

### 4.2 清理前先摸清依赖

```bash
python3 - <<'PY'
import sqlite3
db = "/opt/1panel/apps/<应用名>/<应用名>/data/data/database.sqlite"
con = sqlite3.connect("file:%s?mode=ro" % db, uri=True)
cur = con.cursor()
print("=== proxy_host ===")
for r in cur.execute("select id, domain_names, forward_host, forward_port, certificate_id, enabled from proxy_host order by id"):
    print("  ", r)
print("=== certificate ===")
for r in cur.execute("select id, domain_names, is_deleted, provider, expires_on from certificate"):
    print("  ", r)
print("=== 悬空证书引用(cert.is_deleted=1 但仍被使用) ===")
for r in cur.execute("select ph.id, ph.domain_names, ph.certificate_id "
                     "from proxy_host ph join certificate c on c.id = ph.certificate_id "
                     "where c.is_deleted=1"):
    print("  ", r)
PY
```

### 4.3 清理脚本（可直接用，带备份）

```bash
python3 - <<'PY'
import sqlite3, shutil, time, json, os

APP = "/opt/1panel/apps/<应用名>/<应用名>"
db = APP + "/data/data/database.sqlite"
stamp = time.strftime("%Y%m%d-%H%M%S")

# 1) 备份整个 data 目录(可完整回滚)
shutil.copytree(APP + "/data/data", APP + "/data/data.bak." + stamp)
print("backup ->", APP + "/data/data.bak." + stamp)

con = sqlite3.connect(db)
cur = con.cursor()
now = time.strftime("%Y-%m-%d %H:%M:%S")
OLD_SUFFIX = "旧域名后缀"      # 改成实际后缀, 如 <OWNER>.pw
GOOD_CERT = 17                # 改成要指向的有效证书 id

# 2) 删除旧域名的代理站点
ids = [r[0] for r in cur.execute(
    "select id from proxy_host where domain_names like ?", ("%" + OLD_SUFFIX + "%",))]
for hid in ids:
    cur.execute("delete from proxy_host where id=?", (hid,))
print("已删除站点:", ids)

# 3) 删除旧域名证书(确认无引用后)
if not cur.execute("select id from proxy_host where certificate_id in "
                   "(select id from certificate where domain_names like ?)",
                   ("%" + OLD_SUFFIX + "%",)).fetchall():
    cur.execute("delete from certificate where domain_names like ?", ("%" + OLD_SUFFIX + "%",))
    print("已删除旧域名证书")

# 4) 修正引用了已删除证书(is_deleted=1)的悬空站点
for hid, dom, cid in cur.execute(
        "select ph.id, ph.domain_names, ph.certificate_id "
        "from proxy_host ph join certificate c on c.id = ph.certificate_id "
        "where c.is_deleted=1").fetchall():
    cur.execute("update proxy_host set certificate_id=?, modified_on=? where id=?",
                (GOOD_CERT, now, hid))
    print("修正悬空证书: host %s (%s) cert %s -> %s" % (hid, dom, cid, GOOD_CERT))

con.commit()
con.close()
print("完成, 记得重启 NPM: docker restart <容器名>")
PY

docker restart <容器名>
sleep 20
```

> NPM 重启时会自动清理孤儿的 `data/nginx/proxy_host/<id>.conf`，无需手工删。

### 4.4 清理清单

| # | 位置 | 对象 | 操作 | 备注 |
| --- | --- | --- | --- | --- |
| 1 | NPM `proxy_host` | 旧域名代理站点 | **删除** | 站点与证书是级联的，先删站点 |
| 2 | NPM `certificate` | 旧域名 wildcard 证书 | **删除** | 确认无 `proxy_host` 引用后再删 |
| 3 | NPM `proxy_host` | 引用 `is_deleted=1` 证书的悬空站点 | **改指向有效证书** | 悬空引用会让该站点 HTTPS 静默失效（浏览器报证书错误） |
| 4 | Cloudflare Tunnel | 旧域名的 Public Hostname | **删除** | 隧道为 remotely-managed，需在 Zero Trust 控制台改 |
| 5 | 阿里云域名列表 | 已过期的旧域名 | **删除** | 解析记录已为空，删域名即彻底退役 |
| 6 | 阿里云解析 | 旧域名残留 A/AAAA/CNAME | **删除** | 逐条核对，避免指向旧源站 |
| 7 | 阿里云解析 | 指向**其它机器**（非本机）的记录 | **保留** | 例如指向个人电脑/内网设备的记录不是源站残留 |
| 8 | DDNS 配置 `ipv6`/`ipv4` 列表 | 旧域名条目 | **移除** | 让 DDNS 不再维护旧域名 |

### 4.5 清理顺序

1. **先删 NPM 代理站点**（引用证书的地方）
2. **再删 NPM 证书**（确认引用数归零）
3. **再删 Cloudflare Tunnel 的 Public Hostname**（否则隧道还会往旧域名回源）
4. **最后删阿里云域名与残留记录**

### 4.6 验证

```bash
# NPM 里不应再有旧域名
python3 - <<'PY'
import sqlite3
db = "/opt/1panel/apps/<应用名>/<应用名>/data/data/database.sqlite"
con = sqlite3.connect("file:%s?mode=ro" % db, uri=True)
for t, col in (("proxy_host", "domain_names"), ("certificate", "domain_names")):
    for r in con.execute("select id, %s from %s" % (col, t)):
        if "旧域名后缀" in r[1]:
            print("  残留 %s: %s" % (t, r))
print("check done")
PY

# 隧道 ingress 不应再有旧域名
docker logs <隧道容器> --tail 60 2>&1 | grep -o 'ingress.*version' | tail -1
```

---

## 五、DDNS 凭据泄露修复

### 5.1 现象与根因

DDNS 容器在 INFO 级别把**完整的阿里云 API 请求参数**打进了日志，
其中包含 `AccessKeyId` 与每次请求的 `Signature`：

```
INFO [alidns]: alidns.aliyuncs.com: {'Action': 'DescribeDomainRecords', ...,
      'AccessKeyId': '<AK>', 'Signature': b'...'}
```

**根因在上游项目，不在本地配置。**
`newfuture/ddns`（GitHub `NewFuture/DDNS`）的 alidns provider 用
`logger.info` 打印请求 URL 与全部参数，没有做脱敏。
这是项目的信息级日志行为，**无法通过配置项关闭单条日志**。

> 文档站 `ddns.newfuture.cc`，配置 schema `https://ddns.newfuture.cc/schema/v2.8.json`。

### 5.2 影响面

- `docker logs <容器>` 任何有 docker 权限的人都能翻到 AK
- Docker 默认 `json-file` 驱动**不轮转**，日志会无限增长
  （实测该容器日志文件已达 **200 MB**）
- 磁盘上是明文落盘的历史记录，删除容器也不会自动清掉
- AK 本身不是密钥，但配合日志中的 Signature 足以被复用做 API 调用

### 5.3 修复方案（四层，缺一不可）

#### 第 1 层：立刻止血 —— 清空已膨胀的日志文件

```bash
# 先确认是哪个容器占了空间
du -sh /var/lib/docker/containers/*/ | sort -rh | head -8

# 清空日志(必须 truncate, 不能 rm, 否则 docker 状态异常)
CID=$(docker inspect -f '{{.Id}}' ddns)
truncate -s 0 /var/lib/docker/containers/$CID/$CID-json.log
ls -la /var/lib/docker/containers/$CID/$CID-json.log
```

#### 第 2 层：降低日志级别，不再打印请求参数

`config.json` 的 v2.8 schema 是 `additionalProperties: false`，
**不支持 `log.level` 字段**（schema 描述里提到的 `logger` 字段实际未定义），
所以必须用**环境变量**：

```yaml
# /docker-data/ddns/compose.yaml
version: "3"

services:

  ddns:

    image: newfuture/ddns:latest

    container_name: ddns

    network_mode: host

    restart: unless-stopped

    environment:

      - DDNS_LOG_LEVEL=WARNING

    volumes:

      - /docker-data/ddns/config.json:/config.json
```

重建后验证：

```bash
cd /docker-data/ddns
docker compose up -d
sleep 12
docker logs ddns --tail 20      # 期望：不再出现 [alidns]: ... AccessKeyId
```

镜像的 entrypoint 会 `printenv > /etc/environment` 并 `cd /ddns && /bin/ddns`，
因此 `DDNS_LOG_LEVEL` 会被 DDNS 主程序读取。

**代价**：WARNING 级别会丢掉「IPv6 未变更 / 已更新」这类 INFO 输出。
需要确认 DDNS 是否还在正常工作，改用 **查 DNS 记录的更新时间** 来验证（见 5.5）。

#### 第 3 层：给 Docker 加全局日志轮转，防止再次无限增长

```bash
# 备份
cp /etc/docker/daemon.json /etc/docker/daemon.json.bak.$(date +%F-%H%M%S)

# 在 daemon.json 中合并 log-opts(保持原有 insecure-registries / registry-mirrors)
python3 - <<'PY'
import json
p = "/etc/docker/daemon.json"
d = json.load(open(p))
d["log-driver"] = "json-file"
d["log-opts"] = {"max-size": "10m", "max-file": "3"}
json.dump(d, open(p, "w"), indent=1, ensure_ascii=False)
print(json.dumps(d, indent=1))
PY

# 让现有容器立刻继承(新建容器会直接读 daemon.json)
for n in $(docker ps -aq); do
  docker update --log-opt max-size=10m --log-opt max-file=3 $n
done

# 新配置对新建容器生效, 需要重启 docker
# 注意: 重启会中断所有容器约 15 秒; 确认所有容器的 restart policy 都是
# always / unless-stopped 再执行, 否则需要手工拉起
systemctl restart docker
```

#### 第 4 层：轮换 AK/SK 并收紧权限（根本措施）

日志已泄露过旧 AK，**清日志不等于旧 AK 安全**。应当在阿里云控制台：

1. **新建**一个仅授权 DNS 解析权限的 AccessKey（只允许修改目标域名的解析记录）
2. 更新 `/docker-data/ddns/config.json` 里的 `id` 与 `token`
3. **删除**旧的 AccessKey
4. 确认新 Key 在日志中不再出现（依赖第 2 层生效）

```bash
# 更新后重启并确认工作正常
cd /docker-data/ddns
docker compose up -d
docker logs ddns --tail 20
```

> 若生产环境可用 RAM 角色 / 实例 RAM 角色，优先使用临时凭证，
> 从根本上消除长期 AK。

### 5.4 顺带修正 DDNS 的 IPv6 取值方式

若 DDNS 日志出现：

```
ERROR: Failed to get 6 address: module 'ddns.ip' has no attribute '2409.*_v6'
```

说明 `index6` 里的**前缀匹配规则不被该版本识别**（不同版本模块路径为
`ddns.util.ip` 或 `ddns.ip`，镜像版本不同报错不同）。
该报错**不影响 DDNS 工作**——它会回退到 `public`（外部回显接口）获取地址——
但会持续刷错误日志。

把无法识别的规则删掉，只留 `public`：

```json
"index6": ["public"]
```

### 5.5 `public` 模式的已知风险（待优化）

`public` 模式依赖**外部 IPv4 回显接口**取公网地址，实测出现过：

```
ERROR [ddns]: <urlopen error _ssl.c:1132: The handshake operation timed out>
INFO  [ddns]: *.<OWNER>.xyz[AAAA] address not changed, using cache: 2409:...
```

即：外部接口超时 → **回退到本地 cache** → 记录仍指向上次已知地址。

- **IP 没变时**：无影响，cache 值就是对的。
- **IP 变了且外部接口又恰好不可达**：DDNS 不会更新 → 域名指向旧地址 → 访问中断。

**建议的后续优化**（本次未改动，需实测确认后再切换）：

| 取值 | 含义 | 评价 |
| --- | --- | --- |
| `["public"]` | 外部回显接口 | 当前配置；有外部依赖，偶发超时 |
| `["default"]` | 默认路由接口的全局地址 | 首选候选：本机只有一张有全局 IPv6 的网卡，无外部依赖 |
| `[0]` | 按接口序号取 | 备选 |
| `["2409:"]` | 按前缀匹配接口地址 | 需实测该版本是否支持（当前 `2409.*` 写法不被识别） |

切换方法（先备份 `config.json`，改完手动跑一次验证输出，再交给 cron）：

```bash
cp /docker-data/ddns/config.json /docker-data/ddns/config.json.bak.$(date +%F-%H%M%S)
# 修改 index6 后，用一次性运行验证(不要靠等 cron)
docker exec -e DDNS_LOG_LEVEL=INFO ddns /bin/ddns 2>&1 | head -10
```

> 切换后必须确认日志里出现 `IPv6 ... ==> 2409:...`（新版本措辞为
> `address not changed, using cache:` 或 `domain[AAAA] ==> ...`），
> 且**没有** `Failed to get 6 address` 报错。

### 5.6 验证 DDNS 是否仍在工作（不依赖日志）

降级日志后看不到 INFO 输出，改查 DNS 记录的更新时间：

```bash
python3 - <<'PY'
import json, time, uuid, hmac, hashlib, base64, urllib.parse, urllib.request, ssl

def pct(s):
    return urllib.parse.quote(str(s), safe="-_.~")

def aliyun(cfg, params):
    params = dict(params)
    params.update({
        "AccessKeyId": cfg["id"], "Format": "JSON", "SignatureMethod": "HMAC-SHA1",
        "SignatureNonce": str(uuid.uuid4()), "SignatureVersion": "1.0",
        "Timestamp": time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime()),
        "Version": "2015-01-09",
    })
    q = "&".join("%s=%s" % (pct(k), pct(v)) for k, v in sorted(params.items()))
    sts = "GET&%2F&" + pct(q)
    sig = base64.b64encode(
        hmac.new((cfg["token"] + "&").encode(), sts.encode(), hashlib.sha1).digest()).decode()
    url = "https://alidns.aliyuncs.com/?" + q + "&Signature=" + urllib.parse.quote(sig)
    with urllib.request.urlopen(url, timeout=20, context=ssl.create_default_context()) as r:
        return json.loads(r.read().decode())

cfg = json.load(open("/docker-data/ddns/config.json"))
r = aliyun(cfg, {"Action": "DescribeDomainRecords", "DomainName": "<主域名>", "PageSize": 500})
for rec in r.get("DomainRecords", {}).get("Record", []):
    print("  ", rec.get("RR"), rec.get("Type"), "->", rec.get("Value"),
          "| 最后更新:", rec.get("UpdateDate"), "| status:", rec.get("Status"))
PY
```

`UpdateDate` 在阿里云 API 里对这类记录可能返回 `None`，**实际要看
`UpdateTimestamp`**（Unix 毫秒时间戳），它应落在最近几分钟内。

---

## 六、IPv6 端口收敛方案

### 6.1 修正 v1 结论：IPv6 防火墙其实是正常的

v1 曾建议「把 ip6tables 切到 legacy 后端」。**实测后确认该建议不适用，不要执行。**

实测状态：

```bash
ip6tables -S
nft list table ip6 filter
```

```
table ip6 filter {
	chain INPUT {
		type filter hook input priority filter; policy drop;
		jump ONEPANEL_INPUT
	}
	chain ONEPANEL_INPUT {
		iifname "lo" accept
		ct state related,established accept
		meta l4proto ipv6-icmp accept
		meta l4proto tcp tcp dport 22 accept
		meta l4proto tcp tcp dport 2511 accept
		meta l4proto tcp tcp dport 80 accept
		meta l4proto tcp tcp dport 443 accept
		meta l4proto tcp tcp dport 8066 accept
		return
	}
}
```

- IPv6 的 `INPUT` 链策略是 **DROP**（默认拒绝）
- `ONEPANEL_INPUT` 是**白名单**模式，只放行白名单端口
- 其余 IPv6 入站端口全部被丢弃
- 规则由 1Panel 的 `1panel-agent` 开机自动加载并持久化到 `/etc/sysconfig/ip6tables`

**结论：IPv6 侧不存在「零过滤」，v1 的判断有误。**
（`ip6tables` 偶发报 `Incompatible with this kernel` 是模块加载时序问题，
重启后规则会被 1Panel 正确写入，不影响最终效果。）

### 6.2 真实暴露面（从公网 IPv6 侧实测）

从一台**外部主机**对宿主机公网 IPv6 逐端口探测（收敛前 / 收敛后）：

| 端口 | 服务 | 收敛前 | 收敛后 | 处置 |
| --- | --- | --- | --- | --- |
| 22 | SSH | ✅ | ✅ | 保留（必需） |
| 80 | NPM 反代 | ❌（绑定问题） | ✅ | 修复绑定后开放（业务入口） |
| 443 | NPM 反代 | ❌（绑定问题） | ✅ | 修复绑定后开放（业务入口） |
| 2511 | 1Panel 面板 | ✅ | ✅ | **保留**（按决策：必须保证内网可达，公网暂不关） |
| 8066 | 业务 API | ✅ | ❌ **已关闭** | 改为只走反代 `api.<主域名>`（见 6.3） |
| 6379 | Redis | ❌ | ❌ | 被防火墙挡住，保持 |
| 3080 | 测试容器 | ❌ | ❌ | 被防火墙挡住，保持 |
| 5000 | 私有镜像仓库 | ❌ | ❌ | 被防火墙挡住，保持 |

> 结论：IPv6 暴露面比预期小，因为防火墙白名单挡住了其余端口。
> 收敛后公网 IPv6 上只剩 **22 / 80 / 443 / 2511** 四个端口。

> ⚠️ **测端口可达性必须从外部主机做**。在宿主机本机测会走 `lo` 接口，
> 被 `-i lo -j ACCEPT` 直接放行，**测出"OPEN"是假象**。
> 本机 `bash -c "</dev/tcp/<自己的IPv6>/6379"` 会显示 OPEN，
> 但外部主机实测是 closed —— 这就是差别。

### 6.3 收敛业务 API 端口（8066）

**这是本次唯一执行的收敛动作**，分四步：

#### 第 1 步：改 compose 的端口映射，收回宿主机端口

```yaml
    ports:
      # 只监听 IPv4 回环, 公网访问统一走 Nginx Proxy Manager 反代。
      # NPM 与本服务同在 1panel-network, 反代目标写容器名 memoremind-fastapi:8066 即可。
      # 注意: 写 "8066:8066" 会在 IPv6 未禁用的主机上自动同时绑定 IPv4+IPv6,
      # 导致公网 IPv6 可直达本服务; 写死 127.0.0.1 可避免。
      - "127.0.0.1:8066:8066"
```

> **服务器是仓库的只读副本**：下次部署脚本会 `git reset --hard`，
> 所以这处改动**必须改在仓库里并推送**，不能只改服务器本地文件。

#### 第 2 步：在 NPM 建一个反代站点指向容器

NPM 与业务服务同在 `1panel-network`，代理目标直接写**容器名**，
不依赖宿主 IP，也不受端口映射收敛影响：

```bash
python3 - <<'PY'
import sqlite3, json, time
db = "/opt/1panel/apps/<应用名>/<应用名>/data/data/database.sqlite"
con = sqlite3.connect(db)
cur = con.cursor()
now = time.strftime("%Y-%m-%d %H:%M:%S")
API_DOMAIN = "api.<主域名>"

# 必须精确匹配, 不要用 like '%api%' —— 会误命中 new-api.* 这类子串
exact = cur.execute("select id from proxy_host where domain_names = ?",
                     (json.dumps([API_DOMAIN]),)).fetchone()
if exact:
    cur.execute("update proxy_host set forward_host='<容器名>', forward_port=8066,"
                " forward_scheme='http', certificate_id=<有效证书id>, ssl_forced=1,"
                " enabled=1, modified_on=? where id=?", (now, exact[0]))
    print("已更新站点 id=%s" % exact[0])
else:
    cur.execute(
        "insert into proxy_host (created_on, modified_on, owner_user_id, is_deleted,"
        " domain_names, forward_host, forward_port, access_list_id, certificate_id,"
        " ssl_forced, caching_enabled, block_exploits, advanced_config, meta,"
        " allow_websocket_upgrade, http2_support, forward_scheme, enabled, locations,"
        " hsts_enabled, hsts_subdomains, trust_forwarded_proto)"
        " values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
        (now, now, 1, 0, json.dumps([API_DOMAIN]), "<容器名>", 8066, 0, <有效证书id>,
         1, 0, 1, "", json.dumps({"nginx_online": True, "nginx_err": None}),
         1, 1, "http", 1, "[]", 1, 1, 1))
    print("已创建站点 id=%s" % cur.lastrowid)
con.commit()
con.close()
PY

docker restart <容器名>
sleep 20
curl -sS -o /dev/null -w '%{http_code}\n' -H 'Host: api.<主域名>' http://127.0.0.1/
```

> **匹配必须精确**：`domain_names like '%api.<主域名>%'` 会同时命中
> `new-api.<主域名>`，导致「以为站点已存在」而实际没创建。

#### 第 3 步：从 IPv6 防火墙白名单移除 8066

1Panel 的防火墙规则在 `agent.db` 的 `firewall_rules` 表里按 `family` 分开存储，
删除 IPv6 那条即可（IPv4 侧本来就没有 8066 规则）。

```bash
# 先备份
cp /opt/1panel/db/agent.db /opt/1panel/db/agent.db.bak.$(date +%F-%H%M%S)

python3 - <<'PY'
import sqlite3
con = sqlite3.connect("/opt/1panel/db/agent.db")
cur = con.cursor()
print("=== 删除前 ipv6 放行规则 ===")
for r in cur.execute("select uuid, family, protocol, destination_port, action, description "
                      "from firewall_rules where family='ipv6' order by destination_port"):
    print("  ", r)
for uuid, port in cur.execute(
        "select uuid, destination_port from firewall_rules "
        "where family='ipv6' and destination_port='8066'").fetchall():
    cur.execute("delete from firewall_rules where uuid=?", (uuid,))
    print("已删除 ipv6 放行:", uuid, port)
con.commit()
con.close()
PY

systemctl restart 1panel-agent
sleep 4
ip6tables -S ONEPANEL_INPUT | grep dport
```

> ⚠️ **实测坑点**：仅删除 DB 里的规则并重启 `1panel-agent`，
> `ip6tables` 里可能**残留旧规则**（agent 只追加不清除）。
> 必须再手工删一次并确认：
>
> ```bash
> ip6tables -D ONEPANEL_INPUT -p tcp -m tcp --dport 8066 -j ACCEPT
> ip6tables -S ONEPANEL_INPUT | grep dport      # 确认 8066 已消失
> ```
>
> 删除后确认 `/etc/sysconfig/ip6tables` 里也不含 8066
> （`ip6tables-save | grep 8066`），否则重启后又会回来。

#### 第 4 步：客户端改用域名

客户端的 base URL 是**用户可配**的（登录页 / 设置页有输入框），
默认值是 `http://<服务器IP>:8066`。收回 8066 后必须改成：

```
https://api.<主域名>
```

涉及端：Flutter 版（`app-cross-platform`）、Android 原生版（`app-android-native`）。

> **改 `APP_SECRET_KEY` 会使各端已登录令牌全部失效，需要重新登录。**
> 换密钥是修掉 compose 硬编码弱密钥的必要代价（见第八章）。

### 6.4 关于 1Panel 面板端口（2511）

1Panel 面板监听 `*:2511`（所有地址，含 IPv6）。
按当前决策**保留公网可达**，但必须保证内网访问正常：

```bash
curl -sS -m 5 -o /dev/null -w 'lan:%{http_code}\n' http://<宿主机局域网IP>:2511/
```

IPv4 侧的 `ONEPANEL_INPUT` 放行了 2511 → 局域网可访问 ✓。

若后续要收敛，删掉 `firewall_rules` 里 `family='ipv6'` 且
`destination_port='2511'` 的那条即可，**IPv4 那条保留**，
这样内网照常访问，公网 IPv6 不再可达面板。

### 6.5 长期收敛建议

1. **IPv6 是这台机唯一的公网入口**（无公网 IPv4），
   IPv4 侧的 `0.0.0.0` 绑定**不代表安全**，IPv6 侧同样可达。
   盘点端口时必须同时看 `0.0.0.0` 和 `::`。
2. 定期用外网视角扫描自己的 IPv6，别只看 `ss` 输出：

   ```bash
   # 在外部机器上执行
   for p in 22 80 443 2511 6379 8066 3080; do
     timeout 2 bash -c "</dev/tcp/<宿主机公网IPv6>/$p" 2>/dev/null \
       && echo "$p OPEN" || echo "$p closed"
   done
   ```

3. 容器端口映射优先写 `127.0.0.1:端口:端口`，
   只有确实需要公网直连的服务才写 `端口:端口`。
4. 宿主机进程（如面板）监听 `*:端口` 的，同样需要防火墙白名单放行才能对外，
   两处要一起看。

---

## 七、部署链路改造（服务器无 gitee 凭据）

### 7.1 问题

服务器是仓库的「只读副本」，但**服务器上从未配置过 gitee 凭据**：

```bash
# 服务器上执行
cd <repo_dir> && git fetch origin
# 致命错误：could not read Username for 'https://gitee.com'
```

服务器上没有 `.git-credentials`、没有 `.gitconfig`、SSH key 只有 1Panel 自己的。
这意味着 **部署脚本里的 `git fetch origin && git reset --hard origin/main`
一直是失败的**——服务器实际跑的是旧代码，只是碰巧和线上行为一致而没暴露。

### 7.2 改造：改由本机推送

本机同时具备 gitee 凭据**和**服务器的 SSH 私钥，
所以让**本机推代码**，服务器只做本地 reset 对齐：

```powershell
# 本机
git push server main        # server remote = ssh://root@<服务器IP>/<仓库路径>
```

```bash
# 服务器
cd <repo_dir> && git fetch . main && git reset --hard FETCH_HEAD
```

`git fetch . main` 从本仓库取 `main` 到 `FETCH_HEAD`，**完全不需要联网**。
服务器仓库需设置 `receive.denyCurrentBranch = updateOtherwise` 之外的
`updateInstead`，否则推送到当前分支会被拒（当前已是 `updateInstead` ✓）。

### 7.3 部署脚本改造要点

- 步骤 0：本机 `git push server main`，用 `GIT_SSH_COMMAND` 指定与 SSH 部署同一把私钥
  （**用环境变量而不是 `git config`**，避免污染仓库配置）
- 步骤 1：服务器 `git fetch . main && git reset --hard FETCH_HEAD`
- 步骤 4：健康检查**经 SSH 在服务器本地发起**

> 健康检查必须改到服务器侧：服务端口只监听 `127.0.0.1`，
> 部署机（本机）无法直连回环端口。

---

## 八、其他值得顺手处理的问题

### 8.1 compose 里的硬编码弱密钥（已修）

部分应用的 `docker-compose.yml` 直接内联了形如
`APP_SECRET_KEY=<默认占位值>` 的弱密钥，而 `.env` 里并未覆盖它 ——
**实测服务器上的 `.env` 确实没有该键**，也就是说服务一直在用这个公开的弱密钥签 JWT。

正确做法是让 compose 从环境变量读，密钥只存于服务器 `.env`（不入库）：

```yaml
      - APP_SECRET_KEY=${APP_SECRET_KEY}
```

服务器侧生成并写入（`.env` 已被 `.gitignore` 忽略）：

```bash
python3 - <<'PY'
import re, secrets, pathlib, shutil, time
p = pathlib.Path("<仓库路径>/backend-python/docker/.env")
shutil.copy2(p, str(p) + ".bak." + time.strftime("%Y%m%d-%H%M%S"))
key = secrets.token_urlsafe(48)
txt = p.read_text()
if re.search(r"^APP_SECRET_KEY=", txt, flags=re.M):
    txt = re.sub(r"^APP_SECRET_KEY=.*$", "APP_SECRET_KEY=" + key, txt, flags=re.M)
else:
    txt = txt.rstrip("\n") + "\nAPP_SECRET_KEY=" + key + "\n"
p.write_text(txt)
print("APP_SECRET_KEY 已更新 (长度 %d)" % len(key))
PY
```

> ⚠️ **改 `APP_SECRET_KEY` 会使各端已登录令牌全部失效，需要重新登录。**
> 这是必须付出的代价：公开的弱密钥等同于没有密钥。

### 8.2 部署脚本的健康检查地址

端口收回回环后，部署脚本不能再从部署机直连 `http://<服务器IP>:8066/health`，
必须经 SSH 在服务器侧发起（见 7.3）。

### 8.3 反向代理站点引用了已删除的证书

实测存在 `proxy_host` 指向 `is_deleted=1` 的证书记录。
这类悬空引用会让该站点的 HTTPS 静默失效（浏览器报证书错误）。
清理旧证书时一并修正，改指向有效证书（见 4.3 步骤 4）。

### 8.4 域名过期

若某些域名解析到 `expired.*` 之类的占位记录，说明该域名已在注册商处过期，
与服务器侧无关，续费或退役后重设解析。

---

## 九、预防措施

- 改 1Panel 应用参数前，先记录 `docker port <容器名>` 的基线输出，改完立刻比对。
- 1Panel 的「监听 IP」参数一旦误填回环地址，**表现与防火墙封禁几乎一致**
  （都是访问不通），但根因完全不同。排查顺序永远是：
  `能否 SSH` → `ss -lntp` 有没有对外监听 → 才是防火墙规则。
- 改完服务器配置，务必用 `stat` / `docker inspect` 确认**改动真的落地**，
  而不只是「命令发出去了」。
- 对外暴露的管理类界面（1Panel 面板、NPM 81）统一收回 `127.0.0.1`，
  走内网或隧道访问。
- IPv6 入站过滤正常时，任何「开放端口」的动作仍要按「公网已开放」评估。
- 容器日志默认不轮转，长跑容器必须配置 `log-opts.max-size`。
- 任何第三方工具打印出的凭据，一律视为已泄露：清日志 + 轮换密钥 + 最小权限。
- 部署脚本要**在服务器上实测跑通**，不能假设服务器具备它需要的凭据。
- 密钥、密码、Token 一律走环境变量 / `.env`，compose 里只留变量引用。

---

## 十、本次执行结果汇总

### 10.1 已完成（服务器侧，附实测证据）

| # | 事项 | 结果 |
| --- | --- | --- |
| 1 | NPM 端口绑定修复 | `0.0.0.0:80` + `[::]:80` + `0.0.0.0:443` + `[::]:443`，81 保持 `127.0.0.1:81` |
| 2 | 反代恢复 | 外网 `halo` 302 / `nav` 200 / `ai` 200，TLS 校验通过 |
| 3 | 旧域名站点清理 | NPM 删除 `zz.<旧域名>`、`browserless.<旧域名>` 两个站点；删除旧域名 wildcard 证书；残留计数 0 |
| 4 | 悬空证书引用修正 | `alist.<第三方域名>` 站点证书从已删除的证书改指现行 wildcard 证书 |
| 5 | 新建 API 反代 | `api.<主域名>` → `memoremind-fastapi:8066`（同容器网络，走容器名）；容器内实测返回 `{"status":"ok","service":"memoremind"}` |
| 6 | 8066 收敛 | 容器端口映射改为 `127.0.0.1:8066:8066`；IPv6 白名单移除 8066；持久化文件 `ip6tables-save` 含 8066 计数 = 0；**外网实测 8066 已关闭** |
| 7 | 2511 保持 | 公网可达（按决策保留）；**内网 `http://<局域网IP>:2511/` 返回 200** ✓ |
| 8 | 弱密钥修复 | compose 改为 `APP_SECRET_KEY=${APP_SECRET_KEY}`，服务器 `.env` 生成 64 位随机强密钥（不入库） |
| 9 | 部署链路改造 | 改为本机 `git push server main` + 服务器 `git fetch . main && git reset --hard FETCH_HEAD`；服务器不再需要 gitee 凭据 |
| 10 | 隧道停用 | `cloudflared-tunnel` 已 stop 且 `restart=no` |
| 11 | DDNS 日志止血 | 200 MB 明文日志 → 4 KB；`DDNS_LOG_LEVEL=WARNING` 生效；`docker logs ddns \| grep -c AccessKeyId` = **0** |
| 12 | Docker 日志轮转 | `daemon.json` 加 `log-opts: max-size=10m / max-file=3` 并重启 Docker（43 个容器全部自动恢复）；顺带清掉 new-api 243 MB / casdoor 60 MB / sun-panel 23 MB / linkding 23 MB 日志 |
| 13 | DDNS IPv6 取值 | `index6` 去掉不被识别的前缀规则，保留 `public`（见 5.5 已知风险） |

### 10.2 遗留与已知风险

| # | 事项 | 说明 |
| --- | --- | --- |
| 1 | 现有容器未继承新日志轮转 | `docker update --log-opt` 在 Docker 26 **不存在**（`unknown flag`）；`daemon.json` 只对**新建**容器生效。现有容器需重建才继承，或定期 truncate |
| 2 | DDNS `public` 模式依赖外部回显接口 | 外部接口超时会 fallback 到 cache；IP 恰好变化 + 外部接口不可达时会漏更新。见 5.5 |
| 3 | 旧域名在阿里云仍在账户内 | 解析记录已为 0 条，但域名条目需手动删除 |
| 4 | Cloudflare 控制台的旧域名入口未删 | 隧道已停用，但控制台里的 Public Hostname 规则仍在 |
| 5 | 阿里云 AccessKey 未轮换 | 日志已不再泄露，但旧 AK 仍存在于历史日志与配置中 |
| 6 | 各端需重新登录 | 换了 `APP_SECRET_KEY`，旧 JWT 失效 |
| 7 | 客户端 base URL 需改为域名 | 默认 `http://<服务器IP>:8066` 已不可达，须改成 `https://api.<主域名>` |

### 10.3 仍需人工在控制台完成

| # | 事项 | 位置 | 说明 |
| --- | --- | --- | --- |
| 1 | 删除 Cloudflare Tunnel 的旧域名 Public Hostname | Cloudflare Zero Trust → Networks → Tunnels → 选隧道 → Public Hostname | 隧道已停用且容器 `restart=no`，但控制台里的规则仍在，会指向已停用的隧道 |
| 2 | 删除已过期的旧域名 | 阿里云域名列表 | 解析记录已为空，删域名即彻底退役 |
| 3 | 轮换阿里云 AccessKey | 阿里云 RAM | 新建最小权限 Key → 更新 `/docker-data/ddns/config.json` 的 `id`/`token` → 删除旧 Key → `docker compose up -d` |
| 4 | 客户端 base URL 改域名 | App 登录页 / 设置页 | `http://<服务器IP>:8066` → `https://api.<主域名>` |
| 5 | 重新登录各端 | App | 换了 `APP_SECRET_KEY`，旧令牌失效 |
