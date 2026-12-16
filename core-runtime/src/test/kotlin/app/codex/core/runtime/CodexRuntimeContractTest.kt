package app.codex.core.runtime

import app.codex.core.runtime.termux.GuestSystem
import app.codex.core.runtime.termux.TermuxPaths
import app.codex.core.runtime.termux.TermuxRelocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CodexRuntimeContractTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun appCdx16ByteTermuxRelocationIsExactAndSiblingIsolated() {
        val filesDir = tmp.newFolder("files")
        val cacheDir = tmp.newFolder("cache")
        val paths = RuntimePaths(filesDir = filesDir, nativeLibDir = tmp.newFolder("lib"))

        // 7-byte app.cdx -> 16-byte app.cdx/files/tx and app.cdx/cache/tx
        val termux = TermuxPaths(filesDir = filesDir, cacheDir = cacheDir)
        termux.verifyRelocationInvariant()
        assertEquals("app.cdx/files/tx", termux.targetMarker())
        assertEquals("app.cdx/cache/tx", termux.targetCacheMarker())
        assertEquals(16, termux.targetMarker().toByteArray(Charsets.US_ASCII).size)
        assertEquals(16, termux.targetCacheMarker().toByteArray(Charsets.US_ASCII).size)

        // Physical sibling isolation: <files>/tx and <files>/ubuntu never nest
        assertFalse(paths.home.canonicalPath.startsWith(termux.root.canonicalPath + File.separator))
        assertFalse(termux.root.canonicalPath.startsWith(paths.home.canonicalPath + File.separator))
        assertEquals("ubuntu", paths.home.name)
        assertEquals("tx", termux.root.name)
    }

    @Test
    fun nineBytePackageIdRejectedByRelocationInvariant() {
        val termux = TermuxPaths(filesDir = tmp.newFolder("f2"), packageName = "app.codex")
        var threw = false
        try {
            termux.verifyRelocationInvariant()
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue("9-byte package id must fail 16-byte ELF invariant", threw)
    }

    @Test
    fun inPlaceElfRelocationPreservesExactByteLength() {
        val filesDir = tmp.newFolder("reloc_files")
        val termux = TermuxPaths(filesDir = filesDir)
        val fakeElf = File(tmp.root, "fake.bin")
        val original = "/data/data/com.termux/files/usr/lib\u0000/data/data/com.termux/cache/apt\u0000"
            .toByteArray(Charsets.US_ASCII)
        fakeElf.writeBytes(original)

        val replaced = TermuxRelocation.patchFileInPlace(fakeElf, TermuxRelocation.pairsFor(termux))
        assertEquals(2, replaced)
        val after = fakeElf.readBytes()
        assertEquals(original.size, after.size)
        val text = after.toString(Charsets.US_ASCII)
        assertTrue(text.contains("/data/data/app.cdx/files/tx/usr/lib"))
        assertTrue(text.contains("/data/data/app.cdx/cache/tx/apt"))
    }

    @Test
    fun dualSystemLayoutsMapCodexHomeIndependently() {
        val paths = RuntimePaths(filesDir = tmp.newFolder("dual_files"), nativeLibDir = tmp.newFolder("dual_lib"))
        val ubuntu = paths.layoutFor(GuestSystem.Ubuntu)
        val termux = paths.layoutFor(GuestSystem.Termux)

        assertEquals("/root/.codex", ubuntu.guestCodexHome)
        assertTrue(
            "Ubuntu hostCodexHome must match guestCodexHome (/root/.codex), was ${ubuntu.hostCodexHome}",
            ubuntu.hostCodexHome.path.replace('\\', '/').endsWith("rootfs/root/.codex"),
        )
        assertEquals("/usr/local/bin/codex", ubuntu.guestCodexBinary)
        assertTrue(termux.guestCodexHome.endsWith("/.codex"))
        assertTrue(termux.guestCodexBinary.endsWith("/bin/codex"))
        assertFalse(ubuntu.hostCodexHome.path == termux.hostCodexHome.path)

        val bootstrapped = CodexConfigBootstrapper.bootstrapContent("")
        assertTrue(bootstrapped.contains("cli_auth_credentials_store = \"file\""))
        assertTrue(bootstrapped.contains("code_mode_host = true"))
    }

    @Test
    fun durablePreserveMovesOutAndRestoresCleanly() {
        val root = tmp.newFolder("preserve_test")
        val codexHome = File(root, "runtime/rootfs/root/.codex").apply { mkdirs() }
        val config = File(codexHome, "config.toml").apply { writeText("model = \"gpt-5.4\"\n") }
        val preserveDir = File(root, DurablePreserve.PRESERVE_DIR)

        val stash = DurablePreserve.moveOut(listOf(codexHome), preserveDir)
        assertEquals(1, stash.count)
        assertFalse(codexHome.exists())

        val failed = DurablePreserve.restore(stash)
        assertTrue(failed.isEmpty())
        assertTrue(config.isFile)
        assertEquals("model = \"gpt-5.4\"\n", config.readText())
    }

    @Test
    fun dualSystemSwitchStateNeverBricksCommittedBaseline() {
        val initial = DualSystemSwitchState(committedSystem = GuestSystem.Ubuntu)
        val switching = initial.beginSwitch(GuestSystem.Termux)
        assertEquals(GuestSystem.Ubuntu, switching.committedSystem)
        assertEquals(GuestSystem.Termux, switching.targetSystem)
        assertTrue(switching.isSwitching)

        val fallback = switching.fallbackCandidate(
            failedSystem = GuestSystem.Termux,
            ubuntuReady = true,
            termuxReady = false,
            termuxSupported = true,
        )
        assertEquals(GuestSystem.Ubuntu, fallback?.system)
        assertEquals(true, fallback?.isReturnFromSwitch)

        val recovered = switching.fallbackTo(GuestSystem.Ubuntu)
        assertEquals(GuestSystem.Ubuntu, recovered.targetSystem)
        assertFalse(recovered.isSwitching)

        val committed = switching.commitReady()
        assertEquals(GuestSystem.Termux, committed.committedSystem)
        assertFalse(committed.isSwitching)
    }

    @Test
    fun codeModeHostIsTrackedByRuntimeTreeAudit() {
        val reqs = RuntimeTreeAudit.requirementsFor("codex-code-mode-host")
        assertEquals(1, reqs.size)
        assertEquals("usr/local/bin/codex-code-mode-host", reqs.first().path)
        assertTrue(reqs.first().executable)
    }

    @Test
    fun tawcrootBuildDirectEnforcesNonRootCwdAndPreservesArgvAndStorageBinds() {
        val filesDir = tmp.newFolder("tawc_files")
        val libDir = tmp.newFolder("tawc_lib")
        val storageDir = tmp.newFolder("sdcard")
        val externalWs = tmp.newFolder("ext_ws")
        val paths = RuntimePaths(filesDir = filesDir, nativeLibDir = libDir)
        paths.rootfs.mkdirs()

        val guestArgv = listOf("/usr/local/bin/codex", "app-server", "--listen", "ws://127.0.0.1:4500")
        val argv = TawcrootCommand.buildDirect(
            paths = paths,
            guestArgv = guestArgv,
            cwd = "/root/projects",
            storage = storageDir,
            extraBinds = listOf(externalWs.absolutePath to "/mnt/ext"),
        )

        val sepIdx = argv.indexOf("--")
        assertTrue("tawcroot argv must include '--' separator", sepIdx > 0)
        // Non-root cwd is enforced via /bin/sh -c 'cd <quoted> || exit 126; exec "$@"' -- <guestArgv...>
        assertEquals("/bin/sh", argv[sepIdx + 1])
        assertEquals("-c", argv[sepIdx + 2])
        assertTrue(argv[sepIdx + 3].contains("/root/projects"))
        assertTrue(argv[sepIdx + 3].contains("exec \"\$@\""))
        assertEquals("--", argv[sepIdx + 4])
        assertEquals(guestArgv, argv.subList(sepIdx + 5, argv.size))

        // Storage & external workspace binds are forwarded into tawcroot -b flags
        val bindArgs = argv.windowed(2).filter { it[0] == "-b" }.map { it[1] }
        assertTrue("Expected /sdcard bind in $bindArgs", bindArgs.any { it.endsWith(":/sdcard") })
        assertTrue("Expected /mnt/ext bind in $bindArgs", bindArgs.any { it.endsWith(":/mnt/ext") })

        // Root cwd ('/') skips wrapper and execs binary directly
        val rootArgv = TawcrootCommand.buildDirect(
            paths = paths,
            guestArgv = guestArgv,
            cwd = "/",
            storage = storageDir,
        )
        val rootSep = rootArgv.indexOf("--")
        assertEquals(guestArgv, rootArgv.subList(rootSep + 1, rootArgv.size))
    }

    @Test
    fun allFourUbuntuEnginesBuildDirectDaemonCommandsWithStorageAndWorkdir() {
        val filesDir = tmp.newFolder("matrix_files")
        val libDir = tmp.newFolder("matrix_lib")
        val storageDir = tmp.newFolder("matrix_sdcard")
        val paths = RuntimePaths(filesDir = filesDir, nativeLibDir = libDir)
        paths.rootfs.mkdirs()

        val guestArgv = listOf("/usr/local/bin/codex", "app-server", "--listen", "stdio://")
        for (engine in GuestEngine.entries) {
            val argv = GuestCommandLine.buildDirect(
                paths = paths,
                engine = engine,
                guestArgv = guestArgv,
                cwd = "/root/projects",
                storage = storageDir,
                extraEnv = mapOf("CODEX_HOME" to "/root/.codex"),
            )
            assertTrue("Engine $engine produced empty argv", argv.isNotEmpty())
            val joined = argv.joinToString(" ")
            assertTrue("Engine $engine missing /usr/local/bin/codex: $joined", joined.contains("/usr/local/bin/codex"))
            assertTrue("Engine $engine missing /root/projects cwd: $joined", joined.contains("/root/projects"))
            assertTrue("Engine $engine missing /sdcard bind: $joined", joined.contains("/sdcard"))
        }
    }
}
