# 独立商业化 BFF 对接 New API 契约文档

> 本文档面向**独立部署的多产品商业化 BFF 服务**，严格以当前仓库（`0.6.53`）桌面端与 `packages/coding-agent` 源码为事实源，定义客户端云服务 `/api/v1/*` 协议、SSE 事件流、远程模型下发、New API 网关适配方式与托管应用市场契约。
>
> **已收敛为双仓一体化架构**：本契约已直接落地在 `/Users/apple/Desktop/moulimouli-api` 的隔离 `client_v1_*` 垂直切片中（同进程零跳直连原生账号、支付、订阅、兑换码与 Relay 引擎）；早期独立 BFF 原型 `/Users/apple/Desktop/moulimouli-cloud` 仅作参考归档。双仓全景关系、端口与一键联调顺序见 [`moulimouli-workspace-map.md`](./moulimouli-workspace-map.md)。

## 1. 架构总览与多产品复用

```text
MouliMouli Desktop (client: "desktop") ──┐
其他桌面/Web/CLI/App 产品 (X-Product-Id) ─┤
                                         ▼
                        ┌──────────────────────────────────┐
                        │     独立商业化 BFF (/api/v1/*)    │
                        │  - 统一账号 / OAuth / 2FA / 会话  │
                        │  - 订阅套餐 / 配额窗口 / 兑换码   │
                        │  - 远程模型目录 & 能力市场清单    │
                        │  - SSE 事件流 & 通知/公告         │
                        │  - LLM 流式鉴权反代 (/llm/v1/*)   │
                        └────────────────┬─────────────────┘
                                         │ (替换为用户专属 New API sk-xxx)
                                         ▼
                        ┌──────────────────────────────────┐
                        │            New API               │
                        │  - 上游模型渠道聚合与负载均衡     │
                        │  - 协议转换 (OpenAI/Anthropic/…) │
                        │  - Token 计量 / 限流 / 调用日志   │
                        └──────────────────────────────────┘
```

### 多产品复用建议

- 桌面端在所有认证请求体中默认携带设备与产品标识（见 [`password-auth.ts`](../../apps/desktop/src/main/cloud/auth/password-auth.ts)）：
  ```json
  {
    "device_id": "<installation-uuid>",
    "device_name": "<hostname>",
    "platform": "<darwin|win32|linux>",
    "client_version": "0.6.53",
    "client": "desktop"
  }
  ```
- 其他产品接入同一个 BFF 时，只需约定各自 `client` 值或增加自定义请求头 `X-Product-Id`，即可共用账号、钱包/订阅、支付和 New API 令牌池，并按产品下发差异化的 `/providers/models.json` 与 `/abilities/market`。
- **强烈建议不要把长期的 New API `sk-xxx` Token 直接下发到客户端**：通过 BFF 的 LLM 鉴权反代把短期 JWT 换成用户对应的 New API Token，可实现统一风控、即时吊销、订阅窗口拦截与多产品审计。

---

## 2. 桌面端商业模式启用与联调配置

### 2.1 构建期开关（`.env.development` / `.env.production`）

参考 [`apps/desktop/.env.example`](../../apps/desktop/.env.example) 与 [`docs/desktop/build-modes.md`](../desktop/build-modes.md)：

```dotenv
# 启用商业化云服务模块（构建期常量折叠，打包后不可切换）
ASTRAVIA_CLOUD_ENABLED=true

# BFF API 根地址，必须包含 /api/v1 前缀；生产环境强制 HTTPS，本地回环允许 HTTP
ASTRAVIA_SERVER_URL=http://127.0.0.1:8080/api/v1

# 门户站点地址（用于 OAuth 深链与 /api/v1/auth/token）；省略时自动从 SERVER_URL 推导
# 规则：去掉 api. 前缀，端口 8080 -> 3000
ASTRAVIA_SITE_URL=http://127.0.0.1:3000

# 可选：GitHub / 静态归档形态的能力市场源（与云市场独立共存）
# ASTRAVIA_OPEN_MARKETPLACE_REPOSITORY=your-org/your-marketplace

# 可选：自建自动更新静态源（托管安装包与 latest*.yml）
# ASTRAVIA_UPDATE_URL=https://updates.example.com/desktop/stable
```

