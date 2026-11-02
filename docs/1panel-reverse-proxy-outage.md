# 1Panel 反向代理失联排障 + 域名退役 + IPv6 收敛方案

> 适用场景：1Panel 宿主机上跑 Nginx Proxy Manager（下称 NPM）作为反向代理入口，
> 配了一批自建域名经公网 IPv6 对外提供服务。
>
> 文档版本：v2（2026-11-02 修订）
> v2 变更：新增旧域名退役清理清单、DDNS 凭据泄露修复、IPv6 端口收敛方案；
> **修正 v1 中「必须切换 ip6tables 后端」的错误结论**（见第六章 6.1）。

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

排障时发现过：文档已给出完整命令，但服务器上
`.env` 的 `HOST_IP`、compose 的 mtime、容器创建时间**全部停留在旧值**，
即命令从未在服务器上执行过。改完务必用下面两条确认落地：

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

### 连带影响

- 经 Cloudflare Tunnel 回源到 `http://<宿主机局域网IP>:80` 的入口一并失效
- DNS 与 DDNS 通常是好的：AAAA 记录仍指向宿主机当前公网 IPv6，无需改动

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

### 步骤 4：验证

```bash
# 期望：0.0.0.0:80 + [::]:80 / [::]:443，81 仍是 127.0.0.1:81
docker port <容器名>
ss -lntp | grep -E ':(80|81|443)\b'

# 本机回环：NPM 未配置默认站点时返回 404 属正常（说明端口已通）
curl -sS -o /dev/null -w 'loopback:%{http_code}\n' http://127.0.0.1/

# 带 Host 头测真实域名
curl -sS -o /dev/null -w 'domain:%{http_code}\n' -H 'Host: <反向代理域名>' http://127.0.0.1/

# 公网 IPv6 自测
V6=$(ip -6 addr show scope global | awk '/inet6/{print $2}' | cut -d/ -f1 | head -1)
curl -sS -o /dev/null -w 'v6:%{http_code}\n' "http://[$V6]/"
```

**判定标准：`docker port` 必须出现 `0.0.0.0:80` 和 `[::]:80`（443 同理）。
只看到 `127.0.0.1:80` 就是没改成功。**
`http://127.0.0.1/` 返回 **404 是正常的**（NPM 没配默认站点），
带 Host 头那条应返回 200/302。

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

### 4.1 清理前先摸清依赖

```bash
# NPM 里所有代理站点、域名、证书引用关系
python3 - <<'PY'
import sqlite3
db = "/opt/1panel/apps/<应用名>/<应用名>/data/data/database.sqlite"
con = sqlite3.connect("file:%s?mode=ro" % db, uri=True)
print("=== certificates ===")
for r in con.execute("select id, domain_names, is_deleted, provider, expires_on from certificate"):
    print("  ", r)
print("=== proxy_host ===")
for r in con.execute("select id, domain_names, certificate_id, enabled from proxy_host"):
    print("  ", r)
PY
```

### 4.2 清理清单

| # | 位置 | 对象 | 操作 | 备注 |
| --- | --- | --- | --- | --- |
| 1 | NPM `proxy_host` | 旧域名代理站点 | **删除** | 站点与证书是级联的，先删站点 |
| 2 | NPM `certificate` | 旧域名 wildcard 证书 | **删除** | 确认无 `proxy_host` 引用后再删 |
| 3 | NPM `proxy_host` | 引用了 `is_deleted=1` 证书的悬空站点 | **改指向有效证书** | 这类悬空引用会让该站点 HTTPS 静默失效 |
| 4 | Cloudflare Tunnel | 旧域名的 Public Hostname | **删除** | 隧道为 remotely-managed，需在 Zero Trust 控制台改 |
| 5 | 阿里云域名列表 | 已过期的旧域名 | **删除** | 解析记录已为空，删域名即彻底退役 |
| 6 | 阿里云解析 | 旧域名残留 A/AAAA/CNAME | **删除** | 逐条核对，避免指向旧源站 |
| 7 | 阿里云解析 | 指向**其它机器**（非本机）的记录 | **保留** | 例如指向个人电脑/内网设备的记录不是源站残留 |
| 8 | DDNS 配置 `ipv6`/`ipv4` 列表 | 旧域名条目 | **移除** | 让 DDNS 不再维护旧域名 |

