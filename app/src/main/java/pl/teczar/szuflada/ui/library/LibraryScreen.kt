package pl.teczar.szuflada.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.teczar.szuflada.data.MeetingRow
import pl.teczar.szuflada.rec.RecordingUiState
import pl.teczar.szuflada.ui.components.DividerSoft
import pl.teczar.szuflada.ui.components.EmptyBlock
import pl.teczar.szuflada.ui.components.MetaText
import pl.teczar.szuflada.ui.components.PrimaryAction
import pl.teczar.szuflada.ui.components.QuoteCard
import pl.teczar.szuflada.ui.components.RecordAction
import pl.teczar.szuflada.ui.components.StatusChip
import pl.teczar.szuflada.ui.components.ChipTone
import pl.teczar.szuflada.ui.theme.SzufladaColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    vm: LibraryViewModel,
    recording: RecordingUiState,
    onOpenMeeting: (String, String?) -> Unit,
    onOpenHit: (String, Int, String?) -> Unit,
    onOpenSettings: () -> Unit,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onOpenRecording: () -> Unit
) {
    val state by vm.state.collectAsStateWithLifecycle()
    var showDate by remember { mutableStateOf(false) }
    // Filtr treści jedzie do karty razem ze spotkaniem: bez tego otwarcie z listy
    // pokazywało transkrypt od góry, bez śladu szukanej frazy (A13).
    val contentQuery = if (state.filters.mode == SearchMode.CONTENT) {
        state.filters.query.takeIf { it.isNotBlank() }
    } else null

    // F13: odświeżenie przy wejściu do szuflady.
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.syncNow() }

    Scaffold(
        containerColor = SzufladaColors.Surface,
        floatingActionButton = {
            if (!recording.active) RecordAction(onClick = onStartRecording)
        },
        topBar = {
            TopAppBar(
                title = { Text("Szuflada", style = MaterialTheme.typography.headlineMedium) },
                actions = {
                    IconButton(onClick = { vm.syncNow() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Odśwież bibliotekę")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Filled.Settings, contentDescription = "Ustawienia i Dysk Google")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SzufladaColors.Surface)
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (recording.active) {
                RecordingBanner(recording, onOpenRecording, onStopRecording)
            }
            FilterBar(
                filters = state.filters,
                onQuery = vm::setQuery,
                onMode = vm::setMode,
                onOpenDate = { showDate = true },
                onClear = vm::clearFilters
            )
            val info by vm.message.collectAsStateWithLifecycle()
            info?.let { text ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(SzufladaColors.Highlight)
                        .clickable { vm.clearMessage() }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    Text("OK", style = MaterialTheme.typography.labelLarge)
                }
            }
            DividerSoft()
            if (state.rows.isEmpty() && !state.loading) {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    EmptyBlock(
                        title = if (state.filters.active) "Brak wyników" else "Szuflada jest pusta",
                        detail = if (state.filters.active)
                            "Zmień frazę albo wyczyść filtr daty."
                        else "Naciśnij Nagraj, aby zapisać pierwsze spotkanie."
                    )
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp)
            ) {
                items(state.rows, key = { it.meeting.id }) { row ->
                    MeetingRowItem(
                        row = row,
                        onOpen = { onOpenMeeting(row.meeting.id, contentQuery) },
                        onLongClick = { vm.openActions(row.meeting.id, row.meeting.topic) }
                    )
                    val rowHits = state.hits.filter { it.meetingId == row.meeting.id }.take(2)
                    rowHits.forEach { hit ->
                        QuoteCard(
                            time = hit.timeMs?.let { formatDuration(it) },
                            text = hit.text,
                            onClick = { onOpenHit(hit.meetingId, hit.ordinal, contentQuery) },
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    DividerSoft()
                }
            }
        }
    }

    state.pendingImport?.let { pending ->
        val nowMs = System.currentTimeMillis()
        // Najbliższe w czasie spotkanie na górze: przy PDF-ie z dzisiejszej notatki
        // to prawie zawsze właściwy wybór, a lista 5 pozycji nie wymaga zgadywania.
        val candidates = state.rows
            .sortedBy { kotlin.math.abs(it.meeting.startUtcMs - nowMs) }
            .take(5)
        AlertDialog(
            onDismissRequest = { vm.dismissPendingPdf(pending) },
            title = { Text("Przypisz notatkę PDF") },
            text = {
                Column {
                    MetaText("Udostępniono plik ${pending.displayName}.")
                    Spacer(Modifier.height(8.dp))
                    if (candidates.isEmpty()) {
                        MetaText("Brak spotkań w szufladzie. Nagraj spotkanie, potem udostępnij PDF ponownie.")
                    } else {
                        Text(
                            "Do którego spotkania należy ta notatka?",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(8.dp))
                        candidates.forEach { row ->
                            // Wiersz musi wyglądać jak przycisk: ramka, tło i strzałka.
                            // Sam tekst na e-inku nie dawał żadnej wskazówki, że da się go dotknąć.
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = SzufladaColors.Highlight,
                                border = BorderStroke(1.dp, SzufladaColors.BorderStrong),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { vm.assignPendingPdf(pending, row.meeting.id) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(row.title, style = MaterialTheme.typography.titleMedium)
                                        MetaText(
                                            formatDate(row.meeting.localStartDate) + " · " +
                                                formatHour(row.meeting.startUtcMs, row.meeting.zoneId) + "–" +
                                                formatHour(row.meeting.endUtcMs, row.meeting.zoneId) + " · " +
                                                formatDuration(row.meeting.durationMs)
                                        )
                                    }
                                    Text("Przypisz ›", style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.dismissPendingPdf(pending) }) { Text("Nie przypisuj") }
            }
        )
    }

    val actionTarget by vm.actions.collectAsStateWithLifecycle()
    actionTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { vm.closeActions() },
            title = { Text(if (target.current.isBlank()) "Bez tematu" else target.current) },
            text = { MetaText("Co zrobić z tym spotkaniem?") },
            confirmButton = {
                TextButton(onClick = {
                    vm.closeActions()
                    vm.openRename(target.meetingId, target.current)
                }) { Text("Zmień nazwę") }
            },
            dismissButton = {
                TextButton(onClick = { vm.askDelete(target) }) { Text("Usuń") }
            }
        )
    }

    val deleteTarget by vm.deleteConfirm.collectAsStateWithLifecycle()
    deleteTarget?.let { target ->
        var alsoDrive by remember(target.meetingId) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { vm.cancelDelete() },
            title = { Text("Usunąć spotkanie?") },
            text = {
                Column {
                    MetaText(
                        "Nagranie, transkrypt i notatka znikną z tego urządzenia. " +
                            "Na Dysku pozostaną, chyba że zaznaczysz inaczej."
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = alsoDrive, onCheckedChange = { alsoDrive = it })
                        Text("Usuń także pliki z Dysku (do kosza)")
                    }
                    Spacer(Modifier.height(8.dp))
                    MetaText("Usuniętego spotkania nie przywróci odświeżenie biblioteki.")
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.delete(target.meetingId, alsoDrive) }) { Text("Usuń") }
            },
            dismissButton = {
                TextButton(onClick = { vm.cancelDelete() }) { Text("Anuluj") }
            }
        )
    }

    val renameTarget by vm.rename.collectAsStateWithLifecycle()
    renameTarget?.let { target ->
        var newTopic by remember(target.meetingId) { mutableStateOf(target.current) }
        AlertDialog(
            onDismissRequest = { vm.closeRename() },
            title = { Text("Zmień nazwę") },
            text = {
                Column {
                    OutlinedTextField(
                        value = newTopic,
                        onValueChange = { newTopic = it },
                        singleLine = true,
                        label = { Text("Temat") }
                    )
                    Spacer(Modifier.height(8.dp))
                    MetaText(
                        "Nazwa pliku to data, godzina i temat. Zmiana obejmie pliki na Dysku; " +
                            "drugie urządzenie zaktualizuje się przy odświeżeniu."
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.applyRename(target.meetingId, newTopic) }) { Text("Zmień") }
            },
            dismissButton = {
                TextButton(onClick = { vm.closeRename() }) { Text("Anuluj") }
            }
        )
    }

    if (showDate) {
        DateRangeDialog(
            from = state.filters.from,
            to = state.filters.to,
            onDismiss = { showDate = false },
            onApply = { from, to ->
                vm.setDateRange(from, to)
                showDate = false
            }
        )
    }
}

