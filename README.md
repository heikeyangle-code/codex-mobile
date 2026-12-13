# Codex for Android

[简体中文](README.zh-CN.md) | **English**

Native Android client and dual-system local Linux development environment for **OpenAI Codex** (`openai/codex` `rust-v0.177.4` & `wallentx/codex-termux` `rust-v0.177.4-termux`).

## Architecture Highlights

- **100% Upstream Codex Native**: Speaks the official `codex app-server` protocol (`rust-v0.177.4`) directly over authenticated loopback WebSocket (`ws://127.0.0.1` + `--ws-auth capability-token`), `stdio://` fallback, or paired Remote Daemon (`ws://`/`wss://`), with Queue/Steer, Goals, Composer Ghost Predictions, optimistic-lock unread sync, and authoritative post-reconnect reconciliation — zero parallel state machines.
- **Dual-System Runtime (`applicationId = "app.cdx"`)**:
  - **Ubuntu 24.04 Container** (`<files>/ubuntu`): 4 execution engines (**TAWCROOT v8**, **Proroot**, **PRoot**, **Chroot**) running official static musl `codex-aarch64-unknown-linux-musl`.
  - **Native Termux** (`<files>/tx`, `sideload28`): 16-byte ELF path relocation (`app.cdx/files/tx` ↔ `com.termux/files`) with physical sibling isolation from Ubuntu, running native Bionic `codex-aarch64-linux-android`.
- **Dual-Channel Model System**:
  - **Channel A (Codex Native, 0 Node.js)**: ChatGPT OAuth (Chrome Custom Tabs), Device Code login, OpenAI API Key, native rate limits, and native `/v1/responses` providers.
  - **Channel B (Extended Providers, lazy on-demand)**: Isolated `@earendil-works/pi-ai` local loopback `/v1/responses` true-streaming + multimodal SSE translation gateway with endpoint probing, silent capability completion, and automatic `config.toml` sync.
- **Three-Deck Adaptive Flagship Frontend**: Phone single-handed 3-Deck (Deck 0 Glass Drawer ↔ Deck 1 Thread Canvas + Floating 48dp Dynamic Capsule + 3-Layer Thumb Command Dock ↔ Deck 2 Engineering Workbench: Diff with Stage/Revert & Inline Annotations, Files/Ripgrep/ZIP Previewer, Multi-Tab 60fps PTY Terminal, Lazy Browser Annotate/Adjust) seamlessly scaling into Foldable 2-Pane and Tablet/Desktop 3-Pane layouts.
- **Late-2026 Android Optical & Haptic Stack**: Gradle 9.6.0, AGP 9.5.3 (`compileSdk 37.1`), Kotlin 2.4.21, Jetpack Compose BOM `2026.12.00` (Compose 1.13 + Material 3 1.5 Expressive), Navigation 3 (`1.2.2`), Haze 2.2 liquid glass, single-pass AGSL specular rim & viewport-clamped 112° shimmer, 4-tier S/A/B/C optical degradation, Android 16/17 PWLE wideband haptics, `Notification.ProgressStyle` Live Updates with lockscreen Approve/Decline, Quick Settings Tile, and 15 official `[tui] theme` presets.

## Documentation

- [Architecture Overview](docs/architecture.md)
- [Frontend UI/UX & Optical Design Specification](docs/frontend-design-spec.md)
- [Codex App Server Protocol](docs/protocol.md)
- [Dual-System & Runtime Engines](docs/runtime-engines.md)
- [Upgrading Upstream Codex](docs/upgrading.md)
- [Agent & Contributor Guardrails](AGENTS.md)

## Build & Verify

```bash
# Run JVM tests across protocol & core modules
./gradlew :codex-protocol:test :core-i18n:testDebugUnitTest :core-runtime:testDebugUnitTest :core-render:testDebugUnitTest :core-terminal:testDebugUnitTest :app:testDebugUnitTest

# Run gateway & lockfile checks
node gateway/pi-ai-responses-gateway/test.mjs
node tools/codex-upgrade-audit.mjs --verify-local

# Run static safety & architecture guards
python3 tools/check-nested-comments.py
bash tools/check-android-apis.sh
node tools/check-i18n.mjs
node tools/check-boundary.mjs
node tools/check-startup-perf.mjs
```

## License

Apache License 2.0 — see [LICENSE](LICENSE).
