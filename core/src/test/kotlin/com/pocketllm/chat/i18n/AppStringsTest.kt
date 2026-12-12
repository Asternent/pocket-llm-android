package com.pocketllm.chat.i18n

import com.pocketllm.chat.data.model.ApiProtocol
import com.pocketllm.chat.data.model.AppLanguage
import com.pocketllm.chat.data.model.ThinkingEffort
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class AppStringsTest {

    @Test
    fun resolvesSystemLocaleToExpectedLanguage() {
        assertEquals(AppLanguage.ZH_HANT, Strings.resolveLanguage(AppLanguage.SYSTEM, Locale.TAIWAN))
        assertEquals(AppLanguage.ZH_HANT, Strings.resolveLanguage(AppLanguage.SYSTEM, Locale("zh", "HK")))
        assertEquals(AppLanguage.ZH_HANS, Strings.resolveLanguage(AppLanguage.SYSTEM, Locale.SIMPLIFIED_CHINESE))
        assertEquals(AppLanguage.EN, Strings.resolveLanguage(AppLanguage.SYSTEM, Locale.US))
        assertEquals(AppLanguage.EN, Strings.resolveLanguage(AppLanguage.SYSTEM, Locale.JAPAN))
    }

    @Test
    fun explicitSelectionOverridesSystemLocale() {
        assertEquals(Strings.En, Strings.resolve(AppLanguage.EN, Locale.TAIWAN))
        assertEquals(Strings.ZhHant, Strings.resolve(AppLanguage.ZH_HANT, Locale.US))
        assertEquals(Strings.ZhHans, Strings.resolve(AppLanguage.ZH_HANS, Locale.US))
    }

    @Test
    fun allDictionariesHaveStartersAndProtocolHints() {
        listOf(Strings.En, Strings.ZhHant, Strings.ZhHans).forEach { s ->
            assertEquals(3, s.starters.size)
            assertTrue(s.protocolHint(ThinkingEffort.HIGH, ApiProtocol.ANTHROPIC).contains("16000"))
            assertTrue(s.httpError(401, "bad key").contains("401"))
        }
    }
}
