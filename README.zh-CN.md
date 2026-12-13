# Codex for Android

**简体中文** | [English](README.md)

面向 **OpenAI Codex**（`openai/codex` `rust-v0.177.4` 与 `wallentx/codex-termux` `rust-v0.177.4-termux`）的 100% 原生 Android 客户端与双系统本地 Linux 开发环境。

## 架构亮点

- **百分百对齐上游 Codex 原生协议**：直连官方 `codex app-server`（`rust-v0.177.4`），支持本地回环鉴权 WebSocket（`--ws-auth capability-token`）、`stdio://` 回退与远程配对守护进程（Mode B/C），原生接入排队与插队引导（Queue/Steer）、长时目标（Goal）、输入幽灵预测（Predictions）、乐观锁未读蓝点同步与断线权威对账，绝不造并行状态机。
- **双系统物理平级隔离（`applicationId = "app.cdx"`）**：
  - **Ubuntu 24.04 容器**（`<files>/ubuntu`）：内置四引擎容器（**TAWCROOT v8** / **Proroot** / **PRoot** / **Chroot**），运行官方静态 musl `codex-aarch64-unknown-linux-musl`。
  - **原生 Termux**（`<files>/tx`，`sideload28` 专享）：采用 7 字节包名精确 16 字节 ELF 重定位（`app.cdx/files/tx` ↔ `com.termux/files`），与 Ubuntu 物理目录彻底平级隔离，零 PRoot 开销运行原生 Bionic `codex-aarch64-linux-android`。
- **双通道模型架构**：
  - **通道 A（Codex 原生，零 Node.js）**：原生支持 ChatGPT OAuth（Chrome Custom Tabs 回调）、Device Code 登录、OpenAI API Key、官方额度查询与原生 `/v1/responses` 供应商。
  - **通道 B（扩展供应商，按需懒启动）**：独立隔离的本地 `127.0.0.1` `@earendil-works/pi-ai` `/v1/responses` 真流式 + 多模态 SSE 翻译网关，支持端点探测、静默能力自动补全与 `config.toml` 自动同步。
- **三甲板自适应旗舰前端**：手机单手三甲板（Deck 0 玻璃抽屉 ↔ Deck 1 中央画布 + 48dp 动态胶囊下拉命令面板 + 三层悬浮拇指指令舱 ↔ Deck 2 工程工作台：Diff 审查/暂存回滚/批量行内批注、文件树/ripgrep/ZIP 预览、多标签 60fps 终端、懒加载浏览器元素批注与调参），在大折叠屏和平板/桌面模式下无缝演进为双栏与三栏工作台。
- **2026 年末顶级光学质感与系统集成**：Gradle 9.6.0、AGP 9.5.3（`compileSdk 37.1`）、Kotlin 2.4.21、Jetpack Compose BOM `2026.12.00`（Compose 1.13 + Material 3 1.5 Expressive）、Navigation 3（`1.2.2`）、Haze 2.2 液态毛玻璃、单通道 AGSL 1px 高光描边与视口安全 112° 扫光、Tier S/A/B/C 四级自适应降级、Android 16/17 PWLE 宽频线性马达触感、`ProgressStyle` 锁屏实时进度与一键审批通知、快捷设置瓷贴与 15 套官方主题预设。

## 技术文档

- [系统架构设计](docs/architecture.md)
- [旗舰前端 UI/UX 与光学质感设计规范](docs/frontend-design-spec.md)
- [Codex App Server 协议设计](docs/protocol.md)
- [双系统与四引擎运行原理](docs/runtime-engines.md)
- [上游 Codex 升级手册](docs/upgrading.md)
- [架构守卫与开发规范](AGENTS.md)

## 本地验证

```bash
# 运行全部模块 JVM 单元测试
./gradlew :codex-protocol:test :core-i18n:testDebugUnitTest :core-runtime:testDebugUnitTest :core-render:testDebugUnitTest :core-terminal:testDebugUnitTest :app:testDebugUnitTest

# 运行网关与锁文件校验
node gateway/pi-ai-responses-gateway/test.mjs
node tools/codex-upgrade-audit.mjs --verify-local

# 运行静态安全、双语、边界与冷启动守卫
python3 tools/check-nested-comments.py
bash tools/check-android-apis.sh
node tools/check-i18n.mjs
node tools/check-boundary.mjs
node tools/check-startup-perf.mjs
```

## 开源协议

基于 Apache License 2.0 协议发布，详见 [LICENSE](LICENSE)。
