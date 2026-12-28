package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.domain.DisciplineEngine
import com.example.domain.InrFormatter
import com.example.domain.IstDateUtil
import com.example.ui.theme.MonoFontFamily

@Composable
fun SetAmountScreen(
    isReload: Boolean,
    struckToday: Boolean,
    serverTodayIst: String?,
    isOnline: Boolean,
    isBusy: Boolean,
    onConfirm: (n: Long) -> Unit,
    onBack: () -> Unit,
) {
    BackHandler { onBack() }

    var inputText by remember { mutableStateOf("20") }
    var inputError by remember { mutableStateOf<String?>(null) }

    val parsedN = inputText.toLongOrNull()
    val validationError = parsedN?.let { DisciplineEngine.validateN(it) }
    val validN = if (parsedN != null && validationError == null) parsedN.toInt() else null

    val colorScheme = MaterialTheme.colorScheme
    val startDateLabel = remember(struckToday, serverTodayIst) {
        if (serverTodayIst == null) {
            if (struckToday) "tomorrow (IST)" else "today (IST)"
        } else {
            val d = DisciplineEngine.computeStartDate(serverTodayIst, if (struckToday) serverTodayIst else null)
            "${IstDateUtil.formatDisplayDate(d)} ($d IST)"
        }
    }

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
                .widthIn(max = 560.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("set_amount_back_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (isReload) "Reload — set new amount" else "Set base amount (n)",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colorScheme.onBackground,
                )
            }

            Text(
                text = "Cell k holds k × n rupees (add-n progression, not Fibonacci). Enter your Cell 1 value in whole rupees from ₹1 to ${InrFormatter.format(DisciplineEngine.MAX_N)}.",
                style = MaterialTheme.typography.bodyMedium,
                color = colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = inputText,
                onValueChange = { raw ->
                    inputText = raw.filter { it.isDigit() }.take(6)
                    inputError = null
                },
                label = { Text("Cell 1 amount (n)") },
                prefix = { Text("₹") },
                singleLine = true,
                isError = inputError != null || (parsedN != null && validationError != null),
                supportingText = {
                    val err = inputError ?: if (parsedN != null) validationError else null
                    Text(err ?: "Whole rupees, max ${InrFormatter.format(DisciplineEngine.MAX_N)}")
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("base_amount_n_input"),
            )

            // Quick preset chips
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(10, 20, 50, 100).forEach { preset ->
                    SuggestionChip(
                        onClick = {
                            inputText = preset.toString()
                            inputError = null
                        },
                        label = { Text("₹$preset") },
                        modifier = Modifier.testTag("preset_n_$preset"),
                    )
                }
            }

            // Live calculation preview card (Spec Section 6 #3)
            Surface(
                shape = MaterialTheme.shapes.large,
                color = colorScheme.surfaceContainerLowest,
                tonalElevation = 2.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, colorScheme.outlineVariant.copy(alpha = 0.6f), MaterialTheme.shapes.large),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "GRID PREVIEW",
                        style = MaterialTheme.typography.labelSmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                    PreviewRow(
                        label = "Cell 1 (smallest)",
                        value = validN?.let { InrFormatter.format(it) } ?: "—",
                    )
                    PreviewRow(
                        label = "Cell 2 & Cell 3",
                        value = validN?.let { "${InrFormatter.format(it * 2)}, ${InrFormatter.format(it * 3)}" } ?: "—",
                    )
                    PreviewRow(
                        label = "Cell 100 (largest)",
                        value = validN?.let { InrFormatter.format(DisciplineEngine.cellAmount(100, it)) } ?: "—",
                    )
                    HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.5f))
                    PreviewRow(
                        label = "100-day Total (5,050 × n)",
                        value = validN?.let { InrFormatter.format(DisciplineEngine.totalForGrid(it)) } ?: "—",
                        highlight = true,
                    )
                }
            }

            // Mandatory deadline warning (Spec Section 6 #3 & 4.7)
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = colorScheme.secondaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = if (struckToday) {
                            "You already struck a cell today. Your new grid's Day 1 will start tomorrow: $startDateLabel, due by 23:59:59 IST."
                        } else {
                            "Your first deposit will be due TODAY by 23:59:59 IST ($startDateLabel). Missing a day resets all progress to Day 1."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSecondaryContainer,
                    )
                }
            }

            Button(
                onClick = {
                    val n = inputText.toLongOrNull()
                    if (n == null) {
                        inputError = "Enter a valid whole rupee amount."
                    } else {
                        val err = DisciplineEngine.validateN(n)
                        if (err != null) inputError = err else onConfirm(n)
                    }
                },
                enabled = isOnline && !isBusy && validN != null,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("confirm_create_grid_button"),
                shape = MaterialTheme.shapes.medium,
            ) {
                if (isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = colorScheme.onPrimary,
                        strokeWidth = 2.dp,
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Creating grid...")
                } else {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isReload) "Confirm Reload & Start" else "Create 10×10 Grid")
                }
            }
        }
    }
}

@Composable
private fun PreviewRow(
    label: String,
    value: String,
    highlight: Boolean = false,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = if (highlight) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = (if (highlight) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium).copy(
                fontFamily = MonoFontFamily,
                fontWeight = FontWeight.Bold,
            ),
            color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        )
    }
}
