package app.codex.core.runtime.termux

import java.io.File

/**
 * Isolated directory layout for the built-in native Termux system (`<files>/tx/` and `<cache>/tx/`).
 *
 * ## Exact 16-byte ELF path relocation math for `app.cdx` (7 bytes)
 *
 * Upstream Termux bootstrap archives and `.deb` packages embed two exact 16-ASCII-byte markers
 * inside ELF `.rodata`, `DT_RUNPATH`, shebangs, `dpkg` admin paths, and `apt` configuration:
 *
 * 1. Files prefix (16 ASCII bytes):
 *    - `"com.termux/files"` -> 16 bytes
 *    - `"app.cdx/files/tx"` -> 16 bytes
 *    - `/data/data/com.termux/files/usr`  (31 bytes) == `/data/data/app.cdx/files/tx/usr`  (31 bytes)
 *    - `/data/data/com.termux/files/home` (32 bytes) == `/data/data/app.cdx/files/tx/home` (32 bytes)
 *
 * 2. Cache prefix (16 ASCII bytes):
 *    - `"com.termux/cache"` -> 16 bytes
 *    - `"app.cdx/cache/tx"` -> 16 bytes
 *    - `/data/data/com.termux/cache/apt/archives` (40 bytes)
 *      == `/data/data/app.cdx/cache/tx/apt/archives` (40 bytes)
 *
 * Placing Termux in `<files>/tx` keeps it a strict physical sibling of Ubuntu's `<files>/ubuntu`,
 * eliminating nested-directory storage double counting and reset collisions.
 */
