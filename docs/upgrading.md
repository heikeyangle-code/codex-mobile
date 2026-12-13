# Upgrading Upstream Codex (`openai/codex` & `wallentx/codex-termux`)

Codex for Android is designed so upstream `openai/codex` releases (`rust-v0.178.x`, `rust-v0.179.x`, …) can be adopted cleanly and deterministically.

## 1. Single Source of Truth

All upstream pins live in one file: **`runtime.lock.json`** under the top-level `"codex"` and `"artifacts"` blocks:
- `codex.version` / `codex.upstreamTag` / `codex.termuxTag`
- `codex.linuxMusl` (`openai/codex` `codex-aarch64-unknown-linux-musl.tar.gz` + SHA-256)
- `codex.termuxAndroid` (`wallentx/codex-termux` `codex-aarch64-linux-android.tar.gz` + SHA-256)
- `codex.configSchemaSha256` matching `schemas/codex/<upstreamTag>/config-schema.json`

## 2. Standard Upgrade Workflow

1. **Check for newer upstream releases**:
   ```bash
   node tools/codex-upgrade-audit.mjs --check-remote
   ```
   Compares `runtime.lock.json` against the latest releases of `openai/codex` and `wallentx/codex-termux`.
2. **Download new `config-schema.json` and diff protocol changes**:
   ```bash
   gh release download rust-v<NEW> -R openai/codex --pattern 'config-schema.json' --dir schemas/codex/rust-v<NEW>
   ```
   Inspect changes in `codex-rs/app-server-protocol/src/protocol/` (`common.rs` and protocol modules) and `codex-rs/model-provider-info/src/lib.rs`.
3. **Update `:codex-protocol` & JVM contract tests**:
   - Add new `ClientRequest`, `ServerNotification`, `ServerRequest`, or `ThreadItemPayload` variants.
   - Run `./gradlew :codex-protocol:test` to verify round-trip serialization against real wire samples.
4. **Bump `runtime.lock.json` & verify locally**:
   ```bash
   node tools/codex-upgrade-audit.mjs --verify-local
   ```
   Also check if any Termux `proot` or Ubuntu `ports.ubuntu.com` `.deb` URLs rotated (`node tools/fetch-runtime.mjs --check-urls`).
5. **Run all local guards & push for full 6-job CI verification**:
   ```bash
   python3 tools/check-nested-comments.py
   bash tools/check-android-apis.sh
   node tools/check-i18n.mjs
   node tools/check-boundary.mjs
   node tools/check-startup-perf.mjs
   ./gradlew :codex-protocol:test :core-i18n:testDebugUnitTest :core-runtime:testDebugUnitTest :core-render:testDebugUnitTest :core-terminal:testDebugUnitTest :app:testDebugUnitTest
   ```
