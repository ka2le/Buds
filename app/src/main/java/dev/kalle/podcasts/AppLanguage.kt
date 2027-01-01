package dev.kalle.podcasts

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import java.util.Locale

/** A process-wide preference, independent of the phone language and content settings. */
internal object AppLanguage {
    private const val KEY = "language"
    private fun preferences(context: Context) =
        context.applicationContext.getSharedPreferences("interface", Context.MODE_PRIVATE)

    var swedish by mutableStateOf(false)
        private set
    val locale: Locale get() = if (swedish) Locale.forLanguageTag("sv-SE") else Locale.ENGLISH

    fun load(context: Context) {
        restore(preferences(context).getString(KEY, null))
    }

    internal fun restore(code: String?) {
        swedish = code == "sv"
    }

    fun select(context: Context, useSwedish: Boolean) {
        preferences(context).edit().putString(KEY, if (useSwedish) "sv" else "en").apply()
        swedish = useSwedish
    }
}

internal fun uiText(english: String, svenska: String) =
    if (AppLanguage.swedish) svenska else english

@Composable
internal fun LanguageChoice(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    val swedish = AppLanguage.swedish
    Box(modifier) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
            .clickable(role = Role.Button) { open = true },
            verticalAlignment = Alignment.CenterVertically) {
            Text(uiText("App language", "Appspråk"), Modifier.weight(1f).padding(end = 12.dp))
            Text(if (swedish) "Svenska ▾" else "English ▾", color = MaterialTheme.colorScheme.primary)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Column(Modifier.selectableGroup()) {
                listOf(false, true).forEach { sv ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .selectable(selected = swedish == sv, role = Role.RadioButton) {
                            AppLanguage.select(context, sv)
                            open = false
                        }.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = swedish == sv, onClick = null)
                        Text(if (sv) "Svenska" else "English", Modifier.padding(start = 12.dp))
                    }
                }
            }
        }
    }
}

internal fun String.isClipFailure() = startsWith("Audio clip:") || startsWith("Ljudklipp:")

// A warning may outlive a language change, including one sent by an older One Breath.
internal fun String.hasOneBreathAction() =
    contains("Open One Breath", ignoreCase = true) || contains("Öppna One Breath", ignoreCase = true)
internal fun String.hasAndroidSettingsAction() =
    contains("Android app settings") || contains("Androids appinställningar")

// Existing libraries store the last failure as text. Render known errors in the
// current language without changing the saved record or raw server diagnostics.
internal fun storedErrorText(value: String): String = knownErrorText(value) ?: value

private fun knownErrorText(value: String): String? = when (value) {
    WEBPAGE_EN, WEBPAGE_SV -> uiText(WEBPAGE_EN, WEBPAGE_SV)
    "This cover image is larger than 16 MB.", "Omslagsbilden är större än 16 MB." -> uiText("This cover image is larger than 16 MB.", "Omslagsbilden är större än 16 MB.")
    "Feeds with a document type are not supported.", "Flöden med dokumenttypsdeklaration stöds inte." -> uiText("Feeds with a document type are not supported.", "Flöden med dokumenttypsdeklaration stöds inte.")
    "This URL is not an RSS or Atom feed.", "Adressen leder inte till ett RSS- eller Atomflöde." -> uiText("This URL is not an RSS or Atom feed.", "Adressen leder inte till ett RSS- eller Atomflöde.")
    "Enter a complete http or https RSS URL.", "Ange en fullständig RSS-adress med http eller https." -> uiText("Enter a complete http or https RSS URL.", "Ange en fullständig RSS-adress med http eller https.")
    "The server returned a redirect loop.", "Servern omdirigerade i en slinga." -> uiText("The server returned a redirect loop.", "Servern omdirigerade i en slinga.")
    "The server redirected without a destination URL.", "Servern omdirigerade utan att ange en ny adress." -> uiText("The server redirected without a destination URL.", "Servern omdirigerade utan att ange en ny adress.")
    "Too many redirects.", "För många omdirigeringar." -> uiText("Too many redirects.", "För många omdirigeringar.")
    "This feed is larger than 8 MB.", "Flödet är större än 8 MB." -> uiText("This feed is larger than 8 MB.", "Flödet är större än 8 MB.")
    "Could not refresh this podcast.", "Det gick inte att uppdatera podden." -> uiText("Could not refresh this podcast.", "Det gick inte att uppdatera podden.")
    "The audio URL returned a web page.", "Ljudadressen ledde till en webbsida." -> uiText("The audio URL returned a web page.", "Ljudadressen ledde till en webbsida.")
    "The audio download was incomplete.", "Hela ljudfilen kunde inte hämtas." -> uiText("The audio download was incomplete.", "Hela ljudfilen kunde inte hämtas.")
    "Could not store downloaded audio.", "Det gick inte att spara ljudfilen." -> uiText("Could not store downloaded audio.", "Det gick inte att spara ljudfilen.")
    "Download failed. Retry.", "Hämtningen misslyckades. Försök igen." -> uiText("Download failed. Retry.", "Hämtningen misslyckades. Försök igen.")
    else -> null
}

internal data class LibraryFailure(val message: String, val details: String? = null)

/** Separate instructions Buds wrote from diagnostics supplied by Android or a server. */
internal fun libraryFailure(value: String, operation: String): LibraryFailure {
    knownErrorText(value)?.let { return LibraryFailure(it) }
    val reason = value.removePrefix("Could not read this RSS or Atom feed. ")
        .removePrefix("Det gick inte att läsa RSS- eller Atomflödet. ")
    if (reason != value) {
        knownErrorText(reason)?.let { return LibraryFailure(it) }
        return LibraryFailure(uiText("Could not read this RSS or Atom feed.", "Det gick inte att läsa RSS- eller Atomflödet."), reason.takeIf { it.isNotBlank() })
    }
    if (value.startsWith("Download could not start. Open Podcasts and retry.") ||
        value.startsWith("Hämtningen kunde inte starta. Öppna Buds och försök igen.")) {
        return LibraryFailure(uiText("Download couldn’t start. Open Buds and retry.", "Hämtningen kunde inte starta. Öppna Buds och försök igen."), value)
    }
    if (value.startsWith("Too many redirects (") || value.startsWith("För många omdirigeringar (")) {
        return LibraryFailure(uiText("Too many redirects.", "För många omdirigeringar."), value)
    }
    val http = httpStatus.find(value)?.value
    return LibraryFailure(if (http == null) operation else "$operation ($http)", value.takeIf { it.isNotBlank() })
}

private val httpStatus = Regex("""\bHTTP [1-5]\d\d\b""")
