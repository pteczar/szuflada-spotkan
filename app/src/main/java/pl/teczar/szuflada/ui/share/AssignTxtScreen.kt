package pl.teczar.szuflada.ui.share

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.teczar.szuflada.data.TxtAssignProblem
import pl.teczar.szuflada.data.TxtAssignRules
import pl.teczar.szuflada.data.TxtFileInfo
import pl.teczar.szuflada.data.TxtMeetingTarget
import pl.teczar.szuflada.data.TxtNameMode
import pl.teczar.szuflada.data.TxtNameResult
import pl.teczar.szuflada.drive.DriveFile
import pl.teczar.szuflada.ui.components.mergeForA11y
import pl.teczar.szuflada.ui.components.ChipTone
import pl.teczar.szuflada.ui.components.DividerSoft
import pl.teczar.szuflada.ui.components.EmptyBlock
import pl.teczar.szuflada.ui.components.MetaText
import pl.teczar.szuflada.ui.components.PrimaryAction
import pl.teczar.szuflada.ui.components.SecondaryAction
import pl.teczar.szuflada.ui.components.StatusChip
import pl.teczar.szuflada.ui.theme.SzufladaColors

/**
 * Ekran „Przypisz transkrypt”: plik TXT (z Dysku albo udostępniony z innej aplikacji),
 * trzy tryby nazwy, lista spotkań od najnowszego i potwierdzenie.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssignTxtScreen(
    vm: AssignTxtViewModel,
    onCancel: () -> Unit,
    onDone: (String) -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()

    BackHandler(enabled = true) {
        vm.cancel()
        onCancel()
    }

    LaunchedEffect(state.done) {
        state.done?.let(onDone)
    }

    Scaffold(
        containerColor = SzufladaColors.Surface,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = {
                        vm.cancel()
                        onCancel()
                    }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Wróć do szuflady")
                    }
                },
                title = {
                    Text("Przypisz transkrypt", style = MaterialTheme.typography.titleLarge)
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SzufladaColors.Surface)
            )
        },
        bottomBar = {
            if (state.problem == null && state.candidate != null) {
                Surface(color = SzufladaColors.Surface) {
                    Column {
                        DividerSoft()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SecondaryAction(
                                text = "Anuluj",
                                onClick = {
                                    vm.cancel()
                                    onCancel()
                                },
                                modifier = Modifier.weight(1f)
                            )
                            PrimaryAction(
                                text = state.confirmLabel,
                                onClick = vm::askConfirm,
                                modifier = Modifier.weight(1f),
                                enabled = state.canConfirm
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            val file = state.file
            if (file != null) {
                TxtFileCard(file = file, preparing = state.preparing)
            }

            state.message?.let { text ->
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(SzufladaColors.Highlight)
                        .mergeForA11y().clickable { vm.clearMessage() }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text("OK", style = MaterialTheme.typography.labelLarge)
                }
            }

            state.problem?.let { problem ->
                Spacer(Modifier.height(12.dp))
                TxtProblemCard(
                    problem = problem,
                    detail = state.problemDetail,
                    onRetry = vm::retryPrepare,
                    onBack = {
                        vm.cancel()
                        onCancel()
                    }
                )
                return@Column
            }

            if (state.candidate == null) {
                PickerSection(
                    loading = state.pickerLoading,
                    files = state.pickerFiles,
                    message = state.pickerMessage,
                    onPick = vm::choose
                )
                return@Column
            }

            if (state.preparing && file == null) {
                MetaText(
                    "Sprawdzanie pliku…",
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
                return@Column
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text(
                        "Jak nazwać plik?",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(2.dp))
                    MetaText("Nazwę można wybrać tylko tutaj — nic nie zmieni się po cichu.")
                    Spacer(Modifier.height(8.dp))
                }
                items(TxtNameMode.entries, key = { it.name }) { mode ->
                    TxtModeCard(
                        mode = mode,
                        selected = mode == state.mode,
                        preview = if (mode == state.mode) state.previewName else null,
                        onSelect = { vm.selectMode(mode) }
                    )
                }
                if (state.mode == TxtNameMode.CUSTOM) {
                    item {
                        val result = state.customResult
                        OutlinedTextField(
                            value = state.customName,
                            onValueChange = vm::setCustomName,
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Nazwa pliku") },
                            placeholder = { Text("np. Rozmowa o budżecie") },
                            singleLine = true,
                            isError = result != null && result !is TxtNameResult.Ok &&
                                state.customName.isNotBlank(),
                            supportingText = {
                                val problem = result?.takeIf { it !is TxtNameResult.Ok }
                                Text(
                                    when {
                                        problem != null && state.customName.isNotBlank() ->
                                            TxtAssignRules.nameMessage(problem)
                                        state.previewName != null -> "Zapiszemy jako: ${state.previewName}"
                                        else -> "Końcówkę .txt dopiszemy sami."
                                    }
                                )
                            },
                            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                                imeAction = ImeAction.Done
                            )
                        )
                    }
                }

                item {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Do którego spotkania?",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Spacer(Modifier.height(2.dp))
                    MetaText("Najnowsze spotkanie jest na górze listy.")
                }
                if (state.meetingsLoading) {
                    item {
                        MetaText(
                            "Wczytywanie spotkań…",
                            Modifier.padding(vertical = 12.dp)
                        )
                    }
                } else if (state.targets.isEmpty()) {
                    item {
                        EmptyBlock(
                            title = "Brak spotkań w szufladzie",
                            detail = "Nagraj pierwsze spotkanie, a potem przypisz transkrypt."
                        )
                    }
                } else {
                    items(state.targets, key = { it.meetingId }) { target ->
                        TxtMeetingChoiceCard(
                            target = target,
                            selected = target.meetingId == state.selectedId,
                            onSelect = { vm.selectMeeting(target.meetingId) }
                        )
                    }
                }
            }
        }
    }

    val target = state.selectedTarget
    if (state.confirming && target != null) {
        // Lista spotkań mogła być nieświeża: potwierdzona zamiana obowiązuje także wtedy,
        // gdy wiersz jeszcze nie pokazuje istniejącego transkryptu.
        val dialogTarget = if (state.replaceConfirmed && !target.hasTxt) target.copy(hasTxt = true) else target
        AlertDialog(
            onDismissRequest = vm::dismissConfirm,
            title = { Text(TxtAssignRules.confirmTitle(dialogTarget)) },
            text = {
                Column {
                    Text(TxtAssignRules.confirmText(state.previewName ?: state.currentName, dialogTarget))
                    if (dialogTarget.hasTxt) {
                        Spacer(Modifier.height(8.dp))
                        MetaText(
                            "Zamiana jest potrzebna, bo spotkanie ma już jeden transkrypt. " +
                                "Bez potwierdzenia nic nie zostanie zmienione."
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = vm::confirm) {
                    Text(TxtAssignRules.confirmAction(dialogTarget))
                }
            },
            dismissButton = {
                TextButton(onClick = vm::dismissConfirm) { Text("Anuluj") }
            }
        )
    }
}

@Composable
private fun TxtFileCard(file: TxtFileInfo, preparing: Boolean) {
    Surface(
        color = SzufladaColors.Highlight,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, SzufladaColors.BorderSoft),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            MetaText(
                if (file.onDrive) "Plik TXT z Dysku" else "Udostępniono z innej aplikacji"
            )
            Spacer(Modifier.height(4.dp))
            Text(
                file.displayName.ifBlank { TxtAssignRules.FALLBACK_FILE_NAME },
                style = MaterialTheme.typography.titleLarge,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            MetaText(
                when {
                    preparing -> "Sprawdzanie pliku…"
                    file.sizeBytes > 0L -> "Rozmiar: ${TxtAssignRules.fileSizeText(file.sizeBytes)}"
                    else -> "Plik TXT"
                }
            )
            Spacer(Modifier.height(6.dp))
            // Ten sam plik na Dysku zachowuje ID. Plik spoza Dysku musi zostać wgrany —
            // mówimy o tym przed potwierdzeniem, żeby nikt nie oczekiwał cudzego ID.
            MetaText(
                if (file.onDrive) {
                    "Zostanie przeniesiony do folderu dnia spotkania — bez zmiany ID na Dysku."
                } else {
                    "Nie ma go jeszcze na Dysku — trafi do folderu dnia spotkania jako nowy plik."
                }
            )
        }
    }
}

@Composable
private fun PickerSection(
    loading: Boolean,
    files: List<DriveFile>,
    message: String?,
    onPick: (DriveFile) -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        Text(
            "Wybierz plik TXT z Dysku",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
        MetaText(
            "Ostatnio otwierane na tym koncie · od najnowszych",
            Modifier.padding(horizontal = 16.dp)
        )
        Spacer(Modifier.height(8.dp))
        when {
            loading -> MetaText(
                "Wczytywanie plików…",
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )

            files.isEmpty() -> Column(Modifier.padding(horizontal = 16.dp)) {
                EmptyBlock(
                    title = "Brak plików TXT",
                    detail = message ?: "Udostępnij transkrypt z innej aplikacji albo wrzuć go na Dysk."
                )
            }

            else -> LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(files, key = { it.id }) { file ->
                    PickerRow(file = file, onPick = { onPick(file) })
                }
            }
        }
    }
}

@Composable
private fun PickerRow(file: DriveFile, onPick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = SzufladaColors.Surface,
        border = BorderStroke(1.dp, SzufladaColors.BorderStrong),
        modifier = Modifier
            .fillMaxWidth()
            .mergeForA11y().clickable(onClick = onPick)
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    file.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                MetaText((file.modifiedTime ?: file.viewedByMeTime ?: "").take(10))
            }
            Spacer(Modifier.width(8.dp))
            Text(
                "Wybierz ›",
                style = MaterialTheme.typography.labelLarge,
                color = SzufladaColors.InkMuted
            )
        }
    }
}

@Composable
private fun TxtProblemCard(
    problem: TxtAssignProblem,
    detail: String?,
    onRetry: () -> Unit,
    onBack: () -> Unit
) {
    Surface(
        color = SzufladaColors.Highlight,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, SzufladaColors.Danger),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                TxtAssignRules.problemTitle(problem),
                style = MaterialTheme.typography.titleMedium,
                color = SzufladaColors.Danger
            )
            Spacer(Modifier.height(8.dp))
            MetaText(TxtAssignRules.problemText(problem))
            if (!detail.isNullOrBlank() && problem != TxtAssignProblem.NO_PERMISSION) {
                Spacer(Modifier.height(6.dp))
                MetaText("Plik: $detail")
            }
            Spacer(Modifier.height(16.dp))
            if (
                problem == TxtAssignProblem.UNREADABLE ||
                problem == TxtAssignProblem.EMPTY_FILE ||
                problem == TxtAssignProblem.COPY_FAILED ||
                problem == TxtAssignProblem.AUTH
            ) {
                SecondaryAction("Spróbuj ponownie", onRetry, Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
            }
            PrimaryAction("Wróć do szuflady", onBack, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun TxtModeCard(
    mode: TxtNameMode,
    selected: Boolean,
    preview: String?,
    onSelect: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) SzufladaColors.Highlight else SzufladaColors.Surface,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) SzufladaColors.Ink else SzufladaColors.BorderStrong
        ),
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (selected) SzufladaColors.Ink else Color.Transparent)
                    .border(
                        width = 2.dp,
                        color = if (selected) SzufladaColors.Ink else SzufladaColors.BorderStrong,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Text("✓", style = MaterialTheme.typography.labelLarge, color = SzufladaColors.OnInk)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(mode.label, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(2.dp))
                MetaText(mode.hint)
                if (!preview.isNullOrBlank()) {
                    Spacer(Modifier.height(6.dp))
                    StatusChip(preview, ChipTone.OK)
                }
            }
        }
    }
}

@Composable
private fun TxtMeetingChoiceCard(
    target: TxtMeetingTarget,
    selected: Boolean,
    onSelect: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) SzufladaColors.Highlight else SzufladaColors.Surface,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) SzufladaColors.Ink else SzufladaColors.BorderStrong
        ),
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onSelect, role = Role.RadioButton)
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (selected) SzufladaColors.Ink else Color.Transparent)
                    .border(
                        width = 2.dp,
                        color = if (selected) SzufladaColors.Ink else SzufladaColors.BorderStrong,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Text("✓", style = MaterialTheme.typography.labelLarge, color = SzufladaColors.OnInk)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    target.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                MetaText(target.metaText)
                if (target.hasTxt) {
                    Spacer(Modifier.height(6.dp))
                    StatusChip("Ma już transkrypt", ChipTone.NEUTRAL)
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(
                if (selected) "Wybrane" else "Wybierz ›",
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) SzufladaColors.Ink else SzufladaColors.InkMuted
            )
        }
    }
}
