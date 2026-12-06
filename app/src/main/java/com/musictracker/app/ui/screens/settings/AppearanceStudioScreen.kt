package com.musictracker.app.ui.screens.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musictracker.app.data.preferences.AccentPreset
import com.musictracker.app.data.preferences.AccentSource
import com.musictracker.app.data.preferences.AppearanceConfig
import com.musictracker.app.data.preferences.CardSurfaceStyle
import com.musictracker.app.data.preferences.CornerRoundness
import com.musictracker.app.data.preferences.FontPersonality
import com.musictracker.app.data.preferences.HomeSectionId
import com.musictracker.app.data.preferences.MotionFeel
import com.musictracker.app.data.preferences.NowTrackingStyle
import com.musictracker.app.data.preferences.VibePreset
import com.musictracker.app.ui.components.content.SheetCircleIconButton
import com.musictracker.app.ui.components.content.StandardMaterialCard
import com.musictracker.app.ui.components.glass.LiquidGlassSegmentedControl
import com.musictracker.app.ui.components.glass.LiquidGlassSlider
import com.musictracker.app.ui.components.glass.LiquidGlassSwitch
import com.musictracker.app.ui.components.glass.ScrollEdgeContainer
import com.musictracker.app.ui.components.glass.ScrollEdgeStyle
import com.musictracker.app.ui.components.motion.FidgetSpinArtwork
import com.musictracker.app.ui.components.motion.LiveEqualizerBars
import com.musictracker.app.ui.components.motion.RollingNumberText
import com.musictracker.app.ui.theme.CollectoHapticKind
import com.musictracker.app.ui.theme.LiquidGlassTheme
import com.musictracker.app.ui.theme.calmCrossfadeMs
import com.musictracker.app.ui.theme.rememberCollectoHaptic
import com.musictracker.app.ui.theme.rememberEffectiveMotionFeel
import com.musictracker.app.ui.theme.withTabularNumerals

