# 1Panel 反向代理全部域名失联排障手册

> 场景：1Panel 宿主机上跑 Nginx Proxy Manager（下称 NPM）作为反向代理入口，
> 配了一批自建域名经公网 IPv6 对外提供服务。某次"操作了一下防火墙"之后，
> **所有**反向代理域名同时无法访问，局域网直连宿主机 IP 的 80/443 也不通。

---

## 一、先分清故障域：拒绝 vs 超时

这是排障的第一分叉点，**不要一上来就改防火墙**：

| 现象 | 含义 | 方向 |
| --- | --- | --- |
| `Connection refused` / `TCP connect ... failed` | TCP 三次握手收到 RST，**宿主机上没有进程监听该地址:端口** | 查服务监听与端口绑定 |
| 连接**超时**（一直挂住） | 报文被静默丢弃 | 查防火墙 / 安全组 / 路由 |

实测命令：

```bash
# 宿主机本机自测
curl -sS -m 5 -o /dev/null -w 'v4:%{http_code}\n' http://127.0.0.1/
curl -sS -m 5 -o /dev/null -w 'lan:%{http_code}\n' http://<宿主机局域网IP>/

# 看到底谁在监听、绑在哪个地址
ss -lntp | grep -E ':(80|81|443)\b'
```

**若 `ss` 里只有 `127.0.0.1:80`，没有 `0.0.0.0:80` / `[::]:80`，
那么问题 100% 在"端口绑到了回环地址"，与防火墙无关。**
防火墙只决定"包到没到"，而 RST 说明包到了、没人接。

---

## 二、本次故障的真正根因

### 症状

- 局域网直连宿主机 `80/443` → Connection refused
- 公网 IPv6 访问所有反向代理域名 → 全部失败
- 但 SSH（22）正常，IPv6 也正常（IPv6 直连 22 端口可通）

### 根因：NPM 的 80/443 被绑定到了 `127.0.0.1`

1Panel 应用商店安装的应用，其 `docker-compose.yml` 端口段是模板化的：

```yaml
        ports:
            - ${HOST_IP}:${PANEL_APP_PORT_HTTP1}:80
            - ${HOST_IP}:${PANEL_APP_PORT_HTTP}:81
            - ${HOST_IP}:${PANEL_APP_PORT_HTTP2}:443
```

`HOST_IP` 来自同目录的 `.env`。**当在 1Panel 界面把该应用的"监听 IP"参数
误填/误改成 `127.0.0.1` 时**，1Panel 会重写 compose 并重建容器，
容器随即只监听回环地址，对内网和公网 IPv6 一律不可达。

验证三连：

```bash
# 1) .env 里的实际值 + 文件修改时间
cat /opt/1panel/apps/<应用名>/<应用名>/.env
stat /opt/1panel/apps/<应用名>/<应用名>/docker-compose.yml

# 2) 容器实际端口绑定（最直接的铁证）
docker port <容器名>

# 3) 内核视角的监听状态
ss -lntp | grep -E ':(80|81|443)\b'
```

### 为什么防火墙"看起来"是好的

1Panel 自建 iptables 规则链管理放行策略，且明确放行了 80/443：

```
-A INPUT -j ONEPANEL_INPUT
-A ONEPANEL_INPUT -p tcp -m tcp --dport 80  -j ACCEPT
-A ONEPANEL_INPUT -p tcp -m tcp --dport 443 -j ACCEPT
```

规则完好，但**根本没有包能到达这里** —— 因为宿主机上压根没有对外的监听 socket。
这就是"改了防火墙之后访问不了"的错觉来源：真正被改的是端口绑定，不是防火墙。

### 连带影响

- 经 Cloudflare Tunnel 回源到 `http://<宿主机局域网IP>:80` 的入口一并失效
  （隧道配置里的 origin 也指向宿主机 LAN IP，同样只监听回环 → 拒绝）
- DNS 与 DDNS 通常是好的：AAAA 记录指向的仍是宿主机当前公网 IPv6，无需改动

---

## 三、修复步骤

### 步骤 0：备份

```bash
cd /opt/1panel/apps/<应用名>/<应用名>
cp docker-compose.yml docker-compose.yml.bak.$(date +%F-%H%M%S)
cp .env .env.bak.$(date +%F-%H%M%S)
```

### 步骤 1：把 80/443 恢复为对外监听，81 管理端保持内网

> 设计意图：公网只开 80/443；NPM 管理界面继续留在回环地址，
> 仅通过局域网或 Cloudflare Tunnel 访问。