@Composable
private fun RecordingBanner(state: RecordingUiState, onOpen: () -> Unit, onStop: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(SzufladaColors.Highlight)
            .clickable { onOpen() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(3.dp).height(36.dp).background(SzufladaColors.Record))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Nagrywanie trwa", style = MaterialTheme.typography.titleMedium)
            MetaText("Od ${state.startedAtLocal} · ${formatDuration(state.elapsedMs)}")
        }
        PrimaryAction("Otwórz", onOpen)
    }
}

@Composable
private fun FilterBar(
    filters: Filters,
    onQuery: (String) -> Unit,
    onMode: (SearchMode) -> Unit,
    onOpenDate: () -> Unit,
    onClear: () -> Unit
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = filters.mode == SearchMode.CONTENT,
                onClick = { onMode(SearchMode.CONTENT) },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
            ) { Text("Treść") }
            SegmentedButton(
                selected = filters.mode == SearchMode.TOPIC,
                onClick = { onMode(SearchMode.TOPIC) },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
            ) { Text("Temat") }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = filters.query,
            onValueChange = onQuery,
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(if (filters.mode == SearchMode.CONTENT) "Szukaj w treści transkryptów" else "Szukaj po temacie") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            shape = RoundedCornerShape(8.dp)
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onOpenDate) {
                Icon(Icons.Filled.DateRange, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (filters.hasDate) "${filters.from ?: "…"} – ${filters.to ?: "…"}" else "Data"
                )
            }
            if (filters.active) {
                TextButton(onClick = onClear) { Text("Wyczyść filtr") }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MeetingRowItem(row: MeetingRow, onOpen: () -> Unit, onLongClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onOpen, onLongClick = onLongClick)
            .padding(vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                row.title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text("›", style = MaterialTheme.typography.titleLarge, color = SzufladaColors.InkMuted)
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${formatDate(row.meeting.localStartDate)} · ${formatClock(row.meeting.startUtcMs, row.meeting.zoneId)}–${formatClock(row.meeting.endUtcMs, row.meeting.zoneId)} · ${formatDuration(row.meeting.durationMs)}",
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                color = SzufladaColors.InkMuted
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (row.interrupted) StatusChip("Nagranie przerwane", ChipTone.WARN)
            when (row.audioState) {
                pl.teczar.szuflada.data.AudioState.LOCAL_ONLY ->
                    StatusChip("Na tym urządzeniu · oczekuje na wysłanie", ChipTone.WARN)
                pl.teczar.szuflada.data.AudioState.UPLOADING ->
                    StatusChip("Wysyłanie / sprawdzanie pliku", ChipTone.NEUTRAL)
                pl.teczar.szuflada.data.AudioState.ON_DRIVE ->
                    StatusChip("Na Dysku", ChipTone.OK)
                pl.teczar.szuflada.data.AudioState.PINNED ->
                    StatusChip("Pobrano offline", ChipTone.OK)
                pl.teczar.szuflada.data.AudioState.MISSING_ON_DRIVE ->
                    StatusChip("Nagranie usunięte z Dysku", ChipTone.WARN)
                pl.teczar.szuflada.data.AudioState.UNKNOWN -> Unit
            }
            if (row.hasTxt) StatusChip("Transkrypt") else StatusChip("Brak TXT")
            if (row.hasPdf) StatusChip("PDF")
            if (row.resumeMs > 2_000) StatusChip("Wznów od ${formatDuration(row.resumeMs)}")
        }
    }
}

