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

### 4.6 独立云端工作空间

以下路径相对于 `/api/v1`，沿用云聊登录态、JSON 响应外层和 Agent 流式协议。所有数据均按当前账号隔离。客户端是否展示空间入口以会话列表是否返回 `workspaces` 数组为准，空数组表示可创建。详见[同步与迁移决策](../adr/0264-cloud-agent-workspaces.md)。

| 请求 | 请求与返回数据 |
| --- | --- |
| `GET /cloud-chats?include_workspaces=1&limit=50&offset=0` | 返回 `conversations` 和 `workspaces`。可附加 `workspace_id` 筛选空间，可附加 `q` 搜索。省略空间筛选时返回全部归属。 |
| `POST /cloud-workspaces` | 提交 `name`、可选 `instructions`。返回空间对象，包含 `id`、`name`、`instructions`、从 1 开始的 `revision` 以及毫秒时间戳 `created_at`、`updated_at`。 |
| `PATCH /cloud-workspaces/:id` | 提交 `name`、`instructions` 和当前 `revision`。清空指令传空字符串。成功后返回更新的空间与递增后的版本。 |
| `DELETE /cloud-workspaces/:id?revision=N` | 返回 `deleted: true`，在事务内移出所有会话，保留消息及原有排序。含文件时还需确认并附加 `&delete_files=true`，含 Git 历史时需确认并附加 `&delete_git=true`，详见下文。 |
| `POST /cloud-chats` | 可指定 `workspace_id`。会话摘要中的此字段缺失或为空表示未归入空间。 |
| `PATCH /cloud-chats/:id` | 单独提交 `workspace_id` 和 `previous_workspace_id` 移动会话。空字符串表示无归属。返回更新后的会话摘要。 |
| `POST /cloud-chats/:id/fork` | 提交 `from_message_id`，创建一个包含目标消息之前历史的新会话并返回 `conversation` 与复制后的 `messages`。源会话及其后续消息保持不变，新会话继承原空间、模型和提示词，复制消息使用新的 ID。 |
| `POST /cloud-agent/runs` | 已归入空间的会话需要同时提交 `conversation_id` 与 `workspace_id`。服务端核对归属并在本轮加入共享指令。客户端不得把它复制到会话提示词里。 |
| `POST /cloud-agent/runs/:assistant_message_id/cancel` | 取消当前账号的后台 Agent 任务。返回值在 `data.status` 中。任务已停止时为 `cancelled`，发送取消信号后等待 2 秒仍未结束时为 `cancelling`，已完成、未知、跨账号或重复取消时为 `already_finished`。 |

只有启动时同时传入 `conversation_id` 和 `assistant_message_id` 的后台任务支持显式取消。同一账号重复启动仍在运行的同一 `assistant_message_id` 会返回 HTTP 409。关闭 SSE 连接不会取消后台任务。显式取消后，服务端保留已生成的内容，仍连接的客户端会收到一次 `done` 事件，其中 `finish_reason` 为 `cancelled`。已提交给外部服务的异步媒体任务可能继续执行。

取消注册表只保存在启动任务的服务进程内。多实例部署需将启动和取消请求路由到同一进程。请求到达其他进程时会返回 `already_finished`，原进程中的任务可能仍在运行。

名称去除首尾空白后为 1 至 80 个 Unicode 码点，不含控制字符。指令去除首尾空白后最多 8000 个码点。请求错误返回 HTTP 400，资源不存在或不属于本账号返回 404，空间版本冲突或会话归属已变化返回 409。冲突后刷新并由用户决定下一步，不自动重放任务。

### 4.7 云端项目文件

`GET /cloud-chats?include_workspaces=1` 在 `data` 中返回 `workspace_files: true` 才显示文件入口。以下路径相对于 `/api/v1/cloud-workspaces/:id/files`，沿用云聊账号认证。列表只含元数据，详情仅在用户选择文件后读取。见[项目文件决策](../adr/0265-cloud-workspace-files.md)。

