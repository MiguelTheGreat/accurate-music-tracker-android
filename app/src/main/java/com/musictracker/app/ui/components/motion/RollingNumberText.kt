package com.musictracker.app.ui.components.motion

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import com.musictracker.app.data.preferences.MotionFeel
import com.musictracker.app.ui.theme.rememberEffectiveMotionFeel
import com.musictracker.app.ui.theme.withTabularNumerals

/**
 * Displays numeric strings with tabular numerals and smooth per-digit vertical rolling transitions.
 *
 * In [MotionFeel.REDUCED], renders a single plain [Text] with zero animation overhead.
 * When animating, merges semantics onto the outer [Row] with [AnnotatedString] so accessibility
 * services and Compose UI tests (`assertTextContains` / `assertTextEquals`) see the complete text.
 */
@Composable
fun RollingNumberText(
    text: String,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    maxLines: Int = 1
) {
    val effectiveFeel = rememberEffectiveMotionFeel()
    val tabularStyle = style.withTabularNumerals()

    if (effectiveFeel == MotionFeel.REDUCED) {
        Text(
            text = text,
            style = tabularStyle,
            color = color,
            maxLines = maxLines,
            modifier = modifier
        )
        return
    }

    val durationMs = when (effectiveFeel) {
        MotionFeel.EXPRESSIVE -> 220
        MotionFeel.SUBTLE -> 160
        MotionFeel.REDUCED -> 0
    }

    Row(
        modifier = modifier.clearAndSetSemantics {
            this.text = AnnotatedString(text)
        },
        verticalAlignment = Alignment.CenterVertically
    ) {
        text.forEach { char ->
            if (char.isDigit()) {
                AnimatedContent(
                    targetState = char,
                    transitionSpec = {
                        val enter = slideInVertically(
                            animationSpec = tween(durationMillis = durationMs),
                            initialOffsetY = { height -> height / 2 }
                        ) + fadeIn(animationSpec = tween(durationMillis = durationMs))
                        val exit = slideOutVertically(
                            animationSpec = tween(durationMillis = durationMs),
                            targetOffsetY = { height -> -height / 2 }
                        ) + fadeOut(animationSpec = tween(durationMillis = durationMs))
                        enter togetherWith exit
                    },
                    label = "rolling_digit"
                ) { targetChar ->
                    Text(
                        text = targetChar.toString(),
                        style = tabularStyle,
                        color = color,
                        maxLines = maxLines
                    )
                }
            } else {
                Text(
                    text = char.toString(),
                    style = tabularStyle,
                    color = color,
                    maxLines = maxLines
                )
            }
        }
    }
}
