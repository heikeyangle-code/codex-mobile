#!/usr/bin/env node
/**
 * Strict architectural boundary guard for Codex for Android v2.
 *
 * Enforces:
 *   1. Zero legacy Pi leakage anywhere in Kotlin/Gradle/XML/JS sources
 *      (app.pi, PiTheme, sdk-host, pi-extensions, media3, shizuku).
 *   2. Zero Android SDK imports inside pure JVM module :codex-protocol.
 *   3. Zero Jetpack Compose UI imports inside headless module :core-runtime.
 *   4. Zero BoxWithConstraints or SubcomposeLayout inside :core-render or transcript blocks.
 *   5. No god controllers/ViewModels (> 650 lines in app/ui controller/viewmodel files).
 */

import { existsSync, readFileSync, readdirSync, statSync } from "node:fs";
import { dirname, join, relative, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const SOURCE_MODULES = [
  "app",
  "codex-protocol",
  "core-i18n",
  "core-runtime",
  "core-render",
  "core-terminal",
  "benchmark",
];

function walkFiles(dir, exts, out = []) {
  if (!existsSync(dir)) return out;
  for (const name of readdirSync(dir)) {
    if (name === "build" || name === ".gradle" || name === "node_modules") continue;
    const full = join(dir, name);
    const st = statSync(full);
    if (st.isDirectory()) walkFiles(full, exts, out);
    else if (exts.some((ext) => name.endsWith(ext))) out.push(full);
  }
  return out;
}

let failures = 0;
function fail(file, msg) {
  console.error(`FAIL [${relative(ROOT, file)}]: ${msg}`);
  failures++;
}

// 1. Forbidden legacy Pi / Media3 / Shizuku references across all modules
const FORBIDDEN_PATTERNS = [
  { re: /\bpackage\s+app\.pi\b/, msg: "forbidden legacy package app.pi" },
  { re: /\bimport\s+app\.pi\b/, msg: "forbidden legacy import app.pi" },
  { re: /\bPiTheme\b/, msg: "forbidden legacy PiTheme reference" },
  { re: /assets\/guest\/sdk-host/, msg: "forbidden legacy Pi sdk-host asset reference" },
  { re: /pi-extensions/, msg: "forbidden legacy pi-extensions reference" },
  { re: /androidx\.media3/, msg: "Media3 is excluded from Codex for Android" },
  { re: /rikka\.shizuku/, msg: "Shizuku is excluded from Codex for Android" },
];

let totalFiles = 0;
for (const mod of SOURCE_MODULES) {
  const files = walkFiles(join(ROOT, mod), [".kt", ".kts", ".xml"]);
  for (const file of files) {
    totalFiles++;
    const content = readFileSync(file, "utf8");
    const lines = content.split("\n");
    for (let i = 0; i < lines.length; i++) {
      const trimmed = lines[i].trim();
      if (trimmed.startsWith("//") || trimmed.startsWith("*")) continue;
      for (const rule of FORBIDDEN_PATTERNS) {
        if (rule.re.test(lines[i])) {
          fail(file, `line ${i + 1}: ${rule.msg}`);
        }
      }
    }
  }
}

// 2. :codex-protocol must remain 100% pure JVM (zero Android imports)
for (const file of walkFiles(join(ROOT, "codex-protocol", "src"), [".kt"])) {
  const content = readFileSync(file, "utf8");
  if (/^\s*import\s+android\./m.test(content) || /^\s*import\s+androidx\./m.test(content)) {
    fail(file, ":codex-protocol must have zero Android/AndroidX dependencies");
  }
}

// 3. :core-runtime must remain 100% headless (zero Compose UI imports)
for (const file of walkFiles(join(ROOT, "core-runtime", "src"), [".kt"])) {
  const content = readFileSync(file, "utf8");
  if (/^\s*import\s+androidx\.compose\./m.test(content)) {
    fail(file, ":core-runtime must remain headless with zero Compose imports");
  }
}

// 4. Zero BoxWithConstraints / SubcomposeLayout inside :core-render or transcript/card composables
for (const dir of [
  join(ROOT, "core-render", "src", "main"),
  join(ROOT, "app", "src", "main", "kotlin", "app", "codex", "ui", "chat"),
  join(ROOT, "app", "src", "main", "kotlin", "app", "codex", "ui", "cards"),
]) {
  for (const file of walkFiles(dir, [".kt"])) {
    const lines = readFileSync(file, "utf8").split("\n");
    for (let i = 0; i < lines.length; i++) {
      const line = lines[i];
      if (line.trim().startsWith("//") || line.trim().startsWith("*")) continue;
      if (/\bBoxWithConstraints\b|\bSubcomposeLayout\b/.test(line)) {
        fail(file, `line ${i + 1}: BoxWithConstraints/SubcomposeLayout forbidden inside LazyColumn/render path`);
      }
    }
  }
}

// 5. Controller / ViewModel size cap (prevent god ViewModels)
for (const file of walkFiles(join(ROOT, "app", "src", "main"), [".kt"])) {
  const base = file.split("/").pop() ?? "";
  if (/(ViewModel|Controller)\.kt$/.test(base)) {
    const lineCount = readFileSync(file, "utf8").split("\n").length;
    if (lineCount > 650) {
      fail(file, `${base} is ${lineCount} lines (exceeds 650-line anti-god-ViewModel ceiling)`);
    }
  }
}

if (failures > 0) {
  console.error(`check-boundary: FAILED (${failures} violation(s))`);
  process.exit(1);
}
console.log(`check-boundary: OK (${totalFiles} files verified, zero boundary violations)`);
