package io.github.amirabbasjadidi.dabir.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.amirabbasjadidi.dabir.DabirApp
import io.github.amirabbasjadidi.dabir.R
import io.github.amirabbasjadidi.dabir.data.CategoryEntity
import io.github.amirabbasjadidi.dabir.ui.theme.Dimens
import kotlinx.coroutines.launch

/** Settings → Categories: add, rename and delete. Tasks in a deleted category keep their other details. */
@Composable
fun CategorySettings() {
    val app = DabirApp.get(LocalContext.current)
    val scope = rememberCoroutineScope()
    val categories by app.repo.categories.collectAsState(emptyList())
    var editing by remember { mutableStateOf<CategoryEntity?>(null) } // a blank entity means "new"
    var deleting by remember { mutableStateOf<CategoryEntity?>(null) }
    SectionTitle(stringResource(R.string.categories))
    categories.forEach { c ->
        Row(Modifier.fillMaxWidth().heightIn(min = Dimens.tap), verticalAlignment = Alignment.CenterVertically) {
            Ic(R.drawable.ic_tag, null)
            Text(c.name, Modifier.weight(1f).padding(horizontal = Dimens.space3), style = MaterialTheme.typography.bodyLarge)
            IconAction(R.drawable.ic_pencil, stringResource(R.string.category_rename, c.name), { editing = c })
            IconAction(R.drawable.ic_trash_2, stringResource(R.string.category_delete, c.name), { deleting = c })
        }
    }
    OutlinedButton(onClick = { editing = CategoryEntity(id = "", name = "", updatedAt = "") }) { Text(stringResource(R.string.category_add)) }

    editing?.let { c ->
        var name by remember(c.id) { mutableStateOf(c.name) }
        val clean = name.trim()
        val taken = categories.any { it.id != c.id && it.name == clean }
        AlertDialog(
            onDismissRequest = { editing = null },
            title = { Text(stringResource(if (c.id.isEmpty()) R.string.category_add else R.string.category_rename, c.name)) },
            text = {
                OutlinedTextField(name, { name = it }, label = { Text(stringResource(R.string.category_name)) }, singleLine = true,
                    isError = taken, supportingText = if (taken) { { Text(stringResource(R.string.category_exists)) } } else null)
            },
            confirmButton = {
                TextButton(enabled = clean.isNotEmpty() && !taken, onClick = {
                    scope.launch { if (c.id.isEmpty()) app.repo.addCategory(clean) else app.repo.renameCategory(c.id, clean) }
                    editing = null
                }) { Text(stringResource(R.string.save)) }
            },
            dismissButton = { TextButton(onClick = { editing = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    deleting?.let { c ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            text = { Text(stringResource(R.string.category_delete_confirm, c.name)) },
            confirmButton = { TextButton(onClick = { scope.launch { app.repo.deleteCategory(c.id) }; deleting = null }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