```bash
cd /opt/1panel/apps/<应用名>/<应用名>

python3 - <<'PY'
import pathlib
p = pathlib.Path('docker-compose.yml')
s = p.read_text()
old = """            - ${HOST_IP}:${PANEL_APP_PORT_HTTP1}:80
            - ${HOST_IP}:${PANEL_APP_PORT_HTTP}:81
            - ${HOST_IP}:${PANEL_APP_PORT_HTTP2}:443"""
new = """            - "80:80"
            - "127.0.0.1:81:81"
            - "443:443\""""
assert old in s, "ports 段与预期不符，请人工打开 docker-compose.yml 核对"
p.write_text(s.replace(old, new))
print("compose ports 已更新")
PY
```

### 步骤 2：清掉 `.env` 里残留的 `HOST_IP`

```bash
cd /opt/1panel/apps/<应用名>/<应用名>
sed -i "s/^HOST_IP=.*/HOST_IP=''/" .env
```

**为什么还要改这一步**：`.env` 的 `HOST_IP` 此刻已不参与 compose 插值，
但 1Panel 在**升级/重建应用**时会用模板重写 `docker-compose.yml`。
把 `HOST_IP` 清空，才能保证将来重写后不会又锁回 `127.0.0.1`。
副作用：将来 compose 若被重写回模板，81 端口也会对外暴露 —— 到时在
步骤 1 的写法重新落一次即可，或改用下面的兜底做法。

> 兜底做法：把 compose 的 ports 段写成 `80:80` / `127.0.0.1:81:81` / `443:443`
> 硬编码（就是步骤 1 做的），并接受 1Panel 升级时可能覆盖它。

### 步骤 3：重建容器

```bash
cd /opt/1panel/apps/<应用名>/<应用名>
docker compose up -d
```

端口映射变化会触发容器重建，`docker compose up -d` 足够，无需 `--build`
（镜像未变）。若状态异常再补 `--force-recreate`。

### 步骤 4：验证

```bash
# 期望：0.0.0.0:80 + [::]:80 / [::]:443，81 仍是 127.0.0.1
docker port <容器名>
ss -lntp | grep -E ':(80|81|443)\b'

# 本机回环：NPM 未配置默认站点时返回 404 属正常（说明端口已通）
curl -sS -o /dev/null -w 'loopback:%{http_code}\n' http://127.0.0.1/

# 带 Host 头测真实域名（把 <域名> 换成实际反向代理域名）
curl -sS -o /dev/null -w 'domain:%{http_code}\n' -H 'Host: <域名>' http://127.0.0.1/

# 公网 IPv6 自测
V6=$(ip -6 addr show scope global | awk '/inet6/{print $2}' | cut -d/ -f1 | head -1)
curl -sS -o /dev/null -w 'v6:%{http_code}\n' "http://[$V6]/"
```

判定标准：`docker port` 必须出现 `0.0.0.0:80` 和 `[::]:80`（同理 443）。
**只看 `127.0.0.1:80` 就是没改成功。**

> 说明：Docker 发布端口时，只要宿主机 IPv6 未被禁用，
> 纯 `端口:端口` 写法会同时监听 IPv4 与 IPv6（`0.0.0.0:X` + `[::]:X`）。
> 显式再写 `[::]:X` 反而会与前一条冲突，报 *port is already allocated*。

### 步骤 5：确认防火墙没拦

```bash
iptables -S ONEPANEL_INPUT | grep -E 'dport (80|443)'
```

应能看到 `--dport 80 -j ACCEPT` 与 `--dport 443 -j ACCEPT`。

---

## 四、附带发现：IPv6 侧可能完全没有防火墙

部分国产/定制内核（如 Anolis 系）**没有编译 IPv6 netfilter 支持**，
此时 nft 后端的 `ip6tables` 会直接报错：

```
ip6tables: Incompatible with this kernel.
```

而 legacy 后端可用：

```bash
ip6tables-legacy -S    # 能正常输出，策略为 ACCEPT（等于没有过滤）
```

后果：IPv6 入站流量**零过滤**。1Panel 界面里配的 IPv6 放行规则
（TCP 22/80/443/8066 等）因为从未落到内核而形同虚设；
宿主机上任何 `0.0.0.0`/`::` 监听的端口都会直接对全网 IPv6 暴露。

### 处置：切到 legacy 后端

