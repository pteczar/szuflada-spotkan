package pl.teczar.szuflada.ui.rec

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import pl.teczar.szuflada.rec.RecordingUiState
import pl.teczar.szuflada.ui.components.MetaText
import pl.teczar.szuflada.ui.components.StopAction
import pl.teczar.szuflada.ui.library.formatDuration
import pl.teczar.szuflada.ui.theme.SzufladaColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecordingScreen(state: RecordingUiState, onBack: () -> Unit, onStop: () -> Unit) {
    Scaffold(
        containerColor = SzufladaColors.Surface,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "Wróć do szuflady")
                    }
                },
                title = { Text("Nagrywanie", style = MaterialTheme.typography.titleLarge) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = SzufladaColors.Surface)
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                formatDuration(state.elapsedMs),
                style = MaterialTheme.typography.headlineMedium.copy(fontFamily = FontFamily.Monospace)
            )
            MetaText("Od ${state.startedAtLocal} · mikrofon urządzenia")
            if (state.error != null) {
                Text(state.error!!, color = SzufladaColors.Danger)
            }
            Text(
                "Możesz wrócić do BOOX Notes i pisać rysikiem. Nagrywanie działa dalej, także przy zgaszonym ekranie.",
                style = MaterialTheme.typography.bodyLarge
            )
            Spacer(Modifier.height(8.dp))
            StopAction(onStop)
            Spacer(Modifier.height(24.dp))
            MetaText(
                "Plik zapisuje się na tym urządzeniu. Po Stop pytanie o temat pojawi się w szufladzie, " +
                    "a wysyłka na Dysk zacznie się automatycznie."
            )
        }
    }
}
