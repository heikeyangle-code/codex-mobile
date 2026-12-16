package app.codex.core.runtime

import app.codex.core.runtime.termux.GuestSystem
import java.io.File

/**
 * Strict dual-OS isolation utilities and crash-resilient daemon lease bookkeeping.
 *
 * Pure JVM (`java.io.File` only — zero Android SDK imports) so every invariant is pinned
 * by fast unit tests in `:core-runtime`.
 *
 * ## Enforced invariants
 *  1. **Zero env cross-contamination**: Ubuntu launches clear the inherited Android host
 *     environment (`ProcessBuilder.environment().clear()`) before applying the sanitized
 *     container environment. Termux/Android host keys (`PREFIX`, `TERMUX_*`, `APT_CONFIG`,
 *     `ANDROID_*`, `BOOTCLASSPATH`, `LD_PRELOAD`, etc.) can never leak into Ubuntu.
 *  2. **Zero path-traversal bleed**: [isPathContained] and [isCrossSystemPath] prevent
 *     `..` path traversal between `<files>/ubuntu` and `<files>/tx` (or `<cache>/tx`).
 *  3. **Crash-safe daemon leases**: [RuntimeProcessLease] records `(pid, startTime, port,
 *     system, engine, tokenFile)` atomically inside each system's isolated `.runtime-leases/`
 *     directory so orphaned daemons left behind after an Android LMK kill or crash can be
 *     identity-verified and reaped cleanly on the next startup.
 */
object GuestIsolation {

    /**
     * Host Android and Termux environment variables that must NEVER be passed through
     * into an Ubuntu container via caller-supplied `extraEnv`.
     */
    val FORBIDDEN_UBUNTU_EXTRA_KEYS: Set<String> = setOf(
        "PREFIX",
        "TERMUX_VERSION",
        "TERMUX_APK_RELEASE",
        "TERMUX_APP_PID",
        "APT_CONFIG",
        "ANDROID_DATA",
        "ANDROID_ROOT",
        "ANDROID_ART_ROOT",
        "ANDROID_I18N_ROOT",
        "ANDROID_RUNTIME_ROOT",
        "ANDROID_TZDATA_ROOT",
        "BOOTCLASSPATH",
        "CLASSPATH",
        "DEX2OATBOOTCLASSPATH",
        "SYSTEMSERVERCLASSPATH",
        "LD_PRELOAD",
        "LD_LIBRARY_PATH",
        "CURL_CA_BUNDLE",
    )

    /** Remove forbidden host/Termux keys from caller-provided extra env for Ubuntu guests. */
    fun sanitizeUbuntuExtraEnv(extra: Map<String, String>): Map<String, String> {
        if (extra.isEmpty()) return emptyMap()
        return buildMap(extra.size) {
            for ((k, v) in extra) {
                if (k !in FORBIDDEN_UBUNTU_EXTRA_KEYS && k != "CODEX_GUEST_SYSTEM") {
                    put(k, v)
                }
            }
        }
    }

    /**
     * Configure a [ProcessBuilder] for an Ubuntu container launch with a **clean-slate**
     * environment (`env.clear()` before `putAll`) so zero Android host or Termux variables
     * leak into `proot` / `proroot` / `tawcroot` / `chroot`.
     */
    fun configureUbuntuProcessBuilder(
        builder: ProcessBuilder,
        paths: RuntimePaths,
        engine: GuestEngine,
        extraEnv: Map<String, String> = emptyMap(),
    ): ProcessBuilder {
        val sanitizedExtra = sanitizeUbuntuExtraEnv(extraEnv)
        val computed = GuestCommandLine.environment(paths, engine, sanitizedExtra)
        builder.directory(GuestCommandLine.hostCwd(paths, engine).apply { mkdirs() })
        val env = builder.environment()
        env.clear()
        env.putAll(computed)
        env["CODEX_GUEST_SYSTEM"] = "ubuntu"
        return builder
    }

    /**
     * True iff [candidate]'s canonical path equals [root] or is strictly inside [root].
     * Prevents `..` traversal from escaping a sandbox root.
     */
    fun isPathContained(root: File, candidate: File): Boolean {
        val rootCanon = canonicalNormalized(root)
        val candCanon = canonicalNormalized(candidate)
        return candCanon == rootCanon || candCanon.startsWith("$rootCanon/")
    }