### 2.2 运行期覆盖文件（便于同一构建包切换环境）

源码依据：[`apps/desktop/src/main/constants.ts`](../../apps/desktop/src/main/constants.ts)、[`apps/desktop/src/main/server-endpoint.ts`](../../apps/desktop/src/main/server-endpoint.ts)。

在 `~/.astravia/server-endpoint.json`（或 `$ASTRAVIA_HOME/server-endpoint.json`）放置以下文件即可覆盖构建期地址：

```json
{
  "serverUrl": "https://api.example.com/api/v1",
  "siteUrl": "https://www.example.com"
}
```

约束：
- 优先级：`server-endpoint.json` > 环境变量 > 代码默认值。
- 非回环地址必须为 `https:`；仅 `localhost`、`127.0.0.1`、`::1` 允许 `http:`。
- 不允许带 query 或 fragment；末尾斜杠会被自动剥离。

---

## 3. 统一通信协议与错误处理约定

源码依据：[`apps/desktop/src/main/cloud/gateway.ts`](../../apps/desktop/src/main/cloud/gateway.ts)、[`apps/desktop/src/main/cloud/auth-session.ts`](../../apps/desktop/src/main/cloud/auth-session.ts)。

### 3.1 统一 JSON Envelope

所有 JSON 响应必须遵循统一信封格式：

```json
{
  "code": 0,
  "message": "",
  "data": {}
}
```

- 桌面端判定成功条件：`HTTP 2xx && code === 0`。
- 失败时返回非 0 的 `code` 和面向用户的可读 `message`。
- 代理限制：仅允许相对 `/api/v1` 的路径（禁止 `..`、`.`、scheme、`//`、`\`、`#`）；单次请求体和响应体上限 **32 MB**；默认超时 **300s**。

### 3.2 Access Token 与 Refresh Token 语义

- **Access Token 必须是标准三段式 JWT**，payload 中包含秒级时间戳 `exp`：
  - `auth-session.ts` 会在窗口获得焦点（`browser-window-focus`）或系统唤醒（`powerMonitor.resume`）时解析 JWT `exp`，若剩余有效期 **< 10 分钟** 则主动发起单飞刷新。
- **401 刷新与登出规则**（极为关键）：
  - 主进程对任意带鉴权请求收到 HTTP `401` 时，自动调用 `POST /auth/refresh`（进程内 single-flight 去重，超时 30s）。
  - `POST /auth/refresh` **只有在令牌明确无效/过期/被撤销时才返回 HTTP `401`**；推荐携带以下业务码便于排查：
    - `40105`：refresh token 无效（服务端不认识）
    - `40106`：refresh token 已过期
    - `40107`：refresh token 已撤销（轮转重放或管理员踢下线）
  - 网络故障、超时、HTTP `5xx` 或返回 200 但响应体异常都会被客户端视为 `transient` 暂时性故障，**保留用户本地登录态**，不会误踢用户下线。
  - 若使用刚刷新的 access token 重试原请求仍返回 `401`，客户端会广播 `unauthorized` 并登出。

---

## 4. `/api/v1/*` 接口契约清单

按落地优先级分为：**MVP 必做**、**P1 增强**、**可选降级（MVP 可返回空列表）**。

### 4.1 基础信息与认证会话

#### MVP 必做

| 方法与路径 | 鉴权 | 说明与关键请求/响应 `data` |
| --- | --- | --- |
| `GET /info` | 匿名/可选 | 返回 `{ "deploy_mode": "personal" \| "enterprise" }` |
| `POST /auth/status` | 匿名 | 登录卡片打开时调用，请求体 `{}`。响应 `data` 字段（全部 snake_case）：<br>`needs_setup` (bool), `self_registration` (bool), `registration_model_access` (bool), `registration_org_name` (string), `registration_available` (bool), `sms_dev_mode` (bool), `email_provider` (string), `email_dev_mode` (bool) |
| `POST /auth/login` | 匿名 | 请求：`{ username, password, device_id, device_name, platform, client_version, client }`。<br>成功响应：`{ access_token, refresh_token, must_change_password? }`。<br>触发 2FA 时：`{ two_factor_required: true, challenge: "..." }` |
| `POST /auth/register` | 匿名 | 请求：`{ username?, password?, nickname?, email?, phone?, code?, ...devicePayload }`（支持账密注册、手机号+验证码注册、邮箱+验证码注册）。响应同 `/auth/login` |
| `POST /auth/refresh` | 匿名 | 请求：`{ refresh_token }`。<br>成功响应：`{ access_token, refresh_token }`（支持轮转）。<br>失效/过期/撤销返回 HTTP `401` + `code` (`40105`/`40106`/`40107`) |
| `POST /auth/logout` | Bearer | 撤销当前会话/refresh token，返回 `{ code: 0, message: "", data: {} }` |

