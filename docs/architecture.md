# Codex for Android v2 — System Architecture

## 1. Design Philosophy

Codex for Android (`applicationId = "app.cdx"`) is engineered as a **first-party-grade native Android client** for `openai/codex`:

1. **Zero Parallel State Machines**: The official Rust `codex app-server` owns threads, turns, items, approvals, Guardian auto-review, `config.toml`, credentials (`auth.json`), MCP servers, skills, plugins, apps, memory, and paginated history. Android is a clean, reactive native UI + dual-system host.
2. **Strict Module Isolation**: Pure kernels live in dedicated Gradle library modules (`:core-i18n`, `:core-runtime`, `:core-render`, `:core-terminal`, `:codex-protocol`) with hard architectural guards (`tools/check-boundary.mjs`) preventing UI/business logic leakage.
3. **Dual-System Native Execution**:
   - **Ubuntu 24.04 Container** (`<files>/ubuntu`): runs official static musl `codex-aarch64-unknown-linux-musl` under 4 container engines (`TAWCROOT v8`, `Proroot`, `PRoot`, `Chroot`), working on both `modern36` and `sideload28`.
   - **Native Termux** (`<files>/tx`, `sideload28` only): 7-byte package ID (`app.cdx`) maps 16-byte ELF markers `com.termux/files` → `app.cdx/files/tx` and `com.termux/cache` → `app.cdx/cache/tx`, giving 100% physical sibling isolation from `<files>/ubuntu` and native Bionic performance with `wallentx/codex-termux`.
4. **Dual-Channel Model System**:
   - **Channel A (Codex Native, 0 Node.js)**: ChatGPT OAuth (Chrome Custom Tabs loopback `127.0.0.1:1455` / `1457`), ChatGPT Device Code (`chatgptDeviceCode`), OpenAI API Key, rate limits, and native `/v1/responses` providers.
   - **Channel B (Extended Providers, lazy on-demand)**: For Anthropic, Gemini, OpenAI Chat Completions, DeepSeek, Ollama, OpenRouter, etc. (needed because upstream Codex removed `wire_api = "chat"`). Lazily spawns an isolated local `127.0.0.1` `@earendil-works/pi-ai` true-streaming + multimodal `/v1/responses` SSE gateway and syncs provider definitions into `config.toml`.

## 2. Android Sandbox & Execution Security

In upstream `openai/codex` `rust-v0.177.4`, `codex-linux-sandbox` requires Bubblewrap (`bwrap`) for `read-only` and `workspace-write` (legacy Landlock fallback panics). Unprivileged Android kernels reject `unshare(CLONE_NEWUSER)` and `mount()`.

Accordingly, Codex for Android follows upstream's explicit external-container path (`codex-rs/sandboxing/src/policy_transforms.rs`):
- Pass `SandboxPolicy::ExternalSandbox` (selecting `SandboxType::None`, relying on Android UID + PRoot/TAWCROOT isolation).
- Enforce interactive safety via `approval_policy = "on-request"` and optional Guardian Auto-Review (`approvals_reviewer = "auto_review"`).
- Never write the retired `approval_policy = "untrusted"` into `config.toml`.
- Always create `$CODEX_HOME` before spawning `codex` and set `cli_auth_credentials_store = "file"`.

## 3. Navigation & 4-Screen Information Architecture

Built on **Jetpack Compose BOM `2026.12.00` (Material 3 1.5 Expressive)** + **Navigation 3 (`1.2.2`)** + domain-split controllers (strictly ≤ 600 lines per controller):

1. **Conversation & Execution Stream**: Full native rendering of all 19 upstream `ThreadItemPayload` variants, streaming zero-throttle Markdown/MathJax/Mermaid/Syntax/Diff cards, interactive `ApprovalSheet` / `UserInputSheet` / MCP Elicitation drawers, and floating `Composer` (Model, Reasoning Effort, Collaboration Mode `Default|Plan`, Service Tier, `@file` fuzzy mentions, `$skill` triggers, multimodal images, `turn/steer` & `turn/interrupt`).
2. **Thread Drawer & Search**: Project-grouped threads, search, archive/unarchive, fork, revert (`thread/revert`), compact, sections, and live background-running status with automatic `thread/resume` replay.
3. **Workspace & Native Terminal**: Workspace directory switcher, Git diff & file browser (`fs/*`), and persistent multi-tab 60fps Termux `TerminalView` + `libtermux.so` PTY synchronized to the active dual system.
4. **Dual-Channel Models & Settings**: Native Channel A login/quotas, Channel B extended provider probing & silent capability completion, dual-system & 4-engine switching, MCP/Skills/Plugins/Apps/Hooks/Memory/Remote Control management, Android battery optimization & Phantom Process Killer guidance, and validated `config.toml` editor.

## 4. Phased Delivery Roadmap

- **Phase 0 (Foundation)**: Archive `archive/legacy-v1`, wipe legacy repo, establish 7-module Gradle layout, extract theme-free `:core-i18n`, `:core-runtime`, `:core-render`, `:core-terminal`, land fresh `CodexTheme` + Phase 0 dual-system shell + real terminal + 6-job CI green.
- **Phase 1 (Protocol & Runtime Host)**: Full `:codex-protocol` v2 client/reducer/contract suite against `rust-v0.177.4` + `CodexRuntimeHost` (WS capability-token + STDIO fallback + FGS reconnect replay).
- **Phase 2 (Dual-Channel Models & Gateway)**: Complete Channel A auth/quotas/providers + rewritten true-streaming multimodal `@earendil-works/pi-ai` `/v1/responses` SSE gateway + endpoint probe & silent capability enrichment.
- **Phase 3 (Native 4-Screen Codex UI)**: Full 19-item transcript rendering, approval/elicitation drawers, composer, thread drawer, workspace/diff, ecosystem & settings screens, `config.toml` editor.
- **Phase 4 (Performance & Release Hardening)**: `CodexMemoryTrimmer` verification, cold-start/scroll benchmark & guards, full bilingual audit, dual APK (`sideload28` + `modern36`) release readiness.
