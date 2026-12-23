package pl.teczar.szuflada.ui.lock

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import pl.teczar.szuflada.ui.components.MetaText
import pl.teczar.szuflada.ui.components.PrimaryAction
import pl.teczar.szuflada.ui.components.SecondaryAction
import pl.teczar.szuflada.ui.theme.SzufladaColors
import pl.teczar.szuflada.ui.theme.SzufladaSpace

/**
 * Bramka uwierzytelnienia (#33): zasłania całą aplikację, dopóki użytkownik nie potwierdzi
 * tożsamości odciskiem palca albo kodem PIN. Podmieniamy cały ekran
 * (`if (locked) LockGate(...) else AppRoot(...)`), a nie nakładamy bramki nad treścią —
 * inaczej tytuły spotkań zostawałyby w drzewie UI (uiautomator, TalkBack).
 *
 * Na wejściu okno odcisku otwiera się samo (`onShown`). Po jego zamknięciu (anulowanie,
 * zły odcisk, timeout) zostają przyciski: „Odblokuj” — odcisk jeszcze raz, oraz
 * „Użyj kodu PIN” — dla spoconych palców / gdy odcisk nie działa. Na BOOX-ie bez odcisku
 * (`hasBiometrics = false`) od razu idzie PIN, a przycisk nazywa się „Odblokuj kodem PIN”.
 */
@Composable
fun LockGate(
    canAuthenticate: Boolean,
    hasBiometrics: Boolean,
    onShown: () -> Unit = {},
    onUnlock: () -> Unit,
    onPin: () -> Unit,
    onDisableLock: () -> Unit
) {
    // Bramka pojawiła się w kompozycji — poproś o okno odblokowania, jeśli okno ma fokus.
    LaunchedEffect(Unit) { onShown() }
    Surface(color = SzufladaColors.Surface, modifier = Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .padding(SzufladaSpace.screen),
            contentAlignment = Alignment.Center
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(SzufladaSpace.m)
            ) {
                Text(
                    "Szuflada jest zablokowana",
                    style = MaterialTheme.typography.titleLarge,
                    color = SzufladaColors.Ink,
                    textAlign = TextAlign.Center
                )
                MetaText(
                    when {
                        !canAuthenticate ->
                            "Blokada ekranu w Androidzie jest wyłączona, więc nie ma czym odblokować " +
                                "aplikacji. Włącz PIN ekranu blokady w ustawieniach systemowych — " +
                                "albo wyłącz blokadę aplikacji."
                        hasBiometrics ->
                            "Odblokuj odciskiem palca lub kodem PIN, żeby zobaczyć spotkania."
                        else ->
                            "Wpisz kod PIN ekranu blokady, żeby zobaczyć spotkania."
                    }
                )
                if (canAuthenticate) {
                    PrimaryAction(
                        if (hasBiometrics) "Odblokuj" else "Odblokuj kodem PIN",
                        onUnlock,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    )
                    if (hasBiometrics) {
                        SecondaryAction(
                            "Użyj kodu PIN",
                            onPin,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                        )
                    }
                } else {
                    SecondaryAction(
                        "Wyłącz blokadę aplikacji",
                        onDisableLock,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
