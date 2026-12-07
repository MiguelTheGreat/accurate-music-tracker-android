package com.musictracker.app.ui.components.glass

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.musictracker.app.ui.theme.LiquidGlassShapes
import com.musictracker.app.ui.theme.LiquidGlassTheme

/**
 * Capsule frosted glass pill chip. Selected state renders as 22% Color-Tinted Glass
 * (falling back to solid fill in Reduced Transparency / High Contrast), and nested chips
 * inside glass cards or sheets automatically render as Lifted Nested Glass.
 */
@Composable
fun LiquidGlassChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    tintColor: Color? = null
) {
    val colors = LiquidGlassTheme.colors
    val accessibility = LiquidGlassTheme.accessibility
    val isNested = LocalInsideLiquidGlass.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val variant = if (selected) LiquidGlassVariant.Prominent else LiquidGlassVariant.Regular
    val resolvedTint = if (selected) (tintColor ?: colors.accentBlue) else tintColor
    val isSolidSelected = selected && (accessibility.reduceTransparency || accessibility.highContrast)

    val contentTint = when {
        isSolidSelected -> colors.onProminent
        selected && isNested -> {
            if ((tintColor ?: colors.accentBlue).luminance() > 0.52f) Color(0xFF111318) else Color.White
        }
        selected -> if (colors.isDark) Color.White else colors.labelPrimary
        else -> colors.labelPrimary
    }

    LiquidGlassSurface(
        modifier = modifier
            .clip(LiquidGlassShapes.Capsule)
            .liquidBounce(pressed = isPressed, shape = LiquidGlassShapes.Capsule)
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick
            ),
        variant = variant,
        shape = LiquidGlassShapes.Capsule,
        interactive = true,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        tintColor = resolvedTint
    ) {
        Row(
            modifier = Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = contentTint,
                    modifier = Modifier.size(16.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    platformStyle = androidx.compose.ui.text.PlatformTextStyle(includeFontPadding = false)
                ),
                color = contentTint,
                maxLines = 1
            )
        }
    }
}
