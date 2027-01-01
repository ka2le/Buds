package dev.kalle.podcasts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The same retry stays attached to its message as the available width changes. */
@Composable
internal fun LibraryError(
    failure: LibraryFailure,
    modifier: Modifier = Modifier,
    indent: Dp = 0.dp,
    fontSize: TextUnit = 13.sp,
    retryLabel: String = uiText("Retry", "Försök igen"),
    retry: () -> Unit,
) {
    var expanded by rememberSaveable(failure.details) { mutableStateOf(false) }
    Column(modifier) {
        Layout(modifier = Modifier.fillMaxWidth(), content = {
            Text(failure.message, color = Danger, fontSize = fontSize)
            FlowRow(horizontalArrangement = Arrangement.End) {
                if (failure.details != null) {
                    TextButton({ expanded = !expanded }) {
                        Text(if (expanded) uiText("Hide details", "Dölj detaljer") else uiText("Details", "Detaljer"), color = Muted)
                    }
                }
                TextButton(retry) { Text(retryLabel, color = Orange) }
            }
        }) { children, constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val actions = children[1].measure(loose)
            val width = constraints.maxWidth
            val side = width - actions.width - 4.dp.roundToPx()
            val word = children[0].minIntrinsicWidth(actions.height)
            val leading = indent.roundToPx().takeIf { side - it >= word } ?: 0
            val stacked = side < word
            val message = children[0].measure(loose.copy(maxWidth = if (stacked) width else side - leading))
            val height = if (stacked) message.height + actions.height else maxOf(message.height, actions.height)
            layout(width, height) {
                message.placeRelative(leading, if (stacked) 0 else (height - message.height) / 2)
                actions.placeRelative(width - actions.width, if (stacked) message.height else (height - actions.height) / 2)
            }
        }
        if (expanded && failure.details != null) {
            Text(failure.details, Modifier.padding(end = 8.dp), color = Muted, fontSize = 13.sp, lineHeight = 18.sp)
        }
    }
}
