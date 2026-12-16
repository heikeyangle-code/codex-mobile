package app.codex.core.runtime

import app.codex.core.runtime.termux.GuestSystem
import app.codex.core.runtime.termux.TermuxEnvironment
import app.codex.core.runtime.termux.TermuxPaths
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DualSystemIsolationTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun ubuntuProcessBuilderClearsInheritedHostAndTermuxEnv() {
        val filesDir = tmp.newFolder("files")
        val libDir = tmp.newFolder("lib")
        val paths = RuntimePaths(filesDir = filesDir, nativeLibDir = libDir, systemOverride = GuestSystem.Ubuntu)

        val pb = ProcessBuilder("/bin/true")
        // Simulate polluted host Android / Termux parent environment before configure.
        pb.environment()["PREFIX"] = "/data/data/app.cdx/files/tx/usr"
        pb.environment()["TERMUX_VERSION"] = "codex-embedded-0.118"
        pb.environment()["ANDROID_DATA"] = "/data"
        pb.environment()["BOOTCLASSPATH"] = "/system/framework/core.jar"
        pb.environment()["LD_PRELOAD"] = "/data/data/app.cdx/files/tx/usr/lib/libtermux-exec.so"
        pb.environment()["UNRELATED_HOST_VAR"] = "should_be_cleared"

        GuestIsolation.configureUbuntuProcessBuilder(
            builder = pb,
            paths = paths,
            engine = GuestEngine.Tawcroot,
            extraEnv = mapOf(
                "CODEX_HOME" to "/root/.codex",
                "CODEX_SQLITE_HOME" to "/root/.codex",
                "PREFIX" to "/data/data/app.cdx/files/tx/usr",
                "APT_CONFIG" to "/data/data/app.cdx/files/tx/usr/etc/apt/apt.conf",
                "CODEX_GUEST_SYSTEM" to "termux",
                "HTTP_PROXY" to "http://127.0.0.1:7890",
            ),
        )

        val env = pb.environment()
        assertEquals("ubuntu", env["CODEX_GUEST_SYSTEM"])
        assertEquals("/root", env["HOME"])
        assertEquals("/root/.codex", env["CODEX_HOME"])
        assertEquals("/root/.codex", env["CODEX_SQLITE_HOME"])
        assertEquals("http://127.0.0.1:7890", env["HTTP_PROXY"])

        // Must never inherit polluted host or Termux variables.
        assertFalse(env.containsKey("PREFIX"))
        assertFalse(env.containsKey("TERMUX_VERSION"))
        assertFalse(env.containsKey("APT_CONFIG"))
        assertFalse(env.containsKey("ANDROID_DATA"))
        assertFalse(env.containsKey("BOOTCLASSPATH"))
        assertFalse(env.containsKey("LD_PRELOAD"))
        assertFalse(env.containsKey("UNRELATED_HOST_VAR"))
    }

    @Test
    fun termuxProcessBuilderStripsAllUbuntuContainerVars() {
        val filesDir = tmp.newFolder("tx_files")
        val cacheDir = tmp.newFolder("tx_cache")
        val termux = TermuxPaths(filesDir = filesDir, cacheDir = cacheDir)

        val pb = ProcessBuilder("/bin/true")
        pb.environment()["PROOT_TMP_DIR"] = "/tmp/proot"
        pb.environment()["PROROOT_LIB_PATH"] = "/tmp/proroot"
        pb.environment()["TAWCROOT_VERBOSE"] = "1"
        pb.environment()["NARB_DISABLE_NATIVE_CACHE"] = "1"
        pb.environment()["TZDIR"] = "/usr/share/zoneinfo"
        pb.environment()["HOST_LEAK"] = "leak"

        TermuxEnvironment.configureProcessBuilder(
            builder = pb,
            paths = termux,
            extraEnv = mapOf(
                "PROOT_LOADER" to "/bad/loader",
                "TAWCROOT_TMP_DIR" to "/bad/tawc",
                "NARB_DISABLE_NATIVE_CACHE" to "1",
                "CODEX_GUEST_SYSTEM" to "ubuntu",
                "CODEX_HOME" to termux.canonicalCodexHomePath(),
            ),
        )

        val env = pb.environment()
        assertEquals("termux", env["CODEX_GUEST_SYSTEM"])
        assertEquals(termux.canonicalPrefixPath(), env["PREFIX"])
        assertEquals(termux.canonicalHomePath(), env["HOME"])
        assertEquals(termux.canonicalCodexHomePath(), env["CODEX_HOME"])

        assertFalse(env.containsKey("PROOT_TMP_DIR"))
        assertFalse(env.containsKey("PROOT_LOADER"))
        assertFalse(env.containsKey("PROROOT_LIB_PATH"))
        assertFalse(env.containsKey("TAWCROOT_VERBOSE"))
        assertFalse(env.containsKey("TAWCROOT_TMP_DIR"))
        assertFalse(env.containsKey("NARB_DISABLE_NATIVE_CACHE"))
        assertFalse(env.containsKey("TZDIR"))
        assertFalse(env.containsKey("HOST_LEAK"))
    }

    @Test
    fun activeSystemLayoutsBlockCrossSystemPathTraversal() {
        val filesDir = tmp.newFolder("iso_files")
        val libDir = tmp.newFolder("iso_lib")
        val paths = RuntimePaths(filesDir = filesDir, nativeLibDir = libDir)
        paths.rootfs.mkdirs()
        File(paths.rootfs, "root/.codex").mkdirs()
        paths.termux.home.mkdirs()
        paths.termux.codexHomeDir.mkdirs()

        val ubuntu = paths.layoutFor(GuestSystem.Ubuntu)
        val termux = paths.layoutFor(GuestSystem.Termux)

        // Legitimate paths inside each system resolve normally.
        assertNotNull(ubuntu.guestToHost("/root/.codex/config.toml"))
        assertNotNull(ubuntu.guestToHost("~/projects/default"))
        assertNotNull(termux.guestToHost("~/projects/default"))
        assertNotNull(termux.guestToHost("${termux.guestCodexHome}/config.toml"))

        // Traversal out of Ubuntu rootfs into sibling Termux directory MUST be blocked.
        assertNull(ubuntu.guestToHost("/../../../tx/home/.codex/auth.json"))
        assertNull(ubuntu.guestToHost("~/../../../../tx/home/.codex/auth.json"))

        // Traversal from Termux into sibling Ubuntu directory MUST be blocked.
        assertNull(termux.guestToHost("${paths.home.canonicalPath}/runtime/rootfs/root/.codex/auth.json"))
        assertNull(termux.guestToHost("~/../../ubuntu/runtime/rootfs/root/.codex/auth.json"))
    }

    @Test
    fun workspaceDisplayShortensRealTxAndLegacyTmxPaths() {
        assertEquals("~", GuestWorkspacePath.shortenForDisplay("/root"))
        assertEquals("~/projects/default", GuestWorkspacePath.shortenForDisplay("/root/projects/default"))
        assertEquals("~", GuestWorkspacePath.shortenForDisplay("/data/data/app.cdx/files/tx/home"))
        assertEquals(
            "~/projects/demo",
            GuestWorkspacePath.shortenForDisplay("/data/user/0/app.cdx/files/tx/home/projects/demo"),
        )
        assertEquals(
            "~/projects/legacy",
            GuestWorkspacePath.shortenForDisplay("/data/data/app.cdx/files/tmx/home/projects/legacy"),
        )
        assertEquals("/storage/emulated/0/Download", GuestWorkspacePath.shortenForDisplay("/storage/emulated/0/Download"))
    }

    @Test
    fun runtimeProcessLeaseRoundTripsAtomicallyAndRejectsCorruptFiles() {
        val leaseDir = tmp.newFolder("leases")
        val record = RuntimeProcessLease.Record(
            pid = 4242,
            startTime = 987654321L,
            port = 41234,
            system = "ubuntu",
            engine = "tawcroot",
            tokenFile = "/tmp/.app-server-ws-token-7",
            writtenAtMs = 1700000000000L,
        )

        assertTrue(RuntimeProcessLease.write(leaseDir, RuntimeProcessLease.ROLE_APP_SERVER, record))
        val parsed = RuntimeProcessLease.read(leaseDir, RuntimeProcessLease.ROLE_APP_SERVER)
        assertNotNull(parsed)
        assertEquals(4242, parsed?.pid)
        assertEquals(987654321L, parsed?.startTime)
        assertEquals(41234, parsed?.port)
        assertEquals("ubuntu", parsed?.system)
        assertEquals("tawcroot", parsed?.engine)
        assertEquals("/tmp/.app-server-ws-token-7", parsed?.tokenFile)

        RuntimeProcessLease.clear(leaseDir, RuntimeProcessLease.ROLE_APP_SERVER)
        assertNull(RuntimeProcessLease.read(leaseDir, RuntimeProcessLease.ROLE_APP_SERVER))

        assertNull(RuntimeProcessLease.parse("garbage=without_pid"))
        assertNull(RuntimeProcessLease.parse("pid=-1\nsystem=ubuntu\n"))
    }

    @Test
    fun processTreePlanOrdersDeepestChildrenBeforeLauncher() {
        // Tree: 100 (launcher) -> 200 (bash) -> 300 (codex) -> 400 (child tool)
        //                      -> 201 (helper)
        val ppidByPid = mapOf(
            1 to 0,
            100 to 1,
            200 to 100,
            201 to 100,
            300 to 200,
            400 to 300,
            999 to 1, // unrelated sibling
        )
        val order = GuestProcessTree.plan(100, ppidByPid)
        assertFalse("Unrelated process must never be signalled", 999 in order)
        assertEquals(100, order.last())
        assertTrue(order.indexOf(400) < order.indexOf(300))
        assertTrue(order.indexOf(300) < order.indexOf(200))
        assertTrue(order.indexOf(200) < order.indexOf(100))
        assertTrue(order.indexOf(201) < order.indexOf(100))

        // Recycled PID protection
        assertTrue(GuestProcessTree.isSameProcess(observedStartTime = 555L, expectedStartTime = 555L))
        assertFalse(GuestProcessTree.isSameProcess(observedStartTime = 999L, expectedStartTime = 555L))
        assertFalse(GuestProcessTree.isSameProcess(observedStartTime = null, expectedStartTime = 555L))
    }
}