> **重要**：`/auth/status` 缺字段时客户端默认按关闭处理（例如 `self_registration !== true` 时隐藏注册入口）。

#### P1 增强（按业务需要开启）

| 方法与路径 | 说明与源码依据 |
| --- | --- |
| `POST /auth/login/2fa` | `{ challenge, code, ...devicePayload }` → 同 `/auth/login`（`password-auth.ts`） |
| `POST /auth/email/send` | `{ email, purpose: "register" \| "login" }` → `{ dev_code?, resend_after_seconds? }`；未开通可返回 404 |
| `POST /auth/login/email` | `{ email, code, ...devicePayload }` → 同 `/auth/login` |
| `POST /auth/sms/send` | `{ phone, purpose: "register" \| "reset" \| "login" }` → `{ dev_code?, resend_after_seconds? }`；未开通可返回 404 |
| `POST /auth/login/sms` | `{ phone, code, ...devicePayload }` → 同 `/auth/login` |
| `POST /auth/password/forgot` | `{ account, ...devicePayload }` → `{ dev_code?, channel? }`；无论账号是否存在均返回成功，防账号枚举 |
| `POST /auth/password/reset` | `{ account, code, new_password }` → `{}`（重置后建议撤销全部旧会话） |
| `POST /auth/password/change` | Bearer。`{ old_password, new_password }` → `{}`（含首次强制改密流程） |
| `GET {SITE_URL}/auth/deep-link` + `POST {SITE_URL}/api/v1/auth/token` | OAuth PKCE 授权登录。回调通过 `astravia://oauth/callback`（或开发态 loopback HTTP）带回 `code` & `state`；主进程用 `{ code, code_verifier }` 调 `/api/v1/auth/token` 换取 `{ access_token, refresh_token, must_change_password? }`（见 `oauth-login.ts`） |
| `POST /auth/web-handoff` | Bearer。设置页升级时请求 `{"next":"/subscriptions"}`，返回 `{ url, expires_in }`，用于免登打开 Web 套餐页（`api.ts`） |
| `GET /oauth/providers`、`GET /oauth/:provider/url` | 返回可用第三方 OAuth 提供商列表 `string[]` 与跳转 `{ url }` |

---

### 4.2 用户、订阅、配额、兑换码与用量统计

源码依据：[`apps/desktop/src/renderer/shared/lib/api.ts`](../../apps/desktop/src/renderer/shared/lib/api.ts)、[`apps/desktop/src/main/cloud/auth-session.ts`](../../apps/desktop/src/main/cloud/auth-session.ts)。

#### MVP 必做

1. **`GET /users/me`**（Bearer）与 **`PUT /users/me`**（Bearer，请求 `{ nickname?, email?, avatar? }`）：
   ```json
   {
     "id": 1001,
     "username": "alice",
     "nickname": "Alice",
     "phone": "",
     "email": "alice@example.com",
     "avatar": "https://cdn.example.com/avatar.png",
     "is_active": true,
     "created_at": "2026-01-01T00:00:00Z"
   }
   ```