@Composable
fun AppearanceStudioScreen(
    config: AppearanceConfig,
    onUpdateConfig: ((AppearanceConfig) -> AppearanceConfig) -> Unit,
    onApplyPreset: (VibePreset) -> Unit,
    onResetToDefaults: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LiquidGlassTheme.colors
    val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.contentBackground)
            .padding(top = statusBarTop + 12.dp)
    ) {
        // Top App Bar with unified circular Back & Reset buttons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            SheetCircleIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back to Settings",
                onClick = onBack
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Appearance Studio",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.labelPrimary
                )
                Text(
                    text = "Expressive, calm personalization",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary
                )
            }
            SheetCircleIconButton(
                icon = Icons.Rounded.RestartAlt,
                contentDescription = "Reset appearance to defaults",
                onClick = onResetToDefaults
            )
        }

        Spacer(modifier = Modifier.height(14.dp))

        // Sticky Live Preview Card
        Box(modifier = Modifier.padding(horizontal = 16.dp)) {
            StudioLivePreviewCard(config = config)
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Grouped Settings-style cards with soft top & bottom scroll edge effects
        ScrollEdgeContainer(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            topEdgeHeight = 28.dp,
            bottomEdgeHeight = navBarBottom + 36.dp,
            style = ScrollEdgeStyle.Soft,
            showTopEdge = true,
            showBottomEdge = true
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 16.dp, bottom = navBarBottom + 32.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                // 1. Vibe Presets (full-bleed edge-to-edge carousel)
                item(key = "studio_presets") {
                    StudioGroupTitle(text = "Vibe Presets")
                    Spacer(modifier = Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(VibePreset.entries, key = { it.name }) { preset ->
                            val isSelected = config.accentSource == preset.config.accentSource &&
                                config.accentPreset == preset.config.accentPreset &&
                                config.cardSurfaceStyle == preset.config.cardSurfaceStyle &&
                                config.fontPersonality == preset.config.fontPersonality &&
                                config.nowTrackingStyle == preset.config.nowTrackingStyle
                            val accentColor = Color(
                                if (colors.isDark) preset.config.accentPreset.darkArgb
                                else preset.config.accentPreset.lightArgb
                            )
                            val presetPadding = 14.dp
                            val presetInnerRadius = 6.dp
                            val presetOuterRadius = presetInnerRadius + presetPadding // 20.dp exact concentric
                            val shape = RoundedCornerShape(presetOuterRadius)
                            Column(
                                modifier = Modifier
                                    .width(158.dp)
                                    .clip(shape)
                                    .background(
                                        if (isSelected) accentColor.copy(alpha = 0.16f)
                                        else colors.standardCardFill
                                    )
                                    .border(
                                        width = if (isSelected) 1.5.dp else 1.dp,
                                        color = if (isSelected) accentColor else colors.standardCardBorder,
                                        shape = shape
                                    )
                                    .clickable { onApplyPreset(preset) }
                                    .padding(presetPadding)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(presetInnerRadius * 2)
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

            // 2. Color & Atmosphere (2x2 grid + centered swatch row / hue slider)
            item(key = "studio_color") {
                StudioGroupTitle(text = "Color & Atmosphere")
                Spacer(modifier = Modifier.height(10.dp))
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                    StandardMaterialCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        StudioOptionGrid(
                            columns = 2,
                            options = AccentSource.entries,
                            selected = config.accentSource,
                            labelFor = { it.label },
                            onSelect = { source -> onUpdateConfig { it.copy(accentSource = source) } }
                        )

                        if (config.accentSource == AccentSource.PRESET) {
                            Spacer(modifier = Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                AccentPreset.entries.forEach { preset ->
                                    val swatchColor = Color(
                                        if (colors.isDark) preset.darkArgb else preset.lightArgb
                                    )
                                    val selected = config.accentPreset == preset
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                onUpdateConfig {
                                                    it.copy(
                                                        accentSource = AccentSource.PRESET,
                                                        accentPreset = preset
                                                    )
                                                }
                                            }
                                            .padding(vertical = 4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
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
                                                    tint = colors.onProminent,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) colors.labelPrimary else colors.labelTertiary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        if (config.accentSource == AccentSource.CUSTOM_HUE) {
                            Spacer(modifier = Modifier.height(12.dp))
                            val hueSpectrumBrush = remember(colors.isDark) {
                                val saturation = if (colors.isDark) 0.78f else 0.85f
                                val brightness = if (colors.isDark) 0.96f else 0.88f
                                Brush.horizontalGradient(
                                    colors = List(13) { step ->
                                        Color.hsv(
                                            hue = (step * 30f).coerceAtMost(360f),
                                            saturation = saturation,
                                            value = brightness
                                        )
                                    }
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(colors.accentBlue)
                                )
                                LiquidGlassSlider(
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
                                    trackBrush = hueSpectrumBrush,
                                    activeTrackColor = colors.accentBlue,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // 3. Card Surface & Corner Roundness (2x2 + 3-segment control)
            item(key = "studio_surface") {
                StudioGroupTitle(text = "Card Surface & Roundness")
                Spacer(modifier = Modifier.height(10.dp))
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                    StandardMaterialCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        StudioOptionGrid(
                            columns = 2,
                            options = CardSurfaceStyle.entries,
                            selected = config.cardSurfaceStyle,
                            labelFor = { it.label },
                            onSelect = { style -> onUpdateConfig { it.copy(cardSurfaceStyle = style) } }
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        LiquidGlassSegmentedControl(
                            options = CornerRoundness.entries,
                            selectedOption = config.cornerRoundness,
                            onOptionSelected = { r -> onUpdateConfig { it.copy(cornerRoundness = r) } },
                            labelProvider = { it.label }
                        )
                    }
                }
            }

            // 4. Typography (2x2 elegant cards previewed in their own font)
            item(key = "studio_typography") {
                StudioGroupTitle(text = "Typography")
                Spacer(modifier = Modifier.height(10.dp))
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                    StandardMaterialCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        val rows = FontPersonality.entries.chunked(2)
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            rows.forEach { rowItems ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    rowItems.forEach { font ->
                                        val isSelected = config.fontPersonality == font
                                        val tileShape = RoundedCornerShape(14.dp)
                                        val previewFamily = when (font) {
                                            FontPersonality.EDITORIAL_SERIF, FontPersonality.LINER_NOTES -> FontFamily.Serif
                                            else -> FontFamily.SansSerif
                                        }
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .clip(tileShape)
                                                .background(
                                                    if (isSelected) colors.accentBlue
                                                    else colors.standardCardElevatedFill
                                                )
                                                .border(
                                                    width = 1.dp,
                                                    color = if (isSelected) colors.accentBlue else colors.standardCardBorder,
                                                    shape = tileShape
                                                )
                                                .clickable {
                                                    onUpdateConfig { it.copy(fontPersonality = font) }
                                                }
                                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                        ) {
                                            Text(
                                                text = font.label,
                                                style = MaterialTheme.typography.titleSmall.copy(
                                                    fontFamily = previewFamily,
                                                    fontWeight = FontWeight.SemiBold
                                                ),
                                                color = if (isSelected) colors.onProminent else colors.labelPrimary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = font.subtitle,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (isSelected) colors.onProminent.copy(alpha = 0.80f) else colors.labelSecondary,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Now Tracking Style (3-segment control)
            item(key = "studio_now_tracking") {
                StudioGroupTitle(text = "Now Tracking Style")
                Spacer(modifier = Modifier.height(10.dp))
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                    StandardMaterialCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        LiquidGlassSegmentedControl(
                            options = NowTrackingStyle.entries,
                            selectedOption = config.nowTrackingStyle,
                            onOptionSelected = { style -> onUpdateConfig { it.copy(nowTrackingStyle = style) } },
                            labelProvider = { it.label }
                        )
                    }
                }
            }

            // 6. Motion & Feel (3-col selector + Tactile Haptics + Fidget Feel Tester)
            item(key = "studio_motion_feel") {
                val haptic = rememberCollectoHaptic()
                var fidgetSpins by remember { mutableIntStateOf(0) }

                StudioGroupTitle(text = "Motion & Feel")
                Spacer(modifier = Modifier.height(10.dp))
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
                    StandardMaterialCard(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(14.dp)
                    ) {
                        StudioOptionGrid(
                            columns = 3,
                            options = MotionFeel.entries,
                            selected = config.motionFeel,
                            labelFor = { it.label },
                            onSelect = { feel ->
                                onUpdateConfig { it.copy(motionFeel = feel) }
                                haptic(CollectoHapticKind.TICK)
                            }
                        )

                        Spacer(modifier = Modifier.height(14.dp))
                        HorizontalDivider(color = colors.standardCardBorder.copy(alpha = 0.5f))
                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Tactile Haptics",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.labelPrimary
                                )
                                Text(
                                    text = "Subtle ticks and pops on taps and spins",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.labelSecondary
                                )
                            }
                            LiquidGlassSwitch(
                                checked = config.tactileHapticsEnabled,
                                onCheckedChange = { enabled ->
                                    onUpdateConfig { it.copy(tactileHapticsEnabled = enabled) }
                                }
                            )
                        }

                        Spacer(modifier = Modifier.height(12.dp))
                        HorizontalDivider(color = colors.standardCardBorder.copy(alpha = 0.5f))
                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            FidgetSpinArtwork(
                                onSpinTriggered = { fidgetSpins += 1 }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(colors.accentBlue.copy(alpha = 0.18f))
                                        .border(1.5.dp, colors.accentBlue, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Album,
                                        contentDescription = "Fidget feel tester disc",
                                        tint = colors.accentBlue,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Fidget Feel Tester",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.labelPrimary
                                )
                                Text(
                                    text = "Tap or flick the disc to feel the motion",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.labelSecondary
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(colors.standardCardElevatedFill)
                                    .border(1.dp, colors.standardCardBorder, CircleShape)
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                RollingNumberText(
                                    text = "$fidgetSpins",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = colors.accentBlue
                                )
                            }
                        }
                    }
                }
            }

            // 6. Home Layout Customizer
            item(key = "studio_home_layout") {
                StudioGroupTitle(text = "Home Layout")
                Spacer(modifier = Modifier.height(10.dp))
                Box(modifier = Modifier.padding(horizontal = 16.dp)) {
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
        }
        }
    }
}

@Composable
private fun <T> StudioOptionGrid(
    columns: Int,
    options: List<T>,
    selected: T,
    labelFor: (T) -> String,
    onSelect: (T) -> Unit
) {
    val colors = LiquidGlassTheme.colors
    val rows = options.chunked(columns)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowItems ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                rowItems.forEach { item ->
                    val isSelected = item == selected
                    val shape = RoundedCornerShape(14.dp)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(shape)
                            .background(
                                if (isSelected) colors.accentBlue
                                else colors.standardCardElevatedFill
                            )
                            .border(
                                width = 1.dp,
                                color = if (isSelected) colors.accentBlue else colors.standardCardBorder,
                                shape = shape
                            )
                            .clickable { onSelect(item) }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = labelFor(item),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isSelected) colors.onProminent else colors.labelPrimary,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioLivePreviewCard(config: AppearanceConfig) {
    val colors = LiquidGlassTheme.colors
    val feel = rememberEffectiveMotionFeel()
    val previewPadding = 12.dp
    val previewInnerRadius = (config.cornerRoundness.cardRadiusDp.dp - previewPadding).coerceAtLeast(8.dp)
    val previewOuterRadius = previewInnerRadius + previewPadding // exact concentric: outerRadius = innerRadius + padding

    StandardMaterialCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(previewOuterRadius),
        contentPadding = PaddingValues(previewPadding)
    ) {
        AnimatedContent(
            targetState = config.nowTrackingStyle,
            transitionSpec = {
                val durationMs = calmCrossfadeMs(feel)
                fadeIn(tween(durationMs)) togetherWith fadeOut(tween(durationMs))
            },
            label = "studio_live_preview_style"
        ) { style ->
            when (style) {
                NowTrackingStyle.EXPANDED_ARTWORK -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(previewInnerRadius))
                                .background(colors.accentBlue.copy(alpha = 0.22f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = colors.accentBlue,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Text(
                            text = "Midnight City",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.labelPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LiveEqualizerBars(
                                isPlaying = true,
                                color = colors.accentGreen
                            )
                            Text(
                                text = "M83 · 2:14",
                                style = MaterialTheme.typography.bodySmall.withTabularNumerals(),
                                color = colors.accentBlue
                            )
                        }
                    }
                }

                NowTrackingStyle.CLASSIC_COMPACT,
                NowTrackingStyle.MINIMAL_PILL -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (style == NowTrackingStyle.MINIMAL_PILL) 34.dp else 42.dp)
                                .clip(RoundedCornerShape(previewInnerRadius))
                                .background(colors.accentBlue.copy(alpha = 0.20f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = colors.accentBlue,
                                modifier = Modifier.size(20.dp)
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            LiveEqualizerBars(
                                isPlaying = true,
                                color = colors.accentGreen
                            )
                            Text(
                                text = "2:14",
                                style = MaterialTheme.typography.labelLarge.withTabularNumerals(),
                                fontWeight = FontWeight.SemiBold,
                                color = colors.accentBlue
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioGroupTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.SemiBold,
        color = LiquidGlassTheme.colors.labelPrimary,
        modifier = Modifier.padding(horizontal = 20.dp)
    )
}
