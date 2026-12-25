# MouliMouli 双仓工作区地图（一体化架构）

> 本文档是 **MouliMouli 多仓库协作的权威索引**。新开对话或换人接手时请先阅读本文件。
>
> **架构决策更新**：已从早期三仓方案收敛为 **双仓一体化架构**，直接复用 `moulimouli-api`（New API）成熟的账号登录、2FA/OAuth、支付（虎皮椒/易支付/Stripe）、订阅、兑换码、定价目录、用量统计和 Relay 引擎，并在首页顶部导航新增可扩展的「产品」下拉菜单。

## 1. 仓库全景

| 项目 | 本机路径 | Git 远端 | 当前/开发分支 | 核心职责 | 推荐本地端口 |
| --- | --- | --- | --- | --- | --- |
| **客户端栈**（本仓） | `/Users/apple/Desktop/moulimouli-agents` | `open-astravia` 二开 | `moulimouli/dev`（基于 `main` `0.6.54`） | Electron 桌面端（Win/Mac/Linux）、CLI、插件/主题 SDK、品牌换皮与移动端遥控 | Vite Dev |
| **一体化商业后端与模型网关** | `/Users/apple/Desktop/moulimouli-api` | `https://github.com/bimoqingshan/moulimouli-api.git` | `codex/upstream-sync-guide` | 统一账号、支付、订阅、兑换码、Relay 网关；并通过隔离的 `client_v1_*` 垂直切片提供 `/api/v1/*`、`/llm/v1/*` 与首页「产品」下拉菜单 | `3000` |
| *早期 BFF 原型（已归档参考）* | `/Users/apple/Desktop/moulimouli-cloud` | `https://github.com/bimoqingshan/moulimouli-cloud.git` | `main` | 早期 Bun/SQLite 独立 BFF 原型，已由 `moulimouli-api` 的 `client_v1_*` 切片合并取代，不再作为运行必需组件 | — |

## 2. 品牌命名与二开隔离规约

| 层级 | 必须使用（MouliMouli） | 刻意保留（上游兼容 / 低冲突） |
| --- | --- | --- |
| 应用与产品名 | `MouliMouli` / `MouliMouli Desktop`、`MouliMouli.app`（`mac.executableName=MouliMouli`）、Windows 安装包名与默认安装目录 `MouliMouli` | `appId=com.astravia.desktop`、顶层 `executableName=Astravia`（Windows `Astravia.exe` / Linux `Astravia`，保护启动器、更新器与桌面入口兼容） |
| 云服务商与模型目录 | `MouliMouli Cloud` / `MouliMouli Go`（key: `moulimouli-cloud`） | `ASTRAVIA_*` 环境变量前缀、`astravia://` URL Scheme（含 `astravia://oauth/callback`） |
| macOS 前台窗口辅助程序 | `MouliMouli Computer Use` / `MouliMouli Computer Use.app` | 原 `BUNDLE_ID`（兼容内部 IPC 契约） |
| 内置桌面宠物 | `Mouli`（禁止再出现 `MaoMao`） | 原素材路径与 i18n JSON 键名（只改译文值） |
| 仓库与包结构 | 所有新增/修改用户可见文案统一 `MouliMouli` | `@astravia/*` workspace 包名、`~/.astravia` 配置目录 |

## 3. 调用链路与低冲突切片边界

```text
moulimouli-agents (Desktop, client="desktop") ─┐
其他后续产品客户端 (见 web/src/config/products) ─┤
                                               ▼
                        moulimouli-api (:3000, Go + React)
                        ├─ /api/v1/*     隔离切片：对齐桌面端契约（登录/订阅/兑换码/模型目录/能力市场/SSE）
                        ├─ /llm/v1/*     同进程零跳 JWT -> 自动托管 Token -> 原生 Relay
                        ├─ /api/*        原生账号/支付/订阅/渠道/定价管理
                        └─ /products/*   首页顶部「产品」下拉菜单与可扩展产品页
```

