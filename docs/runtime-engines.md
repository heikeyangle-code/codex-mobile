# Dual-System & Runtime Engines (`:core-runtime`)

Codex for Android ships two physically isolated Linux execution environments under `applicationId = "app.cdx"` (`arm64-v8a`):

## 1. Physical Sibling Isolation (`app.cdx` — 7-Byte ELF Math)

Upstream Termux ELFs embed two exact **16-ASCII-byte** path markers:
- `com.termux/files` (16 bytes)
- `com.termux/cache` (16 bytes)

In-place binary relocation cannot change string length. With 7-byte `applicationId = "app.cdx"`:
- `app.cdx/files/tx` = **16 bytes** → Termux `$PREFIX` = `/data/data/app.cdx/files/tx/usr`, `$HOME` = `/data/data/app.cdx/files/tx/home`
- `app.cdx/cache/tx` = **16 bytes** → Termux apt cache = `/data/data/app.cdx/cache/tx/apt`
- Ubuntu container root = `/data/data/app.cdx/files/ubuntu` (strict physical sibling of `tx/` — zero overlap, exact storage accounting, zero risk during wipe/reset!).

## 2. System A: Ubuntu 24.04 Container (4 Engines)

Runs official static musl `codex-aarch64-unknown-linux-musl` (`rust-v0.177.4`) plus `git`, `ca-certificates`, `ripgrep`, `fd`, and on-demand `node` v24. Works on both `sideload28` and `modern36` APKs.

| Engine | Binary (`nativeLibraryDir`) | Mechanism | Notes |
|---|---|---|---|
| **TAWCROOT v8** | `libtawcroot.so` (static non-PIE `ET_EXEC`, built from `wmww/tawc@v8`) | seccomp `RET_TRAP` + in-process `SIGSYS` | 2.5–7x faster than PRoot; **must spawn via `PersistentProcessSpawner`** (or Main thread) so `PR_SET_PDEATHSIG` never binds to an expiring IO thread! |
| **Proroot v1.2.8** | `libproroot*.so` (5 binaries) | User-space ELF loader + in-process hook | Fast alternative; binds require `host:guest` colon syntax and rootfs workdir. |
| **PRoot** | `libproot.so`, `libprootloader.so`, `libtalloc.so`, `libandroid-shmem.so` | `ptrace` syscall translation | Universal rootless fallback. |
| **Chroot** | Host `su` + `unshare -m` | Private Linux mount namespace | Rooted devices only; `ChrootCommand.hasActiveMounts` hard-blocks `wipe()` if any mount remains active. |

## 3. System B: Native Termux (`sideload28`, `targetSdk = 28`)

Android 10+ enforces W^X on app data directories (`execve()` denied under `targetSdk >= 29`). The `sideload28` APK pins `targetSdk = 28`, enabling direct native Bionic execution with zero syscall translation overhead:
- Provisions relocated Termux bootstrap (`ca-certificates`, `libc++`, `ripgrep`, `git`, and on-demand `nodejs-lts` for Channel B).
- Installs native `wallentx/codex-termux` (`rust-v0.177.4-termux`, `codex-aarch64-linux-android.tar.gz`) into `$PREFIX/bin/codex`.
- Strips Ubuntu/container env vars (`PROOT_*`, `PROROOT_*`, `TZDIR`, `LD_PRELOAD`) via `TermuxEnvironment`.

## 4. Packaging Invariants

- Every bundled runtime archive uses `.tgz` (never `.gz`), preventing AGP `AssetItem` from silently gunzipping and renaming assets during merge.
- `androidResources.noCompress += listOf("tgz", "xz", "tar", "ttf")` keeps archives stored uncompressed for `AssetManager.openFd()`.
- `packaging.jniLibs.useLegacyPackaging = true` + `android:extractNativeLibs="true"` unpacks disguised `lib*.so` executables into executable `nativeLibraryDir`.
- Deterministic tar (`--mtime=@0 --owner=0 --group=0 --numeric-owner --sort=name`) stabilizes `assets/runtime-revision.txt` across clean builds.
