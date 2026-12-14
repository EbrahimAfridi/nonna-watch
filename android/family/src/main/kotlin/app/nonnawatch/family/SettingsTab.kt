package app.nonnawatch.family

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/**
 * Languages, help words per language, and family contacts of one home; under them the check-in
 * question in the family's voice, the photo and where the home is, each saved on its own.
 */
@Composable
fun SettingsTab(viewModel: SettingsViewModel, clip: ClipViewModel, photo: PhotoViewModel, location: LocationViewModel) {
    val form = viewModel.form
    val editable = !viewModel.loading && !viewModel.saving
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            "Saved here for the whole family. The hub picks them up while it runs, without a restart; a " +
                "hub started with its own languages keeps those.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (viewModel.loading) Text("Loading the settings…")

        Text("Languages and help words", style = MaterialTheme.typography.titleMedium)
        HomeLanguage.entries.forEach { language ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(
                    checked = form.isTicked(language),
                    onCheckedChange = { viewModel.toggle(language) },
                    enabled = editable,
                )
                Text(language.label)
            }
            if (form.isTicked(language)) {
                OutlinedTextField(
                    value = form.wordsFor(language),
                    onValueChange = { viewModel.editWords(language, it) },
                    label = { Text("Help words in ${language.label}") },
                    supportingText = { Text("Separate them with commas") },
                    enabled = editable,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Text("Family contacts", style = MaterialTheme.typography.titleMedium)
        form.contacts.forEachIndexed { index, contact ->
            OutlinedTextField(
                value = contact.name,
                onValueChange = { viewModel.editContact(index, contact.copy(name = it)) },
                label = { Text("Name") },
                singleLine = true,
                enabled = editable,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = contact.phone,
                onValueChange = { viewModel.editContact(index, contact.copy(phone = it)) },
                label = { Text("Phone") },
                singleLine = true,
                enabled = editable,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = contact.role,
                onValueChange = { viewModel.editContact(index, contact.copy(role = it)) },
                label = { Text("Role (son, neighbour…)") },
                singleLine = true,
                enabled = editable,
                modifier = Modifier.fillMaxWidth(),
            )
            TextButton(onClick = { viewModel.removeContact(index) }, enabled = editable) {
                Text("Remove ${contact.name.ifBlank { "this contact" }}")
            }
        }
        OutlinedButton(onClick = viewModel::addContact, enabled = editable) { Text("Add a contact") }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = viewModel::save, enabled = editable && viewModel.changed) {
                Text(if (viewModel.saving) "Saving…" else "Save")
            }
            TextButton(onClick = viewModel::undo, enabled = editable && viewModel.changed) { Text("Undo changes") }
        }
        viewModel.notice?.let { Text(it) }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        ClipSection(clip)

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        PhotoSection(photo)

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        LocationSection(location)
    }
}
