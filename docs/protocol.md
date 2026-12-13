# Codex App Server Protocol v2 (Android Integration Contract)

Target upstream release: **`openai/codex` `rust-v0.177.4`** (verified against `codex-rs/app-server-protocol` and `codex-rs/app-server-transport`).

## 1. Wire Framing Rules

Per `codex-rs/app-server-protocol/src/rpc.rs`:
- **No `"jsonrpc": "2.0"` field**: Codex App Server neither emits nor expects `"jsonrpc": "2.0"`.
- **Untagged message envelope**:
  - Request: `{"id": 1, "method": "initialize", "params": {...}}`
  - Response: `{"id": 1, "result": {...}}`
  - Error: `{"id": 1, "error": {"code": -32600, "message": "...", "data": ...}}`
  - Notification: `{"method": "item/agentMessage/delta", "params": {...}, "emittedAtMs": 1734000000000}`
- **No generic `$/cancelRequest`**: Cancellation is domain-specific (`turn/interrupt`, `account/login/cancel`, `command/exec/terminate`, `process/kill`, `thread/search/cancel`).
- **Overload handling**: Error code `-32001` (`OVERLOADED`) indicates transient ingress saturation (128-slot queue); clients apply exponential jitter retry.

## 2. Transports

1. **Primary (Foreground Service Daemon)**: `ws://127.0.0.1:<ephemeral>` launched with:
   ```text
   codex app-server --listen ws://127.0.0.1:<port> --ws-auth capability-token --ws-token-file <0600-token-file>
   ```
   - `Authorization: Bearer <token>` verified via constant-time SHA-256.
   - Omit `Origin` header (server rejects any request with `Origin` using HTTP 403).
   - Survives Activity recreation / backgrounding; reconnecting clients call `initialize` → `thread/loaded/list` → `thread/resume` to atomically rejoin active turns (replaying unfinished items + pending approvals).
2. **Fallback & Pure JVM Tests**: `stdio://` (newline-delimited JSONL).

## 3. Handshake & Capabilities

1. Client sends `initialize` with `clientInfo` (`name = "codex-android"`, `version`) and `capabilities`:
   - `experimentalApi = true` (required for `thread/turns/list`, `thread/items/read`, `collaborationMode/list`, `project/*`, `memory/*`, `remoteControl/*`, `plugin/search`, `process/*`, etc.)
   - `requiredHumanApproval = true`
   - `optOutNotificationMethods` (optional suppression list)
2. Server replies with `InitializeResponse { userAgent, codexHome, platformFamily, platformOs }`.
3. Client emits `initialized` notification.

## 4. Core Protocol Domains Covered by `:codex-protocol`

- **Threads & Paginated History**: `thread/{start,resume,fork,revert,compact/start,archive,unarchive,delete,unsubscribe,list,loaded/list,read,turns/list,items/list,items/read,metadata/list,name/set,goal/*,queue/*,attachment/*,section/*,search*,memory/*,shellCommand,approveGuardianDeniedAction,backgroundTerminals/*}`
- **Turns & Review**: `turn/{start,steer,interrupt,settings/update}`, `review/start`
- **All 19 `ThreadItemPayload` Variants**: `userMessage`, `hookPrompt`, `agentMessage`, `functionCallOutput`, `plan`, `reasoning`, `commandExecution`, `fileChange`, `mcpToolCall`, `dynamicToolCall`, `collabAgentToolCall`, `subAgentActivity`, `webSearch`, `imageView`, `sleep`, `imageGeneration`, `enteredReviewMode`, `exitedReviewMode`, `contextCompaction`
- **All 8 v2 `ServerRequest` Variants**: `item/commandExecution/requestApproval`, `item/fileChange/requestApproval`, `item/permissions/requestApproval`, `item/tool/requestUserInput`, `mcpServer/elicitation/request`, `item/tool/call`, `account/chatgptAuthTokens/refresh`, `attestation/generate`
- **Auth, Models & Config**: `account/*` (`chatgpt`, `chatgptDeviceCode`, `apiKey`, `rateLimits/read`, `usage/read`), `model/list`, `modelProvider/*`, `config/{read,value/write,batchWrite}`, `configRequirements/read`, `collaborationMode/list`, `permissionProfile/list`, `experimentalFeature/*`
- **Workspace & Ecosystem**: `fs/*`, `fuzzyFileSearch*`, `gitDiffToRemote`, `skills/*`, `mcpServer*`, `plugin/*`, `marketplace/*`, `app/*`, `hooks/list`, `project/*`, `remoteControl/*`, `command/exec*`, `process/*`, `server/diagnostics`, `feedback/save`.
