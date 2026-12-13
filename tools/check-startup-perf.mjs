#!/usr/bin/env node
/**
 * Cold-startup, scroll-stability, and packaging hard-invariant guard.
 */

import { existsSync, readFileSync, readdirSync, statSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "..");
let failures = 0;

function assert(cond, msg) {
  if (!cond) {
    console.error(`FAIL: ${msg}`);
    failures++;
  } else {
    console.log(`  OK  ${msg}`);
  }
}

function read(rel) {
  const full = join(ROOT, rel);
  if (!existsSync(full)) return "";
  return readFileSync(full, "utf8");
}

function walkKt(dir, out = []) {
  if (!existsSync(dir)) return out;
  for (const name of readdirSync(dir)) {
    const full = join(dir, name);
    const st = statSync(full);
    if (st.isDirectory()) walkKt(full, out);
    else if (name.endsWith(".kt")) out.push(full);
  }
  return out;
}

console.log("Codex startup & packaging invariants:");

// 1. applicationId = "app.cdx" (7 bytes -> app.cdx/files/tx 16B sibling isolation)
const appBuild = read("app/build.gradle.kts");
assert(
  /applicationId\s*=\s*"app\.cdx"/.test(appBuild),
  'app/build.gradle.kts locks applicationId = "app.cdx" (7-byte 16B ELF sibling isolation)',
);

// 2. AGP noCompress + legacy jniLibs packaging
assert(
  /noCompress\s*\+=\s*listOf\([^)]*"tgz"/.test(appBuild),
  "app/build.gradle.kts keeps tgz in androidResources.noCompress",
);
assert(
  /useLegacyPackaging\s*=\s*true/.test(appBuild),
  "app/build.gradle.kts enables packaging.jniLibs.useLegacyPackaging = true",
);

// 3. Manifest extractNativeLibs & specialUse FGS
const manifest = read("app/src/main/AndroidManifest.xml");
assert(
  /android:extractNativeLibs="true"/.test(manifest),
  'AndroidManifest.xml sets android:extractNativeLibs="true"',
);
assert(
  /android:foregroundServiceType="specialUse"/.test(manifest),
  'AndroidManifest.xml declares foregroundServiceType="specialUse"',
);

function stripComments(src) {
  return src
    .replace(/\/\*[\s\S]*?\*\//g, "")
    .replace(/\/\/[^\n]*/g, "");
}

// 4. Zero WebView initialization in CodexApplication.onCreate()
const appClass = stripComments(read("app/src/main/kotlin/app/codex/CodexApplication.kt"));
assert(
  appClass.length > 0 && !/WebView|enableSlowWholeDocumentDraw/.test(appClass),
  "CodexApplication.kt performs zero WebView initialization at cold start",
);

// 5. MainActivity triggers early boot() before setContent {}
const mainAct = stripComments(read("app/src/main/kotlin/app/codex/MainActivity.kt"));
const onCreateIdx = mainAct.indexOf("onCreate(");
const onCreateBody = onCreateIdx >= 0 ? mainAct.slice(onCreateIdx) : mainAct;
const bootIdx = onCreateBody.indexOf("boot(");
const setContentIdx = onCreateBody.indexOf("setContent {");
assert(
  bootIdx > 0 && setContentIdx > 0 && bootIdx < setContentIdx,
  "MainActivity.kt triggers early runtime boot() before setContent {}",
);

// 6. Never call setInitialScale(100) on WebView anywhere (breaks 3x HiDPI Mermaid/MathJax)
let hasBadInitialScale = false;
for (const dir of ["core-render/src/main", "app/src/main"]) {
  for (const file of walkKt(join(ROOT, dir))) {
    const content = stripComments(readFileSync(file, "utf8"));
    if (/setInitialScale\s*\(\s*100\s*\)/.test(content)) {
      hasBadInitialScale = true;
      console.error(`  found forbidden setInitialScale(100) in ${file}`);
    }
  }
}
assert(!hasBadInitialScale, "Zero WebView.setInitialScale(100) calls across render/app");

// 7. PersistentProcessSpawner present in :core-runtime (prevents tawcroot 60s PR_SET_PDEATHSIG SIGKILL)
const spawner = read(
  "core-runtime/src/main/kotlin/app/codex/core/runtime/PersistentProcessSpawner.kt",
);
assert(
  /newSingleThreadExecutor/.test(spawner) && /ProcessBuilder/.test(spawner),
  ":core-runtime preserves immortal PersistentProcessSpawner for tawcroot PR_SET_PDEATHSIG",
);

// 8. Lazy WebView bootstrap present in :core-render
const webBootstrap = read(
  "core-render/src/main/kotlin/app/codex/core/render/rich/svg/CodexWebViewBootstrap.kt",
);
assert(
  /enableSlowWholeDocumentDraw/.test(webBootstrap),
  ":core-render gates WebView.enableSlowWholeDocumentDraw() behind lazy CodexWebViewBootstrap",
);

// 9. fetch-runtime.mjs enforces .tgz suffix (AGP .gz trap guard)
const fetchScript = read("tools/fetch-runtime.mjs");
assert(
  /PAYLOAD_SUFFIX\s*=\s*"\.tgz"/.test(fetchScript),
  'tools/fetch-runtime.mjs enforces PAYLOAD_SUFFIX = ".tgz"',
);

if (failures > 0) {
  console.error(`check-startup-perf: FAILED (${failures} invariant(s) broken)`);
  process.exit(1);
}
console.log("check-startup-perf: OK (all 11 invariants green)");
