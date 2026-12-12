package dev.kalle.podcasts

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class AppLanguageTest {
    @Test fun englishByDefaultAndLiveSwitchWithoutChangingContent() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("sv-SE"))
            AppLanguage.restore(null)
            assertFalse(AppLanguage.swedish)
            AppLanguage.restore("unsupported")
            assertFalse(AppLanguage.swedish)
            val saved = "The audio download was incomplete."
            assertEquals("1.25×",speedLabel(1.25f))
            AppLanguage.restore("sv")
            assertEquals("1,25×",speedLabel(1.25f))
            assertEquals("1 vecka",age(0,7 * 86400000L))
            assertEquals("2 veckor",age(0,14 * 86400000L))
            assertEquals("Hela ljudfilen kunde inte hämtas.", storedErrorText(saved))
            assertTrue("Öppna One Breath för att ändra det.".hasOneBreathAction())
            assertTrue("Open One Breath to change it.".hasOneBreathAction())
            assertTrue("Kontrollera Buds i Androids appinställningar.".hasAndroidSettingsAction())
            AppLanguage.restore("en")
            assertEquals(saved,storedErrorText(saved))
        } finally {
            AppLanguage.restore(null)
            Locale.setDefault(original)
        }
    }
}
