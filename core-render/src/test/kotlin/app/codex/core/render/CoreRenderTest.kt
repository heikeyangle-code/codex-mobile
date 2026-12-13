package app.codex.core.render

import app.codex.core.render.rich.FenceSniff
import app.codex.core.render.rich.svg.SvgSanitizeResult
import app.codex.core.render.rich.svg.SvgSanitizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreRenderTest {

    @Test
    fun parsesUnifiedDiffAndComputesStats() {
        val diff = """
            diff --git a/src/main.rs b/src/main.rs
            index 1111111..2222222 100644
            --- a/src/main.rs
            +++ b/src/main.rs
            @@ -10,4 +10,5 @@ fn main() {
             let a = 1;
            -let b = 2;
            +let b = 3;
            +let c = 4;
             println!("{}", a + b);
        """.trimIndent()

        val hunks = DiffParser.parse(diff)
        assertEquals(1, hunks.size)
        val stats = DiffParser.stats(hunks)
        assertEquals(2, stats.added)
        assertEquals(1, stats.removed)
        assertEquals(3, stats.totalChanged)
    }

    @Test
    fun highlightsKotlinAndRustCodeWithFastHighlighter() {
        val kt = FastCodeHighlighter.highlight("fun greet(name: String) = \"hi \$name\"", "kotlin")
        assertTrue(kt.languageKnown)
        assertTrue(kt.spans.any { it.token == SyntaxToken.Keyword })
        assertTrue(kt.spans.any { it.token == SyntaxToken.StringLiteral })

        val rs = FastCodeHighlighter.highlight("pub enum WireApi { Responses }", "rust")
        assertTrue(rs.languageKnown)
        assertTrue(rs.spans.any { it.token == SyntaxToken.Keyword })
    }

    @Test
    fun sniffsMermaid12DiagramFamilies() {
        assertEquals("mermaid", FenceSniff.sniff("flowchart TD\n  A --> B") { false })
        assertEquals("mermaid", FenceSniff.sniff("xychart-beta\n  title \"Bench\"") { false })
        assertEquals("mermaid", FenceSniff.sniff("architecture-beta\n  service api(server)[API]") { false })
        assertNull(FenceSniff.sniff("println(\"hello world\")") { false })
    }

    @Test
    fun sanitizesSvgAndRejectsDoctypeScripts() {
        val clean = SvgSanitizer.sanitize("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 24 24"><circle cx="12" cy="12" r="8"/></svg>""")
        assertTrue(clean is SvgSanitizeResult.Ok)

        val evil = SvgSanitizer.sanitize("""<!DOCTYPE svg [<!ENTITY xxe SYSTEM "file:///etc/passwd">]><svg viewBox="0 0 10 10"/>""")
        assertTrue(evil is SvgSanitizeResult.Rejected)
    }

    @Test
    fun extractsInlineMathWhileIgnoringCurrency() {
        val math = InlineMath.extract("Compute \$E = mc^2\$ cleanly.")
        assertTrue(math.entries.isNotEmpty())

        val currency = InlineMath.extract("Costs \$5 and \$10 per seat.")
        assertTrue(currency.entries.isEmpty())
    }
}
