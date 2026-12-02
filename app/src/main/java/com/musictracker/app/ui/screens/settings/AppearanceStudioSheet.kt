package com.musictracker.app.ui.screens.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musictracker.app.data.preferences.AccentPreset
import com.musictracker.app.data.preferences.AccentSource
import com.musictracker.app.data.preferences.AppearanceConfig
import com.musictracker.app.data.preferences.CardSurfaceStyle
import com.musictracker.app.data.preferences.CornerRoundness
import com.musictracker.app.data.preferences.FontPersonality
import com.musictracker.app.data.preferences.HomeSectionId
import com.musictracker.app.data.preferences.NowTrackingStyle
import com.musictracker.app.data.preferences.VibePreset
import com.musictracker.app.ui.components.content.StandardMaterialCard
import com.musictracker.app.ui.components.glass.LiquidGlassButton
import com.musictracker.app.ui.components.glass.LiquidGlassChip
import com.musictracker.app.ui.components.glass.LiquidGlassSheet
import com.musictracker.app.ui.components.glass.LiquidGlassVariant
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.withTabularNumerals

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppearanceStudioSheet(
    config: AppearanceConfig,
    onUpdateConfig: ((AppearanceConfig) -> AppearanceConfig) -> Unit,
    onApplyPreset: (VibePreset) -> Unit,
    onResetToDefaults: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color.Transparent,
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) }
    ) {
        LiquidGlassSheet(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.90f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
            ) {
                // Header (padded)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Appearance Studio",
                            style = MaterialTheme.typography.headlineSmall,
                            color = colors.labelPrimary
                        )
                        Text(
                            text = "Expressive, calm personalization",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.labelSecondary
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onResetToDefaults) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = "Reset appearance to defaults",
                                tint = colors.labelSecondary
                            )
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Close Appearance Studio",
                                tint = colors.labelSecondary
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                // Sticky Live Preview Card (padded)
                Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                    StudioLivePreviewCard(config = config)
                }

                Spacer(modifier = Modifier.height(14.dp))
                HorizontalDivider(
                    color = colors.standardCardBorder,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )

                // Smooth, edge-to-edge LazyColumn so horizontal rows never clip at padded borders
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(top = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    // 1. Vibe Presets (edge-to-edge LazyRow)
                    item(key = "studio_presets") {
                        StudioSectionHeader(title = "Vibe Presets")
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            items(VibePreset.entries, key = { it.name }) { preset ->
                                val isSelected = config.accentSource == preset.config.accentSource &&
                                    config.accentPreset == preset.config.accentPreset &&
                                    config.cardSurfaceStyle == preset.config.cardSurfaceStyle &&
                                    config.fontPersonality == preset.config.fontPersonality &&
                                    config.nowTrackingStyle == preset.config.nowTrackingStyle
                                val chipShape = RoundedCornerShape(16.dp)
                                val accentColor = Color(
                                    if (colors.isDark) preset.config.accentPreset.darkArgb
                                    else preset.config.accentPreset.lightArgb
                                )
                                Column(
                                    modifier = Modifier
                                        .width(152.dp)
                                        .clip(chipShape)
                                        .background(
                                            if (isSelected) accentColor.copy(alpha = 0.16f)
                                            else colors.standardCardFill
                                        )
                                        .border(
                                            width = if (isSelected) 1.5.dp else 1.dp,
                                            color = if (isSelected) accentColor else colors.standardCardBorder,
                                            shape = chipShape
                                        )
                                        .clickable { onApplyPreset(preset) }
                                        .padding(14.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(10.dp)
                                                .clip(CircleShape)
                                                .background(accentColor)
                                        )
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = colors.labelPrimary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = preset.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.labelSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // 2. Color & Atmosphere
                    item(key = "studio_color") {
                        StudioSectionHeader(title = "Color & Atmosphere")
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(AccentSource.entries, key = { it.name }) { source ->
                                LiquidGlassChip(
                                    label = source.label,
                                    selected = config.accentSource == source,
                                    onClick = {
                                        onUpdateConfig { it.copy(accentSource = source) }
                                    }
                                )
                            }
                        }

                        if (config.accentSource == AccentSource.PRESET) {
                            Spacer(modifier = Modifier.height(14.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 20.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                items(AccentPreset.entries, key = { it.name }) { preset ->
                                    val swatchColor = Color(
                                        if (colors.isDark) preset.darkArgb else preset.lightArgb
                                    )
                                    val selected = config.accentPreset == preset
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                onUpdateConfig {
                                                    it.copy(
                                                        accentSource = AccentSource.PRESET,
                                                        accentPreset = preset
                                                    )
                                                }
                                            }
                                            .padding(horizontal = 6.dp, vertical = 4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(CircleShape)
                                                .background(swatchColor)
                                                .border(
                                                    width = if (selected) 2.5.dp else 1.dp,
                                                    color = if (selected) colors.labelPrimary else Color.Transparent,
                                                    shape = CircleShape
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (selected) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Check,
                                                    contentDescription = preset.label,
                                                    tint = Color.White,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(5.dp))
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) colors.labelPrimary else colors.labelTertiary
                                        )
                                    }
                                }
                            }
                        }

                        if (config.accentSource == AccentSource.CUSTOM_HUE) {
                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(colors.accentBlue)
                                )
                                Slider(
                                    value = config.customHueDegrees,
                                    onValueChange = { hue ->
                                        onUpdateConfig {
                                            it.copy(
                                                accentSource = AccentSource.CUSTOM_HUE,
                                                customHueDegrees = hue
                                            )
                                        }
                                    },
                                    valueRange = 0f..360f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = colors.accentBlue,
                                        activeTrackColor = colors.accentBlue
                                    ),
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // 3. Card Surface & Corner Roundness
                    item(key = "studio_surface") {
                        StudioSectionHeader(title = "Card Surface & Roundness")
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(CardSurfaceStyle.entries, key = { it.name }) { style ->
                                LiquidGlassChip(
                                    label = style.label,
                                    selected = config.cardSurfaceStyle == style,
                                    onClick = {
                                        onUpdateConfig { it.copy(cardSurfaceStyle = style) }
                                    }
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(CornerRoundness.entries, key = { it.name }) { roundness ->
                                LiquidGlassChip(
                                    label = roundness.label,
                                    selected = config.cornerRoundness == roundness,
                                    onClick = {
                                        onUpdateConfig { it.copy(cornerRoundness = roundness) }
                                    }
                                )
                            }
                        }
                    }

                    // 4. Typography Personality
                    item(key = "studio_typography") {
                        StudioSectionHeader(title = "Typography")
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(FontPersonality.entries, key = { it.name }) { font ->
                                LiquidGlassChip(
                                    label = font.label,
                                    selected = config.fontPersonality == font,
                                    onClick = {
                                        onUpdateConfig { it.copy(fontPersonality = font) }
                                    }
                                )
                            }
                        }
                    }

                    // 5. Now Tracking Style
                    item(key = "studio_now_tracking") {
                        StudioSectionHeader(title = "Now Tracking Style")
                        Spacer(modifier = Modifier.height(10.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(NowTrackingStyle.entries, key = { it.name }) { style ->
                                LiquidGlassChip(
                                    label = style.label,
                                    selected = config.nowTrackingStyle == style,
                                    onClick = {
                                        onUpdateConfig { it.copy(nowTrackingStyle = style) }
                                    }
                                )
                            }
                        }
                    }

                    // 6. Home Layout Customizer
                    item(key = "studio_home_layout") {
                        StudioSectionHeader(title = "Home Layout")
                        Spacer(modifier = Modifier.height(10.dp))
                        Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                            StandardMaterialCard(
                                modifier = Modifier.fillMaxWidth(),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                val order = config.homeSectionOrder
                                order.forEachIndexed { index, section ->
                                    val isVisible = section !in config.hiddenHomeSections
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = section.label,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = if (isVisible) colors.labelPrimary else colors.labelTertiary,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        IconButton(
                                            onClick = {
                                                if (index > 0) {
                                                    val next = order.toMutableList()
                                                    val item = next.removeAt(index)
                                                    next.add(index - 1, item)
                                                    onUpdateConfig { it.copy(homeSectionOrder = next) }
                                                }
                                            },
                                            enabled = index > 0
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ArrowUpward,
                                                contentDescription = "Move ${section.label} up",
                                                tint = if (index > 0) colors.labelSecondary else colors.labelTertiary.copy(alpha = 0.3f),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                if (index < order.lastIndex) {
                                                    val next = order.toMutableList()
                                                    val item = next.removeAt(index)
                                                    next.add(index + 1, item)
                                                    onUpdateConfig { it.copy(homeSectionOrder = next) }
                                                }
                                            },
                                            enabled = index < order.lastIndex
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ArrowDownward,
                                                contentDescription = "Move ${section.label} down",
                                                tint = if (index < order.lastIndex) colors.labelSecondary else colors.labelTertiary.copy(alpha = 0.3f),
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                onUpdateConfig { current ->
                                                    val nextHidden = current.hiddenHomeSections.toMutableSet()
                                                    if (section in nextHidden) {
                                                        nextHidden.remove(section)
                                                    } else if (nextHidden.size < HomeSectionId.entries.size - 1) {
                                                        nextHidden.add(section)
                                                    }
                                                    current.copy(hiddenHomeSections = nextHidden)
                                                }
                                            }
                                        ) {
                                            Icon(
                                                imageVector = if (isVisible) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                                                contentDescription = if (isVisible) "Hide ${section.label}" else "Show ${section.label}",
                                                tint = if (isVisible) colors.accentBlue else colors.labelTertiary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                    if (index < order.lastIndex) {
                                        HorizontalDivider(color = colors.standardCardBorder.copy(alpha = 0.5f))
                                    }
                                }
                            }
                        }
                    }

                    item(key = "studio_done") {
                        Box(modifier = Modifier.padding(horizontal = 20.dp)) {
                            LiquidGlassButton(
                                onClick = onDismiss,
                                variant = LiquidGlassVariant.Prominent,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Done",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.onProminent
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioLivePreviewCard(config: AppearanceConfig) {
    val colors = LiquidGlassTheme.colors
    StandardMaterialCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(if (config.nowTrackingStyle == NowTrackingStyle.EXPANDED_ARTWORK) 50.dp else 40.dp)
                    .clip(RoundedCornerShape((config.cornerRoundness.cardRadiusDp * 0.55f).dp))
                    .background(colors.accentBlue.copy(alpha = 0.20f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = colors.accentBlue,
                    modifier = Modifier.size(22.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Midnight City",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.labelPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "M83 · Hurry Up, We're Dreaming",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "2:14",
                style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                fontWeight = FontWeight.SemiBold,
                color = colors.accentBlue
            )
        }
    }
}

@Composable
private fun StudioSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = LiquidGlassTheme.colors.labelSecondary,
        modifier = Modifier.padding(horizontal = 20.dp)
    )
}
