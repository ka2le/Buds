package dev.kalle.podcasts

import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class AppLanguageTest {
    @Test fun retryNamesTheOperationAndKeepsTheCauseSeparate() {
        val raw = "unexpected end of stream on com.android.okhttp.Address@0123"
        val refresh = "Couldn’t refresh this podcast"
        val download = "Couldn’t download this episode"
        assertEquals(LibraryFailure(refresh, raw), libraryFailure(raw, refresh))
        assertEquals(LibraryFailure(download, raw), libraryFailure(raw, download))
        assertEquals(LibraryFailure(refresh), libraryFailure("", refresh))
        assertEquals(raw, storedErrorText(raw)) // Add has its own validation path.
        val status = "Audio server returned HTTP 503."
        assertEquals(LibraryFailure("$download (HTTP 503)", status), libraryFailure(status, download))
    }

    @Test fun knownFeedAndFileGuidanceSurvivesLanguageChanges() {
        try {
            AppLanguage.restore("sv")
            assertEquals(LibraryFailure(WEBPAGE_SV), libraryFailure(WEBPAGE_EN, "refresh"))
            assertEquals(LibraryFailure("Hela ljudfilen kunde inte hämtas."),
                libraryFailure("The audio download was incomplete.", "download"))
            assertEquals(LibraryFailure("Adressen leder inte till ett RSS- eller Atomflöde."),
                libraryFailure("Could not read this RSS or Atom feed. This URL is not an RSS or Atom feed.", "refresh"))
            AppLanguage.restore("en")
            assertEquals(LibraryFailure("Could not read this RSS or Atom feed.", "line 28"),
                libraryFailure("Det gick inte att läsa RSS- eller Atomflödet. line 28", "refresh"))
            val service = "Download could not start. Open Podcasts and retry. Android exception"
            val failure = libraryFailure(service, "download")
            assertTrue(failure.message.contains("Open Buds"))
            assertEquals(service, failure.details)
        } finally {
            AppLanguage.restore(null)
        }
    }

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
            assertEquals("Slut", SleepTimerState(episodeId = "episode").shortLabel)
            assertEquals("Väntar på Sir Knote", clipStatus("queued", pendingNotes = true))
            assertEquals(WEBPAGE_SV, storedErrorText(WEBPAGE_EN))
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
