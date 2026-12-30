# NearTalk 服务器部署与回滚手册

本文档记录上海后端（Spring Boot + Nginx + 静态 Web 前端）与芯创云模型服务（FastAPI + CTranslate2 + M2M100 418M INT8）的实际部署架构、运行检查与快速回滚方法。

## 1. 部署拓扑

```text
Android App / 访客浏览器（无 Web Bluetooth 可用）
        │  HTTPS / WSS（Let's Encrypt IP 证书，47.116.21.242:443）
        ▼
上海服务器 Nginx (/etc/nginx/snippets/neartalk.conf)
  ├── /neartalk/            → 静态 Vue 3 + TS + Vite 访客页（/var/www/neartalk/）
  ├── /neartalk/api/v1/relay → WebSocket 升级反代至 127.0.0.1:18080/v1/relay
  └── /neartalk/api/*       → HTTP 反代至 127.0.0.1:18080/*
        │
上海服务器 Spring Boot (neartalk-relay.service, 127.0.0.1:18080, -Xmx320m)
        │  HTTP + X-Internal-Token → 127.0.0.1:18100
        │  （底层走芯创云→上海受限 SSH 加密反向隧道 neartalk-tunnel.service）
        ▼
芯创云 FastAPI + CTranslate2 (neartalk-translator.service, 127.0.0.1:18100)
  └── M2M100 418M INT8（单常驻进程，2 计算线程，有界队列 max=16）
```

## 2. 安全与隐私隔离

- 芯创云模型服务仅监听 `127.0.0.1:18100`，不暴露任何公网端口。
- 隧道使用独立 ed25519 密钥（`/etc/neartalk/tunnel_ed25519`），在上海侧 `authorized_keys` 中限制为 `restrict,port-forwarding,permitlisten="127.0.0.1:18100",no-pty,no-agent-forwarding,no-X11-forwarding,command="/bin/false"`。
- 内部鉴权 Token 仅存放于两台服务器的 `/etc/neartalk/relay.env` 与 `/etc/neartalk/translator.env`（`chmod 600`），不写入代码仓库。
- Nginx 对 `/neartalk/api/` 关闭访问日志；Spring Boot 与 FastAPI 仅记录语对、字节数和耗时，不打印原文、译文、邀请码或票据。

## 3. 日常运维与检查命令

### 上海机
```sh
systemctl status neartalk-relay.service
curl -sS https://47.116.21.242/neartalk/api/v1/capabilities
curl -sI https://47.116.21.242/neartalk/
```

### 芯创云
```sh
systemctl status neartalk-translator.service neartalk-tunnel.service
curl -sS http://127.0.0.1:18100/health
```

## 4. 快速降级与回滚

1. **仅关闭联网入口（保留离线演示）**：
   - Android 端「设置 → 启用联网邀请」直接关闭即可切换为纯离线蓝牙/同机模式。
   - 或在上海 `/etc/neartalk/relay.env` 设置 `NEARTALK_RELAY_ENABLED=false` 后执行 `systemctl restart neartalk-relay.service`。
2. **仅关闭在线翻译（保留联网聊天）**：
   - 停用芯创云 `systemctl stop neartalk-translator.service` 或设 `NEARTALK_TRANSLATION_ENABLED=false`；联网房间与密文中转不受影响，两端自动回退本机翻译。
3. **完全回滚 Nginx**：
   ```sh
   cp /etc/nginx/sites-available/mc-phone.bak.pre-neartalk /etc/nginx/sites-available/mc-phone
   nginx -t && systemctl reload nginx
   systemctl disable --now neartalk-relay.service
   ```
4. **Android 离线完整版构建命令（面向无 GMS 鸿蒙 4 真机）**：
   ```sh
   export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
   ./android/gradlew -p android \
     "-PntVoiceAssets=$HOME/NearTalkBuild/voice-assets-0.4.2" \
     "-PntOpusAssets=$HOME/NearTalkBuild/opus-assets-0.4.2" \
     :app:assembleDebug :app:testDebugUnitTest
   ```
