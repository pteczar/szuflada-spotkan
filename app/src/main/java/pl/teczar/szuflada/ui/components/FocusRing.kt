package pl.teczar.szuflada.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import pl.teczar.szuflada.ui.theme.SzufladaColors

/**
 * Obwódka fokusu dla klawiatury i D-pada. Bez niej na e-inku nie widać, który wiersz jest
 * wybrany — Enter otwierał spotkanie „znikąd”. Ramka jest w atramencie (kontrast 12:1 na
 * papierze), więc działa też bez koloru.
 */
fun Modifier.focusRing(shape: Shape = RoundedCornerShape(8.dp)): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    this
        .onFocusChanged { focused = it.isFocused }
        .then(
            if (focused) {
                Modifier.border(2.dp, SzufladaColors.Ink, shape).padding(2.dp)
            } else {
                Modifier
            }
        )
}