2. **`GET /subscription/me`**（Bearer）：
   ```json
   {
     "active": true,
     "go_enabled": true,
     "tier_id": "pro",
     "tier_name": "Pro 专业版",
     "badge_text": "PRO",
     "badge_color": "#2563eb",
     "description": "含月度额度与高频窗口配额",
     "expires_at": "2027-01-01T00:00:00Z",
     "windows": [
       { "kind": "5h", "limit": 500000, "consumed": 120000, "reset_at": "2026-12-20T05:00:00Z" },
       { "kind": "week", "limit": 5000000, "consumed": 1100000, "reset_at": "2026-12-21T00:00:00Z" },
       { "kind": "month", "limit": 20000000, "consumed": 4200000, "reset_at": "2027-01-01T00:00:00Z" }
     ]
   }
   ```
   - `windows[].kind` 仅接受 `"5h" | "week" | "month"`。

3. **`POST /redeem`**（Bearer，MVP 最快变现闭环）：
   - 请求：`{ "code": "MOULI-XXXX-XXXX" }`
   - 响应 `data`（注意此处为 **camelCase**，以 `api.ts` 为准）：
     ```json
     {
       "redeemed": true,
       "granted": { "quotaTokens": 1000000, "budgetCost": 10 },
       "orgGrants": { "tokens": 1000000, "cost": 10 }
     }
     ```

4. **`GET /usage/me/series?days=7|30|90|365`**（Bearer）：
   ```json
   {
     "points": [
       { "date": "2026-12-19", "credits": 12.5, "tokens": 185400, "requests": 42 }
     ],
     "start_time": "2026-11-20T00:00:00Z",
     "end_time": "2026-12-20T00:00:00Z"
   }
   ```

---

### 4.3 远程模型目录与 New API 推理网关（MVP 核心）

源码依据：
- [`packages/coding-agent/src/models/remote/remote-model-source.ts`](../../packages/coding-agent/src/models/remote/remote-model-source.ts)
- [`packages/coding-agent/src/models/configuration/model-config-schema.ts`](../../packages/coding-agent/src/models/configuration/model-config-schema.ts)
- [`packages/coding-agent/src/models/model-runtime.ts`](../../packages/coding-agent/src/models/model-runtime.ts)

#### `GET /providers/models.json`（Bearer）

`remote-model-source.ts` 会使用 **TypeBox `RemoteModelsResponseSchema`** 严格校验响应结构；任何字段类型不符都会导致整个远程目录被判为不可用。推荐响应示例：

```json
{
  "code": 0,
  "message": "",
  "data": {
    "providers": {
      "moulimouli-cloud": {
        "displayName": "MouliMouli Cloud",
        "icon": "https://cdn.example.com/moulimouli-cloud.png",
        "api": "openai-completions",
        "baseUrl": "https://api.example.com/llm/v1",
        "headers": {},
        "models": [
          {
            "id": "claude-sonnet-4-6",
            "modelId": "claude-sonnet-4-6",
            "name": "Claude Sonnet 4.6",
            "api": "anthropic-messages",
            "reasoning": true,
            "reasoningLevels": ["low", "medium", "high"],
            "defaultReasoningLevel": "medium",
            "input": ["text", "image"],
            "cost": { "input": 3, "output": 15, "cacheRead": 0.3, "cacheWrite": 3.75 },
            "contextWindow": 200000,
            "maxTokens": 16384
          },
          {
            "id": "gpt-5",
            "modelId": "gpt-5",
            "name": "GPT-5",
            "api": "openai-responses",
            "reasoning": true,
            "input": ["text", "image"],
            "cost": { "input": 1.25, "output": 10, "cacheRead": 0.125, "cacheWrite": 0 },
            "contextWindow": 400000,
            "maxTokens": 32768
          }
        ]
      }
    }
  }
}
```

#### 客户端鉴权与 BFF 反代 New API 机制

`model-runtime.ts` 在调用远程模型时，**会自动把当前登录用户的 `serverToken`（BFF 颁发的 JWT）作为 `Authorization: Bearer <serverToken>`（或对应协议鉴权头）发送给 `provider.baseUrl`**。

推荐 BFF 实现 `/llm/v1/*`（或独立域名）的流式反代：
1. 校验请求携带的 `serverToken`（JWT 签名 + `exp` + 是否被吊销）。
2. 检查该用户的订阅状态及 5h/week/month 配额窗口是否超限。
3. 将认证头替换为该用户在 New API 绑定的专属 `sk-xxx` Token（Anthropic 协议注意处理 `x-api-key` 与 `Authorization` 映射）。
4. **零缓冲 SSE 流式转发**到 New API 对应路径，透传 `Content-Type`、取消信号（`AbortSignal`）与上游错误码。
5. 由 New API 完成上游渠道路由、容灾、限流与精准 Token 计量。

