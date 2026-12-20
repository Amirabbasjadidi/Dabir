package io.github.amirabbasjadidi.dabir.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.unit.dp
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens

@Composable
fun Ic(@DrawableRes id: Int, label: String?, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.onSurface, size: Int = 24) =
    Icon(painterResource(id), label, modifier.size(size.dp), tint = tint)

@Composable
fun IconAction(@DrawableRes id: Int, label: String, onClick: () -> Unit, tint: Color = MaterialTheme.colorScheme.onSurface) =
    IconButton(onClick = onClick, modifier = Modifier.size(Dimens.tap)) { Ic(id, label, tint = tint) }

/** A full-width row with a label and a switch; the whole row is the touch target. */
@Composable
fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, @DrawableRes icon: Int? = null) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = Dimens.tap)
            .toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = Dimens.space1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dimens.space3),
    ) {
        if (icon != null) Ic(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
fun Notice(text: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(Dimens.radius), color = MaterialTheme.colorScheme.surfaceVariant) {
        Column(Modifier.padding(Dimens.space4), verticalArrangement = Arrangement.spacedBy(Dimens.space2)) {
            Text(text, style = MaterialTheme.typography.bodyMedium)
            action?.invoke()
        }
    }
}

@Composable
fun SectionTitle(text: String) = Text(
    text, Modifier.padding(top = Dimens.space4, bottom = Dimens.space2).semantics { heading() },
    style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
)

/** One choice of a dropdown: [value] is stored, [label] shown, [note] a one-line hint under the label. */
data class Option(val value: String, val label: String, val note: String? = null)

/** A read-only dropdown field; the chosen option's note is shown under the field. */
@Composable
fun Picker(label: String, options: List<Option>, selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val current = options.firstOrNull { it.value == selected }
    Box(modifier.fillMaxWidth()) {
        OutlinedTextField(current?.label ?: selected, {}, Modifier.fillMaxWidth(), readOnly = true, singleLine = true,
            label = { Text(label) }, trailingIcon = { Ic(R.drawable.ic_chevron_down, null) },
            supportingText = current?.note?.let { { Text(it) } })
        // The text field would take the tap for its cursor; this layer opens the menu instead.
        Box(Modifier.matchParentSize().padding(bottom = if (current?.note != null) 24.dp else 0.dp)
            .clickable(role = Role.DropdownList, onClickLabel = label) { open = true })
        DropdownMenu(open, { open = false }) {
            options.forEach { o ->
                DropdownMenuItem(text = {
                    Column {
                        Text(o.label, style = MaterialTheme.typography.bodyLarge)
                        o.note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }, onClick = { open = false; onSelect(o.value) })
            }
        }
    }
}
