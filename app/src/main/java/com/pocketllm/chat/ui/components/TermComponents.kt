package com.pocketllm.chat.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.pocketllm.chat.ui.theme.Term
import com.pocketllm.chat.ui.theme.TermType
import kotlinx.coroutines.delay

/** Horizontal space reserved for the prompt glyph; message text and composer input share this column. */
val PromptGutter = 20.dp

private val TokenShape = RoundedCornerShape(3.dp)

/** Hard on/off block cursor, like a real terminal (no fade). */
@Composable
fun BlinkingCursor(
    modifier: Modifier = Modifier,
    color: Color = Term.colors.accent
) {
    val transition = rememberInfiniteTransition(label = "cursor")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "cursorPhase"
    )
    Box(
        modifier
            .size(width = 8.dp, height = 16.dp)
            .graphicsLayer { alpha = if (phase < 0.5f) 1f else 0f }
            .background(color)
    )
}

/** ASCII spinner: | / - \ */
@Composable
fun TermSpinner(
    color: Color = Term.colors.accent,
    style: TextStyle = TermType.smallStrong
) {
    val frames = "|/-\\"
    var index by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(110)
            index = (index + 1) % frames.length
        }
    }
    Text(text = frames[index].toString(), style = style, color = color)
}

/** Bracketed text action, e.g. [複製]. */
@Composable
fun TermTextAction(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    color: Color = Term.colors.dim
) {
    val c = Term.colors
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(2.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 32.dp)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "[$label]",
            style = TermType.small,
            color = if (enabled) color else c.faint
        )
    }
}

/** Selectable token. Selected state is inverse video (amber block). */
@Composable
fun TermToken(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val c = Term.colors
    Box(
        modifier = modifier
            .clip(TokenShape)
            .background(if (selected) c.accent else Color.Transparent)
            .border(1.dp, if (selected) c.accent else c.line, TokenShape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            style = if (selected) TermType.smallStrong else TermType.small,
            color = if (selected) c.onAccent else c.text,
            maxLines = 1
        )
    }
}

@Composable
fun TermButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    filled: Boolean = false,
    enabled: Boolean = true,
    loading: Boolean = false
) {
    val c = Term.colors
    val active = enabled && !loading
    val container = when {
        filled && enabled -> c.accent
        filled -> c.raised
        else -> Color.Transparent
    }
    val borderColor = when {
        filled && enabled -> c.accent
        filled -> c.raised
        else -> c.line
    }
    val content = when {
        !enabled -> c.faint
        filled -> c.onAccent
        else -> c.text
    }
    Row(
        modifier = modifier
            .height(44.dp)
            .clip(TokenShape)
            .background(container)
            .border(1.dp, borderColor, TokenShape)
            .clickable(enabled = active, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center
    ) {
        if (loading) {
            TermSpinner(color = content, style = TermType.bodyStrong)
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text, style = TermType.bodyStrong, color = content, maxLines = 1)
    }
}
