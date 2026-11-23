# MouliMouli 快速开始

<p align="center"><a href="QUICKSTART.md">English</a> · <b>简体中文</b></p>

可以直接从源码运行 MouliMouli，也可以在有安装包时下载安装。

## 直接使用

在 [MouliMouli 官网](https://www.moulimouli.com) 查看产品信息。请到 [MouliMouli Fork Releases](https://github.com/bimoqingshan/moulimouli-agents/releases) 查看是否有 macOS、Windows 或 Linux 安装包；如果没有适合你平台的安装包，请按下文从源码运行。首次启动时，应用会引导你配置模型（BYOK）和权限。

从源码检出默认使用 **lite** 构建：没有账号登录或订阅，不包含托管功能，密钥保留在本机。关于 **lite** 和 **full** 的区别，见[构建模式](docs/desktop/build-modes.md)；这不代表本 Fork 已提供 full 构建。

## 从源码开发

需要 **Bun 1.3+** 和 **Node 20+**。支持 macOS、Windows、Linux。

```bash
git clone --branch main https://github.com/bimoqingshan/moulimouli-agents.git
cd moulimouli-agents
bun install
```

### 桌面应用

```bash
cd apps/desktop
bun run dev
```

会同时启动 Vite renderer、主题开发服务器和 Electron。数据目录是 `~/.astravia-dev`，不会动已安装应用的 `~/.astravia`。

| 命令 | 数据根 | 什么时候用 |
|---|---|---|
| `bun run dev` | `~/.astravia-dev` | 默认，使用独立的开发数据 |
| `bun run dev:home` | `~/.astravia` | 希望开发构建读写真实用户数据 |

仓库**根目录**的 `bun run dev` 只监视核心库，不会启动应用。

### 文档站

```bash
bun run --cwd apps/docs-site dev
```

默认 `http://127.0.0.1:4321`。公开文档在 `apps/docs-site/content/docs/`。

### 实际会跑的检查

```bash
bun run check:quick        # 对改动文件跑 Biome + 架构守卫
bun run check              # 开 PR 前：lint + 类型 + 守卫
bun run test:pkg ai        # 单包；`bun run test:pkg --list` 查看包名
```

不要直接跑 `bun test`。Windows 上会用错 runner；请用 `bun scripts/quality/run-vitest.mjs --run <file>` 或 `bun run test:pkg`。

打包、环境变量和 lite/full 开关见[构建模式](docs/desktop/build-modes.md)。向本 Fork 提交 PR 时以 `main` 为目标分支；[上游贡献指南](CONTRIBUTING.zh-CN.md)仍可用于参考测试和评审要求。
