package pl.teczar.szuflada.ui.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import pl.teczar.szuflada.R
import pl.teczar.szuflada.data.ServiceLocator
import pl.teczar.szuflada.drive.DeletedOnDevice
import pl.teczar.szuflada.text.NameBuilder
import pl.teczar.szuflada.ui.components.DividerSoft
import pl.teczar.szuflada.ui.components.EmptyBlock
import pl.teczar.szuflada.ui.components.MetaText
import pl.teczar.szuflada.ui.components.NoticeBanner
import pl.teczar.szuflada.ui.components.NoticeTone
import pl.teczar.szuflada.ui.components.SecondaryAction
import pl.teczar.szuflada.ui.components.StatusChip
import pl.teczar.szuflada.ui.components.ChipTone
import pl.teczar.szuflada.ui.theme.SzufladaColors
import pl.teczar.szuflada.ui.theme.SzufladaSpace

/**
 * „Usunięte z urządzenia” — spotkania, których pliki nadal leżą na Dysku.
 *
 * Decyzja właściciela: usunięte wszędzie (pliki w koszu Dysku) nie pojawiają się tutaj wcale,
 * a „Przywróć” robi pełny import z Dysku — wpis wraca do szuflady bez pobierania audio.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrashScreen(onBack: () -> Unit, onRestored: () -> Unit) {
    val drive = ServiceLocator.drive
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<DeletedOnDevice>?>(null) }
    var busyMid by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }

    suspend fun reload() {
        entries = drive.deletedOnDevice()
    }

    LaunchedEffect(Unit) { reload() }

    Scaffold(
        containerColor = SzufladaColors.Surface,
        topBar = {
            TopAppBar(
                title = { Text("Usunięte z urządzenia") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Wróć")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SzufladaColors.Surface)
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = SzufladaSpace.l)
                .widthIn(max = 720.dp)
        ) {
            MetaText(
                "Tu są spotkania usunięte z tego urządzenia, których nagrania nadal są na Dysku. " +
                    "„Przywróć” wstawia spotkanie z powrotem do szuflady — plik zostaje na Dysku."
            )
            Spacer(Modifier.height(SzufladaSpace.s))
            message?.let { text ->
                NoticeBanner(
                    tone = if (text.startsWith("Spotkanie")) NoticeTone.OK else NoticeTone.WARN,
                    title = if (text.startsWith("Spotkanie")) "Przywrócono" else "Uwaga",
                    text = text,
                    onClose = { message = null }
                )
                Spacer(Modifier.height(SzufladaSpace.s))
            }
            DividerSoft()

            when {
                entries == null -> Text(
                    "Wczytywanie…",
                    modifier = Modifier.padding(vertical = SzufladaSpace.xl),
                    color = SzufladaColors.InkMuted
                )
                entries!!.isEmpty() -> Column(Modifier.padding(horizontal = SzufladaSpace.s)) {
                    EmptyBlock(
                        title = "Brak usuniętych spotkań",
                        detail = "Spotkania usunięte z tego urządzenia, ale pozostawione na Dysku, " +
                            "pojawią się tutaj."
                    )
                }
                else -> LazyColumn(Modifier.weight(1f)) {
                    items(entries!!, key = { it.mid }) { entry ->
                        // Układ wiersza: treść po lewej, akcja po prawej (na telefonie i na
                        // tablecie ta sama oś). Surowej nazwy pliku nie pokazujemy — godzina
                        // z nazwy trafia do linii metadanych.
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = SzufladaSpace.m),
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_wave),
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                        tint = SzufladaColors.Ink
                                    )
                                    Spacer(Modifier.width(SzufladaSpace.s))
                                    Text(
                                        friendlyTitle(entry),
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.height(SzufladaSpace.xs))
                                MetaText(
                                    listOfNotNull(
                                        friendlyDay(entry.day, entry.baseName),
                                        clockFromBase(entry.baseName),
                                        entry.sizeBytes?.let { bytes ->
                                            // 64 kb/s: bajty/8 = ms nagrania.
                                            val minutes = (bytes / 8 / 60000).toInt()
                                            val seconds = (bytes / 8 / 1000 % 60).toInt()
                                            "%d:%02d".format(minutes, seconds)
                                        },
                                        entry.sizeBytes?.let { bytes ->
                                            if (bytes >= 1024 * 1024) String.format("%.1f MB", bytes / 1024.0 / 1024.0)
                                            else "${bytes / 1024} KB"
                                        }
                                    ).joinToString(" · ")
                                )
                                Spacer(Modifier.height(SzufladaSpace.xs))
                                // Chip jak w głównej liście (życzenie właściciela).
                                StatusChip(
                                    "Na Dysku",
                                    ChipTone.OK,
                                    icon = painterResource(R.drawable.ic_cloud)
                                )
                            }
                            Spacer(Modifier.width(SzufladaSpace.s))
                            SecondaryAction(
                                text = if (busyMid == entry.mid) "Przywracam…" else "Przywróć",
                                onClick = {
                                    scope.launch {
                                        busyMid = entry.mid
                                        message = drive.restoreDeletedOnDevice(entry.mid)
                                        busyMid = null
                                        reload()
                                        if (message?.startsWith("Spotkanie") == true) onRestored()
                                    }
                                },
                                icon = painterResource(R.drawable.ic_restore)
                            )
                        }
                        DividerSoft()
                    }
                }
            }
        }
    }
}

/** Data po polsku: `2026-12-09` → „9 grudnia 2026”. */
private fun friendlyDay(day: String?, baseName: String?): String? {
    val iso = day ?: Regex("""\d{4}-\d{2}-\d{2}""").find(baseName ?: "")?.value ?: return null
    return runCatching {
        val d = java.time.LocalDate.parse(iso)
        val months = listOf(
            "stycznia", "lutego", "marca", "kwietnia", "maja", "czerwca",
            "lipca", "sierpnia", "września", "października", "listopada", "grudnia"
        )
        "${d.dayOfMonth} ${months[d.monthValue - 1]} ${d.year}"
    }.getOrDefault(iso)
}

/** Godzina z nazwy pliku: `…_19-01_19-02` → „19:01–19:02”. */
private fun clockFromBase(base: String?): String? {
    val times = Regex("""_(\d{2})-(\d{2})_(\d{2})-(\d{2})""").find(base ?: "") ?: return null
    val (h1, m1, h2, m2) = times.destructured
    return "$h1:$m1–$h2:$m2"
}

/** Tytuł wiersza: temat z nazwy, a gdy go brak — godzina z nazwy pliku. */
private fun friendlyTitle(entry: DeletedOnDevice): String {
    if (entry.title.isNotBlank() && entry.title != "Bez tematu") return entry.title
    val m = Regex("""\d{4}-\d{2}-\d{2}_(\d{2})-(\d{2})""").find(entry.baseName ?: "")
    return if (m != null) "Nagranie ${m.groupValues[1]}:${m.groupValues[2]}" else "Nagranie bez nazwy"
}
