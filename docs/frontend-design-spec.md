# **OpenAI Codex 桌面端全量像素级 UI/UX 逆向拆解与开源 Codex CLI 旗舰安卓客户端架构报告**

截至 2026 年 12 月中旬，OpenAI Codex 桌面端已从早期独立应用演进为深度整合进 **ChatGPT 统一桌面端**（桌面版本 26.1204 / 26.1209，底层捆绑开源 Rust 引擎 codex-cli rust-v0.177.4，默认模型 GPT-6.3 Astra）的多智能体工程指挥中心。结合第三方安装包逆向拆解与官方问题追踪记录，其技术本质是一个**三层异构进程架构**：Electron 渲染层（v26.608 逆向测得 Electron 42.1 / React 19.2 / Tailwind v4 / Radix UI / Framer Motion 12，至 2026 年底 Chromium / Codex Framework 已演进至 150–158）作为无状态 UI 壳层，Node.js 主进程承载集中式 IPC 处理器（早期 v26.212 逆向录得 70 组方法）、SQLite 调度库与伪终端，而底层 Rust codex 二进制程序（v26.608 实测 197 MB）以 app-server JSON-RPC 守护服务模式掌控所有智能体循环、沙盒策略、Git 工作树与 MCP 协议。本报告第一部分基于截止 2026 年 12 月 12 日的官方文档、更新日志、第三方拆解与生产级缺陷追踪，按七大维度对 Codex 桌面端进行全量盘点；第二部分据此为基于开源 Codex CLI 的原生安卓客户端提供完整架构、无损交互映射与基于 **Android 17（API 37）+ Jetpack Compose 1.13 \+ Material 3 Expressive 1.5.0 \+ Navigation 3 1.2.2 \+ AGSL 着色器 \+ 宽频线性马达包络触感**的工程落地规范。  
需要预先明确三项证据边界与架构前提：第一，Codex 桌面端 Electron 前端闭源，因此诸如 \--blur-lg 的具体像素半径、Framer Motion 组件内部弹簧 stiffness/damping 常量、部分面板最小/最大拖拽像素阈值以及 backdrop-filter 是否附加显式饱和度补偿等私有参数未在公开包文本中披露，文中涉及此类未公开参数时均明确标示实测边界，并对第三方 1:1 复刻规范给出的参考度量作明确来源标注而非混同为官方常量；第二，桌面端在 2026 年 11 月中旬（26.1111+）通过 Statsig 特性门控（bottomPanelRemoved）隐藏了独立底部终端面板并将终端收敛至右侧多标签工作台，报告将完整还原最新默认拓扑与历史演进差异；第三，手机端无法原生接管其他桌面操作系统 GUI 应用，因此本安卓设计采用 **Peer Client 三模融合架构**（Android 16/17 AVF 端侧 Linux 虚拟机 \+ 远程配对宿主机 codex app-server daemon \+ Codex Cloud），在端侧与跨端协同中实现桌面端 100% 功能无损闭环。

## **第一部分：Codex 桌面端（截止 2026 年 12 月最新版）全量像素级 UI/UX 逆向拆解**

### **1. 全局信息架构（IA）与空间拓扑（Spatial Topology）**

2026 年 7 月 9 日（26.707）起，独立版 Codex 桌面端正式并入统一的 ChatGPT 桌面应用（macOS 包标识仍沿用 com.openai.codex，并允许 macOS 用户保留独立 Codex 图标或将 Codex 设为默认启动视图）。全局顶层围绕持久化线程（Thread-First）**与**多执行平面（Local / Worktree / SSH / Cloud）构建复合工作台。在顶栏模式选择器中，用户可在 **ChatGPT**（其输入框上方再细分 Chat 与 Work 双态）与 **Codex** 模式间切换；切入 ChatGPT 模式时，集成终端、文件树与代码 Diff 面板会被主动隐藏，而在 Codex 模式下完整解锁工程面板。同时，桌面端在 2026 年下半年进一步聚合了 Code Review（PR 审查收件箱）、Activity（跨线程待办聚合视图）、Scheduled（定时自动化任务收件箱）、Plugins（统一插件与技能目录），以及同壳生态模块 Dots（常驻异步数字分身）、Space（协作页面空间）与 Sites（一键发布站点）。

#### **1.1 宏观框架、层级视图与空间分配约束**

Codex 桌面端的空间层级分为**一级窗口外壳、二级主辅工作区与三级内容面板**，同时支持 WindowContext 驱动的多窗口独立运行（每个 IPC 请求携带窗口 origin 参数实现按窗隔离），以及从主窗口弹出的独立 Pop-out 对话窗。由于前端闭源，各栏绝对最小/最大像素阈值未见官方披露，但结合实机包提取、官方更新日志与第三方 1:1 复刻规范（aiuo.net），各区域核心尺寸与实测边界如下：

| 空间区域 | 视图层级 | 实测尺寸与比例特征 | 缩放阈值与约束机制 | 关键演进与已暴露边缘细节 |
| :---- | :---- | :---- | :---- | :---- |
| **顶部统一标题栏（Shell Chrome）** | 一级外壳 | 官方 macOS 主包硬编码高度 **46pt**，红绿灯直径 14pt，偏移 {x: 16, y: 16} | 宽度随窗口自适应；无底部分隔线，与画布连续融合；第三方 1:1 规范参考值记录工具栏按钮 28×28px、间距 4px、右侧预留 44px 面板切换安全通道 | Windows 实测拖拽标题栏移动非最大化窗口时，偶发窗口宽高异常跳变；Linux 独立弹出窗顶栏因控件拥挤几乎无空白可拖拽区 |
| **左侧导航侧边栏（Left Sidebar）** | 一级导航 | 第三方 1:1 复刻规范测得默认宽约 275px、单行节奏 28–32px | 2026 年 5 月 31 日起开放边缘拖拽缩放并持久化；窗口缩窄至阈值时自动收起隐藏；支持锁定（Pinned）与非锁定悬停浮层态 | Windows 窄滚动条与侧栏缩放分割线热区重叠导致拖动滚动条误变宽；Windows 非锁定态下曾发生顶栏叠加层遮挡 New Thread 与设置页 Back to app 点击热区；macOS 实测侧栏宽度落入 625px–825px 区间时曾导致主区右侧历史刻度消失 |
| **中央主工作区（Thread Canvas）** | 二级主区 | 占据剩余中心弹性宽度，内置居中对话流与悬浮底部输入托盘 | 右缘内置对话历史微缩导航刻度（白色细矩形）；文件编辑器/预览顶部提供路径面包屑导航（Breadcrumb）并支持右键菜单 | 规划模式确认面板中，当右侧栏拉宽挤压左侧栏时，长文本输入框曾因嵌套 Flex 缺 min-height: 0 溢出视口外 |
| **右侧辅助工作台（Right Workbench）** | 二级辅区 / 三级多标签 | 与主区形成 Split view，经 ⌘⇧B 在 Full view / Split view / Hidden tabs 间循环，或 ⌘⇧F 独占全屏 | 支持拖拽分割线调宽；标签栏与附件栏均支持鼠标滚轮横向滚动；支持对单标签右键 Move to left pane | 三项实测边界：① 右侧浏览器宽度为全局共享而非按项目独立保存；② 点击生成图预览会自动撑大右栏破坏用户宽度偏好；③ 鼠标贴近窗口右缘曾自动滑出右栏导致选字/点复制按钮高频误触 |
| **底部停靠面板（Bottom Panel）** | 历史二级辅区（已门控移除） | 历史上通过 app-shell:bottom-panel-height 保存高度并以 ⌘J / Ctrl+J 开关 | 原支持终端、文件与浏览器在底部多标签停靠并垂直拖拽调高 | **重要架构变更（2026 年 11 月 26.1111+）**：Statsig 特性开关 1024769207（bottomPanelRemoved）隐藏了 Toggle Bottom Panel 与 Default terminal location，强制所有终端迁入右侧栏，且 ⌘J 快捷键残留冲突 |
| **独立浮窗、画中画态与系统层（Overlays）** | 跨应用层级 | 悬浮宠物与无宠物极简 **Mini** 控制条置顶浮于全桌面之上（可缩放与拖动位置，承载移动端/桌面端轻量画中画伴随态） | 插件支持经 window.openai.requestDispla\[span\_10\](start\_span)\[span\_10\](end\_span)\[span\_13\](start\_span)\[span\_13\](end\_span)yMode({mode:"fullscreen"}) 在内联与全屏间切换 | Linux Wayland/XWayland 下宠物透明窗口曾膨胀至 1128×2129px 误拦截下层点击；插件切全屏后偶发隐藏空白需微调窗口宽度唤醒 |

#### **1.2 导航路由、多项目组织与工作树（Worktree）编排**

前端路由基于 **React Router 7.13.1**，状态由 **Jotai 2.19 \+ @preact/signals \+ TanStack Query 5.90** 驱动，界面偏好持久化至 \~/.codex/.codex-global-state.json（electron-persisted-atom-state）及双进程独立 SQLite 数据库（主进程 better-sqlite3 管 UI/定时任务/收件箱，Rust 进程 sqlx-sqlite 管线程与记忆，以 automation\_runs.thread\_id 关联避免跨进程锁表）。  
左侧导航栏按**项目（Projects）**、**置顶（Pinned）**、**最近对话（Recents）与功能收件箱（Activity / Code Review / Scheduled / Plugins）组织内容。项目既涵盖云端 ChatGPT Projects（内分 Chats 对话区与 Sources 文件来源区），也涵盖绑定本地磁盘目录的 Local Projects。本地项目支持经 Edit project \-\> Add folder 挂载多个文件夹**，并通过 Make primary 选定唯一主目录：Codex 的 Git 操作、工作树创建以及 AGENTS.md、技能、config.toml 自动发现严格锚定主目录，次级目录开放文件搜索与读写，而审查面板可跨所有挂载仓库统一汇总变更。2026 年 12 月（26.1209）在侧栏 Projects 菜单新增了 Collapse all projects，一键折叠所有项目下的子对话。不属于任何项目的对话归入 Recents（社区缺陷反馈中观察到解绑态 Recents 列表上限为 50 条）。需要注意三项边界隔离规则：第一，普通 ChatGPT 对话不会混入 Codex 侧栏（通过 New chat 右侧 Quick chat 图标 ⌘⌥N 发起，或手动将现有 ChatGPT 对话并入 Codex）；第二，基于账户 PIN 的 **Locked Chats** 仅支持云端 Chat/Work，本地 Codex 对话不支持锁定；第三，终端 CLI 发起的会话仅在对应文件夹被添加进桌面项目列表后才会在左侧栏可见。  
在并行线程与 Git 工作树（Worktree）路由上，Codex 将 Git 仓库而非普通子目录视作上下文边界。新建对话输入框下方提供执行平面切换：**Local**（直接操作主检出）、**Worktree**（在 \$CODEX\_HOME/worktrees 下基于所选分支或含未暂存改动的当前分支生成隔离 detached HEAD 副本）、**SSH**（远程主机，当前每远程项目限单目录）与 **Cloud**（可复用云端沙盒）。工作树对话顶栏提供三大高频动作：**Create branch here**（一键赋予分支名与前缀如 codex/）、**Open**（调用外部 IDE 打开该工作树目录，SSH 项目菜单含 Download a copy 保存至本机 Downloads）以及 **Hand off**（自动化执行底层 Git 迁移，将对话与代码安全切换于 Local 与 Worktree 之间，避免触发 Git 同分支双检出冲突）。工作树初始化自动按仓库根目录 .worktreeinclude（.gitignore 语法）复制 .env 等受忽略的本地配置并无条件同步 AGENTS.override.md；系统默认保留最近 **15 个**托管工作树，对置顶对话、运行中对话及永久标记工作树豁免自动清理。在单线程内部，用户可拉起 **Side Chat**（Ctrl+Alt+S）旁路发问而不污染主线程，0.177.0 起在主对话、Side Chat 与指挥中心任务间切换可无损保留实时流式输出与编辑器状态。

#### **1.3 全局效率、命令面板、快捷键全集与焦点无障碍流**

全局命令面板基于 **cmdk 1.1.1**，经 ⌘K / ⌘⇧P（Windows/Linux 为 Ctrl+K / Ctrl+Shift+P）唤起，统一承载命令执行、历史对话搜索与视图切换；项目文件快速跳转独立绑定 ⌘P / Ctrl+P。在 Settings \> Keyboard Shortcuts 中支持按命令名检索或切入按键捕获模式（keystroke mode）直接按键查绑，自定义改键持久化于 \~/.codex/keybindings.json。此外，编辑器与终端内置 **Vim 模式**（0.177.0 新增 3w/2dd 等数字乘数及 P/X/S 普通模式键位），智能体指挥中心支持 Shift+Up/Shift+Down 跨任务组跳转。  
下表汇总截止 2026 年 12 月官方文档、日志与实测披露的全平台默认快捷键：

