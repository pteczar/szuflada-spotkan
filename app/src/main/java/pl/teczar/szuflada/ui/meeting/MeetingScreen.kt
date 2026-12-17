package pl.teczar.szuflada.ui.meeting

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.OutlinedButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import pl.teczar.szuflada.data.FileRole
import pl.teczar.szuflada.data.MeetingFileEntity
import pl.teczar.szuflada.playback.PlaybackController
import pl.teczar.szuflada.text.SourceSegment
import pl.teczar.szuflada.text.TranscriptHits
import pl.teczar.szuflada.ui.components.mergeForA11y
import pl.teczar.szuflada.ui.components.DividerSoft
import pl.teczar.szuflada.ui.components.EmptyBlock
import pl.teczar.szuflada.ui.components.MetaText
import pl.teczar.szuflada.ui.components.focusRing
import pl.teczar.szuflada.ui.components.PrimaryAction
import pl.teczar.szuflada.ui.components.QuoteCard
import pl.teczar.szuflada.ui.components.SecondaryAction
import pl.teczar.szuflada.ui.components.StatusChip
import pl.teczar.szuflada.ui.components.ChipTone
import pl.teczar.szuflada.ui.components.SzufladaTabs
import pl.teczar.szuflada.ui.components.TimeText
import pl.teczar.szuflada.ui.library.formatDuration
import pl.teczar.szuflada.ui.theme.SzufladaColors
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MeetingScreen(
    vm: MeetingViewModel,
    onBack: () -> Unit,
    promptTopic: Boolean = false,
    focusOrdinal: Int? = null,
    /** Fraza z wyszukiwania w treści; `null` = karta bez podświetlenia (A13). */
    highlightQuery: String? = null
) {
    val state by vm.state.collectAsStateWithLifecycle()
    // Tylko widoczna karta może władać wspólnym odtwarzaczem (patrz MeetingViewModel.visible).
    androidx.compose.runtime.DisposableEffect(Unit) {
        vm.onScreenVisible()
        onDispose { vm.onScreenHidden() }
    }
    val context = LocalContext.current
    var tab by remember { mutableStateOf(0) }
    // Fraza żyje na karcie, żeby „Wyczyść filtr" zdejmowało podświetlenie
    // bez wychodzenia do biblioteki.
    var activeQuery by remember(state.meeting?.id, highlightQuery) {
        mutableStateOf(highlightQuery?.takeIf { it.isNotBlank() })
    }

    val meeting = state.meeting
    val audio = state.detail?.file(FileRole.AUDIO)

    LaunchedEffect(highlightQuery, meeting?.id) {
        // Trafienie w treści zawsze otwiera transkrypt — inaczej użytkownik
        // widzi podsumowanie i nie wie, po co go tu przeniesiono.
        if (!highlightQuery.isNullOrBlank() || focusOrdinal != null) tab = 1
    }

    LaunchedEffect(promptTopic, meeting?.id) {
        if (promptTopic && meeting != null && meeting.topic.isNullOrBlank()) vm.openTopicDialog()
    }

    // Cykliczny zapis pozycji i odświeżanie licznika.
    LaunchedEffect(meeting?.id) {
        while (true) {
            delay(1000)
            vm.tick()
            if (PlaybackController.isPlaying()) {
                vm.persistPosition()
            }
        }
    }

    DisposableEffect(meeting?.id) {
        onDispose { vm.savePositionNow() }
    }

    Scaffold(
        containerColor = SzufladaColors.Surface,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = { vm.savePositionNow(); onBack() }) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Wróć do listy")
                    }
                },
                // Nagłówek mówi prawdę o tym, co otwarto: w jednej liście leżą spotkania i rozmowy.
                title = {
                    Text(
                        if (meeting?.kind == pl.teczar.szuflada.data.MeetingKind.CALL.name) "Rozmowa"
                        else "Spotkanie",
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SzufladaColors.Surface)
            )
        }
    ) { padding ->
        if (meeting == null) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                Text("Nie znaleziono spotkania.")
            }
            return@Scaffold
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            // Nagłówek z odtwarzaczem nie może wypchnąć zakładek poza ekran (wąskie okno obok
            // Notes, powiększona czcionka). Dostaje najwyżej 60% wysokości i przewija się sam,
            // a zakładki i treść zawsze zostają widoczne.
            val headerMaxHeight = maxHeight * 0.6f
            Column(Modifier.fillMaxSize()) {
            // Komunikat jako trwały baner, nie snackbar: snackbar bywa pomijany przez uiautomator
            // i w testach odbiorczych wygląda jak cisza.
            // Nazwa nadpisana przez drugie urządzenie: mówimy o tym wprost i dajemy cofnięcie.
            state.topicNotice?.let { notice ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(SzufladaColors.Highlight)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val conflict = notice.kind == pl.teczar.szuflada.data.TopicNotices.KIND_CONF
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (conflict) "Ta nazwa jest inna na drugim urządzeniu"
                            else "Temat zmieniono na innym urządzeniu",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            (if (conflict) "Tam: " else "Było: ") +
                                (if (conflict) notice.current else notice.previous),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (conflict) {
                        TextButton(onClick = { vm.useTheirTopic() }) { Text("Użyj tamtej") }
                        TextButton(onClick = { vm.keepMyTopic() }) { Text("Zostaw moją") }
                    } else {
                        TextButton(onClick = { vm.revertTopicNotice() }) { Text("Cofnij") }
                        TextButton(onClick = { vm.dismissTopicNotice() }) { Text("OK") }
                    }
                }
            }
            // Duplikat nagrania: pytamy, nigdy nie usuwamy po cichu (decyzja właściciela).
            if (state.audioCopies.size > 1) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(SzufladaColors.Highlight)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        "To nagranie jest na Dysku dwa razy",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Zostaw jedną kopię — druga pójdzie do kosza dopiero po Twoim kliknięciu.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    state.audioCopies.forEach { copy ->
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    copy.name,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2
                                )
                                Text(
                                    "%.1f MB".format(copy.sizeBytes / 1_048_576.0) +
                                        if (copy.modifiedTime.isNotBlank()) " · " + copy.modifiedTime.take(10) else "",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            TextButton(onClick = { vm.discardAudioCopy(copy.fileId) }) {
                                Text("Do kosza")
                            }
                        }
                    }
                    TextButton(
                        onClick = { vm.keepAudioCopies() },
                        modifier = Modifier.align(Alignment.End)
                    ) { Text("Zostaw obie") }
                }
            }
            // Nowy plik w folderze dnia dla roli, która ma inny, wciąż istniejący plik
            // (np. stary przemianowany na „[STARA WERSJA] …”): pytamy, nigdy nie podmieniamy po cichu.
            if (state.fileCandidates.isNotEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(SzufladaColors.Highlight)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        "W folderze dnia jest nowy plik",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    state.fileCandidates.forEach { candidate ->
                        val roleName = if (candidate.role == FileRole.TXT.name) "transkrypt" else "notatka PDF"
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "Nowy $roleName w folderze dnia",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    candidate.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 3
                                )
                            }
                            TextButton(onClick = { vm.replaceFileFromCandidate(candidate) }) {
                                Text("Podmień")
                            }
                        }
                    }
                    Text(
                        "Stary plik zostaje na Dysku — podmieniamy tylko to, co pokazuje aplikacja.",
                        style = MaterialTheme.typography.labelSmall
                    )
                    TextButton(
                        onClick = { vm.dismissFileCandidates() },
                        modifier = Modifier.align(Alignment.End)
                    ) { Text("Zostaw") }
                }
            }
            state.message?.let { text ->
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
            Column(
                Modifier
                    .heightIn(max = headerMaxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
            ) {
                MetaText(vm.dayLabel() + " · " + vm.hoursLabel())
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        pl.teczar.szuflada.text.NameBuilder.uiTitle(
                            meeting.topic,
                            meeting.baseName,
                            meeting.kind == pl.teczar.szuflada.data.MeetingKind.CALL.name,
                            meeting.startUtcMs,
                            meeting.zoneId
                        ),
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.weight(1f)
                    )
                }
                // „Zmień temat” musi startować w tej samej linii co tytuł. Wersja z obwódką
                // miała wewnętrzny padding 16 dp, więc tekst był wcięty względem tytułu
                // i cały blok wyglądał krzywo. Link z podkreśleniem trzyma lewą krawędź,
                // a wysokość 48 dp zachowuje cel dotykowy.
                TextButton(
                    onClick = { vm.openTopicDialog() },
                    modifier = Modifier.height(48.dp),
                    contentPadding = PaddingValues(0.dp)
                ) {
                    Icon(
                        androidx.compose.ui.res.painterResource(
                            pl.teczar.szuflada.R.drawable.ic_pencil
                        ),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = SzufladaColors.Ink
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Zmień temat",
                        style = MaterialTheme.typography.labelLarge,
                        textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline
                    )
                }
                if (meeting.interrupted) {
                    StatusChip("Nagranie przerwane — zapisana część jest dostępna", ChipTone.WARN)
                    Spacer(Modifier.height(8.dp))
                }
                // Statusy z listy nie mogą znikać po otwarciu wpisu: to tutaj użytkownik
                // decyduje, czy nagranie jest kompletne.
                if (meeting.kind == pl.teczar.szuflada.data.MeetingKind.CALL.name) {
                    val source = meeting.captureSource
                    if (source != null && source != android.media.MediaRecorder.AudioSource.VOICE_CALL) {
                        StatusChip("Jedna strona — z mikrofonu", ChipTone.WARN)
                        Spacer(Modifier.height(8.dp))
                    }
                }
                Spacer(Modifier.height(12.dp))
                PlayerCard(
                    state,
                    vm::togglePlayback,
                    vm::seekTo,
                    vm::seekBy,  // (krok, długość z ekranu)
                    vm::pinAudio,
                    vm::unpinAudio,
                    vm::savePositionNow,
                    vm::retryUpload,
                    onDeleteEntry = { vm.deleteEntry { onBack() } },
                    onRestoreToDrive = vm::restoreAudioToDrive
                )
                Spacer(Modifier.height(12.dp))
            }
            SzufladaTabs(
                tabs = listOf("Podsumowanie", "Transkrypt", "Notatka PDF", "Pliki"),
                selectedIndex = tab,
                onSelect = { tab = it },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            when (tab) {
                0 -> SummaryTab(
                    state = state,
                    onPlayQuote = { ms -> vm.seekTo(ms); PlaybackController.play() },
                    onAddTxt = { vm.addTxt() },
                    onRebuild = { vm.buildSummaryNow() }
                )
                1 -> TranscriptTab(
                    state = state,
                    query = activeQuery,
                    preferredOrdinal = focusOrdinal,
                    onClearQuery = { activeQuery = null },
                    onPlaySegment = { ms -> vm.seekTo(ms); PlaybackController.play() },
                    onAddTxt = { vm.addTxt() }
                )
                2 -> PdfTab(
                    // Nieobecny wiersz nie może renderować starej notatki (ta sama zasada co hasTxt).
                    file = state.detail?.file(FileRole.PDF)?.takeUnless { it.absent },
                    onAddPdf = { vm.openPdfPicker() },
                    vm = vm
                )
                else -> FilesTab(state = state, vm = vm)
            }
            }
        }
    }

    if (state.topicDialog) {
        TopicDialog(
            initial = meeting?.topic.orEmpty(),
            fullNamePreview = buildNamePreview(meeting),
            onDismiss = vm::closeTopicDialog,
            onSave = vm::saveTopic
        )
    }

    state.picker?.let { role ->
        AlertDialog(
            onDismissRequest = { vm.closePicker() },
            title = { Text(if (role == "PDF") "Dodaj notatkę PDF" else "Dołącz transkrypt z Dysku") },
            text = {
                Column {
                    // Powód odmowy autołączenia (np. „są też podobne pliki”) musi być tutaj:
                    // banner pod dialogiem bywa zasłonięty i user widzi picker „znikąd”.
                    state.message?.let { hint ->
                        Text(
                            hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = SzufladaColors.Danger
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    MetaText("Ostatnie na Dysku · tylko .${role.lowercase()} · od ostatnio otwartych")
                    Spacer(Modifier.height(8.dp))
                    if (state.pickerFiles.isEmpty()) {
                        MetaText("Brak plików. Możesz poszukać w folderze dnia.")
                    } else {
                        state.pickerFiles.take(12).forEach { file ->
                            Column(
                                Modifier.fillMaxWidth().mergeForA11y().clickable { vm.linkChosenFile(file) }.padding(vertical = 12.dp)
                            ) {
                                Text(file.name, style = MaterialTheme.typography.bodyLarge)
                                MetaText((file.modifiedTime ?: file.viewedByMeTime ?: "").take(10))
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.closePicker()
                    if (role == "PDF") vm.linkPdf() else vm.linkTxt()
                }) { Text("Szukaj w folderze dnia") }
            },
            dismissButton = { TextButton(onClick = { vm.closePicker() }) { Text("Anuluj") } }
        )
    }

    state.conflict?.let { conflict ->
        AlertDialog(
            onDismissRequest = { },
            title = { Text("Dwie pozycje odsłuchu") },
            text = {
                Column {
                    MetaText("To urządzenie: ${formatDuration(conflict.positionMs)} (${conflict.deviceId.take(6)})")
                    MetaText("Drugie urządzenie: ${formatDuration(conflict.remotePositionMs ?: 0)}")
                    Spacer(Modifier.height(8.dp))
                    Text("Wybierz punkt wznowienia. Obie propozycje zostaną zachowane.")
                }
            },
            confirmButton = {
                TextButton(onClick = { vm.resolveConflict(useLocal = true) }) { Text("To urządzenie") }
            },
            dismissButton = {
                TextButton(onClick = { vm.resolveConflict(useLocal = false) }) { Text("Drugie urządzenie") }
            }
        )
    }

    state.pdfSuggestion?.let { s ->
        AlertDialog(
            onDismissRequest = { vm.dismissPdfSuggestion() },
            title = { Text("Temat z notatki PDF") },
            text = {
                Column {
                    MetaText("W folderze nagrania jest plik ${s.pdfName}.")
                    Spacer(Modifier.height(8.dp))
                    Text("Teraz: ${s.currentTopic ?: "Bez tematu"}")
                    Text("Propozycja: ${s.proposedTopic}", fontWeight = FontWeight.SemiBold)
                }
            },
            confirmButton = { TextButton(onClick = { vm.applyPdfTopic(true, s) }) { Text("Użyj nazwy PDF") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { vm.openTopicDialog(); vm.dismissPdfSuggestion() }) { Text("Edytuj temat") }
                    TextButton(onClick = { vm.applyPdfTopic(false, s) }) { Text("Pomiń") }
                }
            }
        )
    }
}

private fun buildNamePreview(m: pl.teczar.szuflada.data.MeetingEntity?): String {
    if (m == null) return ""
    return runCatching {
        pl.teczar.szuflada.text.NameBuilder.baseNameKeepingTime(
            m.baseName, m.startUtcMs, m.endUtcMs, m.zoneId, m.topic
        )
    }.getOrDefault("")
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun PlayerCard(
    state: MeetingUiState,
    onToggle: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekBy: (Long, Long) -> Unit,
    onPin: () -> Unit,
    onUnpin: () -> Unit,
    onSave: () -> Unit,
    onRetry: () -> Unit,
    onDeleteEntry: () -> Unit,
    onRestoreToDrive: () -> Unit
) {
    val duration = maxOf(state.durationMs, state.meeting?.durationMs ?: 0L)
    var sliderValue by remember(state.positionMs, duration) { mutableLongStateOf(state.positionMs) }
    val audio = state.detail?.file(FileRole.AUDIO)
    // Kopia lokalna może być jedyną — wtedy można grać mimo braku pliku na Dysku.
    val localFile = remember(audio?.localPath) {
        audio?.localPath?.let { java.io.File(it) }?.takeIf { it.exists() && it.length() > 0 }
    }
    val canPlay = localFile != null || (audio?.absent != true && audio?.driveFileId != null)
    // Jedna akcja naprawcza: brakuje lokalnej kopii → pobierz, brakuje pliku na Dysku → wyślij.
    val repair = pl.teczar.szuflada.data.SyncRules.repair(
        hasLocal = localFile != null,
        hasDrive = audio?.driveFileId != null && audio?.absent != true
    )
    val sourceLabel = when {
        localFile != null && audio?.absent == true -> "Odsłuch z urządzenia (brak na Dysku)"
        audio?.absent == true && localFile == null -> "Nagranie usunięte z Dysku"
        localFile != null -> "Odsłuch z urządzenia"
        audio?.driveFileId != null -> "Odsłuch z Dysku"
        else -> "Brak nagrania"
    }

    var askDelete by remember { mutableStateOf(false) }
    if (askDelete) {
        // Trwałe usunięcie wpisu: to samo zabezpieczenie co przy usuwaniu folderu —
        // wpisane słowo „delete”. Checkbox „pliki z Dysku” nie ma tu sensu, bo pliku już nie ma.
        var deleteWord by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { askDelete = false; deleteWord = "" },
            title = { Text("Usunąć wpis na stałe?") },
            text = {
                Column {
                    MetaText(
                        "Nagrania nie ma już na Dysku. Z tego urządzenia zniknie wpis, transkrypt " +
                            "i notatka. Tej operacji nie da się cofnąć z aplikacji."
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = deleteWord,
                        onValueChange = { deleteWord = it },
                        label = { Text("Wpisz delete, aby potwierdzić") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = deleteWord.trim().lowercase() == "delete",
                    onClick = {
                        askDelete = false
                        deleteWord = ""
                        onDeleteEntry()
                    }
                ) { Text("Usuń wpis", color = SzufladaColors.Danger) }
            },
            dismissButton = {
                TextButton(onClick = { askDelete = false; deleteWord = "" }) { Text("Anuluj") }
            }
        )
    }

    Column(
        Modifier
            .fillMaxWidth()
            // Ta sama czytelna kolumna co treść: na BOOX-ie karta na 1800 px rozstrzeliwała
            // przyciski na całą szerokość.
            .widthIn(max = 640.dp)
            .background(SzufladaColors.Highlight, RoundedCornerShape(12.dp))
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = { if (canPlay) onToggle() },
                modifier = Modifier
                    .size(48.dp)
                    .border(1.dp, SzufladaColors.BorderStrong, RoundedCornerShape(24.dp))
            ) {
                Icon(
                    if (state.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (state.playing) "Wstrzymaj odtwarzanie" else "Odtwórz nagranie"
                )
            }
            Spacer(Modifier.width(12.dp))
            TimeText(formatDuration(state.positionMs))
            Text(" / ", color = SzufladaColors.InkMuted)
            TimeText(formatDuration(duration))
            Spacer(Modifier.width(12.dp))
            if (state.buffering) {
                // Pierwszy fragment z Dysku leci z sieci — zamiast zamrożonego 00:00
                // pokazujemy, że aplikacja pracuje (wersja „cierpliwa”).
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = SzufladaColors.InkMuted
                )
                Spacer(Modifier.width(6.dp))
                MetaText("Ładuję z Dysku…", Modifier.weight(1f))
            } else {
                MetaText(sourceLabel, Modifier.weight(1f))
            }
        }
        // Domyślne kolory suwaka na e-inku dawały tor prawie identyczny z tłem karty —
        // widać było tylko kropkę i pionową kreskę. Tor musi mieć własny kontrast.
        Slider(
            value = if (duration > 0) (sliderValue.toFloat() / duration).coerceIn(0f, 1f) else 0f,
            onValueChange = { sliderValue = (it * duration).toLong() },
            onValueChangeFinished = { onSeek(sliderValue); onSave() },
            colors = SliderDefaults.colors(
                thumbColor = SzufladaColors.Ink,
                activeTrackColor = SzufladaColors.Ink,
                // Nieaktywny tor musi być ciemniejszy od aktywnego, inaczej przy 00:00
                // pasek wygląda jak pełny (audyt: „świecący" tor).
                inactiveTrackColor = SzufladaColors.BorderSoft
            )
        )
        Spacer(Modifier.height(4.dp))
        androidx.compose.foundation.layout.FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Skok liczy się w ViewModelu, żeby nie wyjść za długość nagrania i żeby
            // powiedzieć wprost, gdy nie ma już gdzie skoczyć (krótkie nagrania).
            SecondaryAction("−15 s", { onSeekBy(-15_000, duration) })
            SecondaryAction("+15 s", { onSeekBy(15_000, duration) })
            if (audio?.verifiedAt == null && audio?.localPath != null) {
                if (state.authExpired) {
                    // Ponawianie nic nie da, dopóki użytkownik nie połączy Dysku ponownie.
                    MetaText(
                        "Sesja Google wygasła. Połącz Dysk ponownie w Ustawieniach.",
                        Modifier.weight(1f)
                    )
                } else {
                    SecondaryAction("Ponów wysyłkę", onRetry)
                }
            }
            Spacer(Modifier.weight(1f))
            // „Wznów od …” to skrót do ZAPISANEJ pozycji (jak w playerze audiobooków), a nie
            // drugi przycisk play — to zakładka do ostatniego miejsca.
            val savedMs = state.detail?.playback?.positionMs ?: 0L
            // Play gra zawsze od początku, więc kapsułka ma sens tylko wtedy, gdy ostatnie
            // miejsce jest inne niż to, gdzie stoi odtwarzacz (po wejściu: 00:00 vs zapisane).
            // Nie ma czego wznawiać, gdy zapisane miejsce jest już przy końcu nagrania
            // (8-sekundowy plik pokazywał „Wznów od 00:07”, co wyglądało na błąd).
            val durationMs = state.detail?.meeting?.durationMs ?: 0L
            val awayFromSaved = savedMs > 1_000 &&
                !state.playing &&
                durationMs > 0 &&
                savedMs < durationMs - 2_000 &&
                kotlin.math.abs(state.positionMs - savedMs) > 2_000
            if (awayFromSaved) {
                Surface(
                    color = SzufladaColors.Surface,
                    shape = RoundedCornerShape(999.dp),
                    border = androidx.compose.foundation.BorderStroke(1.dp, SzufladaColors.BorderSoft),
                    modifier = Modifier.heightIn(min = 32.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clickable { onSeek(savedMs); onToggle() }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            painter = androidx.compose.ui.res.painterResource(
                                pl.teczar.szuflada.R.drawable.ic_restore
                            ),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = SzufladaColors.Ok
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "Wznów od ${formatDuration(savedMs)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = SzufladaColors.Ink
                        )
                    }
                }
                Spacer(Modifier.width(8.dp))
            }
            // „Zachowaj offline” nie ma sensu, gdy pliku nie ma już na Dysku — nie byłoby
            // czego pobierać. W tym stanie jedyną akcją jest baner z „Przywróć na Dysk”.
            if (audio?.absent != true) {
                if (audio?.origin == "PIN" || audio?.localPath != null && audio.driveFileId != null) {
                    TextButton(onClick = onUnpin, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text(
                            "Usuń pobraną kopię",
                            style = MaterialTheme.typography.labelMedium,
                            color = SzufladaColors.InkMuted
                        )
                    }
                } else if (repair == pl.teczar.szuflada.data.RepairAction.DOWNLOAD) {
                    SecondaryAction(
                        pl.teczar.szuflada.data.SyncRules.label(repair),
                        onPin,
                        // Ikona pobierania odróżnia akcję plikową od skoków −15/+15 s obok.
                        icon = androidx.compose.ui.res.painterResource(pl.teczar.szuflada.R.drawable.ic_download)
                    )
                }
            }
        }
        // Stan „nagranie tylko na urządzeniu” jako osobny baner w karcie (projekt z Gemini):
        // komunikat + pełnowymiarowa akcja naprawcza, a destrukcyjne „Usuń wpis” pod banerem,
        // wyśrodkowane i w kolorze ostrzeżenia. Bez linii podziału — baner sam oddziela sekcje.
        if (audio?.absent == true) {
            Spacer(Modifier.height(16.dp))
            if (localFile == null) {
                // Pliku nie ma ani na Dysku, ani na urządzeniu — nie ma czego wysyłać.
                // Wcześniej baner proponował „Przywróć na Dysk”, które zawsze kończyło się
                // komunikatem o braku lokalnej kopii.
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(SzufladaColors.Surface, RoundedCornerShape(12.dp))
                        .border(1.dp, SzufladaColors.Danger.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                        .padding(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.Top) {
                        Icon(
                            painter = androidx.compose.ui.res.painterResource(
                                pl.teczar.szuflada.R.drawable.ic_warning
                            ),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = SzufladaColors.Danger
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                "Nagrania nie ma już nigdzie",
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                                ),
                                color = SzufladaColors.Ink
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "Plik zniknął z Dysku, a na tym urządzeniu nie ma kopii. Został " +
                                    "wpis i transkrypt. Jeśli plik jest jeszcze w koszu Dysku, " +
                                    "przywróć go i odśwież bibliotekę.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SzufladaColors.InkMuted
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        OutlinedButton(
                            onClick = { askDelete = true },
                            modifier = Modifier.heightIn(min = 44.dp),
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(1.dp, SzufladaColors.Danger),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = SzufladaColors.Danger)
                        ) {
                            Icon(
                                painter = androidx.compose.ui.res.painterResource(
                                    pl.teczar.szuflada.R.drawable.ic_delete
                                ),
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = SzufladaColors.Danger
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Usuń wpis")
                        }
                    }
                }
            } else {
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(SzufladaColors.Surface, RoundedCornerShape(12.dp))
                    .border(1.dp, SzufladaColors.BorderSoft, RoundedCornerShape(12.dp))
                    .padding(14.dp)
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(
                        painter = androidx.compose.ui.res.painterResource(
                            pl.teczar.szuflada.R.drawable.ic_cloud_off
                        ),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = SzufladaColors.Danger
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(
                            "Nagranie tylko na urządzeniu",
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                            ),
                            color = SzufladaColors.Ink
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "Zniknęło z Dysku. Możesz wysłać kopię ponownie.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SzufladaColors.InkMuted
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onRestoreToDrive,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = SzufladaColors.Ok,
                        contentColor = SzufladaColors.OnInk
                    )
                ) {
                    Icon(
                        painter = androidx.compose.ui.res.painterResource(
                            pl.teczar.szuflada.R.drawable.ic_cloud
                        ),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Wyślij na Dysk")
                }
                // Destrukcyjna akcja zostaje W banerze, ale jako mniejszy przycisk z obwódką
                // przy prawej krawędzi: na e-inku sam czerwony tekst był zbyt słaby i za mały
                // jako cel dotykowy, a ikona kosza nie opiera znaczenia na kolorze.
                Spacer(Modifier.height(4.dp))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    OutlinedButton(
                        onClick = { askDelete = true },
                        modifier = Modifier.heightIn(min = 44.dp),
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(1.dp, SzufladaColors.Danger),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = SzufladaColors.Danger)
                    ) {
                        Icon(
                            painter = androidx.compose.ui.res.painterResource(
                                pl.teczar.szuflada.R.drawable.ic_delete
                            ),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = SzufladaColors.Danger
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Usuń wpis")
                    }
                }
            }
            }
        }

    }
}

