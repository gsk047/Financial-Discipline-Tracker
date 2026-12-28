package com.example.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.MissTemplate
import com.example.domain.UserProfile
import com.example.export.NotificationHelper

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    profile: UserProfile,
    isBusy: Boolean,
    onSaveName: (String) -> Unit,
    onSaveTemplate: (MissTemplate) -> Unit,
    onClearAllData: () -> Unit,
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme

    var hasNotifPermission by remember {
        mutableStateOf(NotificationHelper.hasNotificationPermission(context))
    }
    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotifPermission = granted
    }

    var nameInput by remember { mutableStateOf(profile.name) }
    var subject by remember { mutableStateOf(profile.missTemplate.subject) }
    var body by remember { mutableStateOf(profile.missTemplate.body) }
    var push by remember { mutableStateOf(profile.missTemplate.push) }
    var templateError by remember { mutableStateOf<String?>(null) }
    var showClearConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(profile.name, profile.missTemplate) {
        nameInput = profile.name
        subject = profile.missTemplate.subject
        body = profile.missTemplate.body
        push = profile.missTemplate.push
    }

    val previewName = nameInput.ifBlank { "Saver" }
    val previewSubject = MissTemplate.render(subject, previewName, "2026-12-27", 14, 2100L, 20)
    val previewPush = MissTemplate.render(push, previewName, "2026-12-27", 14, 2100L, 20)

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
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineSmall,
                color = colorScheme.onBackground,
            )

            // Local storage & profile name card
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = colorScheme.surfaceContainerLowest,
                tonalElevation = 1.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, colorScheme.outlineVariant.copy(alpha = 0.6f), MaterialTheme.shapes.medium),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.Storage,
                            contentDescription = null,
                            tint = colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Stored locally on this device",
                            style = MaterialTheme.typography.titleMedium,
                            color = colorScheme.onSurface,
                        )
                    }
                    Text(
                        text = "No sign-in required. All grids and deposit logs are saved privately on your phone. Export completed grids as PNG anytime.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = nameInput,
                        onValueChange = { nameInput = it.take(60) },
                        label = { Text("Display name (for PNG certificates)") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("display_name_input"),
                    )
                    Button(
                        onClick = { onSaveName(nameInput) },
                        enabled = !isBusy,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("save_name_button"),
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save name")
                    }
                }
            }

            // Notification permission card (Android 13+)
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = colorScheme.surfaceContainerLowest,
                tonalElevation = 1.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, colorScheme.outlineVariant.copy(alpha = 0.6f), MaterialTheme.shapes.medium),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = if (hasNotifPermission) Icons.Rounded.CheckCircle else Icons.Outlined.Notifications,
                            contentDescription = null,
                            tint = if (hasNotifPermission) colorScheme.primary else colorScheme.secondary,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = if (hasNotifPermission) "Notifications enabled" else "Notifications disabled",
                            style = MaterialTheme.typography.titleMedium,
                            color = colorScheme.onSurface,
                        )
                    }
                    Text(
                        text = if (hasNotifPermission) {
                            "Local alerts for wrong amounts, second deposits, missed days, and completions are active."
                        } else {
                            "Enable notifications to receive on-device alerts when a deposit is rejected, a day is missed, or a grid completes."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                    if (!hasNotifPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        OutlinedButton(
                            onClick = { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("enable_notifications_button"),
                        ) {
                            Text("Enable notifications")
                        }
                    }
                }
            }

            // Missed-day message editor
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = colorScheme.surfaceContainerLowest,
                tonalElevation = 1.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, colorScheme.outlineVariant.copy(alpha = 0.6f), MaterialTheme.shapes.medium),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Missed-day alert message",
                        style = MaterialTheme.typography.titleMedium,
                        color = colorScheme.onSurface,
                    )
                    Text(
                        text = "Tap a placeholder to insert into the message body. {amount_lost} shows the total of cleared cells — no actual bank money is lost.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        MissTemplate.SUPPORTED_PLACEHOLDERS.forEach { token ->
                            AssistChip(
                                onClick = {
                                    if (body.length + token.length <= MissTemplate.MAX_BODY_LENGTH) {
                                        body = if (body.isEmpty() || body.endsWith(" ")) "$body$token" else "$body $token"
                                        templateError = null
                                    }
                                },
                                label = { Text(token, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = subject,
                        onValueChange = {
                            if (it.length <= MissTemplate.MAX_SUBJECT_LENGTH) {
                                subject = it
                                templateError = null
                            }
                        },
                        label = { Text("Alert title") },
                        singleLine = true,
                        supportingText = { Text("${subject.length} / ${MissTemplate.MAX_SUBJECT_LENGTH}") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("miss_subject_input"),
                    )

                    OutlinedTextField(
                        value = body,
                        onValueChange = {
                            if (it.length <= MissTemplate.MAX_BODY_LENGTH) {
                                body = it
                                templateError = null
                            }
                        },
                        label = { Text("Alert body") },
                        minLines = 4,
                        maxLines = 8,
                        supportingText = { Text("${body.length} / ${MissTemplate.MAX_BODY_LENGTH}") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("miss_body_input"),
                    )

                    OutlinedTextField(
                        value = push,
                        onValueChange = {
                            if (it.length <= MissTemplate.MAX_PUSH_LENGTH) {
                                push = it
                                templateError = null
                            }
                        },
                        label = { Text("Notification text") },
                        minLines = 2,
                        maxLines = 4,
                        supportingText = { Text("${push.length} / ${MissTemplate.MAX_PUSH_LENGTH}") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("miss_push_input"),
                    )

                    if (templateError != null) {
                        Text(
                            text = templateError ?: "",
                            color = colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }

                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = "PREVIEW",
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = previewSubject,
                                style = MaterialTheme.typography.titleSmall,
                                color = colorScheme.onSurface,
                            )
                            Text(
                                text = previewPush,
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                val def = MissTemplate.default()
                                subject = def.subject
                                body = def.body
                                push = def.push
                                templateError = null
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("reset_template_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RestartAlt,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Reset default")
                        }
                        Button(
                            onClick = {
                                val candidate = MissTemplate(
                                    subject = subject.trim(),
                                    body = body.trim(),
                                    push = push.trim(),
                                )
                                val err = MissTemplate.validate(candidate)
                                if (err != null) {
                                    templateError = err
                                } else {
                                    onSaveTemplate(candidate)
                                }
                            },
                            enabled = !isBusy,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("save_template_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Save,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Save")
                        }
                    }
                }
            }

            Button(
                onClick = { showClearConfirm = true },
                enabled = !isBusy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorScheme.errorContainer,
                    contentColor = colorScheme.onErrorContainer,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("clear_local_data_button"),
            ) {
                Icon(Icons.Outlined.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Clear all local data")
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear all local data?") },
            text = {
                Text(
                    text = "This permanently deletes all active and completed savings grids, your activity log, and saved settings from this device. PNG certificates already saved to Pictures stay safe.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        onClearAllData()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorScheme.error,
                        contentColor = colorScheme.onError,
                    ),
                    modifier = Modifier.testTag("confirm_clear_data_button"),
                ) {
                    Text("Clear forever")
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}
