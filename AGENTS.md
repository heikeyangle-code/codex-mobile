# AGENTS.md — Codex for Android v2 架构与防回退指南

**Codex for Android** (`applicationId = "app.cdx"`) 是官方 **OpenAI Codex** (`openai/codex` `rust-v0.177.4` + `wallentx/codex-termux` `rust-v0.177.4-termux`) 的 100% 原生 Android 前端与双系统移动开发环境。

```
Jetpack Compose (Material 3 1.5 Expressive + Navigation 3 + CodexTheme)
        │  Codex App Server Protocol v2 (ws://127.0.0.1 + capability-token / stdio://)
        ▼
Official Codex Binary (`codex app-server`, Rust — ZERO Node.js on Channel A)
   ├── Ubuntu 24.04 Container (PRoot / Proroot / TAWCROOT v8 / Chroot) → codex-aarch64-unknown-linux-musl
   └── Native Termux (`app.cdx/files/tx`, 16B ELF relocation, sideload28) → codex-aarch64-linux-android
        │
        └── [Channel B ONLY, lazy on-demand] Local 127.0.0.1 @earendil-works/pi-ai /v1/responses SSE Gateway
```

---

## 一、核心原则（严禁违背）

1. **100% Codex 原生化，绝不造并行状态机**：
   - 会话（`Thread`）、轮次（`Turn`）、执行项（`ThreadItem`）、审批（`ServerRequest`）、模型与额度、配置（`config.toml`）、MCP、Skills、Plugins、Apps、Review、Memory、Remote Control 一律直连官方 `codex app-server` v2 RPC。
   - 严禁回流任何 `app.pi`、`PiTheme`、`sdk-host`、`pi-extensions`、`Media3` 或 `Shizuku` 残留（由 `tools/check-boundary.mjs` 强门禁拦截）。
2. **以真实上游 `openai/codex` 源码与 Schema 为唯一事实源**：
   - `codex-app-server` 线协议**不发送也不期望 `"jsonrpc": "2.0"` 字段**；服务端通知顶层含 `"emittedAtMs"`；无通用 `$/cancelRequest`（取消走分域方法如 `turn/interrupt`）。
   - `WireApi` 仅支持 `responses`（`wire_api = "chat"` 已被上游移除）。
   - Android 无 root 环境下 `codex-linux-sandbox` 的 Bubblewrap 不可用，启动会话必须使用官方 `SandboxPolicy.ExternalSandbox`（配合 `approval_policy = "on-request"` 与可选 Guardian 自动审批 `approvals_reviewer = "auto_review"`），严禁写入已退役的 `approval_policy = "untrusted"`。
   - `CODEX_HOME` 在启动进程前必须已存在，并配置 `cli_auth_credentials_store = "file"`。
3. **双系统物理平级隔离（`app.cdx` 7 字节定长重定位）**：
   - `applicationId = "app.cdx"`（7 字节）→ `app.cdx/files/tx`（16 字节）与 `app.cdx/cache/tx`（16 字节），与 `app.cdx/files/ubuntu` 彻底平级隔离，杜绝目录嵌套与存储双计。
   - **严禁随意更改 `applicationId` 长度**，任何修改必须通过 `TermuxPaths.verifyRelocationInvariant()`（仅允许 6/7/8/10 字节，9 字节数学无解）。
4. **双通道模型架构严格隔离**：
   - **通道 A（Codex 原生）**：零 Node 依赖。直连官方 ChatGPT OAuth（Chrome Custom Tabs `127.0.0.1:1455`）、`chatgptDeviceCode`、OpenAI API Key、`account/rateLimits/read`、`model/list`、`modelProvider/*`、`config/value/write`。
   - **通道 B（扩展供应商）**：独立凭据与配置存储，按需懒启动本地 `127.0.0.1` `@earendil-works/pi-ai` `/v1/responses` 真流式 + 多模态 SSE 网关，并自动热同步至 `config.toml`。
5. **彻底中英双语（零半吊子硬编码）**：
   - 一切面向用户的文本必须经 `:core-i18n`（`CodexLocale` / `res/values/strings.xml` + `res/values-zh-rCN/strings.xml`）管理，支持「跟随系统 / English / 简体中文」零重启即时切换。`tools/check-i18n.mjs` 对缺失 key、占位符不一致与裸写文本零容忍。
6. **克制移动端优先设计 & 严禁上帝 ViewModel**：
   - 全部上游可用 RPC 必须有机融入 Codex 原生交互流（对话与执行流、线程侧边栏、工作区与真终端、双通道模型与精简设置/生态页），严禁堆砌原始 RPC 按钮调试墙。
   - 按领域拆分 Controller/Store，单个 `.kt` 状态控制文件严格 ≤ 600 行。

---

## 二、模块地图

