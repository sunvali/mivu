package com.yakov103.mivu.ui.coach

import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yakov103.mivu.R
import com.yakov103.mivu.connection.ConnectionState

// Port of the iOS model menu under the Coach title (ios/Mivu/Coach/CoachView.swift, commit 17e210da).

/**
 * The current ChatGPT model beside the Coach title, with a menu of the account's own models. A plan with one model shows
 * the name alone; nothing shows when not connected or when Coach runs on-device (that choice stays in Settings).
 */
@Composable
fun CoachModelMenu(state: ConnectionState, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    val models = state.coachModels
    val current = models.firstOrNull { it.slug == state.selectedModel } ?: return
    if (models.size == 1) {
        Text(current.displayName, modifier.padding(horizontal = 12.dp).testTag("coachModelName"), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        return
    }
    var open by remember { mutableStateOf(false) }
    val spoken = stringResource(R.string.coach_model_menu, current.displayName)
    Box(modifier) {
        TextButton({ open = true }, Modifier.heightIn(min = 48.dp).testTag("coachModelMenu")
            .semantics { contentDescription = spoken }) {
            Text(current.displayName, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = null)
        }
        DropdownMenu(open, { open = false }) {
            models.forEach { model ->
                DropdownMenuItem(
                    text = { Text(model.displayName) },
                    onClick = { open = false; onSelect(model.slug) },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("coachModelItem"),
                    trailingIcon = if (model.slug == current.slug) {
                        { Icon(painterResource(R.drawable.ic_check), contentDescription = stringResource(R.string.coach_current_model)) }
                    } else null,
                )
            }
        }
    }
}