@Composable
private fun DateRangeDialog(
    from: String?,
    to: String?,
    onDismiss: () -> Unit,
    onApply: (String?, String?) -> Unit
) {
    var fromText by remember { mutableStateOf(from ?: "") }
    var toText by remember { mutableStateOf(to ?: "") }
    val iso = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    val fromValid = fromText.isBlank() || iso.matches(fromText)
    val toValid = toText.isBlank() || iso.matches(toText)
    val ordered = fromText.isBlank() || toText.isBlank() || fromText <= toText

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Zakres dat") },
        text = {
            Column {
                MetaText("Pojedynczy dzień albo zakres włącznie. Format RRRR-MM-DD.")
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = fromText,
                    onValueChange = { fromText = it },
                    label = { Text("Od") },
                    singleLine = true,
                    isError = !fromValid
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = toText,
                    onValueChange = { toText = it },
                    label = { Text("Do") },
                    singleLine = true,
                    isError = !toValid
                )
                if (!ordered) {
                    Spacer(Modifier.height(8.dp))
                    Text("Data „od” jest późniejsza niż „do”.", color = SzufladaColors.Danger)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = fromValid && toValid && ordered,
                onClick = {
                    onApply(fromText.ifBlank { null }, toText.ifBlank { null })
                }
            ) { Text("Zastosuj") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { fromText = ""; toText = ""; onApply(null, null) }) { Text("Wyczyść") }
                TextButton(onClick = onDismiss) { Text("Anuluj") }
            }
        }
    )
}

internal fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

internal fun formatClock(utcMs: Long, zoneId: String): String {
    val zone = runCatching { java.time.ZoneId.of(zoneId) }.getOrDefault(java.time.ZoneId.systemDefault())
    return java.time.Instant.ofEpochMilli(utcMs).atZone(zone)
        .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
}

/** Godzina spotkania w jego strefie — do rozpoznania właściwego wiersza na liście PDF. */
internal fun formatHour(utcMs: Long, zoneId: String): String = runCatching {
    java.time.Instant.ofEpochMilli(utcMs)
        .atZone(java.time.ZoneId.of(zoneId))
        .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
}.getOrDefault("")

internal fun formatDate(iso: String): String {
    return runCatching {
        val d = java.time.LocalDate.parse(iso)
        d.format(java.time.format.DateTimeFormatter.ofPattern("d MMMM yyyy", java.util.Locale.forLanguageTag("pl")))
    }.getOrDefault(iso)
}