先确认 1Panel 已配好 IPv6 放行规则（数据库 `agent.db` 的 `firewall_rules` 表，
`family='ipv6'` 的行，`action='accept'`）。已配置才可直接切换。

```bash
# 1) 先手工建链并放行 SSH，避免重启 agent 时出现空窗导致 IPv6 断连
ip6tables-legacy -N ONEPANEL_INPUT 2>/dev/null
ip6tables-legacy -F ONEPANEL_INPUT
ip6tables-legacy -A ONEPANEL_INPUT -i lo -j ACCEPT
ip6tables-legacy -A ONEPANEL_INPUT -m conntrack --ctstate RELATED,ESTABLISHED -j ACCEPT
ip6tables-legacy -A ONEPANEL_INPUT -p icmp -j ACCEPT
ip6tables-legacy -A ONEPANEL_INPUT -p tcp -m tcp --dport 22 -j ACCEPT
ip6tables-legacy -A ONEPANEL_INPUT -p tcp -m tcp --dport 80 -j ACCEPT
ip6tables-legacy -A ONEPANEL_INPUT -p tcp -m tcp --dport 443 -j ACCEPT
ip6tables-legacy -A ONEPANEL_INPUT -p tcp -m tcp --dport 8066 -j ACCEPT
ip6tables-legacy -A ONEPANEL_INPUT -j RETURN
ip6tables-legacy -C INPUT -j ONEPANEL_INPUT 2>/dev/null \
  || ip6tables-legacy -I INPUT 1 -j ONEPANEL_INPUT
ip6tables-legacy -P INPUT DROP

# 2) 切默认后端（/usr/sbin/ip6tables 是直连软链，不走 alternatives）
ln -sfn /usr/sbin/ip6tables-legacy        /usr/sbin/ip6tables
ln -sfn /usr/sbin/ip6tables-legacy-restore /usr/sbin/ip6tables-restore
ln -sfn /usr/sbin/ip6tables-legacy-save    /usr/sbin/ip6tables-save

# 3) 验证后端已切换
ip6tables --version        # 期望输出含 (legacy)
ip6tables -S | head        # 期望能看到 ONEPANEL_INPUT 与 --dport 22/80/443

# 4) 让 1Panel 接管：重启 agent 后它会按自身规则集重建链路
systemctl restart 1panel-agent
sleep 3
ip6tables -S | grep -E 'ONEPANEL_INPUT|dport (22|80|443)' | head -20
```

**注意事项**

- 保持当前 SSH 会话不要关闭，另开一条连接做兜底。若 IPv6 SSH 断掉，
  用局域网 IPv4 登录后执行 `ip6tables -P INPUT ACCEPT` 即可临时恢复。
- IPv4 侧仍是 nft 后端，不受本次切换影响。
- 规则持久化文件为 `/etc/sysconfig/iptables` 与 `/etc/sysconfig/ip6tables`，
  分别由 `iptables-save` / `ip6tables-save` 生成。

---

## 五、其他值得顺手处理的问题

1. **DDNS 组件把云厂商凭据写进了容器日志**
   某些 DDNS 镜像在 INFO 级别下会把 AccessKeyId 与请求签名整条打进
   `docker logs`，任何有 docker 权限的人都能翻到。建议：降低该容器日志级别、
   轮换对应 AccessKey、并为该 AK 只授予必要的 DNS 修改权限。

2. **域名过期**
   若某些域名解析到 `expired.hichina.com` 之类的占位记录，说明该域名
   已在注册商处过期，与服务器侧无关，需续费后重新解析。

3. **对外监听的容器端口要逐个过一遍**
   `docker ps` 中 `0.0.0.0:端口` 或 `:::端口` 的映射，在公网 IPv6 下
   都是直接可达的。逐个确认是否有强鉴权，没有就补上或收回回环地址。

---

## 六、预防措施

- 改 1Panel 应用参数前，先记录 `docker port <容器名>` 的基线输出，改完立刻比对。
- 1Panel 的"监听 IP"参数一旦误填为回环地址，**表现与防火墙封禁几乎一致**
  （都是访问不通），但根因完全不同。排查顺序永远是：
  `能否 SSH` → `ss -lntp` 有没有对外监听 → 才是防火墙规则。
- 对外暴露的管理类界面（NPM 81、1Panel 面板等）统一收回 `127.0.0.1`，
  走内网或隧道访问。
- IPv6 入站没有过滤时，任何"开放端口"的动作都要按"公网已开放"来评估。
