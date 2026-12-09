package pl.teczar.szuflada.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pl.teczar.szuflada.ui.theme.SzufladaColors

/** Główna akcja: pełne wypełnienie tekstem, minimum 48 dp wysokości. */
@Composable
fun PrimaryAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = SzufladaColors.Ink,
            contentColor = SzufladaColors.OnInk,
            disabledContainerColor = SzufladaColors.BorderDisabled,
            disabledContentColor = SzufladaColors.OnInk
        ),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun SecondaryAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    icon: androidx.compose.ui.graphics.painter.Painter? = null
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 48.dp),
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, SzufladaColors.BorderStrong),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = SzufladaColors.Ink),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp)
    ) {
        if (icon != null) {
            androidx.compose.material3.Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

/** Przycisk nagrywania: koło z etykietą, akcent tylko na telefonie. */
@Composable
fun RecordAction(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Nagraj"
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 56.dp),
        shape = RoundedCornerShape(28.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = SzufladaColors.Ink,
            contentColor = SzufladaColors.OnInk
        ),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(14.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(SzufladaColors.Record)
                // Białe obramowanie: na e-inku ciemna czerwień na atramencie zlewała się w plamę.
                .border(1.5.dp, SzufladaColors.OnInk, RoundedCornerShape(7.dp))
        )
        Spacer(Modifier.width(10.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun StopAction(onClick: () -> Unit, modifier: Modifier = Modifier) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 56.dp),
        shape = RoundedCornerShape(28.dp),
        border = BorderStroke(2.dp, SzufladaColors.Record),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = SzufladaColors.Record),
        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp)
    ) {
        Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Stop", style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun StatusChip(
    text: String,
    tone: ChipTone = ChipTone.NEUTRAL,
    modifier: Modifier = Modifier,
    icon: androidx.compose.ui.graphics.painter.Painter? = null
) {
    val (fg, border) = when (tone) {
        ChipTone.NEUTRAL -> SzufladaColors.InkMuted to SzufladaColors.BorderSoft
        ChipTone.OK -> SzufladaColors.Ok to SzufladaColors.Ok
        ChipTone.WARN -> SzufladaColors.Danger to SzufladaColors.Danger
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .border(1.dp, border, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                androidx.compose.material3.Icon(
                    icon,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = fg
                )
                Spacer(Modifier.width(4.dp))
            }
            Text(text, style = MaterialTheme.typography.labelMedium, color = fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

enum class ChipTone { NEUTRAL, OK, WARN }

@Composable
fun MetaText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier,
        style = MaterialTheme.typography.bodyMedium,
        color = SzufladaColors.InkMuted
    )
}

@Composable
fun TimeText(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier.semantics { },
        style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
        color = SzufladaColors.InkMuted
    )
}

@Composable
fun EmptyBlock(
    title: String,
    detail: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier.padding(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = SzufladaColors.Ink)
        if (detail != null) MetaText(detail)
        if (actionLabel != null && onAction != null) {
            SecondaryAction(actionLabel, onAction)
        }
    }
}

/** Zakładki z podkreśleniem 3 dp i stanem wybrania dla TalkBack. */
@Composable
fun SzufladaTabs(
    tabs: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    // Przy powiększonej czcionce trzy zakładki nie mieszczą się w rzędzie na telefonie
    // („Podsumowanie” ucinało się do „Podsumow…”), więc rząd się przewija, a etykiety
    // zachowują pełne brzmienie dla czytnika ekranu.
    Row(
        modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        tabs.forEachIndexed { index, title ->
            val selected = index == selectedIndex
            // Fokus czytamy ze `InteractionSource` samego `selectable`. Wcześniej obwódka
            // oparta o `onFocusChanged` nie rysowała się na zakładkach w tym rzędzie
            // (strzałka stawała na zakładce, a użytkownik tego nie widział).
            val interactions = remember { MutableInteractionSource() }
            val focused by interactions.collectIsFocusedAsState()
            Column(
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .then(
                        if (focused) {
                            Modifier.border(2.dp, SzufladaColors.Ink, RoundedCornerShape(8.dp))
                                .padding(2.dp)
                        } else {
                            Modifier
                        }
                    )
                    .mergeForA11y()
                    .selectable(
                        selected = selected,
                        interactionSource = interactions,
                        indication = null,
                        onClick = { onSelect(index) },
                        role = Role.Tab
                    )
                    .semantics { contentDescription = title; }
                    .padding(vertical = 12.dp)
                    // Podkreślenie rysowane na zakładce: `Box(fillMaxWidth)` wewnątrz
                    // przewijanego rzędu dostawał szerokość 0 i był niewidoczny.
                    .then(
                        if (selected) {
                            Modifier.drawBehind {
                                val stroke = 3.dp.toPx()
                                drawLine(
                                    color = SzufladaColors.Ink,
                                    start = Offset(0f, size.height - stroke / 2f),
                                    end = Offset(size.width, size.height - stroke / 2f),
                                    strokeWidth = stroke
                                )
                            }
                        } else {
                            Modifier
                        }
                    ),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    title,
                    // titleSmall, a nie titleMedium: przy czcionce 1,3 trzy pełne etykiety mieszczą się
                    // w rzędzie telefonu (wcześniej „Notatka PDF” wychodziła za krawędź).
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) SzufladaColors.Ink else SzufladaColors.InkMuted,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
fun QuoteCard(
    time: String?,
    text: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(SzufladaColors.Highlight)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(vertical = 12.dp)
    ) {
        Box(
            Modifier
                .width(3.dp)
                .heightIn(min = 40.dp)
                .background(SzufladaColors.Ink)
        )
        Column(Modifier.padding(start = 12.dp, end = 12.dp)) {
            if (time != null) {
                Text(
                    time,
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                    color = SzufladaColors.InkMuted
                )
                Spacer(Modifier.height(4.dp))
            }
            Text(text, style = MaterialTheme.typography.bodyLarge, color = SzufladaColors.Ink)
        }
    }
}

@Composable
fun DividerSoft(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(SzufladaColors.BorderSoft))
}

/**
 * Scala napisy dzieci w jeden węzeł semantyki. Bez tego kontener z `Modifier.clickable`
 * (np. wiersz listy) jest dla TalkBacka „przyciskiem bez nazwy”, a tekst obok czyta osobno.
 */
fun Modifier.mergeForA11y(): Modifier = this.semantics(mergeDescendants = true) {}