#### New API 协议兼容性联调验收清单

MouliMouli / Astravia 不只调用传统 Chat Completions，对接 New API 时必须逐项实测：

| `api` 值 | 对应上游路径 | 必测验收项 |
| --- | --- | --- |
| `openai-completions` | `POST /v1/chat/completions` | 流式输出、Tool Calling（多轮+并发）、流式 `usage` 回传 |
| `openai-responses` | `POST /v1/responses` | Reasoning / Thinking 流式块、Function Call 参数拼接、流式中断 |
| `anthropic-messages` | `POST /v1/messages` | Tool Use、Extended Thinking、`cache_control` Prompt Caching 计费、取消请求 |
| `google-generative-ai` | Gemini 协议路径 | 图片输入、Function Calling、流式结束语义 |

> 若某些模型在 New API 上暂不支持 `openai-responses` 或 `anthropic-messages`，可在 `/providers/models.json` 中显式下发为 `openai-completions` 并实测 tool call 与推理字段。
>
> **自定义 Provider Key 支持**：客户端模型选择器（`useModelOptions.ts`）、插件模型目录（`plugin-official-models.ts`）和订阅卡片（`selectPrimaryCloudProvider`）已解除对 `astravia-go` 的硬编码耦合：
> - 订阅卡片按 `moulimouli-cloud` → `moulimouli-go` → `astravia-go`（优先有模型的条目）→ 首个含模型的远程条目 的顺序自动选择主服务商；
> - 模型选择器与插件目录按 `displayName` → `name` → `moulimouli-go`/`astravia-go` 专名（`MouliMouli Go`）→ provider key 的顺序展示名称。

---

### 4.4 托管应用市场

源码依据：[`apps/desktop/src/renderer/shared/lib/api.ts`](../../apps/desktop/src/renderer/shared/lib/api.ts)（`MarketAbility` / `AbilityConfig` / `AbilityDetail`）。

#### 方案 A：云端托管市场（BFF 实现）

以下三个端点服务端可开放匿名访问（有登录态时主进程会自动带 `Authorization`）：

| 方法与路径 | 说明 |
| --- | --- |
| `GET /abilities/market` | 返回 `data: MarketAbility[]`，包含 `skill` / `mcp` / `plugin` / `bundle` 全部已上架条目 |
| `GET /abilities/:type/:slug/info` | 返回单个 `MarketAbility` 详情 |
| `GET /abilities/:type/:slug/download` | 返回二进制归档字节流（plugin / skill），供客户端按 `sha256` 校验并安装；`mcp` / `bundle` 无归档 |

`MarketAbility` 核心字段：
- 标识与元信息：`slug`, `type` (`"skill" | "mcp" | "plugin" | "bundle"`), `name`, `description`, `license`, `version`, `author`, `icon`（空 / `solar:xxx-bold` / 绝对 URL / 相对 `/api/v1/...` 路径）, `category`, `category_i18n?`, `tags`, `sha256`, `download_count`, `updated_at`
- `config`：
  - `mcp`: `{ mcp: { ... } }`（原样写入本地 `mcp.json`）
  - `plugin`: `{ api_version, permissions, commands, contributions }`
  - `bundle`: `{ members: [{ type, slug, exists, name, icon, version, inline? }] }`
- `detail`：`{ name?, description?, license?, author?, icon?, tags?, meta?, content?, blocks?, showcases?, i18n? }`

#### 方案 B：零后台快速方案（MVP 过渡）

在 `.env` 配置 `ASTRAVIA_OPEN_MARKETPLACE_REPOSITORY`，复用仓库已内置的 `open-marketplace` 引擎与 `@astravia-org/plugin-cli init hub` 脚手架（静态 GitHub 仓库或自建静态归档 ZIP + CDN），后续再无缝切到云端托管。

---

### 4.5 SSE 事件流与非核心端点降级

