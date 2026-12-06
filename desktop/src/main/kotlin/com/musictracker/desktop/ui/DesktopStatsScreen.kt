package com.musictracker.desktop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musictracker.app.domain.model.StatsTimeframe
import com.musictracker.desktop.tracking.DesktopTrackingController
import com.musictracker.desktop.ui.glass.DesktopGlassSurface
import com.musictracker.desktop.ui.glass.DesktopGlassVariant
import com.musictracker.desktop.ui.motion.DesktopMotionSpecs
import com.musictracker.desktop.ui.motion.DesktopRollingNumberText
import com.musictracker.desktop.ui.motion.desktopTactileBounce

private enum class StatsTab(val label: String) {
    TRACKS("Tracks"),
    ARTISTS("Artists"),
    ALBUMS("Albums"),
    GENRES("Genres")
}

@Composable
fun DesktopStatsScreen(
    controller: DesktopTrackingController,
    modifier: Modifier = Modifier
) {
    val colors = DesktopTheme.colors
    val dataVersion by controller.database.dataVersion.collectAsState()
    var timeframe by remember { mutableStateOf(StatsTimeframe.SEVEN_DAYS) }
    var selectedTab by remember { mutableStateOf(StatsTab.TRACKS) }

    val summary = remember(dataVersion, timeframe) { controller.database.getSummary(timeframe) }
    val rhythm = remember(dataVersion, timeframe) { controller.database.getHourlyRhythm(timeframe) }
    val topTracks = remember(dataVersion, timeframe) { controller.database.getTopTracks(timeframe, limit = 30) }
    val topArtists = remember(dataVersion, timeframe) { controller.database.getTopArtists(timeframe, limit = 30) }
    val topAlbums = remember(dataVersion, timeframe) { controller.database.getTopAlbums(timeframe, limit = 30) }
    val topGenres = remember(dataVersion, timeframe) { controller.database.getTopGenres(timeframe, limit = 20) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Stats",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = colors.labelPrimary
                    )
                    DesktopRollingNumberText(
                        text = "${formatDurationHuman(summary.totalListenedMs)} across ${summary.playCount} plays",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.labelTertiary
                    )
                }

                DesktopGlassSurface(
                    shape = RoundedCornerShape(14.dp),
                    variant = DesktopGlassVariant.REGULAR
                ) {
                    Row(
                        modifier = Modifier.padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        val items = listOf(
                            StatsTimeframe.TODAY to "Today",
                            StatsTimeframe.SEVEN_DAYS to "7D",
                            StatsTimeframe.THIRTY_DAYS to "30D",
                            StatsTimeframe.ALL_TIME to "All Time"
                        )
                        for ((tf, label) in items) {
                            val selected = tf == timeframe
                            if (selected) {
                                DesktopGlassSurface(
                                    modifier = Modifier
                                        .desktopTactileBounce()
                                        .clickable { timeframe = tf },
                                    shape = RoundedCornerShape(10.dp),
                                    tintColor = colors.accent
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.accent,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            } else {
                                Box(
                                    modifier = Modifier
                                        .desktopTactileBounce()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { timeframe = tf }
                                        .padding(horizontal = 12.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Normal,
                                        color = colors.labelSecondary
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            ListeningRhythmChart(hourlyMs = rhythm)
        }

        item {
            DesktopGlassSurface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                variant = DesktopGlassVariant.REGULAR
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (tab in StatsTab.entries) {
                        val selected = tab == selectedTab
                        if (selected) {
                            DesktopGlassSurface(
                                modifier = Modifier
                                    .weight(1f)
                                    .desktopTactileBounce()
                                    .clickable { selectedTab = tab },
                                shape = RoundedCornerShape(10.dp),
                                tintColor = colors.accent
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = tab.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.accent
                                    )
                                }
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .desktopTactileBounce()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { selectedTab = tab }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = tab.label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Normal,
                                    color = colors.labelSecondary
                                )
                            }
                        }
                    }
                }
            }
        }

        when (selectedTab) {
            StatsTab.TRACKS -> {
                if (topTracks.isEmpty()) {
                    item { EmptyStatsCard("No tracks recorded in this timeframe yet.") }
                } else {
                    val maxMs = topTracks.maxOf { it.totalListenedMs }.coerceAtLeast(1L)
                    itemsIndexed(topTracks, key = { _, t -> t.trackId }) { idx, track ->
                        RankedStatRow(
                            rank = idx + 1,
                            title = track.title,
                            subtitle = if (track.album.isNotBlank()) "${track.artist} • ${track.album}" else track.artist,
                            valueText = formatDurationHuman(track.totalListenedMs),
                            metaText = "${track.playCount} plays",
                            fraction = track.totalListenedMs.toFloat() / maxMs.toFloat(),
                            artworkPath = track.artworkUri
                        )
                    }
                }
            }

            StatsTab.ARTISTS -> {
                if (topArtists.isEmpty()) {
                    item { EmptyStatsCard("No artists recorded in this timeframe yet.") }
                } else {
                    val maxMs = topArtists.maxOf { it.totalListenedMs }.coerceAtLeast(1L)
                    itemsIndexed(topArtists, key = { _, a -> a.artist }) { idx, artist ->
                        RankedStatRow(
                            rank = idx + 1,
                            title = artist.artist,
                            subtitle = "${artist.uniqueTrackCount} unique tracks",
                            valueText = formatDurationHuman(artist.totalListenedMs),
                            metaText = "${artist.playCount} plays",
                            fraction = artist.totalListenedMs.toFloat() / maxMs.toFloat()
                        )
                    }
                }
            }

            StatsTab.ALBUMS -> {
                if (topAlbums.isEmpty()) {
                    item { EmptyStatsCard("No albums recorded in this timeframe yet.") }
                } else {
                    val maxMs = topAlbums.maxOf { it.totalListenedMs }.coerceAtLeast(1L)
                    itemsIndexed(topAlbums, key = { _, a -> "${a.artist}::${a.album}" }) { idx, album ->
                        RankedStatRow(
                            rank = idx + 1,
                            title = album.album,
                            subtitle = "${album.artist} • ${album.uniqueTrackCount} tracks",
                            valueText = formatDurationHuman(album.totalListenedMs),
                            metaText = "${album.playCount} plays",
                            fraction = album.totalListenedMs.toFloat() / maxMs.toFloat(),
                            artworkPath = album.artworkUri
                        )
                    }
                }
            }

            StatsTab.GENRES -> {
                if (topGenres.isEmpty()) {
                    item { EmptyStatsCard("No genre tags recorded yet. Sync with Collecto Android or import tagged listens.") }
                } else {
                    val maxMs = topGenres.maxOf { it.totalListenedMs }.coerceAtLeast(1L)
                    itemsIndexed(topGenres, key = { _, g -> g.genre }) { idx, genre ->
                        RankedStatRow(
                            rank = idx + 1,
                            title = genre.genre,
                            subtitle = "${genre.uniqueArtistCount} artists",
                            valueText = formatDurationHuman(genre.totalListenedMs),
                            metaText = "${genre.playCount} plays",
                            fraction = genre.totalListenedMs.toFloat() / maxMs.toFloat()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ListeningRhythmChart(hourlyMs: List<Long>) {
    val colors = DesktopTheme.colors
    val maxVal = (hourlyMs.maxOrNull() ?: 0L).coerceAtLeast(1L)
    val animatedRatios = List(24) { h ->
        val value = hourlyMs.getOrElse(h) { 0L }
        val targetRatio = (value.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
        animateFloatAsState(
            targetValue = targetRatio,
            animationSpec = DesktopMotionSpecs.BarSpring,
            label = "rhythmBar_$h"
        ).value
    }

    DesktopGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        variant = DesktopGlassVariant.REGULAR
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "24-Hour Listening Rhythm",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.labelPrimary
            )

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp)
            ) {
                val count = 24
                val gap = 6f
                val barWidth = ((size.width - gap * (count - 1)) / count).coerceAtLeast(2f)
                for (h in 0 until count) {
                    val value = hourlyMs.getOrElse(h) { 0L }
                    val ratio = animatedRatios[h]
                    val barHeight = (size.height * ratio).coerceAtLeast(if (value > 0L) 6f else 3f)
                    val left = h * (barWidth + gap)
                    val top = size.height - barHeight
                    drawRoundRect(
                        color = if (value > 0L) colors.accent else colors.controlTrackFill,
                        topLeft = Offset(left, top),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(4f, 4f)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("00:00", "06:00", "12:00", "18:00", "23:00").forEach { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.labelTertiary
                    )
                }
            }
        }
    }
}

@Composable
private fun RankedStatRow(
    rank: Int,
    title: String,
    subtitle: String,
    valueText: String,
    metaText: String,
    fraction: Float,
    artworkPath: String? = null
) {
    val colors = DesktopTheme.colors
    val animatedFraction by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = DesktopMotionSpecs.BarSpring,
        label = "rankedBarFraction"
    )
    DesktopGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        variant = DesktopGlassVariant.REGULAR
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            DesktopGlassSurface(
                modifier = Modifier.width(38.dp),
                shape = RoundedCornerShape(10.dp),
                tintColor = if (rank <= 3) colors.accent else null
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "#$rank",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (rank <= 3) colors.accent else colors.labelSecondary
                    )
                }
            }
            if (artworkPath != null) {
                ArtworkThumbnail(artworkPath = artworkPath, size = 40.dp, cornerRadius = 8.dp)
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.labelPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.labelSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                LinearProgressIndicator(
                    progress = { animatedFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(50)),
                    color = colors.accent,
                    trackColor = colors.controlTrackFill
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                DesktopRollingNumberText(
                    text = valueText,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.labelPrimary
                )
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.labelTertiary
                )
            }
        }
    }
}

@Composable
private fun EmptyStatsCard(message: String) {
    val colors = DesktopTheme.colors
    DesktopGlassSurface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        variant = DesktopGlassVariant.REGULAR
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.labelSecondary
            )
        }
    }
}