### 4.3 清理顺序

1. **先删 NPM 代理站点**（引用证书的地方）
2. **再删 NPM 证书**（确认引用数归零）
3. **再删 Cloudflare Tunnel 的 Public Hostname**（否则隧道还会往旧域名回源）
4. **最后删阿里云域名与残留记录**

### 4.4 验证

```bash
# NPM 里不应再有旧域名
python3 - <<'PY'
import sqlite3
db = "/opt/1panel/apps/<应用名>/<应用名>/data/data/database.sqlite"
con = sqlite3.connect("file:%s?mode=ro" % db, uri=True)
for r in con.execute("select id, domain_names, certificate_id from proxy_host"):
    if "旧域名后缀" in r[1]:
        print("  残留站点:", r)
for r in con.execute("select id, domain_names from certificate"):
    if "旧域名后缀" in r[1]:
        print("  残留证书:", r)
print("check done")
PY

# 隧道 ingress 不应再有旧域名
docker logs <隧道容器> --tail 60 2>&1 | grep -o 'ingress.*version' | tail -1
```

外部再确认一次旧域名已无解析：

```bash
nslookup <旧域名> 2>&1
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
`newfuture/ddns` 的 alidns provider 用 `logger.info` 打印请求 URL 与全部参数，
没有做脱敏。这是项目的信息级日志行为，无法通过配置项关闭单条日志。

> 相关项目：GitHub `NewFuture/DDNS`（镜像 `newfuture/ddns`）。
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

# 清空日志（不删容器，truncate 而非 rm，避免 docker 重建时出错）
CID=$(docker inspect -f '{{.Id}}' ddns)
truncate -s 0 /var/lib/docker/containers/$CID/$CID-json.log
ls -la /var/lib/docker/containers/$CID/$CID-json.log
```

> 直接 `rm` 该文件会导致 docker 状态异常，**必须用 `truncate -s 0`**。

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
      # 关键：抑制 INFO 级请求参数日志（含 AccessKeyId / Signature）
      - DDNS_LOG_LEVEL=WARNING

    volumes:

      - /docker-data/ddns/config.json:/config.json
```

重建后验证：

```bash
cd /docker-data/ddns
docker compose up -d
sleep 10
docker logs ddns --tail 20      # 期望：不再出现 [alidns]: ... AccessKeyId
```

镜像的 entrypoint 会 `printenv > /etc/environment` 并 `cd /ddns && /bin/ddns`，
因此 `DDNS_LOG_LEVEL` 会被 DDNS 主程序读取。

**代价**：WARNING 级别会丢掉「IPv6 未变更 / 已更新」这类 INFO 输出。
可接受的替代方案：保留 INFO 但**通过日志驱动层过滤关键字**（见第 3 层）。

#### 第 3 层：给 Docker 加全局日志轮转，防止再次无限增长

```bash
# 备份
cp /etc/docker/daemon.json /etc/docker/daemon.json.bak.$(date +%F-%H%M%S)

# 在 daemon.json 中合并 log-opts（保持原有 insecure-registries / registry-mirrors）
cat > /etc/docker/daemon.json <<'EOF'
{
	"insecure-registries": [
		"127.0.0.1:5000",
		"<本机局域网IP>:5000",
		"127.0.0.0/8"
	],
	"registry-mirrors": [
		"https://docker.1ms.run",
		"https://registry.cn-hangzhou.aliyuncs.com",
		"http://hub-mirror.c.163.com",
		"https://dockerpull.cn",
		"https://docker.1panel.live"
	],
	"log-driver": "json-file",
	"log-opts": {
		"max-size": "10m",
		"max-file": "3"
	}
}
EOF

