package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WifiOff
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.domain.DisciplineEngine
import com.example.domain.GridStatus
import com.example.domain.InrFormatter
import com.example.domain.IstDateUtil
import com.example.domain.SavingsGrid
import com.example.ui.theme.MonoFontFamily
import java.util.UUID

@Composable
fun HomeScreen(
    uiState: AppUiState,
    onOpenSetAmount: (isReload: Boolean) -> Unit,
    onRecordDeposit: (amount: Long, requestId: String) -> Unit,
    onSaveCompletedPng: (SavingsGrid) -> Unit,
    onShareCompletedToDrive: (SavingsGrid) -> Unit,
    onDismissError: () -> Unit,
) {
    val activeGrid = uiState.activeGrid
    val latestCompleted = if (activeGrid == null) uiState.completedGrids.firstOrNull() else null
    val displayGrid = activeGrid ?: latestCompleted

    var showDepositInput by remember { mutableStateOf(false) }
    var depositInputText by remember { mutableStateOf("") }
    var depositInputError by remember { mutableStateOf<String?>(null) }
    var pendingConfirmAmount by remember { mutableStateOf<Long?>(null) }
    var pendingRequestId by remember { mutableStateOf<String?>(null) }

    var showReloadConfirm by remember { mutableStateOf(false) }
    var showUnsavedNewGridWarning by remember { mutableStateOf(false) }
    var inspectedCell by remember { mutableStateOf<Int?>(null) }

    val colorScheme = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 600.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Offline banner (Spec Section 4.3 & Test #12)
            AnimatedVisibility(visible = !uiState.isOnline) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = colorScheme.errorContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("offline_banner"),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WifiOff,
                            contentDescription = "Offline",
                            tint = colorScheme.onErrorContainer,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Offline — read-only mode",
                                style = MaterialTheme.typography.titleSmall,
                                color = colorScheme.onErrorContainer,
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "Connect to the internet to record a deposit, reload, or start a new grid. This stops a late sync from wiping a valid streak.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }

            if (uiState.errorMessage != null) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = uiState.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = onDismissError) {
                            Text("Dismiss")
                        }
                    }
                }
            }

            when {
                uiState.isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(280.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = colorScheme.primary)
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Syncing your savings grid...",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                displayGrid == null -> {
                    EmptyGridState(
                        isOnline = uiState.isOnline,
                        onCreateGrid = { onOpenSetAmount(false) },
                    )
                }

                else -> {
                    GridProgressCard(
                        grid = displayGrid,
                        uiState = uiState,
                    )

                    // Primary action row
                    if (activeGrid != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = {
                                    depositInputText = ""
                                    depositInputError = null
                                    showDepositInput = true
                                },
                                enabled = uiState.isOnline && !uiState.isBusy,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .testTag("record_deposit_button"),
                                shape = MaterialTheme.shapes.medium,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Payments,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Record deposit")
                            }
                            OutlinedButton(
                                onClick = { showReloadConfirm = true },
                                enabled = uiState.isOnline && !uiState.isBusy,
                                modifier = Modifier
                                    .height(52.dp)
                                    .testTag("reload_grid_button"),
                                shape = MaterialTheme.shapes.medium,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Reload")
                            }
                        }
                    } else if (latestCompleted != null) {
                        // Completed grid actions (Spec 4.5)
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = colorScheme.primaryContainer.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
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
                                        text = "Grid completed — ${InrFormatter.format(latestCompleted.totalAmount)} saved!",
                                        style = MaterialTheme.typography.titleMedium,
                                        color = colorScheme.onPrimaryContainer,
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    FilledTonalButton(
                                        onClick = { onSaveCompletedPng(latestCompleted) },
                                        enabled = !uiState.isBusy,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("save_png_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Download,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (latestCompleted.savedPngExported) "Saved PNG" else "Save PNG")
                                    }
                                    OutlinedButton(
                                        onClick = { onShareCompletedToDrive(latestCompleted) },
                                        enabled = !uiState.isBusy,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("share_drive_button"),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.CloudUpload,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Drive")
                                    }
                                }
                                Button(
                                    onClick = {
                                        if (!latestCompleted.savedPngExported) {
                                            showUnsavedNewGridWarning = true
                                        } else {
                                            onOpenSetAmount(false)
                                        }
                                    },
                                    enabled = uiState.isOnline && !uiState.isBusy,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(50.dp)
                                        .testTag("new_grid_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("New grid")
                                }
                            }
                        }
                    }

                    // The 10x10 Savings Grid
                    SavingsGridBoard(
                        grid = displayGrid,
                        canInteract = uiState.isOnline && activeGrid != null && !uiState.isBusy,
                        onCellTap = { cell ->
                            if (activeGrid != null && !activeGrid.isCellStruck(cell) && uiState.isOnline) {
                                val exactAmount = DisciplineEngine.cellAmount(cell, activeGrid.nInt)
                                depositInputText = exactAmount.toString()
                                depositInputError = null
                                pendingConfirmAmount = exactAmount
                                pendingRequestId = UUID.randomUUID().toString()
                            } else {
                                inspectedCell = cell
                            }
                        },
                    )

                    // Subtle legend & note
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(colorScheme.primaryContainer)
                                    .border(1.dp, colorScheme.primary, RoundedCornerShape(3.dp)),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Struck",
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.width(14.dp))
                            Box(
                                modifier = Modifier
                                    .size(12.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(colorScheme.surfaceContainerLowest)
                                    .border(1.dp, colorScheme.outlineVariant, RoundedCornerShape(3.dp)),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Open (tap to deposit)",
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                        if (uiState.serverTodayIst != null) {
                            Text(
                                text = "IST: ${uiState.serverTodayIst}",
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp, bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Tap any cell to see its exact ₹ amount. Formula: cell k = k × ${displayGrid.nInt}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    // Record deposit input dialog (user types exact amount manually, Spec 4.3)
    if (showDepositInput && activeGrid != null) {
        AlertDialog(
            onDismissRequest = { showDepositInput = false },
            title = { Text("Record deposit") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Enter the exact whole-rupee amount you deposited into your savings account. Multiples of ${InrFormatter.format(activeGrid.nInt)} up to ${InrFormatter.format(activeGrid.largestCellAmount)}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = depositInputText,
                        onValueChange = { raw ->
                            depositInputText = raw.filter { it.isDigit() }.take(8)
                            depositInputError = null
                        },
                        label = { Text("Amount (₹)") },
                        prefix = { Text("₹") },
                        singleLine = true,
                        isError = depositInputError != null,
                        supportingText = depositInputError?.let { msg -> { Text(msg) } },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("deposit_amount_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsed = depositInputText.toLongOrNull()
                        if (parsed == null || parsed <= 0L) {
                            depositInputError = "Enter a whole rupee amount greater than zero."
                        } else {
                            showDepositInput = false
                            pendingConfirmAmount = parsed
                            pendingRequestId = UUID.randomUUID().toString()
                        }
                    },
                    modifier = Modifier.testTag("deposit_next_confirm_button"),
                ) {
                    Text("Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDepositInput = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    // Mandatory confirmation before striking (Spec 4.3: "Ask the user to confirm before striking. There is no undo.")
    val confirmAmt = pendingConfirmAmount
    if (confirmAmt != null && activeGrid != null) {
        val matchedCell = DisciplineEngine.findCellForAmount(confirmAmt, activeGrid.nInt)
        AlertDialog(
            onDismissRequest = {
                pendingConfirmAmount = null
                pendingRequestId = null
            },
            title = { Text("Confirm deposit") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Submit ${InrFormatter.format(confirmAmt)} to the server for today (IST)?",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    if (matchedCell != null && !activeGrid.isCellStruck(matchedCell)) {
                        Text(
                            text = "This will strike Cell #$matchedCell (${InrFormatter.format(confirmAmt)}).",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.primary,
                        )
                    }
                    Text(
                        text = "There is no undo and no backdating. The server checks missed-day status and daily limit before striking.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val reqId = pendingRequestId ?: UUID.randomUUID().toString()
                        pendingConfirmAmount = null
                        pendingRequestId = null
                        onRecordDeposit(confirmAmt, reqId)
                    },
                    modifier = Modifier.testTag("confirm_strike_button"),
                ) {
                    Text("Confirm & Strike")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingConfirmAmount = null
                        pendingRequestId = null
                    },
                ) {
                    Text("Cancel")
                }
            },
        )
    }

    // Reload confirmation dialog (Spec 4.6)
    if (showReloadConfirm && activeGrid != null) {
        AlertDialog(
            onDismissRequest = { showReloadConfirm = false },
            title = { Text("Reload active grid?") },
            text = {
                Text(
                    text = "All progress (${activeGrid.struckCount} struck cells, ${InrFormatter.format(activeGrid.savedAmount)} recorded) will be wiped and you will pick a new base amount (n).${if (uiState.struckToday) "\n\nBecause you already recorded a deposit today, the reloaded grid will start tomorrow IST." else ""}",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showReloadConfirm = false
                        onOpenSetAmount(true)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorScheme.error,
                        contentColor = colorScheme.onError,
                    ),
                    modifier = Modifier.testTag("confirm_reload_button"),
                ) {
                    Text("Wipe & Reload")
                }
            },
            dismissButton = {
                TextButton(onClick = { showReloadConfirm = false }) {
                    Text("Keep grid")
                }
            },
        )
    }

    // Unsaved PNG warning before creating a new grid after completion (Spec 4.5)
    if (showUnsavedNewGridWarning && latestCompleted != null) {
        AlertDialog(
            onDismissRequest = { showUnsavedNewGridWarning = false },
            title = { Text("Save PNG certificate first?") },
            text = {
                Text(
                    text = "You haven't saved a PNG copy of your completed ${InrFormatter.format(latestCompleted.totalAmount)} grid yet. You can still export it later from History.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showUnsavedNewGridWarning = false
                        onOpenSetAmount(false)
                    },
                    modifier = Modifier.testTag("proceed_new_grid_button"),
                ) {
                    Text("Start new grid anyway")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        showUnsavedNewGridWarning = false
                        onSaveCompletedPng(latestCompleted)
                    },
                ) {
                    Text("Save PNG")
                }
            },
        )
    }

    // Inspected cell details dialog (for struck or offline cells)
    val cellNum = inspectedCell
    if (cellNum != null && displayGrid != null) {
        val exactAmt = DisciplineEngine.cellAmount(cellNum, displayGrid.nInt)
        val struckDate = displayGrid.cellStrikeDate(cellNum)
        AlertDialog(
            onDismissRequest = { inspectedCell = null },
            title = { Text("Cell #$cellNum") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = InrFormatter.format(exactAmt),
                        style = MaterialTheme.typography.headlineMedium,
                        color = colorScheme.primary,
                    )
                    Text(
                        text = if (struckDate != null) {
                            "Status: Struck on ${IstDateUtil.formatDisplayDate(struckDate)} ($struckDate IST)"
                        } else {
                            "Status: Open (${cellNum} × ${InrFormatter.format(displayGrid.nInt)})"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { inspectedCell = null }) {
                    Text("Close")
                }
            },
        )
    }
}

@Composable
private fun GridProgressCard(
    grid: SavingsGrid,
    uiState: AppUiState,
) {
    val colorScheme = MaterialTheme.colorScheme
    val progress = (grid.struckCount / 100f).coerceIn(0f, 1f)

    val (statusLabel, statusBg, statusFg, statusIcon) = when {
        grid.gridStatus == GridStatus.COMPLETED -> Quad(
            "Completed",
            colorScheme.primaryContainer,
            colorScheme.onPrimaryContainer,
            Icons.Rounded.Verified,
        )
        uiState.activeGridStartsTomorrow -> Quad(
            "Starts tomorrow IST",
            colorScheme.tertiaryContainer,
            colorScheme.onTertiaryContainer,
            Icons.Rounded.Schedule,
        )
        uiState.struckToday -> Quad(
            "Struck today",
            colorScheme.primaryContainer,
            colorScheme.onPrimaryContainer,
            Icons.Rounded.CheckCircle,
        )
        else -> Quad(
            "Due by 23:59 IST",
            colorScheme.secondaryContainer,
            colorScheme.onSecondaryContainer,
            Icons.Rounded.Schedule,
        )
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = colorScheme.surfaceContainerLowest,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, colorScheme.outlineVariant.copy(alpha = 0.6f), MaterialTheme.shapes.large),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "TOTAL SAVED",
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = InrFormatter.format(grid.savedAmount),
                        style = MaterialTheme.typography.displayMedium,
                        color = colorScheme.onSurface,
                        modifier = Modifier.testTag("total_saved_text"),
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = statusBg,
                    modifier = Modifier.testTag("today_status_chip"),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = statusIcon,
                            contentDescription = null,
                            tint = statusFg,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = statusFg,
                            maxLines = 1,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = colorScheme.primary,
                trackColor = colorScheme.surfaceContainerHigh,
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                MetricItem(label = "Cells struck", value = "${grid.struckCount} / 100")
                MetricItem(label = "Base (n)", value = InrFormatter.format(grid.nInt))
                MetricItem(label = "Goal", value = InrFormatter.format(grid.totalAmount))
            }

            if (grid.startDate.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Day 1: ${IstDateUtil.formatDisplayDate(grid.startDate)} (${grid.startDate} IST)",
                    style = MaterialTheme.typography.bodySmall,
                    color = colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun MetricItem(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.copy(
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.SemiBold,
            ),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun SavingsGridBoard(
    grid: SavingsGrid,
    canInteract: Boolean,
    onCellTap: (Int) -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    val fontScale = LocalDensity.current.fontScale

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, colorScheme.outlineVariant.copy(alpha = 0.5f), MaterialTheme.shapes.medium)
            .testTag("savings_grid_10x10"),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
        ) {
            val useHorizontalScroll = fontScale > 1.35f || maxWidth < 310.dp
            val boardWidth = if (useHorizontalScroll) 390.dp else maxWidth
            val scrollModifier = if (useHorizontalScroll) {
                Modifier.horizontalScroll(rememberScrollState())
            } else {
                Modifier
            }
            val gap = 3.dp
            val cellSize = ((boardWidth - gap * 9) / 10).coerceAtLeast(28.dp)

            Column(
                modifier = scrollModifier.width(boardWidth),
                verticalArrangement = Arrangement.spacedBy(gap),
            ) {
                for (row in 0 until 10) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        for (col in 0 until 10) {
                            val cellNum = row * 10 + col + 1
                            val amount = DisciplineEngine.cellAmount(cellNum, grid.nInt)
                            val isStruck = grid.isCellStruck(cellNum)
                            val struckDate = grid.cellStrikeDate(cellNum)
                            val desc = if (isStruck) {
                                "Cell $cellNum, ${InrFormatter.format(amount)}, struck on $struckDate"
                            } else {
                                "Cell $cellNum, ${InrFormatter.format(amount)}, open"
                            }

                            Box(
                                modifier = Modifier
                                    .size(cellSize)
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(
                                        if (isStruck) colorScheme.primaryContainer
                                        else colorScheme.surfaceContainerLowest,
                                    )
                                    .border(
                                        width = if (isStruck) 1.dp else 0.75.dp,
                                        color = if (isStruck) colorScheme.primary
                                        else colorScheme.outlineVariant.copy(alpha = 0.7f),
                                        shape = RoundedCornerShape(5.dp),
                                    )
                                    .semantics { contentDescription = desc }
                                    .clickable(
                                        role = Role.Button,
                                        onClickLabel = if (canInteract && !isStruck) "Deposit ${InrFormatter.format(amount)}" else "Inspect cell $cellNum",
                                    ) {
                                        onCellTap(cellNum)
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (isStruck) {
                                    val ink = colorScheme.primary.copy(alpha = 0.45f)
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val pad = 4.dp.toPx()
                                        drawLine(
                                            color = ink,
                                            start = Offset(pad, pad),
                                            end = Offset(size.width - pad, size.height - pad),
                                            strokeWidth = 1.6.dp.toPx(),
                                            cap = StrokeCap.Round,
                                        )
                                        drawLine(
                                            color = ink,
                                            start = Offset(size.width - pad, pad),
                                            end = Offset(pad, size.height - pad),
                                            strokeWidth = 1.6.dp.toPx(),
                                            cap = StrokeCap.Round,
                                        )
                                    }
                                }

                                val compact = InrFormatter.formatCellCompact(amount)
                                val dynamicFontSize = when {
                                    compact.length >= 5 -> 7.5.sp
                                    compact.length == 4 -> 8.5.sp
                                    compact.length == 3 -> 9.5.sp
                                    else -> 10.5.sp
                                }

                                Text(
                                    text = compact,
                                    fontFamily = MonoFontFamily,
                                    fontWeight = if (isStruck) FontWeight.Bold else FontWeight.Medium,
                                    fontSize = dynamicFontSize,
                                    color = if (isStruck) colorScheme.onPrimaryContainer else colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Clip,
                                    textAlign = TextAlign.Center,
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
private fun EmptyGridState(
    isOnline: Boolean,
    onCreateGrid: () -> Unit,
) {
    val colorScheme = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.large,
        color = colorScheme.surfaceContainerLowest,
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 24.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = colorScheme.primaryContainer,
                modifier = Modifier.size(64.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.GridOn,
                        contentDescription = null,
                        tint = colorScheme.primary,
                        modifier = Modifier.size(32.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(18.dp))
            Text(
                text = "Start your 10×10 savings grid",
                style = MaterialTheme.typography.headlineSmall,
                color = colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "Pick your Cell 1 base amount (n). Each cell adds n more — total goal is 5,050 × n over 100 disciplined days.",
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(24.dp))
            Button(
                onClick = onCreateGrid,
                enabled = isOnline,
                modifier = Modifier
                    .height(52.dp)
                    .testTag("start_first_grid_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Set base amount (n)")
            }
        }
    }
}

private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