| 请求 | 请求与返回数据 |
| --- | --- |
| GET 集合 | 返回 `files` 摘要数组，按路径排序。 |
| POST 集合 | 提交 `path`，并提供 `content` 或 `asset_id` 其中一个。返回新摘要。 |
| `GET /:fid` | 返回 `file` 摘要与 `content` 字符串（可为空），或 `file` 与 `attachment`。原件附件包含 `asset_id`、新签发的 `asset_url`、`name`、`kind`、`mime_type`、`size_bytes` 及适用的 `text_content`、`text_status`。 |
| `PATCH /:fid` | 提交当前 `revision`，并提供新 `path` 或 `content`，可同时修改。引用只能改路径。返回版本加一后的摘要。 |
| `DELETE /:fid?revision=N` | 移除文本或引用，返回 `deleted: true`。 |

摘要字段为 `id`、`workspace_id`、`path`、`kind`（`text` 或 `asset`）、`mime_type`、`size_bytes`、`revision`（从 1 开始）和毫秒时间戳 `created_at`、`updated_at`。引用另含 `asset_id`。文件与空间各自维护版本。可编辑文本保留空白，最多 120000 个 UTF-8 字节，禁止 NUL。路径以 `/` 分段，各段至多 120 字节，总计至多 240 字节。禁止空段、段首尾空白、反斜杠、控制字符以及独立的 `.`、`..` 段。目录从路径推导。相同路径与文件占用目录前缀均视为冲突，区分大小写。

输入无效返回 HTTP 400，缺失或跨账号访问返回 404。HTTP 409 中，`40900` 表示版本已变化，`40901` 表示路径冲突，`40902` 表示删除含文件的空间时缺少确认，`40903` 表示原件仍被引用。原件通过 `POST /cloud-assets` 上传或从云资源库选取，`casset_` 标识原件，`msgatt:` 标识内联消息。仍被引用的原件返回 `deletable: false`。确认删除空间时同时删除文本与引用，保留原件和会话。用户主动加入草稿并发送后，沿用消息附件协议。

### 4.8 云端 Git

`GET /cloud-chats?include_workspaces=1` 同时返回 `workspace_files: true` 与 `workspace_git: true` 时启用入口。全部调用使用云聊登录态，服务端校验工作空间归属。以下记 `B = /api/v1/cloud-workspaces/:id/git`。除仓库包外，响应均沿用 JSON 外层。详见[历史存储与兼容性](../adr/0266-cloud-workspace-git.md)。

| 请求 | 请求与返回数据 |
| --- | --- |
| `GET B` | 返回 `head`（首次提交前为空字符串）、`snapshot`（客户端按不透明值处理）、`changes`、`excluded_assets`（排除的引用数）和按新到旧排列的 `history`。不含文件正文。 |
| `GET B/change?path=…&snapshot=…` | 查看待提交变更。将 `snapshot` 换成 `oid` 可查看一次历史提交中的变更。两者必须且只能指定一项。路径按单个查询参数编码。返回变更摘要与适用的 `before`、`after` 字符串。缺失的一侧表示当时文件不存在，空字符串表示空文件。 |
| `POST B/commits` | 提交已审阅的 `snapshot` 与 `message`，提交说明去首尾空白后为 1 到 200 个 Unicode 码点，不能含控制字符。原子提交所有已保存的文本变更，返回新提交摘要。 |
| `GET B/commits/:oid` | 返回 `commit` 与 `changes`。 |
| `GET B/bundle?head=…` | 按用户确认的最新提交导出完整历史，响应为 `application/x-git-bundle`，文件名 `workspace.bundle`。v2 包含 `refs/heads/main` 和 `HEAD`，最大 30 MiB。失败仍按 JSON 返回。 |

变更摘要含 `path`、`status`（`added`、`modified`、`deleted`）。提交摘要含 `oid`（40 位小写十六进制）、`parent`（首次为空）、`sequence`（从 1 开始）、`message`、`created_at`（毫秒）与 `changed`（路径数）。主分支固定为 `main`。不应用 `.gitignore`，文件路径按 UTF-8 字节比较。

受阻时 `GET B` 继续返回 200、真实历史和引用数，`snapshot` 为空字符串，`changes` 为空数组。`blocked_reason=invalid_path` 附首个 `blocked_path`，`blocked_reason=too_large` 表示超过文本数量或容量上限。此时隐藏提交入口，仍允许查看历史、导出。正常状态不发送这两个字段。