systemctl restart docker
```

> `systemctl restart docker` 会重启所有容器（带 `restart: unless-stopped` 的会自动拉起，
> 但 `restart: no` 的会停住，需手动 `docker compose up -d`）。
> 建议在维护窗口执行，执行后用 `docker ps -a` 核对容器状态。

仅对单个容器生效也可以：

```bash
docker update --log-opt max-size=10m --log-opt max-file=3 ddns
```

#### 第 4 层：轮换 AK/SK 并收紧权限（根本措施）

日志已泄露过旧 AK，**清日志不等于旧 AK 安全**。应当在阿里云控制台：

1. **新建**一个仅授权 DNS 解析权限的 AccessKey（只允许修改 `<主域名>` 的解析记录）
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

### 5.4 顺带修正 DDNS 的 IPv6 地址取值方式

若 DDNS 日志出现 `Failed to get 6 address: module 'ddns.util.ip' has no attribute '<前缀>_v6'`，
说明 `index6` 里的前缀规则写法不被该版本识别。当前配置为：

```json
"index6": ["2409.*", "public"]
```

其中 `public` 表示通过外部回显接口获取公网 IPv6（可靠，但多一次外网请求），
前缀匹配项因版本差异失效。**保留 `public` 即可**，
把无法识别的前缀项删掉以消除持续报错：

```json
"index6": ["public"]
```

---

## 六、IPv6 端口收敛方案

### 6.1 修正 v1 结论：IPv6 防火墙其实是正常的

v1 曾建议「把 ip6tables 切到 legacy 后端」。**实测后确认该建议不适用，不要执行。**

实测当前状态：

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
- `ONEPANEL_INPUT` 是**白名单**模式，只放行 22 / 2511 / 80 / 443 / 8066
- 其余 IPv6 入站端口全部被丢弃
- 这些规则由 1Panel 的 `1panel-agent` 在开机时自动加载并持久化到
  `/etc/sysconfig/ip6tables`

**结论：IPv6 侧不存在「零过滤」，v1 的判断有误。**
（`ip6tables` 偶发报 `Incompatible with this kernel` 是模块加载时序问题，
重启后规则会被 1Panel 正确写入，不影响最终效果。）

### 6.2 真实暴露面（从公网 IPv6 侧实测）

从一台外部主机对宿主机公网 IPv6 逐端口探测的结果：

| 端口 | 服务 | 公网 IPv6 可达 | 处置建议 |
| --- | --- | --- | --- |
| 22 | SSH | ✅ | 保留（必需） |
| 80 | NPM 反代 | 修复端口绑定后 ✅ | 预期暴露（业务入口） |
| 443 | NPM 反代 | 修复端口绑定后 ✅ | 预期暴露（业务入口） |
| **2511** | **1Panel 面板** | ✅ | **收敛**（高危，见 6.3） |
| **8066** | **业务 API** | ✅ | **确认需求后决定**（见 6.4） |
| 6379 | Redis | ❌ 已被防火墙挡住 | 保持 |
| 3080 | 测试容器 | ❌ 已被防火墙挡住 | 保持 |
| 5000 | 私有镜像仓库 | ❌ 已被防火墙挡住 | 保持 |

> 结论：IPv6 暴露面**比预期小**，因为防火墙白名单挡住了其余端口。
> 真正需要处理的只有 2511 和 8066 两个。

### 6.3 收敛 1Panel 面板端口（2511）—— 最高优先级

1Panel 面板监听 `*:2511`（所有地址，含 IPv6），且 IPv6 防火墙白名单里
**放行了 2511**，导致管理面板可从公网 IPv6 直接访问。
面板本身有账号密码与安全入口保护，但管理面暴露公网的风险等级很高
（历史上有过多起面板未授权访问类漏洞）。

**处置：从 IPv6 放行列表里移除 2511，保留 IPv4 的 2511 放行。**

1Panel 的防火墙规则在数据库里按 `family` 分开存储（ipv4 / ipv6 各一条），
所以删除 IPv6 那条即可让公网 IPv6 不再可达面板，局域网 IPv4 访问不受影响。

操作路径：1Panel 面板 → 主机 → 防火墙 → 找到 2511 端口的 **IPv6** 那条规则 → 删除。

命令行等价操作（改完重启 agent 生效）：

```bash
# 先备份规则库
cp /opt/1panel/db/agent.db /opt/1panel/db/agent.db.bak.$(date +%F-%H%M%S)