源码依据：[`apps/desktop/src/main/cloud/event-stream.ts`](../../apps/desktop/src/main/cloud/event-stream.ts)、[`useAuth.ts`](../../apps/desktop/src/renderer/cloud/auth/hooks/useAuth.ts)、[`useNotificationInit.ts`](../../apps/desktop/src/renderer/domains/message/hooks/useNotificationInit.ts)。

#### `GET /events/stream?token=<access_token>`

- **鉴权方式**：通过 query 参数 `token` 传入 access token（仅由主进程发起，渲染层拿不到 token）。
- **握手帧**（无 `payload` 包装）：
  ```text
  event: connected
  data: {"ok":true}

  ```
- **业务事件帧**（主进程会解包 `payload` 后广播给渲染层）：
  ```text
  event: subscription:changed
  data: {"type":"subscription:changed","payload":{},"timestamp":"2026-12-20T00:00:00Z"}

  ```
- **客户端实际订阅的事件名**（共 5 个）：
  1. `subscription:changed` — 触发客户端重新拉取 `/subscription/me`
  2. `auth:revoked` — 立即触发客户端登出
  3. `notification:new` — `payload: { notification?: NotificationVO, unread?: number }`
  4. `announcement:new` — `payload: AnnouncementVO`（`id, title, content, level, pinned, read, has_image, published_at`）
  5. `announcement:closed` — `payload: { id: number }`

#### MVP 阶段可返回空数据的辅助端点

| 方法与路径 | MVP 最小返回 `data` |
| --- | --- |
| `GET /notifications?page=1&page_size=20` | `{ "list": [], "total": 0, "page": 1, "page_size": 20 }` |
| `GET /notifications/unread-count` | `{ "unread": 0 }` |
| `POST /notifications/:id/read`、`POST /notifications/read-all`、`DELETE /notifications/:id`、`POST /notifications/clear-read` | `{}` |
| `GET /announcements` | `{ "list": [], "unread": 0, "total": 0 }` |
| `POST /announcements/:id/read` | `{ "unread": 0 }` |
| `POST /announcements/read-all` | `{}` |
| `GET /announcements/:id/image` | 仅当 `has_image=true` 时拉取二进制图片 |
| `GET /teams` | `[]`（个人/组织协作功能按需实现） |

---

## 5. New API 映射模型与后续阶段路线图

### 5.1 推荐的 BFF ↔ New API 数据映射

| BFF 核心表/概念 | New API 对应对象 | 同步策略 |
| --- | --- | --- |
| `users` | New API 用户 / 专属 `tokens`（每用户或每用户×产品一条 `sk-xxx`） | 注册或首次开通订阅时幂等创建并加密保存 `newapi_token_key` |
| `plans` & `subscriptions` | New API `group`（可用模型分组）+ `remain_quota`（额度上限） | 开通/续费/兑换码/升降级后同步更新 New API Token 的分组、额度与过期时间 |
| `usage_windows` (`5h`/`week`/`month`) | New API `/api/log` 消费日志聚合（或 BFF 网关按响应 usage 实时累加） | 窗口到期自动重置 BFF 计数器；账单对账以 New API 日志为准 |
| `redeem_codes` | BFF 事务内原子核销 → 增加用户额度/延长订阅 | 避免直接暴露 New API 兑换码给客户端，支持多产品统一营销活动 |
| `abilities` | BFF 数据库 + 对象存储（R2 / OSS） | 上传时计算 `sha256` 并校验插件 `plugin.json` manifest |

### 5.2 后续落地路线

- **阶段 1（当前已完成）**：基于 `main` (`0.6.53`) 拉取 `moulimouli/dev`，迁移 MouliMouli Logo 资产与换皮脚本，完成桌面端品牌文案替换，产出本契约文档。
- **阶段 2（独立 BFF + New API 联调）**：在独立仓库实现 MVP 接口（`/info`、`/auth/*`、`/users/me`、`/subscription/me`、`/redeem`、`/usage/me/series`、`/providers/models.json`、`/llm/v1/*`、`/events/stream`），桌面端配置 `ASTRAVIA_CLOUD_ENABLED=true` 跑通登录 → 模型调用 → 扣费 → 额度刷新全链路。
- **阶段 3（托管应用市场与 UI 深度定制）**：接入 `/abilities/*` 云市场（或静态源），基于 `packages/themes` 与 `packages/theme-ui` 做 MouliMouli 专属视觉改版（登录页、欢迎向导、侧边栏、账户与订阅中心）。
- **阶段 4（品牌彻底隔离与三端签名发版）**：切换独立 `appId`、可执行文件名、自定义 URL Scheme（`moulimouli://`）、配置目录（`~/.moulimouli`）、macOS 公证签名与 Windows 代码签名、自建 R2/OSS 自动更新源。