@Composable
private fun SummaryTab(
    state: MeetingUiState,
    onPlayQuote: (Long) -> Unit,
    onAddTxt: () -> Unit,
    onRebuild: () -> Unit
) {
    val segments = state.detail?.segments.orEmpty()
    val hasTxt = state.detail?.hasTxt == true
    LazyColumn(
        // Na BOOX-ie linia miała ~150 znaków; czytelna kolumna jest węższa.
        modifier = Modifier.widthIn(max = 640.dp),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!hasTxt) {
            item {
                EmptyBlock(
                    // Osobny stan dla podsumowania: bez TXT nie ma z czego go zbudować,
                    // ale użytkownik musi wiedzieć, że brakuje transkryptu, nie streszczenia.
                    title = "Brak podsumowania",
                    detail = "Podsumowanie powstaje z transkryptu. Dodaj plik TXT z Dysku, aby zobaczyć cytaty i streszczenie.",
                    actionLabel = "Dodaj transkrypt",
                    onAction = onAddTxt
                )
            }
        } else if (segments.isEmpty() || (state.summary.isBlank() && state.quotes.isEmpty())) {
            item { EmptyBlock(title = "Transkrypt nie zawiera tekstu") }
        } else {
            if (state.summary.isNotBlank()) {
                item {
                    Column(Modifier.fillMaxWidth()) {
                        Text("Streszczenie", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            state.summary,
                            style = MaterialTheme.typography.bodyLarge,
                            color = SzufladaColors.Ink
                        )
                    }
                }
            }
            if (state.quotes.isNotEmpty()) {
                item {
                    Text("Wybrane fragmenty", style = MaterialTheme.typography.titleMedium)
                }
                items(state.quotes, key = { it.ordinal }) { quote ->
                    QuoteCard(
                        time = quote.startMs?.let { formatDuration(it) },
                        text = quote.text,
                        onClick = quote.startMs?.let { ms -> { onPlayQuote(ms) } }
                    )
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                SecondaryAction("Odśwież podsumowanie", onRebuild)
            }
        }
    }
}

