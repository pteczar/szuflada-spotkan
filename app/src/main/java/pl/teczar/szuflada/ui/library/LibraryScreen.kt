package pl.teczar.szuflada.ui.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.DriveFileMove
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.TextButton
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.teczar.szuflada.data.MeetingRow
import pl.teczar.szuflada.rec.RecordingUiState
import pl.teczar.szuflada.ui.components.mergeForA11y
import pl.teczar.szuflada.ui.components.DividerSoft
import pl.teczar.szuflada.ui.components.DualRecordAction
import pl.teczar.szuflada.ui.components.EmptyBlock
import pl.teczar.szuflada.ui.components.MetaText
import pl.teczar.szuflada.ui.components.focusRing
import pl.teczar.szuflada.ui.components.PrimaryAction
import pl.teczar.szuflada.ui.components.QuoteCard
import pl.teczar.szuflada.ui.components.RecordAction
import pl.teczar.szuflada.ui.components.SecondaryAction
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
    onOpenTrash: () -> Unit = {},
    onAssignTxt: () -> Unit = {},
    onArmCall: (() -> Unit)? = null,
    onOpenHelp: () -> Unit = {},
    callArmed: Boolean = false,
    callArmedSince: String? = null,
    callArmedLive: Boolean = false,
    callDeadLive: Boolean = false,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onOpenRecording: () -> Unit,
    flashMessage: String? = null,
    onFlashShown: () -> Unit = {}
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    var showDate by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }
    // Filtr treści jedzie do karty razem ze spotkaniem: bez tego otwarcie z listy
    // pokazywało transkrypt od góry, bez śladu szukanej frazy (A13).
    val contentQuery = if (state.filters.mode == SearchMode.CONTENT) {
        state.filters.query.takeIf { it.isNotBlank() }
    } else null

    // Lista trzymała dawny pierwszy wiersz, gdy nowa rozmowa wpadała na górę (import po
    // rozmowie w tle) — wracając do Szuflady nie było jej widać (#22). Zmiana pierwszego wpisu
    // przewija listę na górę, żeby najnowsza rozmowa była na wierzchu.
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val newestRowId = state.rows.firstOrNull()?.meeting?.id
    androidx.compose.runtime.LaunchedEffect(newestRowId) {
        if (newestRowId != null) listState.scrollToItem(0)
    }

    // F13: odświeżenie przy wejściu do szuflady.
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.syncNow() }

    // Komunikat spoza biblioteki (np. po przypisaniu PDF-a) idzie tym samym banerem co usuwanie.
    androidx.compose.runtime.LaunchedEffect(flashMessage) {
        if (!flashMessage.isNullOrBlank()) {
            vm.showMessage(flashMessage)
            onFlashShown()
        }
    }

    // D-pad/klawiatura: strzałka w dół z pola szukania wchodzi w listę zamiast stać w polu.
    val firstRowFocus = remember { FocusRequester() }

    Scaffold(
        containerColor = SzufladaColors.Surface,
        // Przycisk nagrywania siedzi w pasku dolnym, nie jako „pływający” FAB: na e-inku
        // FAB zasłaniał ostatni wiersz listy (czas trwania i strzałkę), a przy 1.3x tym bardziej.
        bottomBar = {
            if (!recording.active) {
                Column(Modifier.background(SzufladaColors.Surface)) {
                    DividerSoft()
                    // Na tablecie pełna szerokość robiła z tego pas 1000 dp — pigułka ma sens
                    // do ~420 dp i jest wyśrodkowana, a na telefonie wypełnia dostępne miejsce.
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        // Na telefonie dwie akcje, na czytniku jedna: czytnik nie dzwoni,
                        // więc połowa „Rozmowa” byłaby martwym guzikiem.
                        val telephony = androidx.compose.ui.platform.LocalContext.current.packageManager
                            .hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEPHONY)
                        if (telephony && onArmCall != null) {
                            DualRecordAction(
                                onMeeting = onStartRecording,
                                onCall = onArmCall,
                                callEnabled = !callArmed,
                                callHint = if (callArmed) "nagrywa się sama" else null,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 420.dp)
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                        } else {
                            RecordAction(
                                label = "Nagraj spotkanie",
                                onClick = onStartRecording,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 420.dp)
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            )
                        }
                    }
                }
            }
        },
        topBar = {
            TopAppBar(
                title = { Text("Szuflada", style = MaterialTheme.typography.headlineMedium) },
                actions = {
                    IconButton(onClick = { vm.refreshLibrary() }, enabled = !syncing) {
                        if (syncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = SzufladaColors.Ink
                            )
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = "Odśwież bibliotekę")
                        }
                    }
                    // Uzbrajanie rozmów tylko tam, gdzie da się dzwonić: na czytniku nie ma
                    // modem, więc przycisk byłby martwy.
                    if (onArmCall != null &&
                        androidx.compose.ui.platform.LocalContext.current.packageManager
                            .hasSystemFeature(android.content.pm.PackageManager.FEATURE_TELEPHONY)
                    ) {
                        // Ikona musi mówić prawdę: nasłuch na cały dzień nie może wyglądać
                        // jak zwykły przycisk „nagraj”, bo wtedy nie wiadomo, czy uzbrojenie trwa.
                        IconButton(onClick = onArmCall) {
                            Icon(
                                painter = androidx.compose.ui.res.painterResource(
                                    pl.teczar.szuflada.R.drawable.ic_call
                                ),
                                contentDescription = if (callArmed) "Zatrzymaj nagrywanie rozmów"
                                else "Nagraj rozmowę",
                                tint = if (callArmed) androidx.compose.material3.MaterialTheme.colorScheme.error
                                else androidx.compose.material3.LocalContentColor.current
                            )
                        }
                    }
                    // Wariant B: cztery rzadkie akcje wracają do paska jako ikony, a pomoc —
                    // jedyna, która się nie mieści przy czcionce 1,3x — zostaje w menu z ikoną.
                    IconButton(onClick = onAssignTxt) {
                        Icon(
                            painter = androidx.compose.ui.res.painterResource(pl.teczar.szuflada.R.drawable.ic_txt),
                            contentDescription = "Przypisz transkrypt TXT"
                        )
                    }
                    IconButton(onClick = onOpenTrash) {
                        Icon(
                            painter = androidx.compose.ui.res.painterResource(pl.teczar.szuflada.R.drawable.ic_delete),
                            contentDescription = "Usunięte z urządzenia"
                        )
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(
                            painter = androidx.compose.ui.res.painterResource(pl.teczar.szuflada.R.drawable.ic_settings),
                            contentDescription = "Ustawienia i Dysk Google"
                        )
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Więcej")
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { MenuRow(pl.teczar.szuflada.R.drawable.ic_help, "Pomoc i instrukcja") },
                                onClick = { showMenu = false; onOpenHelp() }
                            )
                        }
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
            // Stan nasłuchu musi być widoczny w aplikacji, nie tylko na pasku systemowym:
            // po dotknięciu słuchawki nie było tu żadnego potwierdzenia, że uzbrojenie działa.
            if (callArmed && onArmCall != null) {
                ArmedCallBanner(since = callArmedSince, onStop = onArmCall, live = callArmedLive)
            }
            // Tryb długożyjący (#22): demon padł w trakcie nasłuchu — trzeba to powiedzieć wprost
            // i dać przycisk, bo brak paska wyglądałby tak samo jak „wyłączone”.
            if (callDeadLive && onArmCall != null) {
                DeadCallBanner(onRearm = onArmCall)
            }
            FilterBar(
                filters = state.filters,
                onQuery = vm::setQuery,
                onMode = vm::setMode,
                onOpenDate = { showDate = true },
                onClear = vm::clearFilters,
                downFocus = firstRowFocus
            )
            val info by vm.message.collectAsStateWithLifecycle()
            info?.let { text ->
                val notice = pl.teczar.szuflada.ui.components.noticeFor(text)
                Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    pl.teczar.szuflada.ui.components.NoticeBanner(
                        tone = notice.tone,
                        title = notice.title,
                        text = text,
                        onClose = { vm.clearMessage() }
                    )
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
            // Pociągnięcie w dół odświeża bibliotekę — ten sam bieg co przycisk w pasku.
            androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                isRefreshing = syncing,
                onRefresh = { vm.refreshLibrary() },
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                // Dolny zapas na przycisk nagrywania: podzielony przycisk jest wyższy od
                // poprzedniego, a ostatni wiersz listy wjeżdżał pod niego.
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp)
            ) {
                itemsIndexed(state.rows, key = { _, row -> row.meeting.id }) { index, row ->
                    MeetingRowItem(
                        row = row,
                        onOpen = { onOpenMeeting(row.meeting.id, contentQuery) },
                        onLongClick = { vm.openActions(row.meeting.id, row.meeting.topic) },
                        modifier = if (index == 0) Modifier.focusRequester(firstRowFocus) else Modifier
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
    }

    val actionTarget by vm.actions.collectAsStateWithLifecycle()
    actionTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { vm.closeActions() },
            title = { Text(if (target.current.isBlank()) "Bez tematu" else target.current) },
            // „nagranie”, nie „spotkanie”: na liście leżą oba rodzaje, a rozmowa nie jest spotkaniem.
            text = { MetaText("Co zrobić z tym nagraniem?") },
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
            title = { Text("Usunąć nagranie?") },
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
                    MetaText("Usuniętego nagrania nie przywróci odświeżenie biblioteki.")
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
            .focusRing()
            .mergeForA11y().clickable { onOpen() }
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
    onClear: () -> Unit,
    downFocus: FocusRequester? = null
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
            modifier = Modifier
                .fillMaxWidth()
                .focusProperties { if (downFocus != null) down = downFocus }
                // Samo `focusProperties` nie wystarcza: pole tekstowe zjada strzałkę w dół
                // (przesuwa kursor), więc przechwytujemy klawisz zanim do niego dotrze.
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown && downFocus != null) {
                        downFocus.requestFocus()
                        true
                    } else {
                        false
                    }
                },
            singleLine = true,
            label = { Text(if (filters.mode == SearchMode.CONTENT) "Szukaj w treści transkryptów" else "Szukaj po temacie") },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            shape = RoundedCornerShape(8.dp)
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Filtr daty wyglądał jak etykieta, nie przycisk — dostał obwódkę i cel 48 dp,
            // spójne z pozostałymi akcjami drugorzędnymi.
            OutlinedButton(
                onClick = onOpenDate,
                modifier = Modifier.heightIn(min = 48.dp),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, SzufladaColors.BorderStrong),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = SzufladaColors.Ink),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
            ) {
                // Przywrócony kalendarz: po zamianie na sam tekst filtr czytał się jak etykieta
                // (audyt runda 3), a ikona od razu mówi „zakres dat”.
                Icon(Icons.Filled.DateRange, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (filters.hasDate) "${filters.from ?: "…"} – ${filters.to ?: "…"}" else "Data")
            }
            if (filters.active) {
                TextButton(onClick = onClear) { Text("Wyczyść filtr") }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MeetingRowItem(
    row: MeetingRow,
    onOpen: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier
            .fillMaxWidth()
            .focusRing()
            .combinedClickable(onClick = onOpen, onLongClick = onLongClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.Top
    ) {
        // Ikona mówi, co to za nagranie, zanim oko przeczyta chipy: fala = spotkanie,
        // słuchawka = rozmowa. Na e-inku kształt jest jedynym sygnałem, który nie blaknie.
        val rowIsCall = row.meeting.kind == pl.teczar.szuflada.data.MeetingKind.CALL.name
        Icon(
            painter = androidx.compose.ui.res.painterResource(
                if (rowIsCall) pl.teczar.szuflada.R.drawable.ic_call
                else pl.teczar.szuflada.R.drawable.ic_wave
            ),
            contentDescription = null,
            // 1 dp od góry: ikona siedzi w osi pierwszej linii tytułu, nie pod nią.
            modifier = Modifier.padding(top = 1.dp).size(22.dp),
            tint = SzufladaColors.Ink
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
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
            Text(
                "${formatDate(row.meeting.localStartDate)} · ${formatClock(row.meeting.startUtcMs, row.meeting.zoneId)}–${formatClock(row.meeting.endUtcMs, row.meeting.zoneId)} · ${formatDuration(row.meeting.durationMs)}",
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                color = SzufladaColors.InkMuted
            )
            Spacer(Modifier.height(8.dp))
            // FlowRow, nie Row: przy czcionce 1.3x trzy chipy nie mieściły się w jednej linii
            // i wychodziły za prawą krawędź.
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val isCall = rowIsCall
                // Nagranie z mikrofonu zamiast strumienia rozmowy ma tylko jedną stronę.
                // Interfejs musi to powiedzieć, bo plik wygląda zupełnie normalnie.
                val source = row.meeting.captureSource
                // Komunikator nagrywa sam mikrofon, ale to inna sytuacja niż rozmowa telefoniczna
                // z jedną stroną — użytkownik ma wiedzieć, skąd jest nagranie.
                // Od 13.12 rozmów z komunikatorów nie nagrywamy w ogóle: Android 12 nie udostępnia
                // dźwięku VoIP (docs/research/voip-call-capture.md). Stare wpisy pokazują się jak
                // każde nagranie z mikrofonu — bez obietnicy, że jest tam rozmowa.
                if (isCall && source != null &&
                    source != android.media.MediaRecorder.AudioSource.VOICE_CALL
                ) {
                    StatusChip("Jedna strona — z mikrofonu", ChipTone.WARN)
                }
                // Rozmowy internetowej nie ma w rejestrze telefonu, więc wpis nie dostaje nazwy
                // automatycznie — mówimy wprost, że trzeba ją nadać samemu.
                if (isCall && row.meeting.topic.isNullOrBlank()) {
                    StatusChip("Nadaj nazwę", ChipTone.WARN)
                }
                if (row.interrupted) {
                    // Cisza w pliku rozmowy znaczy „nic nie przechwycono” — nie ma czego odsłuchiwać.
                    StatusChip(if (isCall) "Nie nagrano" else "Nagranie przerwane", ChipTone.WARN)
                }
                when (row.audioState) {
                    pl.teczar.szuflada.data.AudioState.LOCAL_ONLY ->
                        StatusChip("Na tym urządzeniu · oczekuje na wysłanie", ChipTone.WARN)
                    pl.teczar.szuflada.data.AudioState.UPLOADING ->
                        StatusChip("Wysyłanie / sprawdzanie pliku", ChipTone.NEUTRAL)
                    pl.teczar.szuflada.data.AudioState.ON_DRIVE ->
                        StatusChip(
                            "Na Dysku",
                            ChipTone.OK,
                            icon = androidx.compose.ui.res.painterResource(pl.teczar.szuflada.R.drawable.ic_cloud)
                        )
                    pl.teczar.szuflada.data.AudioState.PINNED ->
                        StatusChip(
                            "Pobrano offline",
                            ChipTone.OK,
                            icon = androidx.compose.ui.res.painterResource(pl.teczar.szuflada.R.drawable.ic_download)
                        )
                    pl.teczar.szuflada.data.AudioState.MISSING_ON_DRIVE ->
                        StatusChip("Nagranie usunięte z Dysku", ChipTone.WARN)
                    pl.teczar.szuflada.data.AudioState.UNKNOWN -> Unit
                }
                if (row.hasTxt) StatusChip("Transkrypt") else StatusChip("Brak TXT")
                if (row.hasPdf) StatusChip("PDF")
                if (row.resumeMs > 2_000) {
                    StatusChip(
                        "Wznów od ${formatDuration(row.resumeMs)}",
                        icon = androidx.compose.ui.graphics.vector.rememberVectorPainter(
                            androidx.compose.material.icons.Icons.Filled.PlayArrow
                        )
                    )
                }
            }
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

internal fun formatDuration(ms: Long): String = pl.teczar.szuflada.text.DisplayFormats.duration(ms)

internal fun formatClock(utcMs: Long, zoneId: String): String =
    pl.teczar.szuflada.text.DisplayFormats.clock(utcMs, zoneId)

/** Godzina spotkania w jego strefie — do rozpoznania właściwego wiersza na liście PDF. */
internal fun formatHour(utcMs: Long, zoneId: String): String =
    pl.teczar.szuflada.text.DisplayFormats.clock(utcMs, zoneId)

internal fun formatDate(iso: String): String = pl.teczar.szuflada.text.DisplayFormats.date(iso)

/**
 * Pasek stanu nasłuchu rozmów. Powstał z konkretnego zarzutu: po dotknięciu słuchawki w pasku
 * nie było w aplikacji żadnego śladu, że uzbrojenie zadziałało — jedynym potwierdzeniem było
 * powiadomienie systemowe, które łatwo przeoczyć.
 */
@Composable
private fun ArmedCallBanner(since: String?, onStop: () -> Unit, live: Boolean = false) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(SzufladaColors.Ink.copy(alpha = 0.06f))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = androidx.compose.ui.res.painterResource(pl.teczar.szuflada.R.drawable.ic_call),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = SzufladaColors.Ink
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                when {
                    live -> "Nagrywam każdą rozmowę do wyłączenia"
                    since != null -> "Nasłuch rozmów od $since"
                    else -> "Nasłuch rozmów włączony"
                },
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                if (live) "Nasłuchuje od ${since ?: "teraz"}. Każda rozmowa nagra się sama, dopóki nie zatrzymasz."
                else "Rozmowa nagra się sama, a wpis pojawi się na liście.",
                style = MaterialTheme.typography.bodySmall,
                color = SzufladaColors.InkMuted
            )
        }
        TextButton(onClick = onStop, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Zatrzymaj")
        }
    }
}

/** Tryb długożyjący przestał działać (demon zniknął) — użytkownik musi to zobaczyć wprost. */
@Composable
private fun DeadCallBanner(onRearm: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.10f))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painter = androidx.compose.ui.res.painterResource(pl.teczar.szuflada.R.drawable.ic_call),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.error
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text("Nagrywanie rozmów padło", style = MaterialTheme.typography.titleSmall)
            Text(
                "Demon zniknął, więc telefon nie nagrywa. Uzbrój ponownie — bez otwartej " +
                    "bramy potrzebne jest Wi-Fi.",
                style = MaterialTheme.typography.bodySmall,
                color = SzufladaColors.InkMuted
            )
        }
        TextButton(onClick = onRearm, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Uzbrój")
        }
    }
}

/** Pozycja menu: ikona i podpis w jednej linii — menu bez ikon wyglądało jak lista tekstu. */
@Composable
private fun MenuRow(iconRes: Int, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painter = androidx.compose.ui.res.painterResource(iconRes),
            contentDescription = null,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(label)
    }
}
