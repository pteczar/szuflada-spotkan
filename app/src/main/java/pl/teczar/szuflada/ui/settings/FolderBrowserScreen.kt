package pl.teczar.szuflada.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pl.teczar.szuflada.ui.components.mergeForA11y
import pl.teczar.szuflada.data.ServiceLocator
import pl.teczar.szuflada.drive.CreateResult
import pl.teczar.szuflada.drive.FolderEntry
import pl.teczar.szuflada.drive.FolderNames
import pl.teczar.szuflada.drive.NameCheck
import pl.teczar.szuflada.drive.RootVerdict
import pl.teczar.szuflada.ui.theme.SzufladaColors

/**
 * Przeglądarka folderów Dysku: wejście w podfoldery, utworzenie folderu,
 * wybór folderu biblioteki, odłączenie i bezpieczne usunięcie pustego folderu.
 */
@OptIn(
    ExperimentalMaterial3Api::class,
    androidx.compose.foundation.layout.ExperimentalLayoutApi::class
)
@Composable
fun FolderBrowserScreen(
    onBack: () -> Unit,
    onDone: () -> Unit,
    /** `true` — wybór folderu eksportu notatek; `false` — folder biblioteki. */
    forNotes: Boolean = false
) {
    val drive = ServiceLocator.drive
    val settings = ServiceLocator.settings
    val scope = rememberCoroutineScope()

    var stack by remember { mutableStateOf(listOf(FolderEntry("root", "Mój Dysk"))) }
    var folders by remember { mutableStateOf(emptyList<FolderEntry>()) }
    var nextPage by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    var showCreate by remember { mutableStateOf(false) }
    var conflict by remember { mutableStateOf<FolderEntry?>(null) }
    var unlinked by remember { mutableStateOf<FolderEntry?>(null) }
    var showTrash by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var deleteAck by remember { mutableStateOf(false) }
    var deleteWord by remember { mutableStateOf("") }
    var deleteChildren by remember { mutableStateOf<Int?>(null) }

    val current = stack.last()
    val isLibraryRoot = settings.rootFolderId == current.id

    fun load(parentId: String, token: String? = null, append: Boolean = false) {
        scope.launch {
            loading = !append
            if (!append) error = null
            val page = drive.browseFolders(parentId, token)
            if (page == null) {
                if (!append) error = "Nie udało się odczytać folderów."
                loading = false
                return@launch
            }
            folders = if (append) folders + page.folders else page.folders
            nextPage = page.nextPageToken
            loading = false
        }
    }

    LaunchedEffect(current.id) { load(current.id) }

    fun open(entry: FolderEntry) {
        stack = stack + entry
        folders = emptyList()
        nextPage = null
        note = null
        load(entry.id)
    }

    BackHandler(enabled = stack.size > 1) {
        stack = stack.dropLast(1)
        load(stack.last().id)
    }

    Scaffold(
        containerColor = SzufladaColors.Surface,
        topBar = {
            TopAppBar(
                title = { Text(if (forNotes) "Folder notatek" else "Folder biblioteki") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Wróć")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SzufladaColors.Surface)
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {

            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                stack.forEachIndexed { index, crumb ->
                    if (index > 0) {
                        // „›” pokazuje kierunek zejścia: rodzic → dziecko.
                        Text(" › ", style = MaterialTheme.typography.bodyMedium, color = SzufladaColors.InkMuted)
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clickable(enabled = index != stack.lastIndex) {
                                stack = stack.take(index + 1)
                                load(crumb.id)
                            }
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            painter = androidx.compose.ui.res.painterResource(
                                if (index == 0) pl.teczar.szuflada.R.drawable.ic_cloud
                                else pl.teczar.szuflada.R.drawable.ic_folder
                            ),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = if (index == stack.lastIndex) SzufladaColors.Ink else SzufladaColors.InkMuted
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = crumb.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (index == stack.lastIndex) SzufladaColors.Ink else SzufladaColors.InkMuted
                        )
                    }
                }
            }
            HorizontalDivider()

            when {
                loading -> Text("Wczytywanie…", modifier = Modifier.padding(vertical = 24.dp))
                error != null -> Column {
                    Text(error!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(vertical = 12.dp))
                    OutlinedButton(onClick = { load(current.id) }) { Text("Ponów") }
                }
                folders.isEmpty() -> Row(
                    Modifier.padding(vertical = 24.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painter = androidx.compose.ui.res.painterResource(pl.teczar.szuflada.R.drawable.ic_folder),
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = SzufladaColors.InkMuted
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Brak podfolderów", color = SzufladaColors.InkMuted)
                }
                else -> LazyColumn(Modifier.weight(1f)) {
                    items(folders, key = { it.id }) { folder ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .mergeForA11y()
                                .clickable { open(folder) }
                                .padding(vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Ikona folderu od razu mówi „tu się wchodzi głębiej”, a chevron
                            // pokazuje, że wiersz prowadzi do podfolderu.
                            Icon(
                                painter = androidx.compose.ui.res.painterResource(pl.teczar.szuflada.R.drawable.ic_folder),
                                contentDescription = null,
                                modifier = Modifier.size(22.dp),
                                tint = SzufladaColors.Ink
                            )
                            Spacer(Modifier.width(12.dp))
                            Text(folder.name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            Text("›", style = MaterialTheme.typography.titleMedium, color = SzufladaColors.InkMuted)
                        }
                        HorizontalDivider()
                    }
                    if (nextPage != null) {
                        item {
                            TextButton(onClick = { load(current.id, nextPage, append = true) }) {
                                Text("Wczytaj więcej")
                            }
                        }
                    }
                }
            }

            note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 6.dp)) }
            Spacer(Modifier.height(6.dp))

            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Button(
                    onClick = {
                        if (forNotes) {
                            // Folder notatek nie jest biblioteką: zapisujemy tylko wskazanie,
                            // bez wpisu do tabeli bibliotek i bez sprawdzania „korzenia spotkań”.
                            settings.notesExportFolderId = current.id
                            settings.notesExportFolderName = current.name
                            onDone()
                            return@Button
                        }
                        scope.launch {
                            busy = true
                            when (val verdict = drive.libraryVerdict(current.id)) {
                                is RootVerdict.Ok -> {
                                    val ok = drive.applyLibraryRoot(verdict.entry)
                                    note = if (ok) "Biblioteka ustawiona na „${verdict.entry.name}”." else drive.lastMessage.value
                                    if (ok) onDone()
                                }
                                is RootVerdict.Reject -> note = verdict.message
                            }
                            busy = false
                        }
                    },
                    enabled = !busy && !isLibraryRoot
                ) {
                    Text(
                        when {
                            forNotes -> "Wybierz ten folder"
                            isLibraryRoot -> "To jest folder biblioteki"
                            else -> "Wybierz ten folder"
                        }
                    )
                }

                OutlinedButton(onClick = { showCreate = true }, enabled = !busy) { Text("Nowy folder") }

                // Właściciel: folder utworzony w złym miejscu musi dać się usunąć z aplikacji,
                // a nie tylko z Dysku w przeglądarce. Kasowanie idzie do kosza, z podwójnym
                // potwierdzeniem (checkbox + wpisane „delete”).
                if (current.id != "root") {
                    OutlinedButton(
                        onClick = {
                            deleteAck = false
                            deleteWord = ""
                            deleteChildren = null
                            showDelete = true
                            scope.launch { deleteChildren = drive.countFolderChildren(current) }
                        },
                        enabled = !busy,
                        border = BorderStroke(1.dp, SzufladaColors.Danger)
                    ) {
                        Icon(
                            painter = androidx.compose.ui.res.painterResource(pl.teczar.szuflada.R.drawable.ic_delete),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = SzufladaColors.Danger
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Usuń ten folder", color = SzufladaColors.Danger)
                    }
                }
            }

            if (!forNotes && (isLibraryRoot || unlinked != null)) {
                Spacer(Modifier.height(4.dp))
                TextButton(
                    onClick = {
                        if (unlinked == null) {
                            scope.launch {
                                drive.detachLibraryRoot()
                                unlinked = current
                                note = "Folder odłączony. Pliki na Dysku zostały nietknięte."
                            }
                        } else {
                            showTrash = true
                        }
                    },
                    enabled = !busy
                ) {
                    Text(if (unlinked == null) "Odłącz folder biblioteki" else "Usuń pusty folder z Dysku")
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }

    if (showCreate) {
        var name by remember { mutableStateOf("") }
        val check = FolderNames.check(name)
        AlertDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Nowy folder") },
            text = {
                Column {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Nazwa folderu") },
                        singleLine = true
                    )
                    if (name.isNotEmpty() && check !is NameCheck.Ok) {
                        Text(
                            FolderNames.message(check),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = check is NameCheck.Ok && !busy,
                    onClick = {
                        scope.launch {
                            busy = true
                            when (val result = drive.createFolderInDrive(current.id, name)) {
                                is CreateResult.Created -> {
                                    showCreate = false
                                    open(result.folder)
                                }
                                is CreateResult.Conflict -> {
                                    showCreate = false
                                    conflict = result.existing
                                }
                                null -> {
                                    showCreate = false
                                    note = drive.lastMessage.value
                                }
                            }
                            busy = false
                        }
                    }
                ) { Text("Utwórz") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Anuluj") } }
        )
    }

    conflict?.let { existing ->
        AlertDialog(
            onDismissRequest = { conflict = null },
            title = { Text("Folder już istnieje") },
            text = { Text("W tym miejscu jest już folder „${existing.name}”. Nie tworzę drugiego o tej samej nazwie.") },
            confirmButton = {
                TextButton(onClick = {
                    conflict = null
                    open(existing)
                }) { Text("Użyj istniejącego") }
            },
            dismissButton = { TextButton(onClick = { conflict = null }) { Text("Anuluj") } }
        )
    }

    if (showDelete) {
        val blockedByLibrary = isLibraryRoot
        // Checkbox tylko przy niepustym folderze — przy pustym był zbędny i sprzeczny z komunikatem.
        val needsAck = (deleteChildren ?: 0) > 0
        AlertDialog(
            onDismissRequest = { showDelete = false },
            title = { Text("Usunąć folder z Dysku?") },
            text = {
                Column {
                    val count = deleteChildren
                    Text(
                        when {
                            count == null -> "Folder „${current.name}” trafi do kosza Dysku. Możesz go stamtąd odzyskać."
                            count == 0 -> "Folder „${current.name}” jest pusty — trafi do kosza Dysku. Możesz go stamtąd odzyskać."
                            else -> "Folder „${current.name}” trafi do kosza Dysku razem z zawartością. Możesz go stamtąd odzyskać."
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (count != null && count > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "W folderze jest $count elementów — też trafią do kosza.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SzufladaColors.Danger
                        )
                    }
                    if (blockedByLibrary) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "To jest folder biblioteki. Najpierw użyj „Odłącz folder biblioteki”, potem usuń.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SzufladaColors.Danger
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    if (needsAck) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !blockedByLibrary) { deleteAck = !deleteAck }
                                .padding(vertical = 4.dp)
                        ) {
                            Checkbox(
                                checked = deleteAck,
                                onCheckedChange = { deleteAck = it },
                                enabled = !blockedByLibrary
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "Rozumiem, że zawartość też trafi do kosza",
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                    OutlinedTextField(
                        value = deleteWord,
                        onValueChange = { deleteWord = it },
                        label = { Text("Wpisz delete, aby potwierdzić") },
                        singleLine = true,
                        enabled = !blockedByLibrary
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !blockedByLibrary &&
                        (!needsAck || deleteAck) &&
                        deleteWord.trim().lowercase() == "delete" && !busy,
                    onClick = {
                        scope.launch {
                            busy = true
                            when (val result = drive.trashFolderOnRequest(current, deleteWord)) {
                                is pl.teczar.szuflada.drive.TrashResult.Trashed -> {
                                    showDelete = false
                                    note = "Folder „${result.name}” przeniesiony do kosza Dysku."
                                    // Wracamy do folderu nadrzędnego: bieżący już nie istnieje.
                                    if (stack.size > 1) {
                                        stack = stack.dropLast(1)
                                        load(stack.last().id)
                                    } else {
                                        load(current.id)
                                    }
                                }
                                is pl.teczar.szuflada.drive.TrashResult.Refused -> note = result.message
                            }
                            busy = false
                        }
                    }
                ) { Text("Usuń folder", color = SzufladaColors.Danger) }
            },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Anuluj") } }
        )
    }

    if (showTrash) {
        val target = unlinked
        var typed by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showTrash = false },
            title = { Text("Usunąć folder z Dysku?") },
            text = {
                Column {
                    Text(
                        "Folder trafi do kosza Dysku. Wpisz jego nazwę, aby potwierdzić: „${target?.name}”.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { typed = it },
                        label = { Text("Nazwa folderu") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = target != null,
                    onClick = {
                        scope.launch {
                            val failure = drive.trashLibraryFolder(target!!, typed)
                            showTrash = false
                            if (failure == null) {
                                unlinked = null
                                note = "Folder przeniesiony do kosza."
                            } else {
                                note = failure
                            }
                        }
                    }
                ) { Text("Usuń") }
            },
            dismissButton = { TextButton(onClick = { showTrash = false }) { Text("Anuluj") } }
        )
    }
}