@Composable
private fun TranscriptTab(
    state: MeetingUiState,
    query: String?,
    preferredOrdinal: Int?,
    onClearQuery: () -> Unit,
    onPlaySegment: (Long) -> Unit,
    onAddTxt: () -> Unit
) {
    val segments = state.detail?.segments.orEmpty()
    val hasTxt = state.detail?.hasTxt == true
    if (!hasTxt) {
        Column(Modifier.padding(16.dp)) {
            EmptyBlock(
                title = "Brak transkryptu",
                detail = "Transkrypt pojawi się po dodaniu pliku TXT z Dysku.",
                actionLabel = "Dodaj transkrypt",
                onAction = onAddTxt
            )
        }
        return
    }
    if (segments.isEmpty()) {
        Column(Modifier.padding(16.dp)) {
            EmptyBlock(title = "Transkrypt nie zawiera tekstu")
        }
        return
    }

    val sources = remember(segments) { segments.map { SourceSegment(it.ordinal, it.rawText) } }
    // Trafienia liczymy z oryginalnego tekstu, a nie z `searchText` w bazie:
    // potrzebny jest zakres do podświetlenia, nie tylko informacja „jest”.
    val hits = remember(sources, query) {
        if (query.isNullOrBlank()) emptyList()
        else TranscriptHits.find(sources, query)
    }
    var hitIndex by remember(hits, preferredOrdinal) {
        mutableIntStateOf(TranscriptHits.startIndex(hits, preferredOrdinal))
    }
    // Po zmianie listy trafień indeks mógłby wskazywać poza nią — czytamy zawsze bezpieczny.
    val index = if (hits.isEmpty()) -1 else hitIndex.coerceIn(0, hits.lastIndex)
    val current = hits.getOrNull(index)

    val listState = rememberLazyListState()
    LaunchedEffect(current) {
        val target = current?.segmentIndex ?: return@LaunchedEffect
        if (target in segments.indices) listState.scrollToItem(target)
    }

    Column(Modifier.fillMaxSize()) {
        if (hits.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(SzufladaColors.Highlight)
                    .padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Trafienie ${index + 1} z ${hits.size}",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                if (hits.size > 1) {
                    IconButton(
                        onClick = { hitIndex = index - 1 },
                        enabled = index > 0
                    ) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Poprzednie trafienie")
                    }
                    IconButton(
                        onClick = { hitIndex = index + 1 },
                        enabled = index < hits.lastIndex
                    ) {
                        Icon(Icons.Filled.ArrowForward, contentDescription = "Następne trafienie")
                    }
                }
                TextButton(onClick = onClearQuery) { Text("Wyczyść filtr") }
            }
        }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(16.dp),
            // Czytelna kolumna także na BOOX-ie — pełna szerokość tabletu to ~150 znaków w linii.
            modifier = Modifier.weight(1f).widthIn(max = 640.dp)
        ) {
            items(segments, key = { it.ordinal }) { segment ->
                val hit = current?.takeIf { it.segmentOrdinal == segment.ordinal }
                val display = remember(segment.rawText, hit) {
                    if (hit == null || hit.start < 0 || hit.start >= hit.end ||
                        hit.end > segment.rawText.length
                    ) {
                        AnnotatedString(segment.rawText)
                    } else {
                        buildAnnotatedString {
                            append(segment.rawText)
                            // Stonowane tło w palecie aplikacji — na E Ink ma być widać
                            // fragment, a nie świecić jak zakreślacz.
                            addStyle(SpanStyle(background = SzufladaColors.SearchHit), hit.start, hit.end)
                        }
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(
                            if (hit != null) SzufladaColors.Highlight else Color.Transparent,
                            RoundedCornerShape(6.dp)
                        )
                        .then(
                            if (hit != null) {
                                Modifier.border(1.dp, SzufladaColors.SearchHitBorder, RoundedCornerShape(6.dp))
                            } else Modifier
                        )
                        .padding(vertical = 10.dp, horizontal = if (hit != null) 8.dp else 0.dp)
                ) {
                    Column(Modifier.width(84.dp)) {
                        if (segment.startMs != null) {
                            TextButton(
                                onClick = { onPlaySegment(segment.startMs!!) },
                                contentPadding = PaddingValues(0.dp)
                            ) {
                                Text(
                                    formatDuration(segment.startMs!!),
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        } else {
                            MetaText("—")
                        }
                    }
                    Text(display, style = MaterialTheme.typography.bodyLarge)
                }
                DividerSoft()
            }
        }
    }
}

@Composable
private fun PdfTab(file: MeetingFileEntity?, onAddPdf: () -> Unit, vm: MeetingViewModel) {
    var zoom by remember { mutableStateOf(1f) }
    val context = LocalContext.current
    var localFile by remember(file?.driveFileId, file?.localPath) { mutableStateOf(file?.localPath) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // Android `PdfRenderer` nie rysuje adnotacji. Notatki z BOOX Notes trzymają pismo odręczne
    // jako setki adnotacji „Stamp”, więc podgląd pokazywał samo tło z kropek i wyglądał na pusty.
    // Wykrywamy to i mówimy wprost, zamiast udawać, że notatka jest biała.
    var hasAnnots by remember { mutableStateOf(false) }
    var annotsChecked by remember(file?.driveFileId) { mutableStateOf(false) }
    // Pop-up pokazujemy raz na plik — inaczej wracałby przy każdym wejściu w zakładkę.
    val prefs = remember { context.getSharedPreferences("szuflada", android.content.Context.MODE_PRIVATE) }
    var annotsDialog by remember(file?.driveFileId) { mutableStateOf(false) }

    if (file == null) {
        Column(Modifier.padding(16.dp)) {
            EmptyBlock(
                title = "Brak notatki PDF",
                detail = "Dodaj PDF z Dysku albo udostępnij notatkę z BOOX Notes.",
                actionLabel = "Dodaj PDF",
                onAction = onAddPdf
            )
        }
        return
    }

    LaunchedEffect(file.driveFileId, file.localPath) {
        if (localFile == null && file.driveFileId != null) {
            loading = true
            runCatching { vm.downloadPdf() }
                .onSuccess { localFile = it?.absolutePath }
                .onFailure { error = it.message }
            loading = false
        }
        val path = localFile
        if (!annotsChecked && path != null) {
            hasAnnots = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    pl.teczar.szuflada.data.PdfAnnots.hasAnnotations(java.io.File(path))
                }
            }.getOrDefault(false)
            annotsChecked = true
            val id = file?.driveFileId
            if (hasAnnots && id != null && !prefs.getBoolean("annotsShown_$id", false)) {
                annotsDialog = true
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MetaText(file.displayName ?: "Notatka PDF", Modifier.weight(1f))
            if (hasAnnots) {
                // Wykrzyknik, nie „i”: to ostrzeżenie, że pismo odręczne może nie być widoczne.
                Box(
                    Modifier
                        .size(40.dp)
                        .border(2.dp, SzufladaColors.Danger, RoundedCornerShape(8.dp))
                        .focusRing()
                        .clickable { annotsDialog = true }
                        .semantics { contentDescription = "Uwaga: pismo odręczne może być niewidoczne" },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "!",
                        color = SzufladaColors.Danger,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Spacer(Modifier.width(8.dp))
            }
            SecondaryAction("−", { zoom = (zoom - 0.5f).coerceAtLeast(1f) })
            Spacer(Modifier.width(4.dp))
            SecondaryAction("+", { zoom = (zoom + 0.5f).coerceAtMost(3f) })
        }
        // Adnotacji (pismo odręczne z BOOX) nie narysuje PdfRenderer, ale zewnętrzny czytnik
        // owszem. Dlatego notatkę można otworzyć poza aplikacją albo wprost na Dysku.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val localPath = localFile
            if (localPath != null) {
                SecondaryAction("Otwórz w czytniku", {
                    runCatching {
                        val uri = androidx.core.content.FileProvider.getUriForFile(
                            context,
                            context.packageName + ".fileprovider",
                            java.io.File(localPath)
                        )
                        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                            .setDataAndType(uri, "application/pdf")
                            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        context.startActivity(
                            android.content.Intent.createChooser(intent, "Otwórz notatkę PDF")
                        )
                    }.onFailure { error = it.message ?: "Brak aplikacji do PDF" }
                })
            }
            if (file.driveFileId != null) {
                SecondaryAction("Pokaż na Dysku", {
                    runCatching {
                        context.startActivity(
                            android.content.Intent(
                                android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse("https://drive.google.com/file/d/${file.driveFileId}/view")
                            )
                        )
                    }.onFailure { error = it.message }
                })
            }
        }
        when {
            loading -> MetaText("Pobieranie PDF z Dysku…", Modifier.padding(16.dp))
            error != null -> EmptyBlock("Nie udało się otworzyć PDF", error, "Ponów", onAddPdf, Modifier.padding(16.dp))
            localFile == null -> EmptyBlock("PDF jest tylko na Dysku", "Dotknij Dodaj PDF, aby pobrać plik.", null, null)
            else -> PdfPages(File(localFile!!), zoom)
        }
        if (annotsDialog) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = {
                    annotsDialog = false
                    file?.driveFileId?.let { prefs.edit().putBoolean("annotsShown_$it", true).apply() }
                },
                title = { Text("Pismo odręczne może być niewidoczne") },
                text = {
                    Text(
                        "Ta notatka ma odręczne pismo zapisane jako adnotacje PDF. " +
                            "Szuflada rysuje tylko tło strony — żeby zobaczyć pismo, otwórz plik " +
                            "w czytniku PDF albo na Dysku."
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        annotsDialog = false
                        file?.driveFileId?.let { prefs.edit().putBoolean("annotsShown_$it", true).apply() }
                        localFile?.let { path ->
                            runCatching {
                                val uri = androidx.core.content.FileProvider.getUriForFile(
                                    context,
                                    context.packageName + ".fileprovider",
                                    File(path)
                                )
                                val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                                    .setDataAndType(uri, "application/pdf")
                                    .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                context.startActivity(
                                    android.content.Intent.createChooser(intent, "Otwórz notatkę PDF")
                                )
                            }.onFailure { error = it.message ?: "Brak aplikacji do PDF" }
                        }
                    }) { Text("Otwórz w czytniku") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        annotsDialog = false
                        file?.driveFileId?.let { prefs.edit().putBoolean("annotsShown_$it", true).apply() }
                    }) { Text("Zamknij") }
                }
            )
        }
    }
}