| Gradle 模块 | 包名 / 职责 | 边界约束 |
|---|---|---|
| `:codex-protocol` | `app.codex.protocol.*` — 纯 Kotlin/JVM 协议模型、WS+STDIO 传输、分域 Client、`CodexStateReducer`、契约单测 | **零 Android 依赖** |
| `:core-i18n` | `app.codex.core.i18n.*` — 零重启双语控制器与系统/中/英切换 | 仅依赖 Android Core + Compose Runtime |
| `:core-runtime` | `app.codex.core.runtime.*` — Termux 16B 重定位、`TarExtractor`、Ubuntu 24.04 四引擎、`PersistentProcessSpawner`、`GuestTreeReaper`、双系统切换 | **零 UI / 零 Compose** |
| `:core-render` | `app.codex.core.render.*` — 零闪烁双路径 GFM Markdown、`RowHeightCache`、代码高亮、Diff/ANSI 解析、离线 MathJax 4 / Mermaid 12、`TailFollow`、`MemoryTrimmer` | **零硬编码主题**（由上层注入 `RenderStyle`） |
| `:core-terminal` | `app.codex.core.terminal.*` — Termux `libtermux.so` 真 PTY 60fps 终端 + `specialUse` 前台保活服务 + Android 16 `ProgressStyle` 实时进度通知 | 依赖 `:core-runtime` + `:core-i18n` |
| `:app` | `app.codex.*` (`applicationId = "app.cdx"`) — 全新 `CodexTheme`、Navigation 3、核心 4 屏、双通道模型管理、全系 Codex 原生卡片与审批抽屉 | 唯一应用入口 |
| `:benchmark` | `app.codex.benchmark.*` — 冷启动 Macrobenchmark | 仅测启动耗时 |

---

## 三、性能与稳定性硬门禁（严禁回退）

1. **冷启动 0 WebView / 0 Node（通道 A）**：
   - 严禁在 `CodexApplication.onCreate()` 初始化 `WebView`；`WebView.enableSlowWholeDocumentDraw()` 仅在首次真正需要富渲染 WebView 时懒调用。
   - 通道 A 永远不启动 Node.js 进程；`MainActivity.onCreate()` 必须在 `setContent {}` 前触发早启动 `boot()` 并保留并发保护。
2. **流式零抖动 & 滚动稳定性**：
   - 严禁对流式文本做时间节流；保留 `TailFollow` 与双路径零闪烁解析 + `RowHeightCache`。
   - 严禁在 `LazyColumn` 对话行内使用 `BoxWithConstraints` 或 `SubcomposeLayout`（包括 Diff 卡与 Mermaid 视图），一律使用 `LocalConfiguration.current.screenWidthDp`。
3. **进程存活**：
   - 一切 `tawcroot` 子进程拉起必须经 `PersistentProcessSpawner`（常驻单线程）或主线程，严禁在 `Dispatchers.IO` 直接 `ProcessBuilder.start()`（`PR_SET_PDEATHSIG` 绑定发起线程，IO 线程 60s 回收会导致子进程退出码 137）。
4. **统一内存裁剪**：
   - 所有进程级缓存必须注册到 `CodexMemoryTrimmer`（`onThreadReplaced` / `onTrimMemory` / `onLowMemory`）。
5. **打包铁律**：
   - 所有运行时压缩包一律命名为 `.tgz`（躲避 AGP `AssetItem` 静默 gunzip 陷阱），并在 `androidResources.noCompress` 中保留 `tgz/xz/tar/ttf`。
   - `packaging.jniLibs.useLegacyPackaging = true` + `android:extractNativeLibs="true"` 必须保留；`libtawcroot.so` 必须为静态非 PIE (`ET_EXEC`) arm64。

---

## 四、验证清单与 6 项 CI 门禁

| 检验项 | 本地命令 |
|---|---|
| 纯协议与全部模块 JVM 单测 | `./gradlew :codex-protocol:test :core-i18n:testDebugUnitTest :core-runtime:testDebugUnitTest :core-render:testDebugUnitTest :core-terminal:testDebugUnitTest :app:testDebugUnitTest` |
| 网关与锁文件升级契约 | `node gateway/pi-ai-responses-gateway/test.mjs && node tools/codex-upgrade-audit.mjs --verify-local` |
| 全部静态安全与架构守卫 | `python3 tools/check-nested-comments.py && bash tools/check-android-apis.sh && node tools/check-i18n.mjs && node tools/check-boundary.mjs && node tools/check-startup-perf.mjs` |
| GitHub Actions 全 6 项 CI | `JVM unit tests` · `Gateway & Lock Contract` · `Static safety guards` · `TAWCROOT v8 (NDK)` · `APK (sideload28)` · `APK (modern36)` |

升级上游 Codex 版本流程见 [`docs/upgrading.md`](docs/upgrading.md)。