    /**
     * True when [candidate] points inside the *other* guest system's private tree
     * (Ubuntu accessing `<files>/tx` or `<cache>/tx`, or Termux accessing `<files>/ubuntu`).
     */
    fun isCrossSystemPath(system: GuestSystem, paths: RuntimePaths, candidate: File): Boolean = when (system) {
        GuestSystem.Ubuntu -> isPathContained(paths.termux.root, candidate) ||
            isPathContained(paths.termux.cacheRoot, candidate)

        GuestSystem.Termux -> isPathContained(paths.home, candidate)
    }

    /**
     * Best-effort reflection read of a running [Process]'s OS PID (works across ART & JVM).
     */
    fun extractProcessPid(process: Process): Int? = runCatching {
        var cls: Class<*>? = process.javaClass
        while (cls != null) {
            val field = runCatching { cls.getDeclaredField("pid") }.getOrNull()
            if (field != null) {
                field.isAccessible = true
                return@runCatching (field.get(process) as? Number)?.toInt()?.takeIf { it > 0 }
            }
            cls = cls.superclass
        }
        null
    }.getOrNull()

    /**
     * Read `/proc/<pid>/stat`'s `starttime` field for `(pid, startTime)` process identity.
     */
    fun readProcStartTime(pid: Int): Long? {
        if (pid <= 0) return null
        val stat = runCatching { File("/proc/$pid/stat").readText() }.getOrNull() ?: return null
        return GuestProcessTree.parseStatStartTime(stat)
    }

    private fun canonicalNormalized(file: File): String =
        runCatching { file.canonicalPath }.getOrDefault(file.absolutePath).trimEnd('/')
}

/**
 * Atomic per-system process lease stored inside `<hostCodexHome>/.runtime-leases/<role>.lease`.
 *
 * When the Android process is killed by LMK/crash while a background `codex app-server` or
 * Channel B Node gateway is running, the next launch reads the lease, verifies the exact
 * `(pid, startTime)` identity in `/proc`, reaps any surviving orphan tree, and cleans up
 * stale token files before starting a fresh daemon.
 */
object RuntimeProcessLease {

    const val ROLE_APP_SERVER: String = "app-server"
    const val ROLE_CHANNEL_B_GATEWAY: String = "channel-b-gateway"

    data class Record(
        val pid: Int,
        val startTime: Long?,
        val port: Int?,
        val system: String,
        val engine: String,
        val tokenFile: String? = null,
        val writtenAtMs: Long = System.currentTimeMillis(),
    )

    fun leaseFile(leaseDir: File, role: String): File = File(leaseDir, "$role.lease")

    fun write(leaseDir: File, role: String, record: Record): Boolean {
        val text = buildString {
            appendLine("version=1")
            appendLine("pid=${record.pid}")
            if (record.startTime != null) appendLine("startTime=${record.startTime}")
            if (record.port != null) appendLine("port=${record.port}")
            appendLine("system=${record.system}")
            appendLine("engine=${record.engine}")
            if (!record.tokenFile.isNullOrBlank()) appendLine("tokenFile=${record.tokenFile}")
            appendLine("writtenAtMs=${record.writtenAtMs}")
        }
        return writeStampAtomically(leaseFile(leaseDir, role), text)
    }

    fun read(leaseDir: File, role: String): Record? {
        val file = leaseFile(leaseDir, role)
        if (!file.isFile) return null
        return runCatching { parse(file.readText()) }.getOrNull()
    }

    fun clear(leaseDir: File, role: String) {
        runCatching { leaseFile(leaseDir, role).delete() }
    }

    fun parse(content: String): Record? {
        val map = LinkedHashMap<String, String>()
        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            map[line.substring(0, eq).trim()] = line.substring(eq + 1).trim()
        }
        val pid = map["pid"]?.toIntOrNull()?.takeIf { it > 0 } ?: return null
        val system = map["system"]?.takeIf { it.isNotBlank() } ?: return null
        val engine = map["engine"]?.takeIf { it.isNotBlank() } ?: "unknown"
        return Record(
            pid = pid,
            startTime = map["startTime"]?.toLongOrNull(),
            port = map["port"]?.toIntOrNull(),
            system = system,
            engine = engine,
            tokenFile = map["tokenFile"]?.takeIf { it.isNotBlank() },
            writtenAtMs = map["writtenAtMs"]?.toLongOrNull() ?: 0L,
        )
    }
}
