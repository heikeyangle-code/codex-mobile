package app.codex.core.i18n

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class CodexLocaleTest {
    @Test
    fun parsesLanguageTagsDeterministically() {
        assertEquals(CodexLanguage.System, CodexLanguage.fromTag(null))
        assertEquals(CodexLanguage.System, CodexLanguage.fromTag("system"))
        assertEquals(CodexLanguage.English, CodexLanguage.fromTag("en"))
        assertEquals(CodexLanguage.SimplifiedChinese, CodexLanguage.fromTag("zh-CN"))
        assertEquals(CodexLanguage.SimplifiedChinese, CodexLanguage.fromTag("zh"))
    }

    @Test
    fun resolvesChineseAndEnglishCleanly() {
        assertTrue(CodexLocale.isChinese(CodexLanguage.SimplifiedChinese, Locale.US))
        assertFalse(CodexLocale.isChinese(CodexLanguage.English, Locale.SIMPLIFIED_CHINESE))
        assertTrue(CodexLocale.isChinese(CodexLanguage.System, Locale.CHINA))
        assertFalse(CodexLocale.isChinese(CodexLanguage.System, Locale.US))
    }

    @Test
    fun trSwitchesLiveWithoutRestart() {
        CodexLocale.setLanguage(CodexLanguage.English)
        assertEquals("Settings", tr("设置", "Settings"))
        CodexLocale.setLanguage(CodexLanguage.SimplifiedChinese)
        assertEquals("设置", tr("设置", "Settings"))
        CodexLocale.setLanguage(CodexLanguage.System)
    }
}
