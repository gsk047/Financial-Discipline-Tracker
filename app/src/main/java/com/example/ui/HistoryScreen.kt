package com.example.ui

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.domain.DisciplineEvent
import com.example.domain.DisciplineEventType
import com.example.domain.InrFormatter
import com.example.domain.IstDateUtil
import com.example.domain.SavingsGrid
import com.example.ui.theme.MonoFontFamily

@Composable
fun HistoryScreen(
    completedGrids: List<SavingsGrid>,
    recentEvents: List<DisciplineEvent>,
    isBusy: Boolean,
    onSavePng: (SavingsGrid) -> Unit,
    onShareToDrive: (SavingsGrid) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Completed Grids",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colorScheme.onBackground,
                )
            }

            if (completedGrids.isEmpty()) {
                item {
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = colorScheme.surfaceContainerLowest,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.History,
                                contentDescription = null,
                                tint = colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(36.dp),
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = "No completed grids yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = colorScheme.onSurface,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Strike all 100 cells to earn your exportable PNG certificate.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            } else {
                items(completedGrids, key = { it.id }) { grid ->
                    CompletedGridCard(
                        grid = grid,
                        isBusy = isBusy,
                        onSavePng = { onSavePng(grid) },
                        onShareToDrive = { onShareToDrive(grid) },
                    )
                }
            }

            item {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Recent Activity",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colorScheme.onBackground,
                )
            }

            if (recentEvents.isEmpty()) {
                item {
                    Text(
                        text = "Your deposit strikes, rejections, and resets will appear here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 24.dp),
                    )
                }
            } else {
                items(recentEvents, key = { it.id }) { event ->
                    EventRow(event = event)
                }
                item {
                    Spacer(modifier = Modifier.height(20.dp))
                }
            }
        }
    }
}

@Composable
private fun CompletedGridCard(
    grid: SavingsGrid,
    isBusy: Boolean,
    onSavePng: () -> Unit,
    onShareToDrive: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val completionDate = grid.completedAtMillis?.let { IstDateUtil.formatDateIst(it) }
        ?: grid.lastStrikeDate
        ?: "Completed"

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = colorScheme.surfaceContainerLowest,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, colorScheme.outlineVariant.copy(alpha = 0.6f), MaterialTheme.shapes.medium)
            .testTag("completed_grid_card_${grid.id}"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Verified,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = InrFormatter.format(grid.totalAmount),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontFamily = MonoFontFamily,
                            fontWeight = FontWeight.Bold,
                        ),
                        color = colorScheme.onSurface,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = colorScheme.primaryContainer,
                ) {
                    Text(
                        text = "n = ${InrFormatter.format(grid.nInt)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            Text(
                text = "Started: ${IstDateUtil.formatDisplayDate(grid.startDate)} • Completed: ${IstDateUtil.formatDisplayDate(completionDate)}",
                style = MaterialTheme.typography.bodySmall,
                color = colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onSavePng,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("history_save_png_${grid.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (grid.savedPngExported) "Export again" else "Save PNG")
                }
                OutlinedButton(
                    onClick = onShareToDrive,
                    enabled = !isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("history_drive_${grid.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CloudUpload,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Google Drive")
                }
            }
        }
    }
}

@Composable
private fun EventRow(event: DisciplineEvent) {
    val colorScheme = MaterialTheme.colorScheme
    val (icon, tint, label) = when (event.eventType) {
        DisciplineEventType.STRIKE -> Triple(Icons.Rounded.CheckCircle, colorScheme.primary, "Strike")
        DisciplineEventType.COMPLETE -> Triple(Icons.Rounded.Verified, colorScheme.primary, "Completed")
        DisciplineEventType.MISS -> Triple(Icons.Rounded.WarningAmber, colorScheme.error, "Missed Day")
        DisciplineEventType.REJECT -> Triple(Icons.Rounded.Block, colorScheme.secondary, "Rejected")
        DisciplineEventType.RELOAD -> Triple(Icons.Rounded.Refresh, colorScheme.tertiary, "Reloaded")
    }
    val dateText = if (event.createdAtMillis > 0L) IstDateUtil.formatDateIst(event.createdAtMillis) else ""

    Surface(
        shape = MaterialTheme.shapes.small,
        color = colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall,
                        color = colorScheme.onSurface,
                    )
                    Text(
                        text = InrFormatter.format(event.amount),
                        style = MaterialTheme.typography.labelMedium,
                        color = tint,
                    )
                }
                if (!event.detail.isNullOrBlank()) {
                    Text(
                        text = event.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
                if (dateText.isNotBlank()) {
                    Text(
                        text = "$dateText IST",
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