# 查看当前 ipv6 放行规则
python3 - <<'PY'
import sqlite3
con = sqlite3.connect("file:/opt/1panel/db/agent.db?mode=ro", uri=True)
for r in con.execute(
    "select uuid, family, protocol, destination_port, action, description "
    "from firewall_rules where family='ipv6' order by destination_port"
):
    print(" ", r)
PY

# 删除后重启 agent 重新加载
systemctl restart 1panel-agent
sleep 3
ip6tables -S ONEPANEL_INPUT | grep -E 'dport (2511|22|80|443|8066)'
```

> 若面板需要公网访问（少见），改为限制来源地址而非直接删除。

### 6.4 收敛业务 API 端口（8066）

业务 API 根路径返回 `303 → /login`，说明有登录鉴权，不是裸接口。
但公网直连意味着：

- 源站 IPv6 地址完全暴露，攻击者可绕过 Cloudflare 直打源站
- 无反向代理层的限速、TLS 卸载、WAF

**处置建议（按优先级）：**

- **方案 A（推荐）**：改为只走反向代理。收回宿主机 8066 的对外映射，
  由 NPM 代理到 `127.0.0.1:8066`，公网只暴露 80/443。
  这样 IPv6 防火墙里就不必放行 8066，暴露面最小。
- **方案 B**：保留公网直连，但从 IPv6 白名单移除 8066 之外的口子，
  并在应用层加限速与强制 HTTPS。

方案 A 的具体改法（注意：改 `docker-compose.yml` 的 ports 会重建容器）：

```yaml
    ports:
      # 原本："8066:8066"  →  改为只监听回环
      - "127.0.0.1:8066:8066"
```

改完 `docker compose up -d`，再从 IPv6 防火墙移除 8066 放行。

> 兼容性注意：Docker 在 IPv6 未禁用的宿主上，普通 `端口:端口` 写法会自动
> 同时绑定 IPv4+IPv6；改成 `127.0.0.1:端口:端口` 后**只监听 IPv4 回环**，
> IPv6 上该端口即不可达，正好达到收敛目的。
> 注意 `127.0.0.1` 与 `::1` 是不同地址，写死 IPv4 回环不会产生 IPv6 监听。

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

## 七、其他值得顺手处理的问题

1. **业务编排文件里的默认占位密钥**
   部分应用的 `docker-compose.yml` 直接内联了形如
   `APP_SECRET_KEY=<默认占位值>` 的弱密钥，而 `.env` 里可能并未覆盖它。
   请确认 `.env` 中该键存在且为随机强值：

   ```bash
   grep -cE '^APP_SECRET_KEY=' <应用目录>/.env      # 应为 1
   grep -qE '^APP_SECRET_KEY=<那个默认占位值>$' <应用目录>/.env \
     && echo "警告：仍在用 compose 里的默认占位密钥" || echo "OK：已被 .env 覆盖"
   ```

2. **反向代理站点引用了已删除的证书**
   实测存在 `proxy_host` 指向 `is_deleted=1` 的证书记录。
   这类悬空引用会让该站点的 HTTPS 静默失效（浏览器报证书错误）。
   清理旧证书时一并修正，改指向有效证书或改用其他证书。

3. **域名过期**
   若某些域名解析到 `expired.*` 之类的占位记录，说明该域名已在注册商处过期，
   与服务器侧无关，续费或退役后重设解析。

---

## 八、预防措施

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
