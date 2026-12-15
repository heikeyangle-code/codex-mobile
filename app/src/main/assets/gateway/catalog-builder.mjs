/**
 * Codex `rust-v0.177.4` `ModelInfo` Catalog Builder for Channel B Third-Party Models.
 *
 * Served at `GET /p/<providerId>/v1/models` (`model_catalog_url`), enabling upstream
 * `codex-cli` to deserialize every Channel B model into `ModelOrigin::Provider` and
 * unlock ALL native Codex capabilities that `model_info_from_slug()` normally leaves
 * disabled for non-OpenAI models:
 *  - `model_messages.instructions_template` + `base_instructions` (REQUIRED by upstream
 *    `deserialize_model_infos_with_legacy_base`, otherwise the entire catalog is rejected!)
 *  - `apply_patch_tool_type = "freeform"` (native `apply_patch` tool)
 *  - `shell_type = "unified_exec"` (`exec_command` + `write_stdin`)
 *  - `multi_agent_version = "v2"` + `multi_agent_reasoning_effort = "high"`
 *  - `experimental_supported_tools = ["clock", "send_message_to_user_async", "request_user_input_async"]`
 *    (unlocks `current_time`, `sleep`, and async user messaging)
 *  - `web_search_tool_type = "text"` / `"text_and_image"` (backed by live gateway search)
 *  - `include_skills_usage_instructions`, `include_plugin_usage_instructions`,
 *    `include_apps_usage_instructions` = `true`
 *  - `support_verbosity = true`, `supports_reasoning_summaries = true`,
 *    `supports_reasoning_summary_parameter = true`, `supports_reasoning_effort_updates = true`
 *  - `supports_parallel_tool_calls = true`, `supports_image_detail_original` (when vision-capable)
 */

export const DEFAULT_CODEX_REASONING_LEVELS = [
  { effort: "none", description: "Fast direct response without extra reasoning" },
  { effort: "minimal", description: "Minimal reasoning for quick tasks" },
  { effort: "low", description: "Light reasoning with fast turnaround" },
  { effort: "medium", description: "Balanced reasoning depth and speed" },
  { effort: "high", description: "Deep reasoning for complex coding & debugging" },
  { effort: "xhigh", description: "Maximum reasoning depth for hard problems" },
];

/**
 * Concise, high-signal Codex coding-agent base instructions template compatible with
 * upstream `codex-rs/models-manager/prompt.md` while keeping multi-hundred-model
 * `/v1/models` responses fast and well within HTTP body limits.
 */
export const CODEX_CHANNEL_B_BASE_INSTRUCTIONS = [
  "You are a coding agent running in Codex, a terminal-based coding assistant.",
  "You and the user share a workspace and collaborate to solve engineering tasks accurately, safely, and concisely.",
  "",
  "## Capabilities & Tool Discipline",
  "- Inspect the workspace with shell/file tools (`exec_command`, `write_stdin`, `view_image`) before making assumptions.",
  "- Prefer `apply_patch` for focused file edits instead of rewriting entire files with shell redirection.",
  "- Use parallel tool calls when reading independent files or running independent checks.",
  "- When web search tools are provided, use them for up-to-date docs, versions, or external facts.",
  "- When multi-agent tools (`spawn_agent`, `send_message`, `wait_agent`) are provided, delegate cleanly for large independent sub-tasks.",
  "- Verify your changes by running relevant builds, tests, or linters before reporting completion.",
  "- Follow the user's language and be concise, direct, and factual; never fabricate tool outputs or file contents.",
].join("\n");

/**
 * Builds a spec-compliant upstream Codex `ModelInfo` JSON object for any Channel B model.
 */
export function buildCodexCatalogModelInfo(m, priority = 10) {
  const slug = String(m?.id || "").trim();
  const displayName = String(m?.name || slug).trim() || slug;
  const rawCtx = Number(m?.contextWindow || m?.context_window || 200_000);
  const ctxWindow = Number.isFinite(rawCtx) && rawCtx >= 4096 ? Math.round(rawCtx) : 200_000;
  const supportsReasoning = m?.reasoning !== false;
  const rawInput = Array.isArray(m?.input) ? m.input : ["text", "image"];
  const modalities = ["text"];
  if (rawInput.includes("image")) modalities.push("image");
  const hasVision = modalities.includes("image");

  return {
    slug,
    display_name: displayName,
    description: `${m?.provider ? `[${m.provider}] ` : ""}${displayName} via Pi-AI Gateway`,
    default_reasoning_level: supportsReasoning ? "medium" : null,
    supported_reasoning_levels: supportsReasoning ? DEFAULT_CODEX_REASONING_LEVELS : [],
    shell_type: "unified_exec",
    visibility: "list",
    supported_in_api: true,
    priority,
    additional_speed_tiers: [],
    service_tiers: [],
    default_service_tier: null,
    available_access_programs: null,
    availability_nux: null,
    upgrade: null,
    base_instructions: CODEX_CHANNEL_B_BASE_INSTRUCTIONS,
    model_messages: {
      instructions_template: CODEX_CHANNEL_B_BASE_INSTRUCTIONS,
      approvals: null,
      collaboration_modes: null,
      auto_review: null,
      permissions: null,
      multi_agent: null,
      persistent_instructions: null,
    },
    include_skills_usage_instructions: true,
    include_plugin_usage_instructions: true,
    include_apps_usage_instructions: true,
    supports_reasoning_summaries: true,
    supports_reasoning_summary_parameter: true,
    supports_reasoning_effort_updates: supportsReasoning,
    default_reasoning_summary: "auto",
    support_verbosity: true,
    default_verbosity: "medium",
    apply_patch_tool_type: "freeform",
    web_search_tool_type: hasVision ? "text_and_image" : "text",
    truncation_policy: { mode: "tokens", limit: 10_000 },
    supports_image_detail_original: hasVision,
    supports_parallel_tool_calls: true,
    context_window: ctxWindow,
    max_context_window: ctxWindow,
    auto_compact_token_limit: null,
    effective_context_window_percent: 95,
    experimental_supported_tools: [
      "clock",
      "send_message_to_user_async",
      "request_user_input_async",
    ],
    input_modalities: modalities,
    // Keep MCP tools directly visible in `body.tools` rather than OpenAI server-side deferred tool_search
    supports_search_tool: false,
    use_responses_lite: false,
    // Keep direct tool exposure so third-party models invoke exec_command / apply_patch / sub-agents directly
    tool_mode: null,
    multi_agent_version: "v2",
    multi_agent_reasoning_effort: supportsReasoning ? "high" : null,
  };
}
