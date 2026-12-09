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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.teczar.szuflada.data.PdfMeetingTarget
import pl.teczar.szuflada.data.PdfShareProblem
import pl.teczar.szuflada.data.PdfShareRules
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
 * Ekran „Przypisz notatkę PDF”: nazwa udostępnionego pliku, lista spotkań od
 * najnowszego i potwierdzenie. Anulowanie wraca do biblioteki bez żadnych zmian.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedPdfScreen(
    vm: SharedPdfViewModel,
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
                    Text("Przypisz notatkę PDF", style = MaterialTheme.typography.titleLarge)
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SzufladaColors.Surface)
            )
        },
        bottomBar = {
            if (state.problem == null) {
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
            FileCard(
                fileName = state.fileName,
                sizeText = state.sizeText,
                preparing = state.preparing
            )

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
                ProblemCard(
                    problem = problem,
                    onRetry = vm::retryPrepare,
                    onBack = {
                        vm.cancel()
                        onCancel()
                    }
                )
                return@Column
            }

            Spacer(Modifier.height(12.dp))
            Text(
                "Do którego spotkania przypisać tę notatkę?",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            MetaText(
                "Najnowsze spotkanie jest na górze listy.",
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            Spacer(Modifier.height(4.dp))

            when {
                state.meetingsLoading -> MetaText(
                    "Wczytywanie spotkań…",
                    Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )

                state.targets.isEmpty() -> Column(Modifier.padding(horizontal = 16.dp)) {
                    EmptyBlock(
                        title = "Brak spotkań w szufladzie",
                        detail = "Nagraj pierwsze spotkanie, a potem udostępnij notatkę ponownie."
                    )
                }

                else -> LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(state.targets, key = { it.meetingId }) { target ->
                        MeetingChoiceCard(
                            target = target,
                            selected = target.meetingId == state.selectedId,
                            onSelect = { vm.select(target.meetingId) }
                        )
                    }
                }
            }
        }
    }

    val target = state.selectedTarget
    if (state.confirming && target != null) {
        AlertDialog(
            onDismissRequest = vm::dismissConfirm,
            title = { Text(PdfShareRules.confirmTitle(target)) },
            text = {
                Column {
                    Text(PdfShareRules.confirmText(state.fileName, target))
                    if (target.hasPdf) {
                        Spacer(Modifier.height(8.dp))
                        MetaText(
                            "Zamiana jest potrzebna, bo spotkanie ma już jedną notatkę PDF. " +
                                "Bez potwierdzenia nic nie zostanie zmienione."
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = vm::confirm) {
                    Text(PdfShareRules.confirmAction(target))
                }
            },
            dismissButton = {
                TextButton(onClick = vm::dismissConfirm) { Text("Anuluj") }
            }
        )
    }
}

@Composable
private fun FileCard(fileName: String, sizeText: String?, preparing: Boolean) {
    Surface(
        color = SzufladaColors.Highlight,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, SzufladaColors.BorderSoft),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            MetaText("Udostępniono z innej aplikacji")
            Spacer(Modifier.height(4.dp))
            Text(
                fileName.ifBlank { PdfShareRules.FALLBACK_FILE_NAME },
                style = MaterialTheme.typography.titleLarge,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            MetaText(
                when {
                    preparing -> "Odczytywanie pliku…"
                    sizeText != null -> "Rozmiar: $sizeText"
                    else -> "Plik PDF"
                }
            )
        }
    }
}

@Composable
private fun ProblemCard(
    problem: PdfShareProblem,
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
                PdfShareRules.problemTitle(problem),
                style = MaterialTheme.typography.titleMedium,
                color = SzufladaColors.Danger
            )
            Spacer(Modifier.height(8.dp))
            MetaText(PdfShareRules.problemText(problem))
            Spacer(Modifier.height(16.dp))
            if (problem == PdfShareProblem.UNREADABLE ||
                problem == PdfShareProblem.EMPTY_FILE ||
                problem == PdfShareProblem.COPY_FAILED
            ) {
                SecondaryAction("Spróbuj ponownie", onRetry, Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
            }
            PrimaryAction("Wróć do szuflady", onBack, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun MeetingChoiceCard(
    target: PdfMeetingTarget,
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
            .selectable(
                selected = selected,
                onClick = onSelect,
                role = Role.RadioButton
            )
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
                    Text(
                        "✓",
                        style = MaterialTheme.typography.labelLarge,
                        color = SzufladaColors.OnInk
                    )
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
                if (target.hasPdf) {
                    Spacer(Modifier.height(6.dp))
                    StatusChip("Ma już notatkę PDF", ChipTone.NEUTRAL)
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
