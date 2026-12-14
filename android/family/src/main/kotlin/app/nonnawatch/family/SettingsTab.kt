package app.nonnawatch.family

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.nonnawatch.core.R as CoreR
import app.nonnawatch.core.ui.ChoicePill
import app.nonnawatch.core.ui.FieldShape
import app.nonnawatch.core.ui.IconCircleButton
import app.nonnawatch.core.ui.Night
import app.nonnawatch.core.ui.Panel
import app.nonnawatch.core.ui.PanelHeader
import app.nonnawatch.core.ui.PillButton
import app.nonnawatch.core.ui.PillStyle
import app.nonnawatch.core.ui.nightFieldColors

/**
 * The person's photo and where the home is, then languages, help words and family contacts of one
 * home (saved together), and the check-in question in the family's voice. Photo, location and the
 * question are each saved on their own.
 */
@Composable
fun SettingsTab(viewModel: SettingsViewModel, clip: ClipViewModel, photo: PhotoViewModel, location: LocationViewModel) {
    Column(
        Modifier
            .fillMaxSize()
            // Edge to edge the keyboard does not shrink the window: make room so the field typed in shows.
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = BOTTOM_ROOM),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(
            "Settings",
            Modifier.padding(start = 4.dp, bottom = 4.dp),
            style = MaterialTheme.typography.headlineLarge,
            color = Night.Text,
        )
        PhotoSection(photo)
        LocationSection(location)
        LanguagesPanel(viewModel)
        ContactsPanel(viewModel)
        SaveRow(viewModel)
        ClipSection(clip)
    }
}

@Composable
private fun LanguagesPanel(viewModel: SettingsViewModel) {
    val form = viewModel.form
    val editable = !viewModel.loading && !viewModel.saving
    Panel(Modifier.fillMaxWidth()) {
        PanelHeader(CoreR.drawable.nw_translate, "Languages and help words")
        if (viewModel.loading) {
            Text("Loading the settings…", style = MaterialTheme.typography.bodySmall, color = Night.TextSoft)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HomeLanguage.entries.forEach { language ->
                val ticked = form.isTicked(language)
                ChoicePill(
                    language.label,
                    selected = ticked,
                    onClick = { viewModel.toggle(language) },
                    enabled = editable,
                    icon = if (ticked) CoreR.drawable.nw_check else CoreR.drawable.nw_add,
                )
            }
        }
        HomeLanguage.entries.filter { form.isTicked(it) }.forEach { language ->
            OutlinedTextField(
                value = form.wordsFor(language),
                onValueChange = { viewModel.editWords(language, it) },
                label = { Text("Help words in ${language.label}") },
                placeholder = { Text("Separate them with commas", color = Night.TextFaint) },
                enabled = editable,
                shape = FieldShape,
                colors = nightFieldColors(),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun ContactsPanel(viewModel: SettingsViewModel) {
    val form = viewModel.form
    val editable = !viewModel.loading && !viewModel.saving
    Panel(Modifier.fillMaxWidth()) {
        PanelHeader(CoreR.drawable.nw_call, "Family contacts")
        form.contacts.forEachIndexed { index, contact ->
            val shape = RoundedCornerShape(22.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(Night.Panel)
                    .border(1.dp, Night.Hairline, shape)
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(Night.CalmFill),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            contact.name.take(1).uppercase().ifBlank { "?" },
                            style = MaterialTheme.typography.titleSmall,
                            color = Night.Text,
                        )
                    }
                    Text(
                        contact.name.ifBlank { "New contact" },
                        Modifier.weight(1f).padding(start = 12.dp),
                        style = MaterialTheme.typography.titleSmall,
                        color = Night.Text,
                    )
                    IconCircleButton(
                        CoreR.drawable.nw_delete,
                        "Remove ${contact.name.ifBlank { "this contact" }}",
                        onClick = { viewModel.removeContact(index) },
                        enabled = editable,
                        background = Night.Panel,
                        tint = Night.TextSoft,
                    )
                }
                ContactField("Name", contact.name, editable) { viewModel.editContact(index, contact.copy(name = it)) }
                ContactField("Phone", contact.phone, editable, KeyboardType.Phone) {
                    viewModel.editContact(index, contact.copy(phone = it))
                }
                ContactField("Role (son, neighbour…)", contact.role, editable) {
                    viewModel.editContact(index, contact.copy(role = it))
                }
            }
        }
        PillButton(
            "Add a contact",
            onClick = viewModel::addContact,
            style = PillStyle.Tonal,
            icon = CoreR.drawable.nw_add,
            enabled = editable,
        )
    }
}

@Composable
private fun ContactField(
    label: String,
    value: String,
    enabled: Boolean,
    keyboard: KeyboardType = KeyboardType.Text,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        enabled = enabled,
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        shape = FieldShape,
        colors = nightFieldColors(),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Saves the languages, help words and contacts above; the sections around them save themselves. */
@Composable
private fun SaveRow(viewModel: SettingsViewModel) {
    val editable = !viewModel.loading && !viewModel.saving
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PillButton(
                if (viewModel.saving) "Saving…" else "Save",
                onClick = viewModel::save,
                style = PillStyle.Accent,
                icon = CoreR.drawable.nw_check,
                enabled = editable && viewModel.changed,
                modifier = Modifier.weight(1f),
            )
            PillButton(
                "Undo changes",
                onClick = viewModel::undo,
                style = PillStyle.Outline,
                enabled = editable && viewModel.changed,
                modifier = Modifier.weight(1f),
            )
        }
        viewModel.notice?.let {
            Text(it, Modifier.padding(start = 4.dp), style = MaterialTheme.typography.bodySmall, color = Night.TextSoft)
        }
    }
}