非法输入或没有变更的提交返回 HTTP 400，不存在或跨账号返回 404。快照或导出目标已变化时返回 HTTP 409、业务码 `40900`，必须重新审阅。删除有历史的空间未确认时返回 `40904`。超限提交返回 HTTP 413。删除工作空间内文本不会改写历史，删除工作空间与注销账号均清理其历史。

### 4.9 云端脚本运行

当 `GET /cloud-chats?include_workspaces=1` 同时返回 `workspace_files: true` 和 `workspace_run: true` 时显示运行入口。旧服务或未配置运行器时隐藏。启用与回退见[脚本运行决策](../adr/0267-cloud-workspace-scripts.md)。

`POST /api/v1/cloud-workspaces/:id/files/:fid/run` 使用云聊登录态。路径指定已保存的脚本，正文示例如下。

```json
{
  "revision": 2,
  "stdin": "合计",
  "files": [{ "id": "input-file-id", "revision": 3 }]
}
```

- 主文件必须是当前用户在该工作空间中的普通文本，后缀为 `.js` 或 `.ts`，大小写不限，排除 `.d.ts`。脚本内容来自服务端。每个修订号均为正整数。
- `stdin` 可省略，默认为空字符串，限 16384 个 UTF-8 字节且不得含空字符。`files` 可省略，最多四个同空间的其他文本，ID 不可重复。请求体上限 128 KiB。执行时 `files["data/数量.txt"]` 提供所选路径的文本，未选路径取值为 `undefined`。
- HTTP 200 时，`data` 含 `file_id`、`revision`、`status`、`stdout`、`stderr`、布尔值 `truncated` 和毫秒耗时 `duration_ms`。状态为 `ok`、`compile_error`、`runtime_error`、`timeout` 或 `memory_limit`。后四项表示脚本未成功完成。两路原文输出共限 65536 个 UTF-8 字节。运行时间上限 5 秒，耗时包含进程启动和回收。
- 参数或类型非法返回 400，登录失效返回 401，文件不存在或不属于当前账号和空间返回 404，版本变化返回 409（`40900`）。并发已满或触发限速返回 429，未启用或无法启动返回 503，运行器进程或协议错误返回 500。收到中断或不确定结果后不自动重跑。
- 运行不会直接保存结果。另存使用普通新建文本接口，受同一套路径和内容限制。输入、标准输出、错误输出不会自动进入云聊。

### 4.10 云端脚本定时任务

在 `GET /cloud-chats?include_workspaces=1` 中，`workspace_schedules: true` 表示支持管理计划，`schedule_enabled: true` 表示可以创建或重新启用。`schedule_unread` 按空间 ID 返回有未读结果的数量，例 `{"cws_example":2}`。关闭调度后仍给有任务的用户返回管理入口。未返回能力时隐藏入口。

前台更新未读数用已登录的 `GET /api/v1/cloud-schedule-reminders`，返回的 `data` 只包含 `workspace_schedules`、`schedule_enabled` 和 `schedule_unread`，即使关闭且没有任务也会分别返回 `false`、`false`、`{}`。不读取或返回会话、指令和脚本输出。

以下 `B = /api/v1/cloud-workspaces/:id/schedules`。均沿用云聊登录态和 JSON 外层。所有时间均为 Unix 毫秒，文件版本和任务版本独立。详见[调度、结果保留与迁移](../adr/0268-cloud-workspace-schedules.md)。

| 请求 | 请求体及返回的 `data` |
| --- | --- |
| `GET B` | `{items: Schedule[]}`，按创建时间从新到旧。 |
| `POST B` | 提交 `name`、`file_id`、`file_revision`、`stdin`、`files`、`cycle`、`next_at`，返回已启用的 Schedule。 |
| `PATCH B/:sid` | 提交 `revision` 与 `state`。暂停用 `paused`，恢复或重新安排用 `active` 并提供新的 `next_at`。返回 Schedule。 |
| `DELETE B/:sid?revision=N` | 同时删除任务和它的所有记录，返回 `{deleted:true}`。 |
| `GET B/:sid/runs` | `{items: Run[]}`，按执行顺序从新到旧，最多 20 条。读取列表不更改未读状态。 |
| `POST B/:sid/runs/:rid/read` | 提交 `{}`，只标记该次结果已读，重复调用仍返回 `{read:true}`。 |

