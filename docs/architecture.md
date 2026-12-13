# Codex for Android — System Architecture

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

## 3. Three-Deck Adaptive Frontend & Optical/Haptic Stack

Built on **Jetpack Compose BOM `2026.12.00` (Compose 1.13 + Material 3 1.5 Expressive)** + **Navigation 3 (`1.2.2`)** + **Haze 2.2 Liquid Glass** + single-pass **AGSL RuntimeShaders** + domain-split controllers (strictly ≤ 650 lines per controller):

- **Adaptive Spatial Topology**:
  - **Phone (`sw < 600dp`)**: Single-handed Three-Deck — **Deck 0** (`86%` Glass Navigation Drawer with Activity Inbox, Projects + Collapse All, Pinned, Recents + optimistic-lock unread blue dots) ↔ **Deck 1** (Central Thread Canvas + Floating `48dp` Top Dynamic Capsule with pull-down Command Palette + 3-Layer Floating Liquid Glass Thumb Command Dock) ↔ **Deck 2** (Fullscreen Multi-Tool Engineering Workbench).
  - **Foldable (`600dp ≤ sw < 840dp`)**: Dual-pane Split (Deck 1 + Deck 2 side-by-side + Deck 0 Drawer).
  - **Tablet / Android 17 Desktop (`sw ≥ 840dp`)**: Persistent 3-pane desktop topology (`275dp` Deck 0 + Deck 1 + Deck 2).
- **Deck 1 Execution Stream & Thumb Command Dock**:
  - All **19 upstream `ThreadItemPayload` variants** rendered with zero-throttle streaming Markdown/MathJax/Mermaid/Syntax/Diff cards, AGSL viewport-clamped 112° thinking shimmer (`onVisibilityChanged`-gated), Read Aloud (`TextToSpeech`), Fork/Reuse long-press menu, and Side Chat scratchpad.
  - High-elevation Glass Approval Callout (`CommandExecution`, `FileChange`, `ToolUserInput`, `McpElicitation`, `Permissions`) featuring anti-misclick double-confirm for destructive commands and one-step **Decline & Steer**.
  - 3-Layer Thumb Command Dock: Goal/Plan wavy progress & Swipe-to-Steer Queue bar, Precision Model & Stepped Reasoning Slider (`Instant → Ultra` + `∞ Persistent` + Circular Token Gauge), Ghost Predictions, Live Dictation waveform, and Embedded Photo Picker.
- **Deck 2 Engineering Workbench**:
  - **Code Review Diff**: Unstaged / Staged / Last Turn scopes, wrap & collapse-tests toggles, swipe-right Stage / swipe-left Revert, and line `+` **Inline Annotations** batched into a single Agent prompt.
  - **Files & Artifact Previewer**: Breadcrumbs, ripgrep fuzzy filter, syntax-highlighted code viewer/editor with `:lineNumber` highlight, and in-memory ZIP stream inspector.
  - **Multi-Tab 60fps PTY Terminal**: `:core-terminal` Termux `TerminalView` + extra-key bar.
  - **Lazy Browser & Annotate/Adjust**: Zero-cold-start `WebView` with DOM element picker, visual style adjustment target bar, and direct Deck 1 Composer injection.
- **4-Tier Optical Degradation & Wideband Haptics**:
  - Automatically adapts across **Tier S** (API 36+ full Haze 2.2 liquid glass + AGSL rim/shimmer + PWLE `BasicEnvelopeBuilder` / `WaveformEnvelopeBuilder`), **Tier A** (API 33–35), **Tier B** (API 31–32), and **Tier C** (API 26–30 / Reduce Blur / Thermal / Low-RAM opaque neutral charcoal `#141414`–`#343434`), with independent Reduce Motion & Shimmer toggles and 15 official `[tui] theme` presets + AMOLED pure black option.
- **Android 16/17 System Integration**: `Notification.ProgressStyle` Live Updates with lockscreen Approve/Decline actions, `CodexAppshotTileService` Quick Settings Tile, `codex://` deep links, `ACTION_SEND` share receiver, and `onResume` authoritative reconnect reconciliation.