| 功能分组 | 动作名称 | macOS 默认快捷键 | Windows 默认快捷键 | Linux 默认快捷键 |
| :---- | :---- | :---- | :---- | :---- |
| **全局导航** | 打开命令面板（Command Menu） | ⌘ \+ ⇧ \+ P / ⌘ \+ K | Ctrl \+ Shift \+ P / Ctrl \+ K | Ctrl \+ Shift \+ P / Ctrl \+ K |
| **全局导航** | 打开设置 / 快捷键表 | ⌘ \+ , / ⌘ \+ / | 文档摘录显示 Ctrl（完整组合可在设置表查看） | Ctrl \+ , / Ctrl \+ / |
| **全局导航** | 打开本地文件夹（Codex & Work） | ⌘ \+ O | 文档未单列（可经设置自定义） | Ctrl \+ O |
| **全局导航** | 历史后退 / 前进 | ⌘ \+ \[ / ⌘ \+ \]（含鼠标侧键） | 鼠标侧键 / 自定义 | Ctrl \+ \[ / Ctrl \+ \]（含鼠标侧键） |
| **全局导航** | 顺序切换工作区/对话/Codex | 可于 Navigation 自定义数字键 | 可于 Navigation 自定义数字键 | Alt \+ 1 / Alt \+ 2 / Alt \+ 3 |
| **全局导航** | 切换 Activity 待办视图 | ⌘ \+ ⌥ \+ U | Ctrl \+ Alt \+ U | Ctrl \+ Alt \+ U |
| **面板与字体** | 折叠/展开左侧栏 | ⌘ \+ B / ⌘ \+ ⇧ \+ S | 可在设置自定义 | Ctrl \+ B / Ctrl \+ Shift \+ S |
| **面板与字体** | 搜索文件 / 切换文件树 / 打开 Review | ⌘ \+ P（后两项文档未单列 macOS 默认键） | Ctrl+P / Ctrl+Shift+E / Ctrl+Shif\[span\_43\](start\_span)\[span\_43\](end\_span)t+G | Ctrl+P / Ctrl+S\[span\_44\](start\_span)\[span\_44\](end\_span)hift+E / Ctrl+Shift+G |
| **面板与字体** | 切换底部面板（26.1111 起受门控隐藏） | ⌘ \+ J | Ctrl \+ J | Ctrl \+ J |
| **面板与字体** | 切换集成终端 / 清空终端 | ⌃ \+ \\\`\` / ⌃ \+ L（注：命令参考亦列 ⌘+K，终端文档注明 ⌘+K\` 开命令面板） | Ctrl \+ \\\`\` / Ctrl \+ L或Ctrl \+ K\` | Ctrl \+ \\\`\` / Ctrl \+ L或Ctrl \+ K\` |
| **面板与字体** | 循环工作区布局 / 独占全屏 / 对话与标签互切 | ⌘ \+ ⇧ \+ B / ⌘ \+ ⇧ \+ F / 文档未单列 | Ctrl+Shift\[span\_38\](start\_span)\[span\_38\](end\_span)+B / Ctrl+Shift+F / Ctrl+Alt+B | Ctrl+Shift+B / Ctrl+Shift+F / Ctrl+Alt+B |
| **面板与字体** | 增大 / 减小 / 重置字号 | ⌘ \+ \+ / ⌘ \+ \- / ⌘ \+ 0 | 支持小键盘与主键盘缩放 | Ctrl \+ \+(=) / Ctrl \+ \- / Ctrl \+ 0 |
| **对话管理** | 新建 / 独立 / Quick Chat / 临时对话 | ⌘N(⌘⇧O) / ⌘⌥O / ⌘⌥N / ⌘⇧N | Ctrl+N(Ctrl+Shift+O) / Ctrl+Alt+O / Ctrl+Alt+N / Ctrl+Shift+N | 同 Windows（可自定义） |
| **对话管理** | 归档 / 标为未读 / 清除全部未读 | ⌘⇧A / ⌘⇧B（官方表与循环布局同键） / ⇧+Esc | Ctrl+Shift+A / Ctrl+Shift+U / Shift+Esc | Shift \+ Esc（其余可自定义） |
| **对话管理** | 置顶 / 重命名 / Side Chat / 搜索对话 | 菜单及自定义 | Ctrl+Alt+P / Ctrl+Alt+R / Ctrl+Alt+S / Win+Shift+D | Super+Shift+D 运行环境动作 1 |
| **浏览器与复制** | 新建浏览器标签 / 聚焦地址栏或跳行 | ⌘ \+ T / ⌘ \+ L | Ctrl \+ T / Ctrl \+ L | Ctrl \+ T / Ctrl \+ L |
| **浏览器与复制** | 浏览器后退 / 前进 / 刷新 / 强刷 | ⌘← / ⌘→ / ⌘R / ⌘⇧R | Alt+← / Alt+→ / Ctrl+R / Ctrl+Shift+R | Alt+← / Alt+→ / Ctrl+R / Ctrl+Shift+R |
| **浏览器与复制** | 切换浏览器批注模式 / 外部扩展侧栏 | ⌘ \+ ⇧ \+ . | Ctrl \+ Shift \+ . | Ctrl \+ Shift \+ . |
| **浏览器与复制** | 复制目录或 URL / 对话路径 / 对话深链 | ⌘⇧C / ⌘⌥⇧C / ⌘⌥L | Ctrl+Shift+C / Ctrl+Alt+Shift+C / Ctrl+Alt+L | Ctrl+Shift+C / Ctrl+Alt+Shift+C / Ctrl+Alt+L |
| **系统级唤醒** | 抓取 Appshot（双键齐按） / 唤起宠物 | ⌘ \+ ⌘ / Option \+ Space | Alt \+ Alt / Win \+ Alt \+ P | 可于设置自定义 |
| **窗口与编辑** | 撤销 / 重做 / 关标签 / 恢复标签 / 关其他 | ⌘Z / ⌘⇧Z / ⌘W / ⌘⇧T / ⌘⌥W | Ctrl+Z / Ctrl+Y(Ctrl+Shift+Z) / Ctrl+W(F4) / Ctrl+Shift+T / Ctrl+Alt+W | 同 Windows（含防连按误关主窗保护） |

在焦点环与选区策略上，官方打包暗色 CSS 定义了高辨识度蓝色焦点边框（--app-color-border-focus：浅色 #3a83f7，深色 rgba(127, 193, 255, 0.749)）以及柔和信息底色的文本选区背景（--color-background-text-selection: var(--color-background-info-soft)）。在第三方 1:1 复刻设计规范中亦强调：所有外壳导航、按钮、标签与徽标应禁止文本选中，而输入框、对话正文、Markdown、代码块、工具输出与 Toast 错误文案必须保持可选中复制。

### **2. 全生命周期状态机与极端边缘态（State Machine & Edge Cases）**

一次 Codex 任务是由 codex app-server 事件流（含 19 种 Turn\[span\_45\](start\_span)\[span\_45\](end\_span)Item 结构体，涵盖 UserMessage、AgentMessage、Reasoning、Plan、CommandExecution、FileChange、McpToolCall、DynamicToolCall、CollabAgentToolCall、SubAgentActivity、WebSearch、ImageView、ImageGeneration、Entered/ExitedReviewMode、ContextCompaction 等）驱动的**可中断、可分叉、可实时引导、可零 Token 休眠唤醒**的持久化状态机。

| 生命周期阶段 | 具体状态 | 底层协议 / 触发源 | 桌面端视觉表征与交互反馈 | 关键边缘态与已暴露工程陷阱 |
| :---- | :---- | :---- | :---- | :---- |
| **1. 启动与空态** | 冷启动闪屏（Splash） | bootstrap.js \-\> main.js 懒加载 | 透明底色居中呈现应用 Logo，叠加 112deg 斜向扫光（--startup-logo-shimmer-\*），加载就绪后平滑过渡至工作台 | Windows 沙盒初始化阶段（26.1209 修复）必须等待 Codex 重启完成后才报告就绪 |
| **1. 启动与空态** | 首次引导（Onboarding） | viewed2025-09-15-nux / account/login/start | 支持 ChatGPT OAuth PKCE、API Key、Personal Access Token 及 Amazon Bedrock 运行时登录；引导串联本地目录、云端交接与自主边界 | 已知竞态：查询处于 isPending 而非 isLoading 时反复弹出引导；认证桥未附带令牌时会导致回复完成后循环退回登录页 |
| **1. 启动与空态** | 空状态（Empty State） | 新会话 / 空侧栏 / 空 Diff / 空搜索 | 空白侧栏显示 No chats，新对话居中展示输入框（占位 Ask for follow-up changes 或新任务引导）及底部环境/分支选择器；注：Diff 与搜索的精确空态文案未在公开文档逐字披露，但流式搜索支持即时取消（thread/search/stream/cancel），Review 刷新失败时保留上一次有效 Diff | 未发送首条消息的临时语音对话会残留孤立占位项，重启或归档时报错 \-32600 no rollout found 并伴随 SQLite 锁死 |
| **2. 加载与流式态** | 历史恢复与延迟媒体 | thread/resume / thread/turns/list（deferImages: true） | 加载历史显示 Loading saved responses…；0.174 起对长历史页与终端写入合批渲染以消除反复滚动重绘；图像先返 imageRef 尺寸元信息按需调 thread/images/read | 复合文档图像指针（sediment://）遇 HTTP 422 会在最终回答上方留下永久浅灰圆角空白占位框 |
| **2. 加载与流式态** | 思考与流式打字机（Streaming） | item/agentMessage/delta / TurnItem::Reasoning | 状态行显示带扫光特效（loading-shimmer-pure-text）的 Thinking 标签；桌面端默认折叠推理轨迹（活跃期可展开，结束后折叠并标注总耗时如 Worked for 6m 53s）；底部 use-stick-to-bottom 自动吸底；回复流式生成期间已支持对历史消息实时搜索（26.1123） | 第三方兼容 Responses API 原始推理流曾发生逐段提前折叠；高并发推理摘要事件内嵌 flushSync 会引发高频 ResizeObserver 掉帧 |
| **2. 加载与流式态** | 单步/多步工具与子代理并行 | CommandExecution / FileChange / McpToolCall / CollabAgentToolCall / SubAgentActivity | 过程行紧凑折叠展示（如 Viewed 6 images、Ran command、Agent updating），配内置微动画与子代理 working dots；断线重连尽力回放最近 **20,000 字符**活跃命令输出 | 代码模式外层 exec 的 10,000 token 总预算截断未回传客户端，导致 UI 展示完整命令输出而模型侧存在截断洞 |
| **2. 加载与流式态** | 后台静默、休眠与未读提醒 | **Persistent Mode (∞)** / Goal / ContextCompaction / thread/readState/changed | **Persistent 模式**在等待外部事件期间切入 **Resting**（零 Token 消耗，检测到变更自动唤醒）；**Goal 模式**在输入框上方显示带耗时（如 10h 9m）的状态行；后台完成或需输入时侧栏与定时图标亮起**蓝色未读圆点**、macOS Dock 现红点角标，按 Shift+Esc 全局清空 | readState 采用带 expectedRevision 的乐观锁（冲突返 \-32600 readStateConflict）；自动上下文压缩期间排队的引导消息会保序顺延至压缩后首请求发送 |
| **3. 干预与阻塞态** | 权限审批与高危二次确认 | item/commandExecution/requestApproval / item/fileChange/requestApproval / mcpServer/elicitation/request | 阻塞线程并弹出内联审批卡（连接器如 Allow ChatGPT to use GitHub? 提供 Always allow \| Deny \| Allow once；Computer Use 弹框含 Always allow \| Cancel (Esc) \| Allow (↵)；浏览器扩展站点授权提供四选 Allow once / Allow for this site / Allow for all sites / Decline）。开启 Auto-review（Guardian V2/V3）自动审查，触达严格拒绝上限触发熔断 tooManyDenials。组合 Full access \+ Ultra 或切换检出态确认 Revert/Delete 触发高危二次确认 | 托管 requirements.toml 的 decision \= "prompt-user" 强制当次人工交互审批（仅限 accept/decline/cancel，无客户端在线即自动拒绝）；当前 Shell 审批卡缺少类似 Plan 模式的“拒绝并附替代指令”一步输入路径 |
| **3. 干预与阻塞态** | 中断、暂停、排队与实时引导 | turn/interrupt / thread/queue/add / turn/steer | 运行中点击 Stop 终止当前回合；中断后显示 Queue paused because you interrupted 与 Resume 按钮。运行中提交的后续消息默认排队于输入框上方（显示灰转圈与 Steer 键），按 Cmd+Enter 或 Tab 立即作为 Steer 注入当前运行回合 | 26.1209 补强容错：Steer 发送失败或停滞时自动退回队列，安全策略拦断回复时仍保序保留排队消息；多窗口共开同线程曾导致 Steer 静默丢弃 |
| **3. 干预与阻塞态** | 对话分叉与回滚（Fork / Edit / Revert） | thread/fork / thread/revert / apply-patch | 支持从历史任意节点分叉新分支，或对历史消息点击 Edit message 触发 thread/revert 后以 edit\_user\_message 重开回合；Diff 支持全局/单文件/单 Hunk 三级回滚 | 已知缺陷：分叉或回滚后，已有 V2 子代理按旧 ID 恢复时可能保留截断点之后的父线程上下文 |
| **4. 异常与降级态** | 断网重连、背压与代理异常 | WS Close 1006 / 慢客户端队列满（CHANNEL\_CAPACITY=128） | 展示 Reconnecting… N/5 或 Reconnecting… waiting for network；云端与远程对话重连期间保留历史聊天可见并按序追回缺失消息，重试发送保留未发草稿 | 典型诱因：SSH 图片附件 Base64 载荷超 **16 MiB** 触发 WS 1006 断开；公有云持久 WS 未走系统代理时报错 app-server is not available；离线冷启后需对速率限制快照懒刷新 |
| **4. 异常与降级态** | 超时、限流、配置与 Git 冲突 | 30s 插件超时 / 5min 指令超时 / 429 TPM / \-32600 | 显示 Timeout App server request timed out while queued、Selected model is at capacity、Rate limit reached... try again in Xs；工作树检出不完整发出警告并保留最后有效快照；同分支被工作树占用时触发 Git 致命报错需改用 Handoff | \-32600 同时复用为可自动降级重建的 no rollout found 与必须人工修复的 failed to load configuration:LINE:COL；Windows 提权沙盒曾在 .git 目录写入孤儿 SID 拒绝 ACE 导致 index.lock 权限被拒 |
| **4. 异常与降级态** | 文件截断、格式兜底与接管异常 | Pasted text.txt / Capture Timeout / Auto-Relock | 粘贴超长文本自动折叠为 Pasted text.txt 附件；不支持格式引导调用外部应用；Windows 截屏超时报错 FrameArrived timed out；macOS 锁屏接管感知物理键鼠动作瞬间重新锁屏 | Windows Computer Use 偶发回合结束后 codex-computer-use.exe 未释放采集句柄导致黄色屏幕采集框残留 |

### **3. 全量组件库与微交互解剖（Component & Micro-Interaction Anatomy）**

桌面端交互原子层建立在 **约 30 个无样式 Radix UI 原语包**、@floating-ui/react 0.27.16 浮层定位引擎、@dnd-kit 拖拽排序与 **ProseMirror** 编辑器内核之上。所有可交互控件均配置完整 7 态（Default / Hover / Active / Focus / Disabled / Selected / Loading），暗色模式下主/次/三级按钮采用精密递增的白色微透明度叠加阶梯来替代生硬换色。

#### **3.1 复合输入与控制体系（Composite Composer & Controls）**

> 1. **多行自适应 ProseMirror 输入框**：悬浮于主对话流底部的毛玻璃托盘内，支持自定义内联节点（文件/插件/技能提及芯片）、选中草稿文本粘贴 URL 自动转为超链接（26.1209）、跨应用拖入文件或目录（workspace-root-drop-handler）、粘贴大段文本自动转为 Pasted text.txt 文件芯片、附件槽鼠标滚轮横滚，以及设置项控制的拼写检查下划线（Settings \> Appearance \> Advanced）。  
> 2. **输入预测幽灵文本（Composer Predictions）**：开启 Settings \> General \> Composer \-\> Show predictions 后，智能体完成回复且输入框为空时，基于当前上下文在框内渲染浅灰幽灵预测文本；按 Tab 将其吸收进可编辑草稿（绝不自动发送），按 Esc 或键入任何文字立即消散，切对话或新回合自动作废。  
> 3. **指令补全浮层与上下文提及芯片（/ / @ / \$）**：键入 / 唤起 Floating UI 补全菜单，覆盖 /plan、/goal、/persistent、/revi\[span\_88\](start\_span)\[span\_88\](end\_span)ew、/init、/mcp、/status、/feedback、/plugins、/pet、/personality、/new、/resume、/theme，并支持按 Tab 补全子参数（如 /mcp lo → /mcp login）。键入 @ 检索本地文件/文件夹、@Browser、外部扩展浏览器（@Chrome/@Edge/@Brave/@Opera/@Vivaldi）、@Capture 及云端已装 ChatGPT 插件（plugin://...，重编辑召回提示词时保留插件芯片）；键入 \$（或统一提及菜单）绑定已装技能，同时提供 IDE context 开关实时同步外部编辑器打开文件与选区。  
> 4. **环境、分支、沙盒与协作模式控制栏**：紧邻输入框下方布置执行平面选择器（Local / Worktree / Cloud / SSH，26.1209 支持在选择器内直接搜索云端电脑与已存环境）、基础分支选择器、本地环境初始化脚本选择、沙盒与审批级别（Read-only / Workspace-write / Full access \+ Auto-review）以及 Plan mode（Shift+Tab）。  
> 5. **模型选择器、分段磁吸滑块与无穷大按钮（Model Picker & Stepped Slider）**：点击模型名弹出 Popover（默认 GPT-6.3 Astra，另含 GPT-6.2 Astra/Sol、GPT-6.1 Terra 等；在 Amazon Bedrock / Google Vertex AI 后端自动隐藏不支持的 Persistent 与 Fast 选项）。内嵌分段推理强度滑块（Stepped Slider）覆盖 Instant / Light / Medium / High / Extra High / Max / Ultra 离散档位（依具体模型裁剪），拖动圆点按刻度磁吸对齐并与上方档位文案及输入框外显徽标联动。当于 Settings \> General 开启 **Persistent mode** 后，滑块旁出现 **无穷大按钮（∞）**；激活后选择器外显 **Persistent** 并锁定推理档位。输入框旁同时内嵌上下文 Token 用量环，悬停 Tooltip 精确展示已用与上限（如 81k / 258k）。  
> 6. **语音听写（Live Dictation）、实时语音（GPT-Live）与朗读（Read Aloud）**：点击 Dictate 按钮展开实时动态声波条，2026 年 11 月 18 日起取消 10 分钟录制上限，点击声波可即时显隐转写文字；点击 Start voice chat 经 GPT-Live-1.1 与 WebRTC 建立全双工语音协同（macOS 支持说出“Take a look at this”触发 Appshot）；每条已完成的云端及配对主机回复底部自 12 月 10 日起配备 **Read Aloud** 喇叭图标控件。

#### **3.2 信息流与结构化卡片（Feed & Structured Cards）**

| 组件名称 | 结构组成与底层渲染栈 | 交互热区与完整状态 | 设计约束与微交互细节 |
| :---- | :---- | :---- | :---- |
| **思考与过程轨迹折叠面板（Accordion）** | 顶行摘要（微动画图标 \+ 动作文案如 Worked for 6m 53s / Ran command \+ 展开箭头）+ 折叠体（推理摘要或等宽 stdout/stderr） | 整行点击切换展开/收起；默认折叠以压低长日志噪音；CLI 全屏模式支持 F4 聚焦后按 Enter 单条展开 | 活跃流式推理期允许展开追踪，回合结束自动收束保持时间线洁净 |
| **实时进度与待办清单条（Live Progress Row）** | 悬于输入框正上方的紧凑状态条，展示 Goal/Plan 阶段、等宽计时器（如 10h 9m）与 Pause / Resume / Edit / Clear 控件 | 鼠标悬停弹出完整步骤清单 Popover（由 turn/plan/updated 与 TodoListItem 驱动） | 须强制向上（top-start）展开，防止空间计算回归导致浮层向下掉入输入框遮挡 |
| **内联文件变更汇总卡（changed-files-card）** | 紧随有编辑产出的助手回复下方，列出改动文件及红绿净行数（+14 \-3），由 turn/diff/updated 与 fileChange 驱动 | 点击卡片展开文件清单，点击任一文件直达右侧 Diff 对应位置 | 桌面端强依赖 turn/diff/updated 事件，若仅落地 fileChange 曾出现卡片漏显（移动端未受影响） |
| **操作确认 / 规划确认 / MCP 表单卡** | 警示头 \+ 命令/动作摘要 \+ 按钮组（审批三键；Plan 模式双选含内联纠偏文本框；MCP 依 requested\_schema 动态生成表单） | 响应 Enter / Esc 快捷键；审批回执一旦落定即移除或冻结待决状态，防止二次点击产生重复写入 | 采用 \--color-background-callout-surface 高海拔微透背景强化阻断优先级，禁止卡中嵌卡 |
| **代码块与富媒体排版** | Shiki 3.20/3.23（448 种语言、约 50 套主题，Highlight.js/PrismJS 兜底）、react-markdown \+ remark-gfm、KaTeX、Mermaid（含扩展节点标签）、D3、3Dmol | 顶栏含语言标签、复制（附勾选反馈）与折叠；蓝色本地文件链接悬停显相对路径 Tooltip，左键打开右栏预览，右键呼出文件动作菜单 | 已知体验缺口：Markdown 链接携带 :lineNumber 打开预览模式时，未自动切至带行号源码视图并高亮目标行 |

#### **3.3 专业工程与审查面板（Right Workbench Panels）**

> 1. **代码 Diff 与 Pull Request 审查面板（Code Review）**：支持单栏 **Unified** 与双栏 **Split** 视图切换（editorDiffViewMode：auto / unified / split）与自动换行开关（wrapCodeDiff.2）；支持按作用域筛选（Unstaged、Staged、Commit、Branch、Last turn）、多仓库统一聚合分组（26.727）以及 Collapse test files by default 测试文件默认折叠（26.1209，注：未改动上下文折叠行数的自定义参数未见公开披露）。色彩采用行级浅底叠加词级加深高亮，并支持三级变更整形：**全局**（Stage all、Revert all）、**单文件**（Stage/Unstage/Revert、Mark as viewed）与**单 Hunk 块**。PR 视图包含 Summary（描述、活动评论草稿跨访问自动恢复、Record a demo 录屏、Stack 堆叠关联 PR、Threads 关联对话）、Changes（含评审者 Suggested edits 替换行预览与一键复制）与 Checks（失败 CI 项自带 **Fix** 按钮直连对话修复），并支持直接在 App 内管理 GitHub PR 标签与开启侧栏 Recents PR 历史。  
> 2. **行内批注（Inline Annotation / Comment）**：鼠标悬停 Diff 任一行号槽浮现 \+ 按钮，点击就地弹出内联批注气泡与输入框，可跨多行/多文件累积批注后按 Cmd+Enter / Ctrl+Enter 一次性批量下发给当前工作树智能体精准迭代。  
> 3. **文件树与实时检索（Files Tree）**：基于 **@headless-tree/core 1.6.1**，检索由内置 **ripgrep 16.0.0** 与 **Fuse.js 7.1** 驱动。通过 Ctrl+Shift+E 开关、Ctrl+P 全局模糊定位，支持悬停查看完整路径以及节点右键菜单（Add to chat、Open with、Copy path）。  
> 4. **内嵌多标签终端模拟器（Integrated Terminal）**：基于 **@xterm/xterm 5.5.0**（集成 FitAddon、WebLinksAddon、ClipboardAddon）与主进程 **node-pty 1.1.0**。每个对话终端自动绑定其项目或工作树路径，智能体可直接读取实时日志与报错；通过 New tab \-\> Terminal 或 \`Ctrl+\`\` 多标签并行，并将 Local Environment 定义的常用命令投影为一键快捷动作。  
> 5. **内置浏览器与可视化元素拾取/批注器（In-App Browser & Annotate/Adjust）**：运行独立隔离 Profile，地址栏支持历史补全与 Google 搜索兜底，配备前进/后退/刷新/强刷、Annotate 开关与 ... 菜单（含 Find in page、Print、Zoom、Show device toolbar、Take a Screenshot、Downloads、History、Browser settings），离开未保存页面自动弹窗保护。切入 **Annotate 模式**（⌘⇧.）后，单击拾取元素或拖拽框选区域，界面绘制贴合圆角轮廓的蓝色边框与数字序号标记，自动将页面 URL、DOM 选择器、坐标、选中文本与带标截图送入对话；旁侧提供 **Adjust** 调参工具，允许直接调节页面字体、文本、间距与色值形成精确视觉验收靶点。开发者模式支持开启 **Full CDP Access** 暴露性能剖析、Console 与 Network 日志；外部浏览器扩展支持在 Chrome/Edge/Brave/Vivaldi 中按 Cmd+Shift+. 展开 Side Chat 并引用已登录标签。  
> 6. **全格式文件与产物预览器（Artifact & File Viewer）**：覆盖源码与 Markdown（就地编辑、记忆上次 Source/Preview 模式同标签复用）、PDF（PDF.js，内含不覆盖聊天搜索的独立 Find）、DOCX、电子表格（CSV/TSV/XLS/XLSM/XLSX）、幻灯片（PPTX）、**ZIP 免解压目录与内嵌文件预览**（26.1117）以及**扩展图片查看器**（26.727 支持 Focused view / Canvas view 切换与图上定点批注修改），并支持直接从预览器分享文件（26.1209）。文档/PDF/表格/幻灯片内置 saved（批处理）与 direct（直发）双批注模式（受特性门控 2581467225 决定 annotationBatchingEnabled）：批处理模式下顶部展示待发批注计数与审阅列表，支持改写/重排/删除后单回合统一提交。

#### **3.4 反馈与浮层体系（Feedback & Overlays）**

桌面端将非主画布反馈严格划分为八类组件：阻断式 **Modal**（Radix Dialog）仅用于登录认证、高危权限二次确认、Computer Use 首次授权与锁定对话 PIN 校验；非阻断 **Popover**（Floating UI）承担模型与滑块选择、任务清单、环境搜索与 macOS 菜单栏用量面板；**Context Menu** 覆盖侧栏会话（Rename / Pin / Archive / Lock，社区建议加宽紧凑行距防误触）、文件树、面包屑文件名、对话文件链接、嵌入式终端与 Windows 托盘；**Floating Toolbar（悬浮工具条）** 体现在悬浮宠物/Mini 控制条、浏览器 Annotate/Adjust 浮动微调条、图片 Canvas 批注条以及文本选区快捷操作浮条中；**Tooltip** 承担文件相对路径、上下文 Token 占比与图标名称提示；**Banner** 置顶提示断网重连、队列暂停、工作树不完整或受限网络下的 never 审批警告；**Toast** 由 sonner 渲染且保持正文可选中；**Badge / Dot** 包括蓝色未读圆点、配对主机上聚合统计 staged \+ unstaged \+ untracked 的变更徽标（26.1209）、macOS Dock 红点角标与 Codex Micro 六色按键背光。

### **4. 视觉设计系统与原子级规范（Design System & Visual Tokens）**

Codex 桌面端样式引擎构建于 **Tailwind CSS v4**（含 @layer theme, base, components, utilities;、--tw-\* 与 @property 声明，Vite 打包收敛为 5 个 CSS 文件），大量运用 **OKLCH / OKLab color-mix() 感知均匀色彩计算**，并保留 \--vscode-\* 映射变量实现桌面端与 VS Code 扩展主题兼容。外观系统支持 Light / Dark / System 与多套主题预设（Codex、GitHub、Linear、Catppuccin、Dracula、Matrix、Lobster、Everforest、Raycast），开放自定义背景/前景/强调色 Hex、对比度挡位（实测含 42 / 45 / 55 / 60 / 68）、指针光标开关（Use pointer cursors）及一键复制导入主题。

#### **4.1 色彩、表面层级与交互透明阶梯（Color & Surface Elevation）**

Codex 默认深色方案（data-theme="dark"）摒弃偏冷蓝灰（Slate）底色与装饰性彩光，坚持**纯中性炭黑灰阶**，依托精准递增的六级表面明度台阶与极细半透明描边建立景深秩序。下表核心色值直接提取自 GitHub openai/codex#54292 暴露的官方打包 CSS 变量与官方文档，并补充标注了第三方 1:1 复刻规范的参照色值：  
| 语义层级 / 类别 | 真实 CSS 变量名 | 深色模式（data-theme="dark"） | 浅色模式（:root Light） | 视觉角色与无障碍说明 | | :--- | :--- | :--- | :--- | :--- | | **L0 底层 / 侧边栏底** | \--app-color-background-surface-under | #141414（第三方纯黑壳参考 #000000） | #f6f6f6（次级参考 #f3f3f3） | 窗口底层与侧边栏托底，开启半透明时承载背景模糊 | | **L1 主画布** | \--app-color-background-surface / \--codex-base-surface | #181818 | #ffffff | 中央主对话画布底色，避免纯黑配纯白造成光晕眩目 | | **L1.5 菜单 / 内嵌井** | \--app-color-background-application-menu | #1f1f1f | #ededed（第三方 Inset 代码底参考） | 应用菜单底色与浅色内嵌区块底色 | | **L2 面板层** | \--color-background-panel | #222222 | #ffffff（停靠工作台参考 #fafafa） | 右侧工作台与独立面板表面 | | **L3 输入托盘 / 动作栏** | \--color-background-composer-action-bar | #272727（浮空托盘参考 #212121f5） | #f6f6f6（浮空托盘 rgba(255,255,255,0.96)） | 底部悬浮输入框托盘及控制动作栏 | | **L3.5 代码编辑器** | \--app-color-background-editor-opaque | rgb(40, 40, 40\) (#282828) | rgb(255, 255, 255\) (#ffffff) | 内嵌代码与 Diff 编辑器实色底层 | | **L4 控件 / 选中胶囊** | \--app-color-background-control / \--color-background-mode-toggle-selected | rgba(44, 44, 44, 0.96)（实色 #2c2c2c） | rgba(255, 255, 255, 0.96)（实色 #ffffff） | 模式切换选中滑块与抬升态控件背景 | | **L5 悬浮弹窗 / 提示卡** | \--app-color-background-elevated-primary / \--color-background-callout-surface | rgba(52, 52, 52, 0.96)（实色 #343434） | rgba(255, 255, 255, 0.96)（实色 #ffffff） | Popover、审批 Callout 与模态浮层最高海拔 | | **模态遮罩（Scrim）** | \--app-color-simple-scrim | 暗色半透遮罩 | rgba(0, 0, 0, 0.098) | 轻度压暗后景，保持底层上下文可辨识 | | **文字主级（Primary）** | \--app-color-text-foreground / \--codex-base-ink | #ffffff（主图标 rgba(255,255,255,0.889)） | #1a1c1f（官方设置参考 #0D0D0D） | 正文与主标题，达到 WCAG AAA 级高对比 | | **文字次级（Secondary）** | \--app-color-text-foreground-secondary | rgba(255, 255, 255, 0.70) | rgba(26, 28, 31, 0.695) | 导航项、时间标签、芯片与线程标题（满足 AA ≥4.5:1） | | **文字弱级（Tertiary/Muted）** | \--app-color-text-foreground-tertiary | #5d5d5d | rgba(26, 28, 31, 0.495) | 占位符、禁用项与分组弱标签 | | **品牌强调色（Accent）** | \--codex-base-accent / \--app-color-accent-blue | #339cff（图标 rgb(127,193,255)，弱底 #0c253d/#0d2842/#0e2c47，辅紫 #ad7bf9） | #2c67c5（焦点 #3a83f7，官方示例含 #0285FF / #2563eb） | 链接、焦点环、浏览器选框、未读蓝点；主 CTA 采用高克制反色单色（深色反白/浅色反黑） | | **语义状态色** | Success / Warning / Error / Info | 第三方 1:1 规范参考：绿 #22C55E / 琥珀 #F59E0B / 红 #EF4444 / 靛蓝 #6366F1 | 浅底自动加深确保 ≥4.5:1 对比度 | 严格限于状态反馈，严禁作纯装饰彩块 | | **Diff 增删色** | \--app-color-decoration-added/deleted & \--app-color-editor-added/deleted | 增 #40c977（底 23% 透）；删 #fa423e（底 23% 透） | 增 #00a240（底 15% 透）；删 #ba2623（底 15% 透） | 暗底需更高填充不透明度（23% vs 15%）维持同等视觉显著度 | | **极细边框阶梯** | \--app-color-border-light / default / heavy | rgba(255,255,255, 0.04 / 0.08 / 0.149)；菜单分隔 #5e5e5e | rgba(26,28,31, 0.049 / 0.078 / 0.117) | 构建高级克制感的核心极细边界线 |

#### **4.2 排版系统（Typography）与多语种细节**

Codex 打包样式内声明了 \--font-sans-default 与 \--font-mono-default 两套主字体栈，并在 Settings \> Appearance 暴露 UI Font、Code Font、UI Font Size（默认 14px）与 Code Font Size（默认 14px）四项用户调节项（支持 ⌘+/⌘-/⌘0 全局缩放）。  
官方无衬线栈 \--font-sans-default 实测定义为 \-apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif（在 macOS 解析为 SF Pro，Windows 解析为 Segoe UI，部分主题选用 Inter）。社区已验证一项显著的本土化缺口：默认栈缺少显式 CJK 回退（如 PingFang SC、Hiragino Sans GB、Noto Sans CJK SC），导致部分 macOS 与 Windows 环境中文出现异常加粗或日文字形回退，用户需手动指定中文字体解决。等宽代码栈 \--font-mono-default 实测定义为 ui-monospace, "SFMono-R\[span\_89\](start\_span)\[span\_89\](end\_span)egular", "SF Mono", Menlo, Consolas, "Liberation Mono", monospace（开发者常自定义为 JetBrains Mono、Geist Mono 或 MesloLGS NF 以支持 Nerd Font 字形）；实机排查表明，ui-monospace 关键字在部分系统下会导致 xterm.js 字符盒宽度误测并拉大字距，工程实现上需在 document.fonts.ready 后传入具名等宽字体并锁定 letterSpacing: 0。  
在字号阶梯、字重与多语种规则方面，官方默认正文字号为紧凑的 14px（第三方 1:1 规范进一步指出侧边栏会话标题与分组标签收敛至 13px，在 :lang(zh-CN) 中文语境下取消侧栏/设置分组头的全大写与宽字距以恢复正常字距）。需要说明的是，桌面端打包样式中各级标题的确切 line-height 像素倍数与字重分配未在公开文本中完整导出；而所有动态计时器（Worked for 6m 53s、10h 9m）、Token 计数（81k / 258k）、代码行号与 Diff 增删统计（+14 \-3）均需搭配等宽数字（tabular-nums）防止流式刷新引起横向像素抖动。

#### **4.3 几何、空间节奏与同心圆角（Geometry & Spacing）**

Codex 设计语言围绕 **4px 基础栅格**（模块列对齐 8px 节奏）组织高密度开发界面：官方顶栏高 46pt，第三方 1:1 规范参考侧栏行高 28–32px、图标按钮 28×28px、工具组间距 4px。基础菜单与列表控件实测采用 border-radius: 8px，卡片、面板与浮窗依次递增至 10px–24px（内置浏览器标注测试中已观测到现代超椭圆 corner-shape: squircle 曲率实践），嵌套容器严格遵循**同心圆角法则**（内圆角 \= 外圆角 − 内边距）以维持均匀的边角间距。界面边界极少采用粗实线，而是统一使用 rgba(255,255,255, 0.04 / 0.08 / 0.149)（深色）与 rgba(26,28,31, 0.049 / 0.078 / 0.117)（浅色）极细描边划分信息区域。

### **5. 材质、光影与“高级质感”源码级剖析（Materials, Lighting & Tactility）**

Codex 桌面端的克制高级感来源于**双层级半透明模糊体系**与**极简光学层次**，刻意回避繁复装饰渐变或重度视觉噪音。

#### **5.1 实时背景模糊、半透明材质与实色平替**

在窗口外壳层，Settings \> Appearance \-\> Translucent sidebar 的底层逻辑直接对应主题配置字段 !theme.opaqueWindows（例如 Linear Light/Dark 预设显式声明 opaqueWindows: true 关闭半透明，且曾因主题合并缺陷导致切回默认主题后未能自动恢复半透明）。macOS 借助 Electron 原生 Vibrancy 桥接 AppKit NSVisualEffectView 透出柔化桌面背景；Windows 依赖 DWM 透明窗口合成（在 Windows 10 最大化获焦态曾暴露出侧栏与顶栏完全透明露底缺陷，关闭该开关或开启 forceOpaqueRendererBackground 即可回退）。  
在 DOM 浮层表面，实机 CSS 变量追踪证实底部悬浮输入托盘直接应用了 OKLab 色彩混合叠加实时背景模糊：  
background-color: color-mix(in oklab, var(--color-background-primary-soft) 90%, transparent);  
backdrop-filter: blur(var(--blur-lg));

需要透明标注的是：公开缺陷追踪片段中未展开 \--blur-lg 的确切像素值，也未记录显式 saturate(...) 饱和度滤镜系数。同时，高海拔浮层（--app-color-background-elevated-primary）与提示卡（--color-background-callout-surface）采用高达 **96% 不透明度**的着色层（暗色 rgba(52,52,52,0.96)，浅色 rgba(255,255,255,0.96)），在保留微弱底层光影流动的同时确保代码与审批文案的绝对锐度。为兼顾老旧核显与纯色主题，打包 CSS 为每一级半透明表面成对声明了实色平替 Token（--\*-opaque，如 #2c2c2c、#343434、#272727、#ffffff），当用户关闭半透明或在禁用 GPU 合成环境时无缝切换（规避 Intel macOS UHD 核显 backdrop-filter 白块缺陷以及 Windows 下 oklab 混色叠加 backdrop-filter 偶发 #00FFFF 青色污染问题）。此外，架构上严格要求流式吐字刷新绝不触发输入托盘背后 backdrop-filter 的整帧重绘。

#### **5.2 光影微立体感与克制美学**

Codex 的精密微立体感由四项细节托举：首先，暗色悬浮卡片与托盘采用 rgba(255, 255, 255, 0.08)（强化态 0.149）的极细轮廓线（第三方 1:1 规范同时以 0 0 0 0.5px 细环叠加 0 3px 7.5px #0000000a 接触影与 0 0 20px #0000000d 宽幅环境影还原其轻盈悬浮感）；其次，样式表内置 \--content-chromatic-channels 与 \--content-neutral-channels 两组 OKLab 通道数学钳制公式，在极端明度边界对色度施加 0.9936 衰减与 ±0.015 明度限幅，确保自定义主题下控件与文本维持一致视觉重量；最后，在已审查的打包样式与组件资产中，Codex 桌面端**未引入**高频微噪点（Noise Texture）叠加层，而是以洁净纯中性表面、微透玻璃和锐利细描边塑造精密工具气质。

### **6. 全 App 动效编排与物理曲线（Motion Choreography & Physics）**

Codex 遵循“**动效即状态反馈，严禁纯装饰性动画**”的编排原则。底层由 **Framer Motion 12.23.24** 负责组件显隐、手风琴折叠与布局过渡，配合原生 CSS 过渡（实机提取到 box-shadow .2s）、**@lottiefiles/dotlottie-react 0.17.13** 与精灵表（codex-spritesheet.webp）驱动微观状态提示。由于前端打包闭源，Framer Motion 内部硬编码的弹簧刚度与阻尼数值未在公开信息中披露；公开可验证的动效节奏集中在微状态切换 200ms 级别与 2 秒周期循环扫光。

#### **6.1 核心特效、状态动画全集与 GPU 性能剖析**

桌面端最具辨识度的动态特效包含四类：一是**文字扫光特效（loading-shimmer-pure-text）**，实测其精确计算属性为 **2s steps(48) infinite loading-shimmer**，通过 background-clip: text 驱动柔和光束周期掠过“Thinking”等进行态文案；冷启动 Logo 扫光则明确采用 **112deg** 斜向渐变光束（浅色底 rgb(0 0 0 / 0.24)、峰值 rgb(255 255 255 / 0.48)，深色底 rgb(255 255 255 / 0.68)）。二是**具名工具微动画与精灵动效**，打包层包含 analyze\_image\_animation、browsing\_animation、edit\_files\_animation、list\_files\_animation、run\_command\_animation、searching\_animation、local\_context\_animation、to\_do\_animation 八套状态微动画，辅以子代理 working dots 呼吸点与宠物浮窗待机/左右奔跑多帧精灵动画。三是**列表与折叠过渡**，依靠 Framer Motion 协调手风琴展开、滑块磁吸与列表项重排。四是**滚动吸底与边缘渐隐遮罩**，对话区借助 use-stick-to-bottom 1.1.1 实现流式输出自动吸底且用户上划即刻松手，溢出状态标签则采用 edge-fade 边缘渐隐过渡。  
社区开发者在 GitHub Issue #16857 中利用 macmon、StillCore 与 Chrome DevTools Protocol LayerTree 对 Codex 桌面端进行了 Apple Silicon GPU 实测消融剖析，暴露出一个极具警示意义的合成层陷阱：当状态栏展示超长 Shell 命令时，loading-shimmer-pure-text 未对布局宽度加锁，导致 Chromium 合成器为其分配了约 **14,280 × 25 CSS px** 的巨型离屏层并每 2 秒 48 步持续重绘、永久占用 VSync，直接推高显卡功耗。

#### **6.2 性能休眠与减弱动态效果（Reduce Motion）策略**

当窗口最小化或侧栏折叠隐藏时，合成器停绘不可见动画使 GPU 占用回落至近零，但界面设计原则要求此时仍须保留无歧义的静态“Running”状态标识。在无障碍减动效方面，桌面端支持应用级三态设置 reduced-motion-preference（sy\[span\_176\](start\_span)\[span\_176\](end\_span)stem | on | off），激活时向 DOM 写入 data-reduced-motion="true"；CLI 侧进一步解耦出 shimmer \= false、starfield \= false 与 progress \= true 三个独立配置项，允许用户关闭容易诱发视觉疲劳的持续扫光而保留必要的进度旋转指示。桌面端历史上曾出现四处 Reduce Motion 衔接瑕疵——loading-shimmer 漏受 data-reduced-motion 门控、系统减动效误冻住加载旋转器、未关闭平滑滚动，以及 Windows 宠物浮窗无视应用级 off 覆盖——这四点将在第二部分安卓端架构中被彻底根除。

### **7. 跨平台外壳差异与系统级集成（OS Shell & System Integration）**

#### **7.1 macOS、Windows 与 Linux 外壳深度对比**

| 对比维度 | macOS (darwin · Apple Silicon) | Windows (win32 · x64 / ARM64) | Linux (linux · x64 / ARM64) | | :--- | :--- | :--- | :--- | | **窗口框架与标题栏** | titleBarStyle: "hiddenInset"，原生红绿灯定位 {x: 16, y: 16} 嵌入 46pt 顶栏（macOS 13 Ventura 曾因原生 NSTitlebarContainerView 固定 24pt 高度产生半圆裁切缺陷） | titleBarStyle: "hidden" \+ titleBarOverlay 绘制原生风格右上角三键（\_ \[ \] X），随缩放与主题同步；另配 File/Edit/View/Window/Help 顶栏菜单 | 当前默认沿用 titleBarStyle: "hidden" \+ Windows 风格 titleBarOverlay，破坏 GNOME/KDE/XFCE 原生装饰阴影、圆角与右上角缩放（社区呼吁提供 titleBarStyle: "default" 系统边框开关） | | **半透明材质机制** | 原生 AppKit Vibrancy 驱动半透明侧栏；支持保留独立 Codex 应用图标 | DWM 透明窗口合成；Win10 最大化获焦态曾出现侧栏透明露底，关闭半透明侧栏即可恢复 | 依赖桌面合成器（Mutter/KWin/Hyprland）；Wayland 下宠物透明窗曾异常膨胀至 1128×2129px | | **字体渲染栈** | CoreText（-apple-system / SF Pro），提供 Font smoothing 开关；需显式补齐 PingFang SC | DirectWrite（Segoe UI），下载文档或图片时 Save As 默认保留原始文件扩展名 | Fontconfig \+ FreeType，0.175/26.1209 专项修复非 ASCII 与西里尔键位终端快捷键 | | **本地沙盒与执行** | 原生 Seatbelt 沙盒；支持锁屏窄权限授权插件（Locked Use） | CodexSandboxService（支持 elevated/unelevated），兼容 WSL2 Profile 但跨 \\\\wsl.localhost 磁盘 IO 较慢；AF\_UNIX 套接字路径受限 **108 字节** | codex-linux-sandbox 基于 bwrap 与 Landlock 内核隔离 | | **分发与自动更新** | DMG \+ Sparkle（Ed25519 签名，appcast.xml），支持 Update app when idle 空闲静默更新 | Microsoft Store（MSIX）+ Squirrel，版本推送常略晚于 macOS/Linux | 原生包分发，支持实验性 \--ozone-platform=wayland | | **系统托盘与常驻** | 顶栏 Menu Bar 状态图标（含实时用量百分比 Popover，关闭红叉仍驻留后台）+ Dock 红点角标 | 任务栏托盘图标（右键展示最近/置顶对话）+ 任务栏闪烁提醒 \+ PowerShell SoundPlayer 独立播放 codex-notification.wav（与原生 Toast 静音设定曾解耦） | 系统托盘驻留（Fedora GNOME 曾现不透明白底方块缺陷） |

#### **7.2 全量系统级集成与桌面接管（Computer Use）安全机制**

> 1. **全局热键与悬浮宠物（Pets & Mini）**：macOS 按 Option+Space、Windows 按 Win+Alt+P 全局唤起悬浮于所有应用之上的动画伴侣（内置 Codey 及自定义宠物）或无宠物极简 **Mini** 控制条。控制条集成快速发问（带 @/\$ 补全）、语音入口与铃铛活动抽屉，并严格按 **Needs input（需审批/决策）\> Blocked（异常）\> Ready（完成未读）\> Running（运行中）** 的优先级聚合提醒。  
> 2. **窗口内容抓取（Appshots）**：在任意外部应用前台双键齐按 **双 ⌘**（macOS）或 **双 Alt**（Windows），借助 Screen Recording 与 Accessibility 权限捕获最前窗口可见图像及滚动区域之外的可访问文本（Google Docs/Gmail 等复杂 Web 文档退化为仅截屏）。归宿策略支持三模式：**Automatic（默认：若 60 秒内交互过某对话则追加，否则新建；连续抓取归入同对话；macOS 后台态直接送至悬浮宠物/Mini）**、Current Chat 与 New Chat。  
> 3. **跨应用拖拽、文件关联与深链**：支持向窗口拖入目录/文件（workspace-root-drop-handler），系统层注册 Folder、CSV、TSV、XLS、XLSM、XLSX 文档打开角色，并暴露 codex:// 自定义 URL Scheme（⌘⌥L 一键复制对话深链）。  
> 4. **桌面接管（Computer Use）视觉指示与紧急中断**：由底层原生辅助进程（如 Windows codex-computer-use.exe \+ @oai/sky window2 接口，以及 Excel/PowerPoint 插件和 Chrome 扩展）驱动。接管期间呈现四重明确视觉防线：**全屏蓝色 Computer Use 覆盖层**、Windows 系统级**四边金黄色采集边框**、悬浮状态胶囊（ChatGPT is using your computer，在模型每次截屏瞬间自动隐身避免模型误读自身 UI）以及**替代系统指针的动画合成光标**。紧急中断具备最高优先级：任意时刻按下物理 **Esc** 立刻中止回合归还控制权；macOS **Locked Use（锁屏执行）** 临时解锁期间会用遮罩完整覆盖全部显示器，一旦侦测到任何物理键鼠输入瞬间重新锁屏并中止自动解锁；回合结束须发送幂等 end\_turn 信号释放采集句柄，防止黄框残留。  
> 5. **专属硬件外设（Codex Micro）**：支持 USB-C（底灯白）与 3 通道蓝牙（底灯蓝），macOS 需授权 Input Monitoring。配备 **6 颗磨砂 Agent Keys**（六色背光映射状态：白=空闲、蓝=思考、绿=完成未读、琥珀=需输入/审批、红=报错、灭=未绑定；单击静默切会话，350ms 内双击切会话并置前窗口，当前会话按键脉冲呼吸）、**6 颗 Command Keys**（默认绑定开关 Fast 模式、Approve、Decline、新对话续写、Push-to-Talk、发送）、旋钮（Dial）与摇杆（Analog Stick），在 Settings \> Codex Micro 中支持按最近/置顶/优先级/自定义映射。

## **第二部分：基于开源 Codex CLI 的顶级质感安卓客户端全量设计**

### **1. 移动端全功能 UX 架构、协议桥接与无损映射方案**

要在 6 英寸手机屏上无损保留桌面端全部工程工作流并做到极致单手顺手与视觉惊艳，必须避免将桌面端三栏硬塞进窄屏，也不能退化为简陋的 SSH 终端套壳。本方案在底层以开源 codex app-server 协议建立**三模 Peer Client 接入架构**，在交互层构建专为单手拇指扇区与折叠屏/平板自适应演进打造的 **Three-Deck 空间拓扑**。

#### **1.1 基于开源 Codex CLI (codex app-server) 的三模接入与移动端容错层**

开源 codex-rs 仓库已将完整智能体循环、沙盒、审批流、Git 工作树与多端事件扇出封装在 codex app-server JSON-RPC v2 协议中。安卓客户端作为严格遵循该协议的对等客户端（Thread Mirror 而非像素流镜像），统一接入三种运行后端：

> 1. **模式 A — 本机端侧执行（Local AVF / Embedded）**：在支持 **Android Virtualization Framework (AVF) Linux Terminal** 的 Android 16/17 旗舰机型上（如 Pixel 及 Snapdragon 8 Elite Gen 6 等开放 AVF 的设备），经本机回环 WebSocket（ws://127.0.0.1）或标准 HTTP Upgrade UDS（unix://）直连 VM 内 ARM64 codex app-server；对未开放 AVF 的 OEM 机型（如部分三星机型），平滑降级支持 Termux 本地套接字或远程守护进程接入。  
> 2. **模式 B — 远程宿主机 / 配对桌面守护进程（Remote Daemon / SSH）**：通过 SSH 隧道转发或加密中继通道直连用户 macOS/Windows/Linux 电脑运行的 codex app-server daemon（codex remote-control start / bootstrap \--remote-control），在手机端直接操控宿主机本地项目、真实 Git 工作树与本地 MCP 服务，并与桌面端实时双向事件镜像。  
> 3. **模式 C — Codex Cloud 托管环境**：直连云端持久 WebSocket，显式接入 Android 系统代理决策（ConnectivityManager.getDefaultProxy()），彻底规避桌面端曾暴露的持久 WebSocket 绕过代理触发 1006 断连问题。

针对移动弱网、切后台与跨端并发，客户端传输层内置**五项硬性容错契约**（直接对冲第一部分逆向出的真实协议隐患）：第一，**背压断连权威对账**——当手机休眠或切换基站导致服务端慢连接队列满（CHANNEL\_CAPACITY=128）主动断链时，前台服务捕获 onClosed/1006 即刻锁止新发消息，重连后强制调用 thread/read \+ thread/resume 拉取权威 threadStatusType 与最近 20,000 字符命令回放，彻底消除客户端假“Working”卡死；第二，**延迟图像与 16 MiB 帧保护**——列表请求默认携带 historyMode: "paginated" 与 deferImages: true，图片滚入视口再调用 thread/images/read，上传附件前客户端自动校验 Base64 \+ JSON 总字节，超 12 MiB 自动端侧压缩或经 fs/writeFile 分片落盘传路径引用，规避触发 16 MiB WebSocket 断连上限；第三，**\-32600 结构化错误分流**——区分可静默重建/清理占位的 no rollout found 与须高亮行号提示修复的 failed to load configuration:LINE:COL；第四，**乐观锁未读同步**——调用 thread/readState/update 严格携带 expectedRevision，冲突自动对账保证手机与桌面未读蓝点一致；第五，**强审批能力声明**——握手 initialize 强制上报 experimentalApi: true 与 requiredHumanApproval: true，确保托管 requirements.toml 的 prompt-user 检查点实时推送至手机决策。

#### **1.2 移动端单手直觉 UX 架构、手势体系与全形态自适应流转**

基于 **Navigation 3（1.2.2）** 声明式状态驱动栈与 **Scene 多窗格策略**，客户端确立“高频输入与审批落于屏幕下 45% 拇指热区、专业工程审查享有独占沉浸视口、边缘手势符合空间肌肉记忆”的 **Three-Deck（三甲板）空间交互模型**。同时，为严格响应 **Android 17（API 37）强制大屏自适应要求**（sw ≥ 600dp 忽略方向锁定与固定宽高比，禁止黑边信箱），三甲板按视口宽度自动演进为多栏桌面工作台：

| 设备形态与视口宽度 | 空间布局策略（Navigation 3 Scene） | 核心交互流转与手势 | 系统级锁屏与外设协同 |
| :---- | :---- | :---- | :---- |
| **竖屏单手手机**（sw \< 600dp） | **单视口三甲板联动**：Deck 0（86% 宽左玻璃导航抽屉）↔ Deck 1（中央主对话画布 \+ 顶部 48dp 悬浮胶囊 \+ 底部毛玻璃**拇指指令舱**）↔ Deck 2（全屏沉浸式多工具工作台：Diff / Files / Browser / Terminal / Desktop \+ 底部单手辅助条） | ① 任意空白处右滑拉出 Deck 0 抽屉；② 右缘左滑或点顶栏 \+N \-M 变更胶囊滑入 Deck 2 工作台；③ 顶栏胶囊**下拉**即刻唤出全局玻璃 Command Palette；④ Android 16/17 边缘预测性返回（Predictive Back）实时跟手预览底层页面并支持动画中途打断回退 | 锁屏、AOD 与状态栏集成 Android 16/17 **Notification.ProgressStyle Live Updates**（实时显示进度段、Needs Input 阻断态与一键 Approve / Decline 快捷操作，无需解锁即可完成审批） |
| **大折叠屏展开态**（600dp ≤ sw \< 840dp） | **双栏并行 Scene**（ListDetailPaneScaffold）：左栏固定展示 Deck 1 主对话与拇指指令舱，右栏常驻 Deck 2 工程工作台（Diff / Files / Terminal / Browser）；Deck 0 作为边缘浮层玻璃抽屉按需呼出 | 对话与代码 Diff / 实时浏览器预览同屏对照；拖拽中缝分割线动态调比；折叠/展开状态切换在 Android 17 下不重启 Activity 零状态丢失 | 自动适配桌面折叠半折态（Tabletop Mode）：上半屏展示代码 Diff 或终端日志，下半屏铺开舒适输入与审批控制区 |
| **平板与 Android 17 桌面模式**（sw ≥ 840dp） | **全三栏 1:1 桌面拓扑**（ThreePaneScaffo\[span\_156\](start\_span)\[span\_156\](end\_span)ldNavigator）：左栏常驻约 275dp 导航栏 \+ 中央主对话 \+ 右侧多标签工作台，与桌面端空间心智完全同构 | 依托 Compose 1.11+ 将外接触控板原生识别为 PointerType.Mouse，自动解锁全套桌面端 Ctrl/Meta 快捷键、双指缩放、精准文本拖选与右键上下文菜单 | 支持 Android 17 多窗口自由缩放、外部显示器通用光标（Universal Cursor）与 Codex Micro USB-C/BLE 硬件直连 |

在单手手机（Deck 1）的微操布局上，顶部仅悬浮一枚 48dp 高的磨砂动态胶囊：左侧展示当前项目/工作树名与分支徽标（点按弹起环境、分支与 Handoff 快捷页），右侧嵌入实时 \+N \-M 变更胶囊与主机连通呼吸点。屏幕底部紧贴手势导航条上方构建**拇指指令舱**，自下而上堆叠三层：底行是多行自适应 BasicTextField(TextFieldState) \+ 附件/语音/发送或停止键；中行是极简能力胶囊条（模型 \+ 推理深度 \+ ∞ \+ / @ \$ \+ 沙盒态）；当存在长时任务或排队消息时，顶层无缝弹起 **Live Progress / Queue 悬浮条**——单指**右滑排队条即可一键触发 Stee\[span\_165\](start\_span)\[span\_165\](end\_span)r 插队引导**，左滑撤回，彻底告别手机端难以按出的 Cmd+Enter 组合键。

#### **1.3 桌面端 → 安卓端 100% 全功能无损映射表**

下表将第一部分拆解出的**全部**页面、工作态、专业面板、控件与系统集成项逐一落地至安卓原生交互，不留任何功能阉割：

| 功能域 | 桌面端原生功能 / 控件 | 安卓端无损落地方案 | 移动端交互设计理由 |
| :---- | :---- | :---- | :---- |
| **顶层与导航** | ChatGPT（Chat/Work）与 Codex 模式切换 | Deck 0 抽屉顶栏三段胶囊 \+ 长按主舞台顶栏胶囊快切 | 降低误触风险，同时两步内直达普通对话或深度工程流 |
| **顶层与导航** | 左侧栏（Projects / Multi-folder / Pinned / Recents / Collapse all） | Deck 0 玻璃抽屉 \+ 长按项目弹 Action Sheet（Add folder / Make primary / Collapse all / Archive all） | 窄屏通过细竖缩进线与工作树计数徽标清晰表达多级层级 |
| **顶层与导航** | Activity 待办聚合视图（按日分组/筛选/隐藏定时） | 抽屉首位置顶独立页 \+ 主舞台顶栏琥珀色待审批角标直达 | 手机端碎片时间最高频需求是远程审批与排障，优先置顶 Needs Input |
| **顶层与导航** | 命令面板（⌘K）与快速文件检索（⌘P） | 主舞台顶栏**下拉手势**唤起全屏玻璃 Command Palette（内置 All / Chats / Files / Commands 过滤胶囊） | 将桌面双快捷入口合二为一，贴合移动端单手下拉直觉 |
| **顶层与导航** | 多窗口、Pop-out 对话与 Side Chat（旁路问答） | 顶栏图标拉起**半屏毛玻璃 Side Chat Sheet**；平板与 Android 17 桌面模式支持独立多窗口 Activity | 追问状态解释时主线程在半透背景中持续可见，不打断主进度 |
| **顶层与导航** | 编辑器/预览路径面包屑（Breadcrumbs） | Deck 2 顶部二级细轨渲染可横向滚动的路径面包屑，长按文件名呼出 Copy path / Add to @Chat / Share 菜单 | 保留完整目录定位感，且避免长路径挤占代码区首行 |
| **工作树与环境** | Local / Worktree / SSH / Cloud \+ 环境搜索 \+ 分支 \+ Handoff \+ .worktreeinclude | 顶栏环境胶囊弹起 **Execution Bottom Sheet**（内置云主机/环境实时搜索框、分支选择、Create branch here 与一键 Hand off 安全向导） | 将低频强结构配置收纳入半屏单页，保持底部输入舱极简清爽 |
| **复合输入** | ProseMirror 多行输入 \+ 粘贴转链接 \+ 超长文本转附件 \+ 附件横滚 | Compose 1.13 BasicTextField(TextFieldState) 内联富文本芯片 \+ 剪贴板 URL 一键转链提示条 \+ 超长粘贴自动折叠芯片 \+ 水平附件槽 \+ Android 16 **Embedded Photo Picker** | TextFieldState 零重组同步缓冲自带原生 Undo/Redo；嵌入式选图无需宽泛存储权限 |
| **复合输入** | Composer Predictions（幽灵预测文案） | 输入框内渲染浅灰幽灵文字 \+ 框内**右滑手势**或轻点右侧 Accept 小胶囊写入可编辑草稿，打字即消 | 移动端无实体 Tab 键，框内右滑采纳极符合直觉且绝不误发 |
| **复合输入** | / 指令、@ 上下文、\$ 技能补全 | 软键盘上方原生伴随工具条（Accessory Bar）+ 上弹半屏筛选浮层（带子参数胶囊一键填充） | 避免软键盘弹出时传统 Popover 视口被挤压裁切 |
| **模型与推理** | Model Picker \+ Stepped Reasoning Slider \+ ∞ Persistent \+ Fast \+ Token 环 | 点击模型胶囊弹起**精密控制台 Sheet**：顶部模型卡 \+ 中部全宽刻度磁吸 **Stepped Slider**（配逐级递增线性马达触感）+ 右侧 **∞ Persistent 锁定开关** \+ Fast 开关 \+ 环形 Token 仪表盘 | 手机端横滑全宽刻度尺比桌面端微型弹窗滑块更具操控精准度 |
| **语音生态** | Live Dictation（无时长波形）+ GPT-Live 全双工语音 \+ Read Aloud 朗读 | 短按麦克风在输入舱原位展开**全宽实时声波波形条**（轻点波形切显隐文字）；独立入口进 GPT-Live 全双工沉浸页；每条完成回复底部常驻 **Read Aloud** 播放条并接入系统 MediaSession 锁屏播控 | 契合移动通勤与免手持听读场景，补齐官方安卓端缺失的 Codex Read Aloud 缺口 |
| **状态与干预** | 权限审批卡（Shell / File / MCP / Connector / Browser）与高危二次确认 | 对话内嵌高对比玻璃审批卡 \+ **高危动作滑动/双击防误触确认**；拒绝键旁扩展桌面端欠缺的 **“拒绝并纠偏”内联展开输入框**；同步镜像至锁屏 Live Update 按钮 | 杜绝单手握持误点放行高危指令，并将“拒绝+给替代方案”合并为一步 |
| **状态与干预** | Queue 排队与 Steer 插队引导 \+ Stop / Pause / Fork / Revert | 输入舱上方悬浮队列芯片：**右滑单条立即 Steer**、左滑撤回、长按重排；长按历史消息弹操作单支持 **Edit（回滚重发）**、**Fork from here（节点分叉）**、**Copy Deep Link** | 用单手滑动替代组合快捷键，发送异常强制退回保留草稿与队列 |
| **状态与干预** | Persistent Resting 零 Token 休眠 \+ Goal 计时 \+ 多子代理并行 | 顶栏胶囊明晰区分 Working / Resting (0 tok) / Paused (10h 9m)；点击子代理工作点展开**并发子代理追踪底板** | 消除后台长任务的额度与续航焦虑，随时透视子代理进展 |
| **专业工程面板** | Code Review Diff（Unified/Split/换行/折测试/多仓库/三级 Stage\&Revert/PR Inbox） | Deck 2 Diff 页竖屏默认 **Unified Diff**（词级高亮 \+ 换行切换 \+ 双指外扩或横屏自动切 **Split Diff**）；**右滑 Hunk 暂存、左滑 Hunk 回滚**；长按或点行号 \+ 展开内联批注框，底部常驻批量发送条；完整覆盖 PR Summary / Changes / Checks（含一键 Fix）/ Stack / Threads 与 Suggested Edit 一键复制 | 以滑动手势与底部批量条将手机升级为真正高效率的生产级 Code Review 终端 |
| **专业工程面板** | Files 文件树与 ripgrep 检索 | Deck 2 Files 页采用虚拟化目录树 \+ 顶部 ripgrep 实时过滤框；单行左滑呼出 Add to @Chat、Copy Path、Download | 左滑快捷条替代桌面右键菜单，省去长按停顿 |
| **专业工程面板** | 多标签集成终端（PTY \+ Local Actions） | Deck 2 Terminal 页搭载原生 Canvas/Compose 高帧终端（共享宿主机/AVF PTY、多标签胶囊、双指捏合调字号）+ **软键盘顶置专业按键条**（Esc/Tab/Ctrl/Alt/方向键///\` | /Ctrl+C/L\` 及 Local Actions 快捷钮） |
| **专业工程面板** | 内置浏览器与元素拾取批注器（Annotate \+ Adjust \+ Device Toolbar \+ CDP） | Deck 2 Browser 页基于隔离 WebView \+ CDP Bridge（手机/桌面视口切换）；激活 **Annotate 光学放大镜模式**：手指按压页面在指尖上方弹出 **2× 放大镜 Loupe**，精准锁定 DOM 节点或双点拉框，底栏展开 **Adjust 参数微调条**（字号/间距/色值）与批注框，导出同构 DOM 选择器与带标截图 | 以光学放大镜化解手指遮挡难以点选微小网页元素的移动端难题 |
| **专业工程面板** | 全格式产物预览器（MD/Code/PDF/DOCX/XLSX/PPTX/ZIP/Image Canvas）与浮动选区工具条 | Deck 2 原生预览器：Code/MD 支持 :lineNumber 带行号精准跳转高亮（补齐桌面缺陷）并记忆 Source/Preview；选中文档/代码文本上方浮现**玻璃 Floating Toolbar**（批注/引用至对话/复制）；PDF/DOCX/表格/PPT 默认启用 **saved 批量批注队列**审阅提交；ZIP 内存流直接浏览内部文件免解压；图片支持双指缩放 Focused / Canvas 与落针批注；原生 ShareSheet 分享 | 在手机上无损实现跨文档批量审阅与设计图定点反馈 |
| **自动化与扩展** | Scheduled Automations（RRULE / 事件触发）、Plugins & Skills、MCP OAuth | 抽屉 Scheduled 收件箱可视化配置时间周期/RRULE 与 Run now；Plugins 目录经 Chrome Custom Tabs 无缝完成 MCP OAuth 授权与工具审批规则设置 | 借助原生 Custom Tabs 保障 OAuth 回跳深链与会话安全 |
| **系统级集成** | Appshots、Menu Bar / 悬浮宠物、Computer Use 接管、Codex Micro | ① **Appshot** → 下拉 **Quick Settings Tile** \+ 系统 Share / Assist 抓屏，按 60 秒规则自动归入对话；② **Menu Bar / Pet** → Android 16/17 **Notification.ProgressStyle Live Updates**（锁屏/AOD/状态栏实时进度与一步审批）+ 可选 Android **Bubbles** 悬浮气泡；③ **Computer Use** → Deck 2 实时画面流 \+ 底部**虚拟触控板（Take over）** \+ 顶栏常驻高醒目红色 **紧急中断（Abort / Esc）键**；④ **Codex Micro** → 原生 USB-C OTG HID 与 BLE 蓝牙直连映射物理按键与六色背光 | 充分利用 Android 16/17 系统原语，实现锁屏免解锁掌控智能体全流程 |

### **2. 基于安卓最新顶级架构的视觉、特效与动效落地规范**

本方案锚定 **2026 年 12 月最新稳定安卓原生栈**：compileSdk 37.1（Android 17，API 37）、minSdk \[span\_406\](start\_span)\[span\_406\](end\_span)\[span\_408\](start\_span)\[span\_408\](end\_span)28、Kotlin 2.2+、AGP 9.x、**Jetpack Compose 1.13（BOM 2026.11.01）**、**Compose Material 3 1.5.0 Stable（完整 Material 3 Expressive 体系）**、**Navigation 3 1.2.2 Stable**、**Haze 2.2.0**（结合单通道 **AGSL RuntimeShader**，参考 PrismalAGSL 能力分层范式）以及 Android 17 原生 **Vulkan 1.4 \+ ANGLE** 渲染管线、无锁 MessageQueue 与 ART 分代 GC。

#### **2.1 移动端视觉设计系统 Token 规范（Compose Native）**

为在 AMOLED 旗舰屏上完整继承 Codex electron-dark 与 electron-light 的精密气质，通过 CompositionLocal（LocalCodexColors、LocalCodexTypography、LocalCodexShapes）精确绑定 Material 3 1.5.0 的 7 级容器角色。  
在**色彩与表面层级**上，深色模式将底层抽屉锚定 surfaceContainerLowest（#141414，提供可选 AMOLED 纯黑 #0\[span\_242\](start\_span)\[span\_242\](end\_span)00000 开关），主画布为 surface（#181818），次级菜单与折叠轨为 surfaceContainerLow（#1F1F1F），工作台卡片为 surfaceContainer（#222222），底部拇指指令舱为 surfaceContainerHigh（#272727 / 玻璃态 90% 着色），高海拔审批卡与弹窗为 surfaceContainerHighest（#2C2C2C / #343434 96% 透）；强调色严格沿用 #339CFF（图标 #7FC1FF，柔和底 #0C253D），Diff 增删沿用 #40C977（23% 透底）与 #FA423E（23% 透底），按钮交互叠加严格复刻桌面端 2.7% → 5.0% → 7.5% → 11.5% 白色 Alpha 梯度。浅色模式对应 #EDEDED（内嵌代码井）→ #F6F6F6（抽屉与指令舱）→ #FAFAFA（工作台）→ #FFFFFF（主画布与弹窗），前景主/次/弱三阶采用 #1A1C1F / 69.5% / 49.5%，全部文本与底色组合强制通过 ≥4.5:1 无障碍对比度校验。  
在**连续曲率同心圆角与排版规范**上，全 App 采用 Haze 2.2 连续曲率超椭圆 ContinuousRoundedCornerShape 取代生硬圆弧拐角：全宽 Bottom Sheet 顶部 28.dp，拇指指令舱外框 24.dp，舱内输入框与控件严格按同心法则计算为 24.dp \- 6.dp \= 18.dp，消息与审批卡 16.dp，内嵌标签与代码块 10.dp，微型按钮与徽标 8.dp。排版端采用系统无衬线可变字体（Roboto Flex \+ 显式 Noto Sans CJK SC 中文兜底，彻底杜绝桌面端 CJK 缺字回退问题），正文基准 14.5.sp（行高 21.sp），紧凑侧栏与元数据 13.sp（行高 18.sp）；代码与终端随包内置 **JetBrains Mono**（含常用 Nerd Font 字形子集，默认 13.sp，行高 19.sp，锁定 letterSpacing \= 0.sp）；所有计时、行号、Token 与 Diff 统计启用 fontFeatureSettings \= "tnum" 等宽数字。

#### **2.2 源码级光效、液态毛玻璃与微质感 1:1 还原及超越实现**

为确保在 120Hz 高刷屏上实现顶级光学质感同时彻底杜绝无效重组与掉帧，所有动态材质和光效全部收敛至 **Draw Phase（绘制阶段）与单通道 GPU 着色器**。  
**实时背景模糊、渐进虚化与液态玻璃**：对话流上下边缘采用 Compose 1.13 原生绘制阶段 Modifier.blur 与 BlurRadiusSpec.verticalGradient（结合 BlurStop 与 BlurredEdgeTreatment.Unbounded），让滚动消息自然消融于顶部胶囊与底部指令舱之后，替代传统生硬渐变遮罩：  
val feedProgressiveBlur \= remember {  
    BlurRadiusSpec.verticalGradient(  
        listOf(  
            BlurStop(0.00f, 16.dp),  
            BlurStop(0.10f, 4.dp),  
            BlurStop(0.16f, 0.dp),  
            BlurStop(0.84f, 0.dp),  
            BlurStop(0.90f, 6.dp),  
            BlurStop(1.00f, 20.dp),  
        )  
    )  
}

悬浮拇指指令舱、顶栏胶囊与左侧玻璃抽屉采用 *Haze 2.2.0* 的 Modifier.hazeGlass（绑定 HazeInput.Sources(hazeState) 与 GlassStyle.Regular）及 hazeGlassContainer 动态融合容器，呈现真实背景采样、连续曲率边缘折射、内缘顶底高光（rimHighlight）与左右微暗轮廓（edgeOutline）。依托 Haze 2.2 的关键底层优化，控件按压微胀（scale 1.0f → 1.06f）与色温切换不再触发图层重录（官方 Pixel 8a 9 玻璃面实测 P90 CPU 帧耗时降低 33–40%），在低于 HazePerformanceMode.Quality 档位下宽模糊自动下采样源纹理（Pixel 6 实测 P90 CPU 帧耗时降低约 21%）。对于阻断审批弹窗与菜单浮层，直接采用 Compose 1.13 原生 DialogProperties(blurBehindRadius \= 20.dp, scrimAlpha \= 0.24f, windowShape \= ContinuousRoundedCornerShape(24.dp)) 与 PopupProperties(blurBehindRadius \= 12.dp)，并实时观测 WindowInfo.isCrossWindowBlurEnabled——当系统不支持或关闭跨窗模糊时立即将 scrimAlpha 抬升至 0.56f 并切换至不透明表面。  
**1px 方向性高光描边与双层弥散阴影**：利用 Compose 1.13 Modifier.border 原生支持在任意形状上绑定 ShaderBrush(RuntimeShader) 的特性，叠加 Compose 1.9+ 原生 Modifier.dropShadow() 与 Modifier.innerShadow()，单通道精准还原桌面端炭黑面板的精密倒角高光与轻盈双层接触/环境影：  
@Language("AGSL")  
private const val SPECULAR\_RIM\_AGSL \= """  
uniform float2 size;  
uniform float4 topColor;    // Dark: rgba(1,1,1,0.16), Light: rgba(0.1,0.11,0.12,0.10)  
uniform float4 edgeColor;   // Dark: rgba(1,1,1,0.06), Light: rgba(0.1,0.11,0.12,0.05)  
uniform float4 bottomColor; // Dark: rgba(1,1,1,0.02), Light: rgba(0.1,0.11,0.12,0.08)

half4 main(float2 coord) {  
    float y \= clamp(coord.y / max(size.y, 1.0), 0.0, 1.0);  
    float xCenter \= 1.0 \- abs((coord.x / max(size.x, 1.0)) \* 2.0 \- 1.0);  
    float specular \= smoothstep(0.0, 0.35, 1.0 \- y) \* (0.65 \+ 0.35 \* xCenter);  
    half4 base \= mix(half4(edgeColor), half4(bottomColor), smoothstep(0.5, 1.0, y));  
    return mix(base, half4(topColor), specular);  
}  
"""  
\`\`\`\[span\_96\](start\_span)\[span\_96\](end\_span)

\*\*视口安全 AGSL 绘制期文字扫光\*\*：汲取桌面端 \`14,280 × 25px\` 合成层失控占用 15.6% GPU 的教训\[span\_428\](start\_span)\[span\_428\](end\_span)，安卓端将文字扫光完全实现于单通道 AGSL \`RuntimeShader\`，内部硬性约束光束归一化宽度上限 \`min(size.x, 960.0)\` 并对文本开启单行省略裁切，精确复刻桌面端 \*\*\`112°\`\*\* 倾斜光束与 \*\*2000ms\*\* 呼吸周期；同时绑定 Compose 1.11+ 的 \*\*\`Modifier.onVisibilityChanged { visible \-\> isAnimating \= visible }\`\*\* 控制 \`withFrameMillis\` 帧循环——一旦状态行滑出视口、切换至工作台或应用退入后台，着色器时钟瞬间挂起零重绘，彻底规避桌面端合成层膨胀风险（具体帧耗须在目标设备 GPU Profiler 中实测标定）\[span\_429\](start\_span)\[span\_429\](end\_span)\[span\_430\](start\_span)\[span\_430\](end\_span)\[span\_431\](start\_span)\[span\_431\](end\_span)：

\`\`\`kotlin  
@Language("AGSL")  
private const val CODEX\_SHIMMER\_AGSL \= """  
uniform float2 size;  
uniform float progress;      // 0.0 \-\> 1.0, 2000ms 循环，仅绘制阶段更新 uniform  
uniform float4 baseColor;    // 暗色 #FFFFFF 58% / 浅色 #1A1C1F 48%  
uniform float4 peakColor;    // 暗色 #FFFFFF 98% / 浅色 #1A1C1F 95%  
uniform shader content;

half4 main(float2 coord) {  
    half4 px \= content.eval(coord);  
    if (px.a \<= 0.001) return px;  
    float u \= (coord.x \- coord.y \* 0.404) / max(min(size.x, 960.0), 1.0);  
    float center \= mix(-0.30, 1.30, progress);  
    float beam \= exp(-pow((u \- center) / 0.12, 2.0));  
    half3 rgb \= mix(half3(baseColor.rgb), half3(peakColor.rgb), beam);  
    float alpha \= mix(baseColor.a, peakColor.a, beam) \* px.a;  
    return half4(rgb \* alpha, alpha);  
}  
"""

**无重组形态变形与状态动画**：智能体核心状态徽标（Idle 圆 → Thinking 四叶星 → Resting 弯月 → Completed 勾选）直接采用 Compose 1.13 内置的 **MorphPolygonShape(morph, progress \= { progress })** 在绘制阶段无重组插值；长时任务加载轨采用 Material 3 1.5.0 稳定组件 **LinearWavyProgressIndicator**（Float.NaN 自动呈波浪不确定态，收到确定进度后丝滑过渡）；全部静态 SVG 图标默认共享 Compose 1.13 VectorPainter 光栅缓存（isVectorDrawCacheSharingEnabled）大幅削减列表滚动内存分配。

#### **2.3 物理弹簧动效编排与宽频线性马达触感体系（Motion & Haptics）**

动效框架全面采用 **Material 3 Expressive（1.5.0 Stable）双轨 MotionScheme 弹簧物理系统**：将冷静利落的 **MotionScheme.standard()** 作为应用骨架默认方案（覆盖抽屉、工作台切页、列表增删与手风琴折叠），仅将带有克制微弹过冲的 **MotionScheme.expressive()** 局部注入占界面 1–3% 的关键焦点时刻（审批卡弹出、拇指指令舱展开、语音球激活、滑块磁吸与预测性返回释放）。所有透明度和色温切换统一由临界阻尼（dampingRatio \= 1.0f）的 Effects 弹簧驱动，确保绝对零过冲闪烁。  
在宽频线性马达触感反馈架构（Wideband Haptics）上，针对旗舰机型 X 轴线性马达，我们优先基于 **Android 16（26Q4）/ Android 17 QPR2 全新的 VibrationEffect.Builder 时间轴编排 API**（自带框架层自动降级回退，取代无回退的旧版 VibrationEffect.Composition）与 **PWLE 连续包络构建器**（硬件无关感知曲线 BasicEnvelopeBuilder 与旗舰 FOAM 频响曲线 WaveformEnvelopeBuilder），在低版本则平滑映射至 Jetpack Compose HapticFeedbackType 语义常量：

| 交互场景 | 触感物理隐喻 | Android 16/17（API 36+）旗舰实现 | 低版本 / 通用回退（Compose HapticFeedbackType） |
| :---- | :---- | :---- | :---- |
| **分段推理滑块刻度切换**（Instant → Ultra） | 机械相机光圈环阻尼咔哒 | VibrationEffect.Builder().addPreset(0L, Preset.create(PRESET\_TICK, scale \= 0.35f \+ tierIndex \* 0.12f))（振幅随推理档位逐级加重，指尖直觉感知算力深度） | HapticFeedbackType.SegmentTick |
| **激活 ∞ Persistent 模式** | 涡轮平滑蓄力锁止 | BasicEnvelopeBuilder().setInitialSharpness(0.2f).addControlPoint(0.75f, 0.85f, 80).addControlPoint(0.0f, 0.3f, 40).build()（满足起止强度为 0 且点间距 ≥20ms 契约） | HapticFeedbackType.ToggleOn |
| **Hunk 右滑 Stage / 左滑 Revert 越阈** | 精密卡扣落锁 | VibrationEffect.Builder().addPreset(0L, Preset.create(PRESET\_CLICK, 0.85f))（滑过 35% 触发一次，回退取消轻触发 PRESET\_LOW\_TICK 0.4f） | HapticFeedbackType.GestureThresholdA\[span\_442\](start\_span)\[span\_442\](end\_span)ctivate |
| **审批通过 / 拒绝 / 高危拒绝熔断** | 双击清脆确认 vs 低频沉闷阻滞 | 通过：0ms PRESET\_CLICK(0.7f) \+ 75ms PRESET\_TICK(0.95f)；拒绝：BasicEnvelopeBuilder 140ms 低锐度双脉冲（sharpness \= 0.15f） | HapticFeedbackType.Confirm / HapticFeedbackType.Reject |
| **任务完成 / 远程审批阻塞提醒** | 轻柔唤醒敲击 | 审批阻塞：0ms PRESET\_CLICK(0.9f) \+ 110ms PRESET\_CLICK(0.9f) \+ 220ms PRESET\_LOW\_TICK(0.5f) | HapticFeedbackType.Confirm |
| **浏览器 Annotate 放大镜吸附 DOM 节点** | 细微磁吸定位感 | Preset.create(PRESET\_LOW\_TICK, 0.3f)（按 40ms 节流防止密集滑动发麻） | HapticFeedbackType.TextHandleMove |
| **紧急中止 Computer Use 接管** | 沉实按压闸断 | 检测到 Vibrator.areEnvelopeEffectsSupported() 后执行 WaveformEnvelopeBuilder 60Hz→140Hz→50Hz 120ms 急停包络，不支持则回退 Builder 双 PRESET\_CLICK 1.0f | HapticFeedbackType.LongPress / Reject |

#### **2.4 多性能机型优雅分级与无障碍兜底策略**

为在旗舰机型拉满液态玻璃质感的同时确保中低端机型及高温省电场景全程稳帧，客户端启动时依据运行时能力探针（Build.VERSION.SDK\_INT、WindowInfo.isCrossWindowBlurEnabled、ActivityManager.isLowRamDevice、Vibrator.areEnvelopeEffectsSupported()、系统热状态回调 / ADPF 以及无障碍开关）动态决策四档渲染策略。  
**Tier S（旗舰全效 · Android 16/17 API 36–37 且热态正常）** 启用全套 Haze 2.2 液态玻璃（含边缘微折射、融合边缘与免重录按压微胀）、Compose 1.13 Modifier.blur 渐进滚动虚化、DialogProperties 跨窗模糊、AGSL ShaderBrush 1px 方向高光描边、AGSL 视口裁切扫光、MorphPolygonShape 绘制期变形、VibrationEffect.Builder \+ PWLE 宽频触感，以及通过 canPostPromotedNotifications() 与 hasPromotableCharacteristics() 校验的 Notification.ProgressStyle 锁屏与状态栏 Live Updates（不依赖自定义 View 且频道级别 ≥ IMPORTANCE\_DEFAULT）。**Tier A（现代高刷 · Android 13–15 API 33–35）** 保留 AGSL 单通道高光描边、AGSL 扫光与低于 HazePerformanceMode.Quality 的下采样背景模糊（关闭色散折射节约 GPU 带宽），触感采用 Compose HapticFeedbackType 语义常量与预定义波形，通知回退为带进度条和快捷审批按钮的高优前台服务通知。**Tier B（标准硬件模糊 · Android 12 API 31–32）** 降级至硬件 RenderEffect 静态高斯模糊（关闭 AGSL 折射与自定义着色器），高光描边回退为预缓存垂直渐变 0.5.dp 边框，文字扫光回退为受 onVisibilityChanged 门控的轻量 drawWithCache 线性渐变刷。  
**Tier C（低端 / 省电 / 热节流 / 无障碍兼容态 · API 28–30 或用户开启减模糊与减动效）** 实施双轨独立降级。首先，当检测到 Android 17 系统 Settings \> Accessibility \> Color & motion \-\> Reduce blur effects 开启、WindowInfo.isCrossWindowBlurEnabled \== false 或设备触发热降频时，零延迟切换至与桌面端同源的 \--\*-opaque 不透明炭灰/纯白表面，将模态 scrimAlpha 抬升至 0.56f 并略微加强细描边对比度，在彻底零模糊带宽消耗下保持清晰层级。其次，当系统开启“移除动画”（!ValueAnimator.areAnimatorsEnabled()）或用户在客户端内开启独立的“关闭装饰扫光（保留进度状态）”**开关时，吸取桌面端全部历史教训：所有空间位移切换转为瞬态或 120ms 纯淡入淡出、彻底关闭文字扫光改显高对比静态文案、关闭列表平滑惯性滚动，但**强制保留无歧义的状态进度指示（如静态脉冲角标或确定态进度条），在保护前庭敏感用户的同时守住专业开发工具的状态可观测底线。

### **3. 工程落地分阶段里程碑检查清单**

为便于产品、设计系统与安卓架构团队即刻进入迭代排期，建议按四个可独立验收的里程碑推进落地：

> 1. **M1 — 协议内核与主舞台闭环（第 1–4 周）**：基于 Kotlin Coroutines \+ OkHttp/Ktor WebSocket 落地 codex app-server JSON-RPC v2 全量对等客户端（覆盖 initialize、thread/\*、turn/\*、item/\*、readState 及五项弱网与 16 MiB 帧容错契约）；交付 Compose 1.13 LocalCodexColors 双主题 Token、拇指指令舱（BasicTextField(TextFieldState) \+ 全宽 Stepped Slider \+ ∞）、流式 Markdown/Shiki 代码高亮与审批卡（含“拒绝并纠偏”内联输入）。  
> 2. **M2 — 工程工作台与大屏全形态无损（第 5–8 周）**：集成 Navigation 3 1.2.2 三甲板路由与 ThreePaneScaffoldNavigator 大屏自适应（满足 Android 17 sw ≥ 600dp 合规）；交付 Deck 2 五大核心工具——Unified/Split Diff（三级 Stage/Revert 与行内批注）、ripgrep 文件树与面包屑、带专业辅助键盘条的多标签原生终端、带 2× 光学放大镜 Loupe 的内置浏览器 Annotate/Adjust 工具，以及默认批处理批注的全格式文档/ZIP 预览器。  
> 3. **M3 — 顶级质感渲染、弹簧与宽频触感雕琢（第 9–11 周）**：合入 Haze 2.2 液态毛玻璃、Compose 1.13 BlurRadiusSpec 渐进虚化、SPECULAR\_RIM\_AGSL 1px 方向高光、CODEX\_SHIMMER\_AGSL 视口安全扫光、MorphPolygonShape 绘制期变形、Material 3 Expressive 双轨 MotionScheme 与 Android 16/17 VibrationEffect.Builder / PWLE 宽频马达触感，并完成 Tier S/A/B/C 四级实机帧率与无障碍回归测试。  
> 4. **M4 — 系统级生态深度打通（第 12–14 周）**：上线 Android 16/17 Notification.ProgressStyle 锁屏与状态栏 Live Updates 实时追踪和免解锁审批、Quick Settings Tile Appshot 抓屏、Android 17 AVF 本地 Linux 端侧执行桥接、GPT-Live 全双工语音与 Read Aloud MediaSession 播控，以及 Codex Micro USB-C OTG / BLE 硬件外设直连映射。

#### **引用的文献**

1\. Release Notes \- OpenAI, https\://openai.com/products/release-notes/ 2. Codex Updates by OpenAI \- December 2026 \- Releasebot, https\://releasebot.io/updates/openai/codex 3. OpenAI Codex Desktop App \- Tech Stack Teardown \- GitHub, https\://github.com/kohoj/codex-app-teardown 4. The Architecture Behind OpenAI's Codex Desktop App \- Jiwei Yuan, https\://yuanjiwei.com/20250215-architecture-behind-codex/ 5. Windows Desktop: concurrent reasoning summaries correlate with, https\://github.com/openai/codex/issues/33996 6. macOS build 30866: whole desktop app crashes during Threads, https\://github.com/openai/codex/issues/64021 7. GitHub \- mfskys/M3E-Skills: 适用于 Android Jetpack Compose 的, https\://github.com/mfskys/md3e-skill 8. Android haptics API reference | Views \- Android Developers, https\://developer.android.com/develop/ui/views/haptics/haptics-apis 9. navigation3 | Jetpack \- Android Developers, https\://developer.android.com/jetpack/androidx/releases/navigation3 10. macOS: Bottom panel settings disappear and terminal placement is, https\://github.com/openai/codex/issues/62234 11. Codex App: bottom toolbar and integrated terminal remain invisible, https\://github.com/openai/codex/issues/42664 12. App Server: peer-client co-presence with the live TUI thread (RFC), https\://github.com/openai/codex/issues/21551 13. codex/codex-rs/app-server-daemon/README.md at main \- GitHub, https\://github.com/openai/codex/blob/main/codex-rs/app-server-daemon/README.md 14. Linux Terminal still not working on stable One UI 8, https\://community.samsung.com/uk/conversations/galaxy-z-fold-z-flip/linux-terminal-still-not-working-on-stable-one-ui-8/eu\_13238621 15. macOS desktop notifications appear but completion sound does not, https\://github.com/openai/codex/issues/32535 16. \[macOS\] Blank image block in ChatGPT conversation: composite, https\://github.com/openai/codex/issues/43153 17. Worktrees \- ChatGPT Learn, https\://learn.chatgpt.com/docs/environments/git-worktrees 18. Appshots \- ChatGPT Learn, https\://learn.chatgpt.com/docs/appshots 19. Plugins \- ChatGPT Learn, https\://learn.chatgpt.com/docs/plugins 20. Features \- ChatGPT Learn, https\://learn.chatgpt.com/docs/features 21. Code Review: remember the word-wrap setting in PR diffs #50090, https\://github.com/openai/codex/issues/50090 22. Projects and chats \- ChatGPT Learn, https\://learn.chatgpt.com/docs/projects 23. OpenAI/ChatGPT Codex Desktop App Update V26.831.21537 Sep 1, https\://community.openai.com/t/openai-chatgpt-codex-desktop-app-update-v26-831-21537-sep-1-2026-wiped-projects/1394486 24. show local Codex CLI sessions in the desktop app · Issue #24197, https\://github.com/openai/codex/issues/24197 25. Long-running work \- ChatGPT Learn, https\://learn.chatgpt.com/docs/long-running-work 26. \[Windows\]\[26.1027.30824\] Files pane right-click menu regressed to, https\://github.com/openai/codex/issues/58294 27. Commands | ChatGPT Learn, https\://developers.openai.com/codex/reference/commands 28. Add keyboard shortcut option to show/hide mini & pets · Issue #48633, https\://github.com/openai/codex/issues/48633 29. Pets \- ChatGPT Learn, https\://learn.chatgpt.com/docs/pets 30. \[Windows\] Codex 26.1007.9446.0 displays raw CSS instead of main, https\://github.com/openai/codex/issues/54292 31. OpenAI details Codex's Persistent Mode for keeping GPT-6.3 Astra, https\://the-decoder.com/openai-details-codexs-persistent-mode-for-keeping-gpt-6-3-astra-working-without-repeated-prompts/ 32. Finished Codex Desktop task stays as New chat and is absent on, https\://github.com/openai/codex/issues/25332 33. Composer predictions no longer appear on personal Pro account, https\://github.com/openai/codex/issues/62780 34. Add context-aware suggested next prompts to the composer #42587, https\://github.com/openai/codex/issues/42587 35. Composer Predictions stopped appearing after desktop update, https\://github.com/openai/codex/issues/55219 36. Developer commands | ChatGPT Learn, https\://learn.chatgpt.com/docs/developer-commands 37. Codex can resolve a structured workspace plugin mention ... \- GitHub, https\://github.com/openai/codex/issues/67270 38. Developer settings \- ChatGPT Learn, https\://learn.chatgpt.com/docs/developer-settings 39. Help users find the skill picker from the Codex desktop / menu #64741, https\://github.com/openai/codex/issues/64741 40. Codex will not enter Plan Mode · Issue #35237 \- GitHub, https\://github.com/openai/codex/issues/35237 41. full-auto / bypass not working? #2138 \- openai codex \- GitHub, https\://github.com/openai/codex/discussions/2138 42. A customizable model slider in Codex \- OpenAI Developer Community, https\://community.openai.com/t/a-customizable-model-slider-in-codex/1417660 43. Windows app reasoning effort resets from Extra High to Instant #42435, https\://github.com/openai/codex/issues/42435 44. \[macOS Desktop 26.1120.41243\] Context usage is missing ... \- GitHub, https\://github.com/openai/codex/issues/63542 45. Codex Desktop no longer shows visible context/token usage indicator, https\://github.com/openai/codex/issues/23794 46. \[zh-TW\]\[Windows Desktop\] Context window tooltip uses “自字元” for, https\://github.com/openai/codex/issues/55882 47. ChatGPT release notes | OpenAI Help Center, https\://help.openai.com/en/articles/6825453-chatgpt-release-notes 48. \[Windows\] Dictation waveform appears before recording is ready, https\://github.com/openai/codex/issues/57400 49. Read Aloud (TTS) button for Codex replies on Android · Issue #67319, https\://github.com/openai/codex/issues/67319 50. Read Aloud takes \~40 seconds to start in Codex Windows app #39683, https\://github.com/openai/codex/issues/39683 51. Codex CLI: add pre-apply interactive diff approval for every file edit, https\://github.com/openai/codex/issues/39939 52. Claude Code Desktop vs CLI: Which Should You Use? \- Agentastic, https\://www\.agentastic.dev/compare/claude-code-desktop-vs-cli 53. Claude Code Desktop Guide: Worktrees, Parallel Sessions, Diffs, https\://ccleaks.com/news/claude-code-desktop-redesign 54. Codex App: make the file tree/sidebar resizable or show full ... \- GitHub, https\://github.com/openai/codex/issues/18678 55. \[macOS\] Annotation / element-selector control missing from Codex, https\://github.com/openai/codex/issues/49278 56. \[macOS\]\[Codex Desktop\] file:// tabs are renderable and annotatable, https\://github.com/openai/codex/issues/36552 57. In-app browser annotation outline does not follow component corner, https\://github.com/openai/codex/issues/54725 58. A technical breakdown of the Codex desktop app \- Kitze, https\://www\.kitze.io/posts/codex-electron-app-technical-breakdown 59. Computer Use | ChatGPT Learn, https\://learn.chatgpt.com/docs/computer-use 60. Task progress hover popover opens downward and is obscured by, https\://github.com/openai/codex/issues/60045 61. macOS menu bar usage popover shows stale data until the in-app, https\://github.com/openai/codex/issues/36859 62. first turn sometimes shows "Reconnecting... 2/5" even though app, https\://github.com/openai/codex/issues/18471 63. Windows: right-clicking a relative local file link does not ... \- GitHub, https\://github.com/openai/codex/issues/57037 64. \[Windows\] Tray right-click menu hides primary labels and expands, https\://github.com/openai/codex/issues/67381 65. \[Linux\] Embedded terminal right-click menu only shows Select All, https\://github.com/openai/codex/issues/41705 66. Codex desktop: Steer and queued messages intermittently fail, https\://github.com/openai/codex/issues/51251 67. Codex app automation notifications remain unread after being viewed, https\://github.com/openai/codex/issues/27871 68. \[macOS\] Active ChatGPT conversation stays marked unread after, https\://github.com/openai/codex/issues/66663 69. Theme font settings remain stuck after switching away from ... \- GitHub, https\://github.com/openai/codex/issues/14848 70. Codex Desktop terminal font rendering is still broken / spaced out, https\://github.com/openai/codex/issues/18553 71. \[Windows\] Translucent sidebar stays disabled after switching away, https\://github.com/openai/codex/issues/55204 72. Separate chat text, code block, terminal, and UI font settings ... \- GitHub, https\://github.com/openai/codex/issues/25281 73. macOS desktop app renders UI text with incorrect font/fallback #21511, https\://github.com/openai/codex/issues/21511 74. Support changing font family in IDE Extension · Issue #14738 \- GitHub, https\://github.com/openai/codex/issues/14738 75. Chinese text resolves to a heavier font weight than Latin ... \- GitHub, https\://github.com/openai/codex/issues/29827 76. \[Bug\] Desktop app font setting (JetBrains Mono) not persisted across, https\://github.com/openai/codex/issues/24733 77. Codex App code blocks use Japanese CJK fallback glyphs ... \- GitHub, https\://github.com/openai/codex/issues/31241 78. Codex IDE extension \- ChatGPT Learn, https\://learn.chatgpt.com/docs/codex/ide 79. How to Use Codex for Frontend Design: 2026 Workflow Guide, https\://mowgli.ai/blog/codex-frontend-design 80. Codex Design Guidelines, Grid Rules & CSS Templates | Inspo AI, https\://www\.inspoai.io/design-skills/codex 81. Windows: semi-transparent sidebar causes transparent/undrawn left, https\://github.com/openai/codex/issues/25249 82. Windows 10 desktop app: sidebar background becomes transparent, https\://github.com/openai/codex/issues/25806 83. Problem：Codex App display wrong \- OpenAI Developer Community, https\://community.openai.com/t/problem-codex-app-display-wrong/1381261 84. Mac app shows persistent blurred/translucent overlay below composer, https\://github.com/openai/codex/issues/18341 85. High GPU usage while the app is “thinking” due to tiny useless, https\://github.com/openai/codex/issues/16857?timeline\_page=1 86. \[Windows\] Pet overlay ignores “Reduce motion: Off” when OS, https\://github.com/openai/codex/issues/31382 87. \[Windows\] Working-chat spinners freeze when the desktop app, https\://github.com/openai/codex/issues/59498 88. Provide a reduced-motion mode for the Codex CLI TUI. · Issue #42294, https\://github.com/openai/codex/issues/42294 89. Reduce Motion in accessibility settings should not prevent progress, https\://github.com/openai/codex/issues/22787 90. Reduce motion setting does not disable smooth scrolling #23056, https\://github.com/openai/codex/issues/23056 91. Top menu bar buttons do not respond to clicks on Windows (File, https\://github.com/openai/codex/issues/14450 92. Codex Desktop on Windows: \`.git/FETCH\_HEAD: Permission, https\://github.com/openai/codex/issues/21304 93. \[Windows 10\] Computer Use window capture times out while, https\://github.com/openai/codex/issues/50362 94. OpenAI Codex App for Windows: A Build-It-Yourself Tutorial (With, https\://loongphy.com/en/blog/openai-codex-app-for-windows/ 95. \[Linux/Hyprland\] Pet overlay is 2129 px tall and draws an oversized, https\://github.com/openai/codex/issues/48018 96. Codex App: “Show in menu bar” still leaves Dock icon after closing, https\://github.com/openai/codex/issues/27562 97. notification sounds ignore Windows sound controls and no ... \- GitHub, https\://github.com/openai/codex/issues/48579 98. \[Windows app\] Interim Goal turns still trigger unread/taskbar attention, https\://github.com/openai/codex/issues/53727 99. \[Linux\] ChatGPT tray icon has an opaque white background #63257, https\://github.com/openai/codex/issues/63257 100. Windows Computer Use overlay remains until entire agent turn ends, https\://github.com/openai/codex/issues/46675 101. capture access and gold/yellow display border remain open after, https\://github.com/openai/codex/issues/57101 102. dsh-computer-use\_codex-style \- DeepSeek Harness 插件, https\://dsh.deepseek404.com/detail.php?id=wushi2333%2Fdsh-computer-use\_codex-style 103. codex/codex-rs/app-server-protocol/src/protocol/common.rs at main, https\://github.com/openai/codex/blob/main/codex-rs/app-server-protocol/src/protocol/common.rs 104. app-server: JSON-RPC \`-32600\` is overloaded across "no rollout, https\://github.com/openai/codex/issues/28496 105. app-server UDS closes standard WebSocket-over-UDS handshake, https\://github.com/openai/codex/issues/19688 106. The 2025 Mobile Development Retrospective \- Medium, https\://medium.com/@soumikcse07/the-2025-mobile-development-retrospective-abada8832eb4 107. Remote TUI can remain stale after app-server slow-websocket, https\://github.com/openai/codex/issues/18860 108. Codex Desktop SSH workspace disconnects when image ... \- GitHub, https\://github.com/openai/codex/issues/36518 109. Navigation 3 in Jetpack Compose: A Complete Deep Dive \- Medium, https\://medium.com/@soumikcse07/navigation-3-in-jetpack-compose-a-complete-deep-dive-e661823ca1c4 110. Jetpack Navigation 3: What's New for Compose | by Atul Mishra, https\://medium.com/@atulsmart1996/jetpack-navigation-3-whats-new-for-compose-88642a33767f 111. Android 17: Official features and leaked features that didn't arrive, https\://www\.androidauthority.com/android-17-3561251/ 112. Navigation 3 demo (NavDisplay, NavEntry, back stack as state, https\://github.com/Gurupreet/ComposeCookBook/issues/239 113. Compose 1.13 dialog blur and the no-blur fallback \- Ideaxecution, https\://www\.ideaxecution.com/compose-1-13-dialog-blur-fallback/ 114. What's new in Compose Multiplatform 1.9.3 \- Kotlin, https\://kotlinlang.org/docs/multiplatform/whats-new-compose-190.html 115. Compose Material 3 | Jetpack \- Android Developers, https\://developer.android.com/jetpack/androidx/releases/compose-material3 116. Adding Motion Physics with Jetpack Compose \- Material Design, https\://m3.material.io/blog/m3-expressive-motion-theming 117. 05 · Interaction, motion, and feedback \- LearningUX, https\://learningux.com/en/modules/05-interaction-motion/ 118. No-code haptics \- Hapticlabs, https\://www\.hapticlabs.io/showcase/create-rich-haptic-effects-on-android-16-with-pwle 119. HapticFeedbackType API Reference in ui \- Composables, https\://composables.com/jetpack-compose/androidx.compose.ui/ui/classes/HapticFeedbackType/api 120. Create custom haptic effects | Views \- Android Developers, https\://developer.android.com/develop/ui/views/haptics/custom-haptic-effects 121. Android 17, Android 17 QPR1, and Android 17 QPR2 release notes, https\://source.android.com/docs/whatsnew/android-17-release 122. \[ROM\]\[UNOFFICIAL\]\[16\]\[SM-A127F\] LineageOS 24.0 (Android 17, https\://xdaforums.com/t/rom-unofficial-16-sm-a127f-lineageos-24-0-android-17-for-galaxy-a12-exynos-a12s.4810814/post-90840886 123. Live F1 Update Notification in Android | by Bhoomi Gadhiya, https\://blog.boxbox.club/the-first-app-to-bring-live-update-notification-to-android-8e6a22f30529 124. Live Updates in Android 16: Exploring the Next Evolution of, https\://proandroiddev.com/live-updates-in-android-16-exploring-the-next-evolution-of-notifications-1a5cf5de2068
