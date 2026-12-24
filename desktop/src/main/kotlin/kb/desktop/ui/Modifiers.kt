package kb.desktop.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*

fun Modifier.onFocusChangedCompat(f: (Boolean) -> Unit): Modifier = onFocusChanged { f(it.isFocused) }

fun Modifier.onEnterKey(action: (() -> Unit)?): Modifier =
    if (action == null) this else onPreviewKeyEvent {
        if ((it.key == Key.Enter || it.key == Key.NumPadEnter) && it.type == KeyEventType.KeyDown) {
            action(); true
        } else false
    }