- 创建时，`name` 去首尾空白后为 1 到 80 个 Unicode 码点，不含控制字符。脚本、`stdin` 和 `files` 使用 4.9 节限制。`file_revision` 指当前脚本版本，`files` 只提交 `id` 和 `revision`。`cycle` 为 `once`、`daily` 或 `weekly`，周期分别为单次、固定 24 小时或固定 7 天。`next_at` 必须晚于服务器当前时间。
- Schedule 返回创建字段、`id`、`workspace_id`、主脚本 `path`、`state`、`started_at`、`created_at`、任务 `revision` 和未读数 `unread`。每个输入文件另含服务器确认的 `path`。仅 `active` 的 `next_at` 为下次计划时间。`running` 不可修改和删除。`paused` 与 `completed` 允许重新安排。
- Run 含 `id`、`workspace_id`、`schedule_id`、`due_at`、`started_at`、布尔值 `unread` 和 4.9 节的 `status`、`stdout`、`stderr`、`duration_ms`、`truncated`。另有 `busy`（本次繁忙）、`stale`（文件缺失或版本变化）、`unavailable`（账号或运行器不可用）及 `interrupted`（执行中断）。后三种会暂停任务。脚本变更后需重新选择并新建任务。
- 身份与空间归属、输入及限速错误沿用 4.9 节。HTTP 409 的业务码 `40900` 表示任务或文件版本冲突、状态不允许当前操作，`40905` 表示删除空间前必须先删除任务，`40906` 表示已达每空间 20 个任务的上限。关闭执行时创建、恢复或重新安排返回 503，管理和清理不受影响。

### 4.11 云端定时任务系统通知

`GET /api/v1/cloud-chats?include_workspaces=1` 的 `workspace_schedule_push: true` 表示提供通知登记接口。新开启需要同时支持 `workspace_schedules`。已登记的手机在调度关闭后仍可移除登记。缺少该字段时不自动登记。4.10 节的前台未读接口维持三个字段。

以下路径均为 `/api/v1/cloud-schedule-push/:route/:platform`，要求云端登录态。手机生成的 `route` 为 `sp_` 加 32 位小写十六进制字符，`platform` 为 `ios` 或 `android`。成功时 `data` 只返回 `registered`（本账号是否登记）和 `delivery_enabled`（该平台服务端是否配置投递），不回显令牌。

| 方法 | 行为 |
| --- | --- |
| GET | 查询本机地址。其他账号的地址与不存在的地址均显示未登记。 |
| PUT | 请求体最多 4096 字节。提交 `token` 和 `language`（`en` 或 `zh`）。iOS 使用 32 至 512 位十六进制 APNs 令牌，服务端转为小写。Android 使用 1 至 512 个非空白可打印 ASCII 字符的 FCM 令牌，保留大小写。重新登记会更新版本，同平台同令牌只归最近登记的账号所有。 |
| DELETE | 仅移除当前账号该地址和平台的登记，可重复调用，投递关闭时仍可使用。 |

参数无效返回 400，缺少登录态返回 401。每个账号最多 10 台设备，超限为 409（`40907`），登记冲突为 409（`40908`）。平台未配置时 PUT 返回 503。部署和回退见[系统通知决策](../adr/0269-cloud-schedule-push.md)。

调度器保存结果后发起投递。APNs 的 `cloudSchedule` 与 FCM 的 `data` 均含五个字符串字段。

- `route` 与本机登记匹配。事件 `kind` 为 `schedule_completed` 或 `schedule_failed`。
- `workspaceId`、`scheduleId`、`runId` 分别为 `cws_`、`csched_`、`crun_` 加 24 位小写十六进制字符。

点击后按 4.10 节重新获取相应任务历史，读取匹配记录后才发起已读请求。通知无法授予访问权限。电脑的 `remote-alerts` 接口不接受这两种事件。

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
