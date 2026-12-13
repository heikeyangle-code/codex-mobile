#!/usr/bin/env node
/**
 * Upstream Codex upgrade & lockfile integrity auditor.
 *
 * Modes:
 *   --verify-local   Verify runtime.lock.json structure, codex <-> artifacts parity,
 *                    and schemas/codex/<upstreamTag>/config-schema.json SHA-256.
 *   --check-remote   Query GitHub API for latest openai/codex and wallentx/codex-termux
 *                    releases and compare against runtime.lock.json.
 */

import { createHash } from "node:crypto";
import { existsSync, readFileSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const LOCK_PATH = join(ROOT, "runtime.lock.json");

function sha256File(path) {
  return createHash("sha256").update(readFileSync(path)).digest("hex");
}

function verifyLocal() {
  if (!existsSync(LOCK_PATH)) {
    throw new Error("Missing runtime.lock.json");
  }
  const lock = JSON.parse(readFileSync(LOCK_PATH, "utf8"));
  const codex = lock.codex;
  if (!codex || !codex.version || !codex.upstreamTag || !codex.termuxTag) {
    throw new Error("runtime.lock.json missing required codex metadata");
  }
  if (!codex.linuxMusl?.url || !codex.linuxMusl?.sha256) {
    throw new Error("runtime.lock.json missing codex.linuxMusl pin");
  }
  if (!codex.termuxAndroid?.url || !codex.termuxAndroid?.sha256) {
    throw new Error("runtime.lock.json missing codex.termuxAndroid pin");
  }

  // Ensure artifacts.codexLinuxMusl matches codex.linuxMusl verbatim
  const art = lock.artifacts?.codexLinuxMusl;
  if (!art || art.url !== codex.linuxMusl.url || art.sha256 !== codex.linuxMusl.sha256) {
    throw new Error("runtime.lock.json mismatch between codex.linuxMusl and artifacts.codexLinuxMusl");
  }

  // Ensure all artifacts have valid 64-hex SHA-256 and https URLs
  for (const [name, spec] of Object.entries(lock.artifacts ?? {})) {
    if (!spec.url?.startsWith("https://")) {
      throw new Error(`Artifact ${name} must use https:// URL`);
    }
    if (!/^[a-f0-9]{64}$/.test(spec.sha256 ?? "")) {
      throw new Error(`Artifact ${name} has invalid SHA-256: ${spec.sha256}`);
    }
  }

  // Verify upstream config-schema.json snapshot matches pinned SHA-256
  const schemaPath = join(ROOT, "schemas", "codex", codex.upstreamTag, "config-schema.json");
  if (!existsSync(schemaPath)) {
    throw new Error(`Missing upstream schema snapshot: ${schemaPath}`);
  }
  const actualSchemaSha = sha256File(schemaPath);
  if (actualSchemaSha !== codex.configSchemaSha256) {
    throw new Error(
      `config-schema.json SHA-256 mismatch\n  pinned: ${codex.configSchemaSha256}\n  actual: ${actualSchemaSha}`,
    );
  }
  const parsedSchema = JSON.parse(readFileSync(schemaPath, "utf8"));
  if (!parsedSchema.properties || !parsedSchema.$schema) {
    throw new Error("config-schema.json is not a valid JSON Schema object");
  }

  console.log(
    `codex-upgrade-audit: OK — pinned Codex ${codex.version} (${codex.upstreamTag} / ${codex.termuxTag}), ` +
      `${Object.keys(lock.artifacts).length} artifacts, config-schema.json verified`,
  );
}

async function checkRemote() {
  const lock = JSON.parse(readFileSync(LOCK_PATH, "utf8"));
  const [upstream, termux] = await Promise.all([
    fetch("https://api.github.com/repos/openai/codex/releases/latest").then((r) => r.json()),
    fetch("https://api.github.com/repos/wallentx/codex-termux/releases/latest").then((r) => r.json()),
  ]);
  console.log(`Pinned:   upstream=${lock.codex.upstreamTag}  termux=${lock.codex.termuxTag}`);
  console.log(`Latest:   upstream=${upstream.tag_name ?? "?"}  termux=${termux.tag_name ?? "?"}`);
}

const args = new Set(process.argv.slice(2));
verifyLocal();
if (args.has("--check-remote")) {
  await checkRemote();
}