---

## 6. 独立 BFF 一键契约验收

仓库提供零依赖验收脚本 [`scripts/verify-bff-contract.mjs`](../../scripts/verify-bff-contract.mjs)，用于独立 BFF 仓库开发完成后一键验证与 MouliMouli Desktop 的协议兼容性：

```bash
# 完整验收（账密登录 -> 刷新轮转 -> 用户/订阅/用量/模型目录/应用市场/SSE -> 可选通知公告）
bun scripts/verify-bff-contract.mjs \
  --server https://api.example.com/api/v1 \
  --username alice --password secret

# 使用已有 JWT（跳过登录与 refresh）
bun scripts/verify-bff-contract.mjs \
  --server http://127.0.0.1:8080/api/v1 \
  --token <jwt> --no-refresh

# 可选：验收兑换码与真实 LLM 流式网关换 Key（会产生少量模型调用费用，默认跳过）
bun scripts/verify-bff-contract.mjs \
  --server https://api.example.com/api/v1 \
  --username alice --password secret \
  --redeem-code MOULI-XXXX-XXXX \
  --probe-llm moulimouli-cloud/gpt-5

# 机器可读 JSON 输出 / 自定义超时
bun scripts/verify-bff-contract.mjs \
  --server https://api.example.com/api/v1 \
  --token <jwt> --timeout-ms 10000 --json
```

退出码约定：
- `0`：全部 `required` 验收项通过（`optional` 项失败仅记 `warn`，不阻断）。
- `1`：至少一项 `required` 验收项失败或参数不合法。
- 所有输出均自动脱敏，不打印明文密码或完整令牌。

---

## 7. 一体化实现新增端点速查（`moulimouli-api` `client_v1_*`）

| 端点 | 鉴权 | 用途 |
| --- | --- | --- |
| `POST /api/v1/auth/deep-link/authorize` | Web 门户会话 (`middleware.UserAuth`) | 校验 `client_redirect` 白名单与 `S256` 挑战，签发单次 60s 授权码并保留原 `state` |
| `POST /api/v1/auth/token` | 公开（限流） | 原子消费单次授权码并校验 `code_verifier`，签发桌面端 JWT 与 `refresh_token` |
| `POST /api/v1/auth/web-handoff` | 桌面端 JWT | 签发单次 120s 免登凭证。桌面端升级传入 `next=/subscriptions`；未指定或不受支持的目标回落到 `/wallet` |
| `POST /api/v1/auth/web-handoff/consume` | 公开（限流） | 消费免登凭证并下发门户 Refresh Cookie + `new_api_has_session=1` + `AuthBundle` |
| `GET /api/v1/products` | 公开 | 返回产品矩阵（驱动顶部下拉菜单与 `/products`）与桌面端四平台下载配置 |
| `GET/PUT /api/v1/admin/client-config/models` | 管理员 | 管理 `moulimouli-cloud` 模型目录覆盖、分组可见性、订阅门槛与自动同步开关 |
| `GET /api/v1/admin/client-config/models/preview` | 管理员 | 预览 `/api/v1/providers/models.json` 最终下发内容 |
| `GET /api/v1/admin/client-config/pricing-candidates` | 管理员 | 拉取在线定价候选模型供一键导入 |
| `GET/PUT /api/v1/admin/client-config/products` | 管理员 | 管理产品下拉菜单条目与 `/products/desktop` 下载信息 |
| `GET/POST/DELETE /api/v1/admin/abilities` | 管理员 | 托管能力市场完整增删改查、草稿状态与安装包上传 |
| `GET/POST /api/v1/admin/announcements` | 管理员 | 实时公告发布与关闭（通过 SSE 广播给在线桌面端） |