### 上游同步隔离原则

`moulimouli-api` 新增后端代码全部收敛在独立的 `client_v1_*` 文件中：
- `model/client_v1_ability.go`（`model/main.go` 仅 +1 行注册 `&ClientAbility{}`，含零循环 `NotifyClientV1SubscriptionChanged` SSE 钩子与管理员能力 CRUD）
- `service/client_v1_sse.go`（SSE 事件流推送中心：`subscription:changed` / `announcement:new` / `announcement:closed`）
- `service/client_v1_codes.go`（单次短时 PKCE 授权码 60s 与 Web 免登 token 120s、严格回调 URI 白名单与 `next` 路径校验）
- `service/client_v1_config.go`（复用 `model.Option` 持久化 `ClientV1ModelCatalogConfig`、`ClientV1ProductsConfig`、`ClientV1AnnouncementsConfig`）
- `controller/client_v1_{common,auth,oauth,account,models,abilities,config}.go`
- `router/client-v1-router.go`（`router/main.go` 仅 +1 行注册 `SetClientV1Router(router)`）
- `router/client_v1_router_test.go`（含 OAuth PKCE/OWASP 回归、Web Handoff、管理配置、模拟上游 Relay+订阅计费+用量序列及跨仓契约测试）

并在 `model/subscription.go` 的订阅变更事务完成后（订单完成、管理员绑定、余额购买、失效、删除、按套餐重置）增加 `NotifyClientV1SubscriptionChanged` 调用以实时推送 SSE。

前端产品矩阵、授权页与管理控制台：
- `web/src/features/auth/deep-link-page.tsx` + `web/src/routes/auth/deep-link.tsx`（桌面端 OAuth PKCE 浏览器授权页 `/auth/deep-link`）
- `web/src/routes/auth/handoff.tsx`（桌面端跳 Web `/wallet` 免登换取会话 Cookie 页 `/auth/handoff`，含 StrictMode 防重放守卫）
- `web/src/config/products.config.ts`（首屏兜底目录）+ `web/src/features/products/api.ts`（读取 `GET /api/v1/products`，失败自动回落默认目录）
- `web/src/components/layout/components/products-nav-dropdown.tsx` + `public-header.tsx`（动态产品下拉菜单与「查看全部产品」入口）
- `web/src/features/products/products-index-page.tsx` + `web/src/routes/products/index.tsx`（产品总览页 `/products`）
- `web/src/features/products/desktop-product-page.tsx` + `web/src/routes/products/desktop.tsx`（桌面端独立页 `/products/desktop`：四平台下载、版本号、登录态 CTA、已同步模型预览与端点复制）
- `web/src/features/client-management/*` + `web/src/routes/_authenticated/client-management/index.tsx`（管理员「客户端管理」控制台 `/client-management`：桌面模型下发、产品与下载、托管能力市场、实时公告 4 个 Tab）

## 4. 本地一键联调顺序（只需启动一个后端）

### 第 1 步：启动一体化后端（`moulimouli-api`，端口 `3000`）

```bash
cd /Users/apple/Desktop/moulimouli-api
# 按该仓既有方式启动后端，确保 http://127.0.0.1:3000/api/v1/info 可访问
```

### 第 2 步：一键验收契约

```bash
cd /Users/apple/Desktop/moulimouli-agents
bun scripts/verify-bff-contract.mjs \
  --server http://127.0.0.1:3000/api/v1 \
  --username <用户名> --password <密码>
```

### 第 3 步：将桌面端指向本地 `moulimouli-api`

方式 A — `apps/desktop/.env.development`（不进 Git）：

```dotenv
ASTRAVIA_CLOUD_ENABLED=true
ASTRAVIA_SERVER_URL=http://127.0.0.1:3000/api/v1
ASTRAVIA_SITE_URL=http://127.0.0.1:3000
```

方式 B — 运行期覆盖文件 `~/.astravia/server-endpoint.json`：