data class TermuxPaths(
    val filesDir: File,
    val packageName: String = DEFAULT_PACKAGE_NAME,
    val cacheDir: File = defaultCacheDirFor(filesDir),
) {
    /** Isolated native Termux root (`<files>/tx`). */
    val root: File get() = File(filesDir, ROOT_DIR_NAME)

    /** Isolated Termux cache root (`<cache>/tx`). */
    val cacheRoot: File get() = File(cacheDir, ROOT_DIR_NAME)

    /** Termux `$PREFIX` (`<files>/tx/usr`). */
    val prefix: File get() = File(root, "usr")

    /** Termux `$HOME` (`<files>/tx/home`). */
    val home: File get() = File(root, "home")

    /** Termux `$TMPDIR` (`<files>/tx/usr/tmp`). */
    val tmp: File get() = File(prefix, "tmp")

    val bin: File get() = File(prefix, "bin")
    val lib: File get() = File(prefix, "lib")
    val etc: File get() = File(prefix, "etc")
    val tlsCertFile: File get() = File(etc, "tls/cert.pem")
    val aptEtcDir: File get() = File(etc, "apt")
    val aptConfFile: File get() = File(aptEtcDir, "apt.conf")
    val aptSourcesList: File get() = File(aptEtcDir, "sources.list")
    val aptSourcesListDir: File get() = File(aptEtcDir, "sources.list.d")

    val aptCacheDir: File get() = File(cacheRoot, "apt")
    val aptArchivesDir: File get() = File(aptCacheDir, "archives")
    val aptArchivesPartialDir: File get() = File(aptArchivesDir, "partial")

    val aptStateDir: File get() = File(prefix, "var/lib/apt")
    val aptListsDir: File get() = File(aptStateDir, "lists")
    val aptListsPartialDir: File get() = File(aptListsDir, "partial")
    val aptLogDir: File get() = File(prefix, "var/log/apt")
    val dpkgUpdatesDir: File get() = File(prefix, "var/lib/dpkg/updates")

    /** Isolated Codex user home & projects (`$HOME/.codex` and `$HOME/projects`). */
    val codexHomeDir: File get() = File(home, ".codex")
    val agentDir: File get() = codexHomeDir
    val projectsRoot: File get() = File(home, "projects")

    /** Native Android Bionic Codex binary (`$PREFIX/bin/codex`). */
    val codexBinary: File get() = File(bin, "codex")

    /** Optional on-demand Node.js binary for Channel B gateway (`$PREFIX/bin/node`). */
    val nodeBinary: File get() = File(bin, "node")

    /** Channel B pi-ai gateway directory inside Termux (`$PREFIX/opt/codex/gateway`). */
    val codexOpt: File get() = File(prefix, "opt/codex")
    val gatewayDir: File get() = File(codexOpt, "gateway")

    val stampFile: File get() = File(root, ".termux-bootstrap-stamp")
    val toolchainStampFile: File get() = File(root, ".termux-toolchain-stamp")
    val codexStampFile: File get() = File(root, ".termux-codex-stamp")
    val readyStampFile: File get() = File(root, ".termux-codex-ready-stamp")

    val aptConfDir: File get() = File(aptEtcDir, "apt.conf.d")
    val aptHookConf: File get() = File(aptConfDir, "99-codex-relocate")
    val debRelocateHelper: File get() = File(bin, "codex-relocate-deb")

    fun canonicalPrefixPath(): String = normalizeAndroidDataPath(prefix.path)
    fun canonicalHomePath(): String = normalizeAndroidDataPath(home.path)
    fun canonicalCacheRootPath(): String = normalizeAndroidDataPath(cacheRoot.path)
    fun canonicalCodexHomePath(): String = "${canonicalHomePath()}/.codex"
    fun canonicalProjectsRootPath(): String = "${canonicalHomePath()}/projects"
    fun canonicalCodexBinaryPath(): String = "${canonicalPrefixPath()}/bin/codex"
    fun canonicalNodePath(): String = "${canonicalPrefixPath()}/bin/node"
    fun canonicalGatewayDirPath(): String = "${canonicalPrefixPath()}/opt/codex/gateway"

    fun targetMarker(): String = targetMarkerFor(packageName)
    fun targetCacheMarker(): String = targetCacheMarkerFor(packageName)

    fun verifyRelocationInvariant() {
        val target = targetMarker()
        require(target.toByteArray(Charsets.US_ASCII).size == ORIGINAL_MARKER_BYTES.size) {
            "Termux in-place relocation requires exact ${ORIGINAL_MARKER_BYTES.size}-byte files marker " +
                "(matching '$ORIGINAL_MARKER'), but package '$packageName' produced '$target' (${target.length} bytes)"
        }
        val cacheTarget = targetCacheMarker()
        require(cacheTarget.toByteArray(Charsets.US_ASCII).size == ORIGINAL_CACHE_MARKER_BYTES.size) {
            "Termux in-place relocation requires exact ${ORIGINAL_CACHE_MARKER_BYTES.size}-byte cache marker " +
                "(matching '$ORIGINAL_CACHE_MARKER'), but package '$packageName' produced '$cacheTarget' (${cacheTarget.length} bytes)"
        }
    }

    fun prepareSkeleton() {
        root.mkdirs()
        prefix.mkdirs()
        home.mkdirs()
        tmp.mkdirs()
        codexHomeDir.mkdirs()
        projectsRoot.mkdirs()
        codexOpt.mkdirs()
        aptEtcDir.mkdirs()
        aptSourcesListDir.mkdirs()
        aptConfDir.mkdirs()
        cacheRoot.mkdirs()
        aptCacheDir.mkdirs()
        aptArchivesDir.mkdirs()
        aptArchivesPartialDir.mkdirs()
        aptStateDir.mkdirs()
        aptListsDir.mkdirs()
        aptListsPartialDir.mkdirs()
        aptLogDir.mkdirs()
        dpkgUpdatesDir.mkdirs()
    }

    companion object {
        const val DEFAULT_PACKAGE_NAME: String = "app.cdx"
        const val ROOT_DIR_NAME: String = "tx"

        const val ORIGINAL_MARKER: String = "com.termux/files"
        val ORIGINAL_MARKER_BYTES: ByteArray = ORIGINAL_MARKER.toByteArray(Charsets.US_ASCII)

        const val ORIGINAL_CACHE_MARKER: String = "com.termux/cache"
        val ORIGINAL_CACHE_MARKER_BYTES: ByteArray = ORIGINAL_CACHE_MARKER.toByteArray(Charsets.US_ASCII)

        fun targetMarkerFor(packageName: String = DEFAULT_PACKAGE_NAME): String =
            "$packageName/files/$ROOT_DIR_NAME"

        fun targetCacheMarkerFor(packageName: String = DEFAULT_PACKAGE_NAME): String =
            "$packageName/cache/$ROOT_DIR_NAME"

        fun defaultCacheDirFor(filesDir: File): File =
            File(filesDir.parentFile ?: filesDir, "cache")

        internal fun normalizeAndroidDataPath(path: String): String =
            if (path.startsWith("/data/user/0/")) {
                "/data/data/" + path.removePrefix("/data/user/0/")
            } else {
                path
            }
    }
}
