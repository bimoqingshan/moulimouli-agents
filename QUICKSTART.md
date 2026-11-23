# MouliMouli Quickstart

<p align="center"><b>English</b> · <a href="QUICKSTART.zh-CN.md">简体中文</a></p>

Run MouliMouli from source, or install a build when one is available.

## Use the app

Visit the [MouliMouli website](https://www.moulimouli.com) for product information. Check [MouliMouli Fork Releases](https://github.com/bimoqingshan/moulimouli-agents/releases) for macOS, Windows, or Linux installers. If none is listed for your platform, follow the source setup below. The in-app setup wizard guides you through model configuration (BYOK) and permissions.

A source checkout uses the **lite** build by default: no account login or subscription, and keys stay on your machine. Hosted features are not included. See [Build Modes](docs/desktop/build-modes.en.md) for the differences between **lite** and **full**; this does not imply that the fork offers a full build.

## Develop from source

Requires **Bun 1.3+** and **Node 20+**. macOS, Windows, and Linux are supported.

```bash
git clone --branch main https://github.com/bimoqingshan/moulimouli-agents.git
cd moulimouli-agents
bun install
```

### Desktop app

```bash
cd apps/desktop
bun run dev
```

That starts the Vite renderer, the theme dev server, and Electron together. The process uses `~/.astravia-dev`, so your installed-app data in `~/.astravia` is left alone.

| Command | Data root | When to use it |
|---|---|---|
| `bun run dev` | `~/.astravia-dev` | Default, separate development data |
| `bun run dev:home` | `~/.astravia` | You want the dev build to read and write real user data |

`bun run dev` **at the repository root** only watches core libraries. It does not launch the app.

### Documentation site

```bash
bun run --cwd apps/docs-site dev
```

Opens on `http://127.0.0.1:4321`. Public docs live in `apps/docs-site/content/docs/`.

### Checks you will actually run

```bash
bun run check:quick        # Biome + architecture guards on changed files
bun run check              # lint + types + guards, before a PR
bun run test:pkg ai        # one package; `bun run test:pkg --list` shows names
```

Do not run bare `bun test`. On Windows it is the wrong runner; use `bun scripts/quality/run-vitest.mjs --run <file>` or `bun run test:pkg`.

Packaging, environment variables, and the lite/full flag: [Build Modes](docs/desktop/build-modes.en.md). Pull requests to this fork target `main`; the upstream [contribution guide](CONTRIBUTING.md) remains a reference for testing and review.
