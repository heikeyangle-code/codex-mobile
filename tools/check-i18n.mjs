#!/usr/bin/env node
/**
 * Strict bilingual i18n guard for Codex for Android.
 *
 * Enforces:
 *   1. 100% EN (values/strings.xml) <-> ZH-CN (values-zh-rCN/strings.xml) key parity
 *      across app and every core Android module that defines strings.xml.
 *   2. Identical printf format specifiers (%s, %d, %1$s, etc.) across EN and ZH.
 *   3. No unescaped apostrophes in Android string resources.
 *   4. Zero bare CJK UI string literals outside tr(...) or comments in Kotlin sources.
 */

import { existsSync, readFileSync, readdirSync, statSync } from "node:fs";
import { dirname, join, relative, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const MODULES = ["app", "core-i18n", "core-runtime", "core-render", "core-terminal"];
const CJK_RE = /[\u4e00-\u9fff]/;

function parseStringsXml(path) {
  const xml = readFileSync(path, "utf8");
  const entries = new Map();
  const re = /<string\s+([^>]*)>([\s\S]*?)<\/string>/g;
  let m;
  while ((m = re.exec(xml)) !== null) {
    const attrs = m[1];
    const nameMatch = /\bname="([^"]+)"/.exec(attrs);
    if (!nameMatch) continue;
    const translatable = !/\btranslatable="false"/.test(attrs);
    entries.set(nameMatch[1], { value: m[2], translatable });
  }
  return entries;
}

function formatSpecifiers(str) {
  const specs = str.match(/%(?:\d+\$)?[-#+ 0,(]*\d*(?:\.\d+)?[a-zA-Z]/g) ?? [];
  return specs.sort().join("|");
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

let failures = 0;
let checkedXmlPairs = 0;

for (const mod of MODULES) {
  const enPath = join(ROOT, mod, "src", "main", "res", "values", "strings.xml");
  const zhPath = join(ROOT, mod, "src", "main", "res", "values-zh-rCN", "strings.xml");
  if (!existsSync(enPath) && !existsSync(zhPath)) continue;
  checkedXmlPairs++;
  if (!existsSync(enPath) || !existsSync(zhPath)) {
    console.error(`FAIL [${mod}]: both values/strings.xml and values-zh-rCN/strings.xml must exist`);
    failures++;
    continue;
  }
  const en = parseStringsXml(enPath);
  const zh = parseStringsXml(zhPath);

  for (const [k, { value, translatable }] of en) {
    if (!translatable) continue;
    if (!zh.has(k)) {
      console.error(`FAIL [${mod}]: missing zh-rCN translation for key "${k}"`);
      failures++;
      continue;
    }
    const zhVal = zh.get(k).value;
    if (formatSpecifiers(value) !== formatSpecifiers(zhVal)) {
      console.error(
        `FAIL [${mod}]: format specifier mismatch for "${k}": en=[${formatSpecifiers(value)}] zh=[${formatSpecifiers(zhVal)}]`,
      );
      failures++;
    }
    if (/(?<!\\)'/.test(value) || /(?<!\\)'/.test(zhVal)) {
      console.error(`FAIL [${mod}]: unescaped apostrophe in "${k}"`);
      failures++;
    }
  }
  for (const [k, { translatable }] of zh) {
    if (translatable && !en.has(k)) {
      console.error(`FAIL [${mod}]: orphan zh-rCN key "${k}" missing from values/strings.xml`);
      failures++;
    }
  }
}

if (checkedXmlPairs === 0) {
  console.error("FAIL: no strings.xml pairs found to validate");
  process.exit(2);
}

// Scan Kotlin main sources for bare CJK literals outside tr(...) calls and comments.
// Files explicitly defining language display names (e.g. "简体中文") may annotate the line with // i18n-ok.
let ktScanned = 0;
for (const mod of MODULES) {
  const srcMain = join(ROOT, mod, "src", "main", "kotlin");
  for (const file of walkKt(srcMain)) {
    ktScanned++;
    const lines = readFileSync(file, "utf8").split("\n");
    let inBlockComment = false;
    for (let i = 0; i < lines.length; i++) {
      const raw = lines[i];
      const trimmed = raw.trim();
      if (inBlockComment) {
        if (trimmed.includes("*/")) inBlockComment = false;
        continue;
      }
      if (trimmed.startsWith("/*")) {
        if (!trimmed.includes("*/")) inBlockComment = true;
        continue;
      }
      if (trimmed.startsWith("//") || trimmed.startsWith("*")) continue;
      if (raw.includes("i18n-ok")) continue;
      // Strip trailing line comment before checking string literals
      const codeOnly = raw.replace(/\/\/.*$/, "");
      if (!CJK_RE.test(codeOnly)) continue;
      if (/\btr\s*\(/.test(codeOnly)) continue;
      // Allow multi-line tr(zh = ..., en = ...) argument lines when previous 1-3 lines contain tr(
      const context = lines.slice(Math.max(0, i - 3), i + 1).join(" ");
      if (/\btr\s*\(/.test(context)) continue;
      console.error(
        `FAIL [${relative(ROOT, file)}:${i + 1}]: bare CJK string outside tr(...) / strings.xml: ${trimmed}`,
      );
      failures++;
    }
  }
}

if (failures > 0) {
  console.error(`check-i18n: FAILED (${failures} issue(s))`);
  process.exit(1);
}
console.log(
  `check-i18n: OK (${checkedXmlPairs} XML pair(s) 100% aligned, ${ktScanned} Kotlin file(s) clean)`,
);