```json
{
  "serverUrl": "http://127.0.0.1:3000/api/v1",
  "siteUrl": "http://127.0.0.1:3000"
}
```

### 第 4 步：启动桌面端开发模式与常见排障

```bash
cd /Users/apple/Desktop/moulimouli-agents
bun run --cwd apps/desktop dev          # 默认配置目录
bun run --cwd apps/desktop dev:isolated # 隔离配置目录（不污染 ~/.astravia）
```

常见本机排障：
- **语音模型下载超时（`huggingface.co` `UND_ERR_CONNECT_TIMEOUT`）**：`prepare:speech-models` 默认只读 `apps/desktop/.env` 而不读 `.env.development`。在 `apps/desktop/.env`（已被 `.gitignore` 忽略）写入：
  ```dotenv
  ASTRAVIA_SPEECH_INPUT_ENABLED=false
  ```
- **Electron 报 `Electron failed to install correctly`**：先用国内镜像补跑 `ELECTRON_MIRROR=https://npmmirror.com/mirrors/electron/ node apps/desktop/node_modules/electron/install.js`。若在 Node 26 下遇到 `extract-zip` 解压第一个文件后静默退出 `0`（缺少 `Electron.app` 与 `path.txt`），先核对 `~/Library/Caches/electron/*/electron-v34.5.8-darwin-arm64.zip` 的 SHA-256 与 `apps/desktop/node_modules/electron/checksums.json` 一致，再用系统 `unzip -q -o <zip> -d apps/desktop/node_modules/electron/dist` 解压，并写入无换行 `Electron.app/Contents/MacOS/Electron` 到 `apps/desktop/node_modules/electron/path.txt`。
- **重新构建 macOS 辅助程序**：`cd apps/desktop && node scripts/build-appshot-helper.js`（生成 `resources/appshot/bin/MouliMouli Computer Use.app`）。

## 5. 多平台桌面端打包（GitHub Actions）

仓库提供了轻量级的 MouliMouli 商业版多平台手动打包工作流：[`.github/workflows/moulimouli-desktop-package.yml`](../../.github/workflows/moulimouli-desktop-package.yml)（与上游 `desktop-release.yml` 独立，避免上游同步冲突）。

- **触发方式**：GitHub 仓库页面 → **Actions → `MouliMouli Desktop Package` → Run workflow**。
  - `targets`：`missing`（默认，仅打当前缺失的 `macos-x64` / `windows-x64` / `linux-x64`）、`all`（全四平台）或任一单平台。
  - `full_formats`：默认 `false`（Windows 仅 `.exe`，Linux 仅 `.AppImage`）；勾选后产出完整格式（`.exe/.msi/.zip`、`.AppImage/.deb/.rpm`）。
  - `publish_github_release`：勾选后自动创建/更新 GitHub Release（默认 tag `moulimouli-v<version>`），并在 Run Summary 输出可直接粘贴的下载直链。
  - `server_url` / `site_url` / `update_url`：默认指向 `https://api.moulimouli.com`，可按环境覆盖。
- **默认分支提示**：GitHub Actions 仅在默认分支上存在对应 workflow 文件时才显示手动触发入口。当前 `origin/HEAD` 指向 `main`，需要将包含该 workflow 的提交合并或推送到默认分支，或在 GitHub 仓库设置中将默认分支切换为 `moulimouli/dev`。
- **回填下载链接**：打包完成后，将下载直链（或自行上传至 R2/OSS 后的 CDN 直链）填入 `https://api.moulimouli.com/client-management` → **产品与下载**（`macArm64`、`macX64`、`winX64`、`linuxAppImage`）并更新 `latestVersion`。

## 6. 相关文档

- 协议与 Schema 详述：[`cloud-bff-newapi-contract.md`](./cloud-bff-newapi-contract.md)
- 后端仓双仓地图：`/Users/apple/Desktop/moulimouli-api/docs/moulimouli-workspace-map.md`
- 构建模式与环境变量：[`../desktop/build-modes.md`](../desktop/build-modes.md)