@Composable
private fun PdfPages(file: File, zoom: Float) {
    var pageCount by remember(file) { mutableStateOf(0) }
    LaunchedEffect(file) {
        pageCount = runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { it.pageCount }
            }
        }.getOrDefault(0)
    }
    val hScroll = rememberScrollState()
    if (pageCount == 0) {
        EmptyBlock("Nie udało się odczytać PDF", "Plik może być uszkodzony lub chroniony hasłem.")
        return
    }
    Column(Modifier.horizontalScroll(hScroll)) {
        LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items((0 until pageCount).toList()) { index ->
                PdfPage(file, index, zoom)
                MetaText("Strona ${index + 1} z $pageCount", Modifier.padding(top = 4.dp))
            }
        }
    }
}

private const val MAX_PAGE_PIXELS = 8_000_000.0

@Composable
private fun PdfPage(file: File, index: Int, zoom: Float) {
    val renderError = remember(file, index, zoom) { mutableStateOf<String?>(null) }
    val bitmap by produceState<Bitmap?>(null, file, index, zoom) {
        value = runCatching {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    renderer.openPage(index).use { page ->
                        // Ograniczenie pamięci na BOOX: max ~8 mln pikseli na stronę.
                        val area = page.width.toDouble() * page.height.toDouble()
                        val maxScale = kotlin.math.sqrt(MAX_PAGE_PIXELS / area.coerceAtLeast(1.0))
                        val scale = (1.4f * zoom).coerceAtMost(maxScale.toFloat()).coerceAtLeast(0.5f)
                        val width = (page.width * scale).toInt().coerceAtLeast(320)
                        val height = (page.height * scale).toInt().coerceAtLeast(320)
                        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(android.graphics.Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        bmp
                    }
                }
            }
        }.onFailure { e ->
            // Bez tego pusty podgląd nie mówił nic: bitmapa była nullem, a użytkownik widział
            // tylko tło. Teraz widać powód na karcie i w logu diagnostycznym.
            renderError.value = e.message ?: e::class.java.simpleName
            pl.teczar.szuflada.rec.RecLog.event(
                "pdf.render.fail page=$index file=${file.name} " +
                    "err=${e::class.java.simpleName}:${e.message ?: "-"}"
            )
        }.getOrNull()
    }
    val bmp = bitmap
    if (bmp == null && renderError.value != null) {
        MetaText("Nie udało się narysować strony ${index + 1}: ${renderError.value}")
    }
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = "Strona ${index + 1} notatki PDF",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth(0.5f * zoom).background(Color.White)
        )
    } else {
        Box(Modifier.fillMaxWidth().height(240.dp).background(SzufladaColors.Highlight))
    }
}

