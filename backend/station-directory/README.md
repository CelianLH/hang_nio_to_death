# 换电站目录和实况

站点名称在手机本地搜索。目录任务每次只查一个关键词，约六分钟执行一次，复用后端已有的站点搜索和入库逻辑。词表只用于发现站点，无法保证覆盖所有新站。

iOS 在进入换电站页时请求大致位置，由系统识别省份。发给自建后端的偏好只有两位省级代码，关闭开关或拒绝授权会发送 00。有效期为 24 小时。定位或联网暂时失败时，后端沿用上次有效偏好，过期后继续全国轮询。可在「换电站 → 搜索站点」的空白搜索页重新定位。

省份变化后，下一次成功轮询优先查询新省份。后续在本省更新之间穿插全国查询，各省轮流取一个城市。暂停服务、库存不全或查不到排队数时，客户端分别标明原因和未知项。实况预览最多缓存 45 秒，打开详情直接取新数据。

## 可选的单用户部署

示例适用于独立的单用户后端和专属 HTTPS 网关。同一网关内只有一份优先省份和实况缓存，多部手机以最后一次成功设置为准。不要把这份配置直接用于共享租户。未安装网关扩展时，原有本地搜索和站点详情仍可使用，省份同步会提示未确认。

1. 后端启用普通 API Key，监听本机回环地址，确保已配置蔚来站点搜索。把 `catalog.py` 和 `regions.txt` 放到 `/opt/niops/directory/`。服务默认端口为 8080，可在目录服务中设置 `STATION_API_PORT`。
2. 用 systemd 的加密凭据机制将普通 API Key 保存为 `/opt/niops/secure/query.cred`，凭据名为 `query`。不要使用车控密钥。示例服务名为 `niops.service` 和 `niops-edge.service`，按实际环境调整。
3. 网关需要 Nginx 的 `http_auth_request` 和 `http_dav` 模块。网关服务应有 `RuntimeDirectory=niops-edge`，主进程以 root 启动，工作进程使用 www-data。将 `region-runtime.conf` 放入该服务的 systemd drop-in 目录，初始化只允许写入固定文件的运行目录。其他工作用户需同步修改属主。运行目录重建后偏好会清空。
4. 在 Nginx 的 `http` 块定义下列内容，并在原 HTTPS `server` 块内引入 `routes.conf`。如果已有同名上游或限流区，复用原定义。确保常规 API 路由不会用 `^~` 抢先匹配实况路径。

```nginx
upstream niops_backend { server 127.0.0.1:8080; }
limit_req_zone $binary_remote_addr zone=general:2m rate=35r/s;
include /opt/niops/directory/http.conf;
```

5. 安装目录下的两个 Nginx 配置和两个目录服务单元，执行 `systemctl daemon-reload`。检查 Nginx 配置，首次启用时重启网关以执行目录初始化，再启用 `niops-directory.timer`。检查 `niops-directory.service` 日志确认查询成功。

预览和偏好写入都会先调用只读站点接口鉴权。相同站点连续两次请求 `/api/v1/stations/{id}/live?preview=1` 应看到响应头 `X-Station-Cache` 命中；不带参数的详情请求绕过缓存。偏好接口仅接受 PUT，请求体为两字节文本。目录任务忽略未识别的代码。
