#!/usr/bin/env node
/**
 * Assemble Codex for Android's Ubuntu 24.04 runtime payloads and native container
 * binaries directly from `runtime.lock.json` (single source of truth).
 *
 * Output layout:
 *   app/src/main/jniLibs/arm64-v8a/lib*.so    PRoot + Proroot native binaries
 *   app/src/main/assets/runtime/*.tgz         Stored uncompressed gzip archives
 *                                             (MUST use .tgz, NEVER .gz — AGP AssetItem
 *                                              silently gunzips & renames *.gz files!)
 *   app/src/main/assets/runtime-payloads/     Per-payload <name>.digest + <name>.list
 *   app/src/main/assets/runtime-revision.txt  16-hex deterministic revision digest
 *
 * Usage:
 *   node tools/fetch-runtime.mjs              # download, verify SHA-256, stage payloads
 *   node tools/fetch-runtime.mjs --check-urls # HEAD-check every pinned URL in runtime.lock.json
 */

import { execFileSync } from "node:child_process";
import { createHash } from "node:crypto";
import {
  cpSync,
  existsSync,
  mkdirSync,
  readFileSync,
  readdirSync,
  rmSync,
  statSync,
  symlinkSync,
  writeFileSync,
} from "node:fs";
import { basename, dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";

const ROOT = resolve(dirname(fileURLToPath(import.meta.url)), "..");
const LOCK_PATH = join(ROOT, "runtime.lock.json");
const CACHE = join(ROOT, "build", "downloads");
const STAGE = join(ROOT, "build", "runtime");
const JNI = join(ROOT, "app", "src", "main", "jniLibs", "arm64-v8a");
const ASSETS = join(ROOT, "app", "src", "main", "assets", "runtime");
const PAYLOAD_META = join(ROOT, "app", "src", "main", "assets", "runtime-payloads");

// Never rename to .gz — AGP AssetItem gunzips and strips .gz during asset merge.
const PAYLOAD_SUFFIX = ".tgz";

const DETERMINISTIC_TAR = [
  "--mtime=@0",
  "--owner=0",
  "--group=0",
  "--numeric-owner",
  "--sort=name",
];

// Hard-pinned published digests for closed-source Proroot v1.2.8 supply-chain verification.
const PROROOT_PUBLISHED_SHA256 = {
  prorootLauncher: "a4e74d75b66cdc02b080adfe863dbf9951c3b30610d77beddc95488d5fe5de01",
  prorootRuntime: "8c47a0a7db32d84c179ebb5bf3640f655a3181860ece5886ae44d92858730c34",
  prorootLinker: "51a0ec5bfed00e572a0de09e22d9057e2befc386b78e426613d3e0ab03f4ecee",
  prorootBridge: "1c5bc9537a270e8bf8b1c70222813f57b60b828bfb5503ddf8fe37685092de2f",
  prorootStubLoader: "06c6624db3bdc45b9ced151cd781df439a37b47731d244b93e9d6a58cd48cde0",
};

const JNI_PAYLOAD = [
  { from: "usr/bin/proot", to: "libproot.so", interpreter: "/system/bin/linker64" },
  { from: "usr/libexec/proot/loader", to: "libprootloader.so", interpreter: null },
  { from: "usr/lib/libtalloc.so.2.5.0", to: "libtalloc.so", interpreter: null },
  { from: "usr/lib/libandroid-shmem.so", to: "libandroid-shmem.so", interpreter: null },
];

const PROROOT_JNI_PAYLOAD = [
  { name: "prorootLauncher", to: "libproroot.so", interpreter: "/system/bin/linker64" },
  { name: "prorootRuntime", to: "libproroot-runtime.so", interpreter: null },
  { name: "prorootLinker", to: "libproroot-linker.so", interpreter: null },
  { name: "prorootBridge", to: "libproroot-bridge.so", interpreter: null },
  { name: "prorootStubLoader", to: "libproroot-stub-loader.so", interpreter: null },
];

const GIT_LIBRARY_PACKAGES = [
  "libcurlGnutls",
  "libbrotli1",
  "libnghttp2",
  "libexpat1",
  "libpsl5t64",
  "librtmp1",
  "libssh4",
  "libsasl2",
  "libkrb5",
  "libgssapiKrb5",
  "libk5crypto3",
  "libkrb5support0",
  "libkeyutils1",
  "libldap2",
];

const GIT_LIBRARIES = [
  "libcurl-gnutls.so.4",
  "libbrotlidec.so.1",
  "libbrotlicommon.so.1",
  "libnghttp2.so.14",
  "libexpat.so.1",
  "libpsl.so.5",
  "librtmp.so.1",
  "libssh.so.4",
  "libsasl2.so.2",
  "libkrb5.so.3",
  "libgssapi_krb5.so.2",
  "libk5crypto.so.3",
  "libkrb5support.so.0",
  "libkeyutils.so.1",
  "libldap.so.2",
  "liblber.so.2",
];

const GIT_USR_BIN = [
  { name: "git", target: "../lib/git-core/git" },
  { name: "git-shell", target: "../lib/git-core/git-shell" },
  { name: "scalar", target: "../lib/git-core/scalar" },
  { name: "git-receive-pack", target: "git" },
  { name: "git-upload-archive", target: "git" },
  { name: "git-upload-pack", target: "git" },
];

function sha256(path) {
  return createHash("sha256").update(readFileSync(path)).digest("hex");
}

function ubuntuDebSources(url) {
  const m = /^https:\/\/ports\.ubuntu\.com\/ubuntu-ports\/pool\/.+\/([^/]+\.deb)$/.exec(url);
  if (!m) return null;
  return [`https://launchpad.net/ubuntu/+archive/primary/+files/${m[1]}`, url];
}

function download(url, dest) {
  if (existsSync(dest) && statSync(dest).size > 0) return dest;
  mkdirSync(dirname(dest), { recursive: true });
  const name = url.split("/").pop();
  const sources = ubuntuDebSources(url) ?? [url];
  let lastError = null;
  for (const [idx, source] of sources.entries()) {
    process.stdout.write(idx === 0 ? `  fetching ${name} ... ` : `\n    fallback ${source} ... `);
    try {
      execFileSync(
        "curl",
        ["-sSL", "--proto-redir", "=https", "--fail", "--retry", "3", "-o", dest, source],
        { stdio: "inherit" },
      );
      process.stdout.write("ok\n");
      return dest;
    } catch (err) {
      lastError = err;
    }
  }
  throw lastError;
}

function verifyElfDisguise(path, expectedInterpreter) {
  const buf = readFileSync(path);
  if (buf.subarray(0, 4).toString("binary") !== "\x7fELF") {
    throw new Error(`${path} is not an ELF file`);
  }
  if (buf[4] !== 2) throw new Error(`${path} is not 64-bit ELF`);
  if (expectedInterpreter === null) return;
  const isPie = (buf[16] | (buf[17] << 8)) === 3;
  if (!isPie) throw new Error(`${path} is not PIE (Android refuses non-PIE exec)`);
  if (!buf.includes(Buffer.from(expectedInterpreter + "\0"))) {
    throw new Error(`${path} does not use PT_INTERP ${expectedInterpreter}`);
  }
}

function extractDeb(archive, into) {
  rmSync(into, { recursive: true, force: true });
  mkdirSync(into, { recursive: true });
  execFileSync("dpkg-deb", ["-x", archive, into]);
}

function copyTree(src, dst, { merge = false } = {}) {
  if (!merge) rmSync(dst, { recursive: true, force: true });
  mkdirSync(dst, { recursive: true });
  cpSync(src, dst, { recursive: true, dereference: false, verbatimSymlinks: true, force: true });
}

function writeCaBundle(src, dst) {
  const dir = join(src, "usr", "share", "ca-certificates", "mozilla");
  const certs = readdirSync(dir)
    .filter((name) => name.endsWith(".crt"))
    .sort();
  if (certs.length === 0) throw new Error(`No .crt files under ${dir}`);
  const parts = certs.map((name) => {
    const body = readFileSync(join(dir, name));
    return body[body.length - 1] === 0x0a ? body : Buffer.concat([body, Buffer.from("\n")]);
  });
  mkdirSync(dirname(dst), { recursive: true });
  writeFileSync(dst, Buffer.concat(parts));
  return { count: certs.length, bytes: statSync(dst).size };
}

function assembleGitPayload(artifacts) {
  const stage = join(STAGE, "git");
  const debStage = join(STAGE, "git-deb");
  const libStage = join(STAGE, "git-libs");
  const caStage = join(STAGE, "git-ca");
  rmSync(stage, { recursive: true, force: true });
  rmSync(libStage, { recursive: true, force: true });
  mkdirSync(stage, { recursive: true });

  console.log("\ngit payload:");
  extractDeb(join(CACHE, artifacts.git.url.split("/").pop()), debStage);
  copyTree(join(debStage, "usr", "lib", "git-core"), join(stage, "usr", "lib", "git-core"));
  copyTree(join(debStage, "usr", "share", "git-core"), join(stage, "usr", "share", "git-core"));
  mkdirSync(join(stage, "usr", "bin"), { recursive: true });
  for (const { name, target } of GIT_USR_BIN) {
    symlinkSync(target, join(stage, "usr", "bin", name));
  }

  const libDir = join(stage, "usr", "lib", "aarch64-linux-gnu");
  for (const name of GIT_LIBRARY_PACKAGES) {
    const pkgStage = join(libStage, name);
    extractDeb(join(CACHE, artifacts[name].url.split("/").pop()), pkgStage);
    const from = join(pkgStage, "usr", "lib", "aarch64-linux-gnu");
    if (!existsSync(from)) throw new Error(`${name} has no usr/lib/aarch64-linux-gnu`);
    copyTree(from, libDir, { merge: true });
  }

  extractDeb(join(CACHE, artifacts.caCertificates.url.split("/").pop()), caStage);
  const bundle = writeCaBundle(caStage, join(stage, "etc", "ssl", "certs", "ca-certificates.crt"));
  console.log(`  ca-certificates.crt  ${bundle.count} roots (${(bundle.bytes / 1024).toFixed(0)} KiB)`);

  for (const rel of ["usr/bin/git", "usr/lib/git-core/git", "usr/lib/git-core/git-remote-http"]) {
    if (!existsSync(join(stage, rel))) throw new Error(`git payload missing ${rel}`);
  }
  const absent = GIT_LIBRARIES.filter((lib) => !existsSync(join(libDir, lib)));
  if (absent.length > 0) {
    throw new Error(`git payload missing ${absent.length} required sonames: ${absent.join(", ")}`);
  }

  const dst = join(ASSETS, `git${PAYLOAD_SUFFIX}`);
  execFileSync("bash", [
    "-c",
    `set -o pipefail; tar ${DETERMINISTIC_TAR.join(" ")} -cf - -C ${JSON.stringify(stage)} . | gzip -9 > ${JSON.stringify(dst)}`,
  ]);
  rmSync(stage, { recursive: true, force: true });
  rmSync(libStage, { recursive: true, force: true });
  rmSync(caStage, { recursive: true, force: true });
  console.log(`  git.tgz              ${(statSync(dst).size / 1024 / 1024).toFixed(2)} MiB  ok`);
}

function payloadPaths(archive, { prefix = "", stripFirst = false, extra = [] } = {}) {
  const out = new Set(extra);
  const listing = execFileSync("tar", ["-tzf", archive], {
    encoding: "utf8",
    maxBuffer: 512 * 1024 * 1024,
  });
  for (const raw of listing.split("\n")) {
    let name = raw.trim().replace(/^\.\//, "");
    if (name.length === 0 || name.endsWith("/")) continue;
    if (stripFirst) {
      const slash = name.indexOf("/");
      if (slash < 0) continue;
      name = name.slice(slash + 1);
      if (name.length === 0) continue;
    }
    out.add(prefix.length > 0 ? `${prefix}/${name}` : name);
  }
  return [...out].sort();
}

function writePayloadMeta(payloads) {
  mkdirSync(PAYLOAD_META, { recursive: true });
  const digests = [];
  console.log("\npayload metadata:");
  for (const payload of payloads) {
    if (!existsSync(payload.archive)) throw new Error(`Missing staged archive: ${payload.archive}`);
    const digest = sha256(payload.archive).slice(0, 16);
    const paths = payload.literal ?? payloadPaths(payload.archive, payload);
    writeFileSync(join(PAYLOAD_META, `${payload.name}.digest`), `${digest}\n`);
    writeFileSync(
      join(PAYLOAD_META, `${payload.name}.list`),
      paths.length === 0 ? "" : `${paths.join("\n")}\n`,
    );
    digests.push(`${payload.name} ${digest}`);
    console.log(`  ${(payload.name + ".list").padEnd(28)} ${String(paths.length).padStart(6)} paths`);
  }
  return digests;
}

function writeRevision(payloadDigests) {
  const hash = createHash("sha256");
  for (const line of [...payloadDigests].sort()) {
    hash.update(line);
    hash.update("\n");
  }
  const value = hash.digest("hex").slice(0, 16);
  const dst = join(dirname(ASSETS), "runtime-revision.txt");
  writeFileSync(dst, `${value}\n`);
  console.log(`\nrevision ${value} (assets/runtime-revision.txt)`);
}

async function checkUrls(lock) {
  let failed = 0;
  for (const [name, spec] of Object.entries(lock.artifacts)) {
    const sources = ubuntuDebSources(spec.url) ?? [spec.url];
    let ok = false;
    let status = "ERR";
    for (const src of sources) {
      try {
        const res = await fetch(src, { method: "HEAD", redirect: "follow" });
        status = String(res.status);
        if (res.ok) {
          ok = true;
          break;
        }
      } catch (e) {
        status = e.message;
      }
    }
    console.log(`${ok ? "OK  " : "FAIL"} ${status.padEnd(4)} ${name.padEnd(18)} ${spec.url}`);
    if (!ok) failed++;
  }
  if (failed > 0) process.exit(1);
}

async function main() {
  const lock = JSON.parse(readFileSync(LOCK_PATH, "utf8"));
  if (process.argv.includes("--check-urls")) {
    await checkUrls(lock);
    return;
  }

  const artifacts = lock.artifacts;
  mkdirSync(CACHE, { recursive: true });
  mkdirSync(JNI, { recursive: true });
  mkdirSync(ASSETS, { recursive: true });

  console.log(`Codex runtime assembly (Codex ${lock.codex.version})`);
  console.log(`  cache   ${CACHE}`);
  console.log(`  jniLibs ${JNI}`);
  console.log(`  assets  ${ASSETS}\n`);

  // 1. Download and verify every pinned artifact
  for (const [name, spec] of Object.entries(artifacts)) {
    const file = join(CACHE, spec.url.split("/").pop());
    if (existsSync(file) && sha256(file) !== spec.sha256) {
      console.log(`  ${name.padEnd(18)} cached bytes mismatch; re-fetching`);
      rmSync(file, { force: true });
    }
    download(spec.url, file);
    const actual = sha256(file);
    if (PROROOT_PUBLISHED_SHA256[name] && actual !== PROROOT_PUBLISHED_SHA256[name]) {
      throw new Error(`Proroot supply-chain digest mismatch for ${name}: ${actual}`);
    }
    if (actual !== spec.sha256) {
      throw new Error(`SHA-256 mismatch for ${name}\n  pinned: ${spec.sha256}\n  actual: ${actual}`);
    }
    console.log(`  ${name.padEnd(18)} ${actual.slice(0, 16)}...  ok`);
  }

  // 2a. PRoot -> jniLibs
  const prootStage = join(STAGE, "proot");
  rmSync(prootStage, { recursive: true, force: true });
  for (const name of ["proot", "libtalloc", "libandroidShmem"]) {
    extractDeb(join(CACHE, artifacts[name].url.split("/").pop()), join(prootStage, name));
  }
  console.log("\njniLibs (proot):");
  for (const item of JNI_PAYLOAD) {
    const src = ["proot", "libtalloc", "libandroidShmem"]
      .map((name) => join(prootStage, name, "data", "data", "com.termux", "files", item.from))
      .find((p) => existsSync(p));
    if (!src) throw new Error(`Missing ${item.from} in extracted proot debs`);
    const dst = join(JNI, item.to);
    writeFileSync(dst, readFileSync(src));
    verifyElfDisguise(dst, item.interpreter);
    console.log(`  ${item.to.padEnd(26)} ${(statSync(dst).size / 1024).toFixed(1).padStart(8)} KiB  ok`);
  }

  // 2b. Proroot -> jniLibs
  console.log("\njniLibs (proroot):");
  for (const item of PROROOT_JNI_PAYLOAD) {
    const src = join(CACHE, basename(artifacts[item.name].url));
    const dst = join(JNI, item.to);
    writeFileSync(dst, readFileSync(src));
    verifyElfDisguise(dst, item.interpreter);
    console.log(`  ${item.to.padEnd(26)} ${(statSync(dst).size / 1024).toFixed(1).padStart(8)} KiB  ok`);
  }

  // 3. Assets (.tgz pass-throughs + Node xz->gz + Git closure)
  console.log("\nassets:");
  const passthrough = [
    ["ubuntuBase", `ubuntu-base${PAYLOAD_SUFFIX}`],
    ["ripgrep", `ripgrep${PAYLOAD_SUFFIX}`],
    ["fd", `fd${PAYLOAD_SUFFIX}`],
    ["codexLinuxMusl", `codex-cli${PAYLOAD_SUFFIX}`],
    ["codexCodeModeHost", `codex-code-mode-host${PAYLOAD_SUFFIX}`],
  ];
  for (const [name, out] of passthrough) {
    const src = join(CACHE, artifacts[name].url.split("/").pop());
    const dst = join(ASSETS, out);
    writeFileSync(dst, readFileSync(src));
    console.log(`  ${out.padEnd(26)} ${(statSync(dst).size / 1024 / 1024).toFixed(1).padStart(8)} MiB  ok`);
  }

  // Node xz -> slim gz (strip C++ headers, docs, manpages & corepack; keeps full node/npm/npx)
  {
    const src = join(CACHE, artifacts.node.url.split("/").pop());
    const dst = join(ASSETS, `node${PAYLOAD_SUFFIX}`);
    const nodeStage = join(STAGE, "node-slim");
    rmSync(nodeStage, { recursive: true, force: true });
    mkdirSync(nodeStage, { recursive: true });
    execFileSync("tar", [
      "-xJf",
      src,
      "-C",
      nodeStage,
      "--exclude=*/include",
      "--exclude=*/share/doc",
      "--exclude=*/share/man",
      "--exclude=*/lib/node_modules/corepack",
      "--exclude=*/lib/node_modules/npm/docs",
      "--exclude=*/lib/node_modules/npm/man",
      "--exclude=*/CHANGELOG.md",
    ]);
    const topDir = readdirSync(nodeStage)[0];
    if (!topDir) throw new Error("Extracted Node archive had no top-level directory");
    execFileSync("bash", [
      "-c",
      `set -o pipefail; tar ${DETERMINISTIC_TAR.join(" ")} -cf - -C ${JSON.stringify(nodeStage)} ${JSON.stringify(topDir)} | gzip -9 > ${JSON.stringify(dst)}`,
    ]);
    rmSync(nodeStage, { recursive: true, force: true });
    console.log(`  ${`node${PAYLOAD_SUFFIX}`.padEnd(26)} ${(statSync(dst).size / 1024 / 1024).toFixed(1).padStart(8)} MiB  ok (xz -> slim gz)`);
  }

  assembleGitPayload(artifacts);

  const produced = [
    ...JNI_PAYLOAD.map((i) => join(JNI, i.to)),
    ...PROROOT_JNI_PAYLOAD.map((i) => join(JNI, i.to)),
    ...passthrough.map(([, o]) => join(ASSETS, o)),
    join(ASSETS, `node${PAYLOAD_SUFFIX}`),
    join(ASSETS, `git${PAYLOAD_SUFFIX}`),
  ];

  // AGP AssetItem gunzips any asset ending in .gz — enforce hard failure.
  const badGz = produced
    .map((p) => basename(p))
    .filter((name) => name.split(".").pop().toLowerCase() === "gz");
  if (badGz.length > 0) {
    throw new Error(`AGP .gz trap violated by: ${badGz.join(", ")}`);
  }

  const totalMiB = produced.reduce((sum, p) => sum + statSync(p).size, 0) / 1024 / 1024;
  console.log(`\npayload total: ${totalMiB.toFixed(1)} MiB`);

  const payloadDigests = writePayloadMeta([
    { name: "ubuntu-base", archive: join(ASSETS, `ubuntu-base${PAYLOAD_SUFFIX}`), prefix: "rootfs" },
    {
      name: "node",
      archive: join(ASSETS, `node${PAYLOAD_SUFFIX}`),
      prefix: "rootfs/opt/node",
      stripFirst: true,
      extra: ["rootfs/usr/local/bin/node", "rootfs/usr/local/bin/npm", "rootfs/usr/local/bin/npx"],
    },
    {
      name: "ripgrep",
      archive: join(ASSETS, `ripgrep${PAYLOAD_SUFFIX}`),
      literal: ["rootfs/usr/local/bin/rg"],
    },
    {
      name: "fd",
      archive: join(ASSETS, `fd${PAYLOAD_SUFFIX}`),
      literal: ["rootfs/usr/local/bin/fd"],
    },
    { name: "git", archive: join(ASSETS, `git${PAYLOAD_SUFFIX}`), prefix: "rootfs" },
    {
      name: "codex-cli",
      archive: join(ASSETS, `codex-cli${PAYLOAD_SUFFIX}`),
      literal: ["rootfs/usr/local/bin/codex"],
    },
    {
      name: "codex-code-mode-host",
      archive: join(ASSETS, `codex-code-mode-host${PAYLOAD_SUFFIX}`),
      literal: ["rootfs/usr/local/bin/codex-code-mode-host"],
    },
    ...PROROOT_JNI_PAYLOAD.map((item) => ({
      name: item.to,
      archive: join(JNI, item.to),
      literal: [],
    })),
  ]);

  writeRevision(payloadDigests);
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