@Composable
private fun FilesTab(state: MeetingUiState, vm: MeetingViewModel) {
    val context = LocalContext.current
    val detail = state.detail
    val roles = listOf(FileRole.AUDIO.name, FileRole.TXT.name, FileRole.PDF.name, FileRole.SUMMARY.name)
    LazyColumn(
        modifier = Modifier.widthIn(max = 640.dp),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(Modifier.fillMaxWidth()) {
                Text("Pliki tego spotkania", style = MaterialTheme.typography.titleMedium)
                MetaText("Aktywny plik każdej roli.")
            }
        }
        items(roles, key = { it }) { role ->
            val file = detail?.files?.firstOrNull { it.role == role && !it.absent }
            Column(Modifier.fillMaxWidth()) {
                MetaText(roleLabel(role))
                Text(
                    file?.displayName ?: file?.driveFileId?.let { "na Dysku (" + it.take(8) + "…)" } ?: "Brak",
                    style = MaterialTheme.typography.bodyLarge,
                    color = SzufladaColors.Ink
                )
            }
        }
        val history = detail?.history.orEmpty()
        item {
            Spacer(Modifier.height(8.dp))
            Column(Modifier.fillMaxWidth()) {
                Text("Wcześniejsze pliki", style = MaterialTheme.typography.titleMedium)
                MetaText(
                    if (history.isEmpty()) "Brak wcześniejszych plików."
                    else "Historia lokalna: tylko wskazania na pliki, bez kopiowania treści."
                )
            }
        }
        items(history, key = { it.id }) { entry ->
            Column(Modifier.fillMaxWidth()) {
                Text(
                    entry.name ?: entry.driveFileId,
                    style = MaterialTheme.typography.bodyLarge,
                    color = SzufladaColors.Ink
                )
                MetaText(roleLabel(entry.role) + " · " + formatHistoryDate(entry.replacedAt))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { vm.useHistoryFile(entry) }) { Text("Użyj tego pliku") }
                    TextButton(onClick = {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.content.Intent.ACTION_VIEW,
                                    android.net.Uri.parse("https://drive.google.com/file/d/${entry.driveFileId}/view")
                                )
                            )
                        }
                    }) { Text("Otwórz na Dysku") }
                    TextButton(onClick = { vm.removeHistoryEntry(entry) }) { Text("Usuń") }
                }
            }
        }
    }
}

private fun roleLabel(role: String): String = when (role) {
    FileRole.AUDIO.name -> "Nagranie"
    FileRole.TXT.name -> "Transkrypt"
    FileRole.PDF.name -> "Notatka PDF"
    FileRole.SUMMARY.name -> "Podsumowanie"
    else -> role
}

private fun formatHistoryDate(atMs: Long): String =
    java.time.Instant.ofEpochMilli(atMs)
        .atZone(java.time.ZoneId.systemDefault())
        .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM HH:mm"))

@Composable
private fun TopicDialog(
    initial: String,
    fullNamePreview: String,
    onDismiss: () -> Unit,
    onSave: (String?) -> Unit
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Jaki był temat spotkania?") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text("Temat") },
                    singleLine = true
                )
                Spacer(Modifier.height(8.dp))
                MetaText("Nazwa pliku: $fullNamePreview")
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text.ifBlank { null }) }) { Text("Zapisz temat") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Pomiń") } }
    )
}
