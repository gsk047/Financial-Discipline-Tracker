package com.example.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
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
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Policy
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.MissTemplate
import com.example.domain.UserProfile
import com.example.export.NotificationHelper

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    profile: UserProfile?,
    userEmail: String,
    isOnline: Boolean,
    isBusy: Boolean,
    onSaveTemplate: (MissTemplate) -> Unit,
    onSignOut: () -> Unit,
    onDeleteAccount: () -> Unit,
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

    val savedTpl = profile?.missTemplate ?: MissTemplate.default()
    var subject by remember { mutableStateOf(savedTpl.subject) }
    var body by remember { mutableStateOf(savedTpl.body) }
    var push by remember { mutableStateOf(savedTpl.push) }
    var templateLoadedFromUid by remember { mutableStateOf(profile?.id ?: "") }
    var templateError by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(profile?.id, profile?.missTemplate) {
        if (profile != null && profile.id != templateLoadedFromUid) {
            subject = profile.missTemplate.subject
            body = profile.missTemplate.body
            push = profile.missTemplate.push
            templateLoadedFromUid = profile.id
        }
    }

    val previewName = profile?.name ?: "Saver"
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

            // Account card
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
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = profile?.name?.ifBlank { "Google Account" } ?: "Google Account",
                        style = MaterialTheme.typography.titleMedium,
                        color = colorScheme.onSurface,
                    )
                    Text(
                        text = userEmail.ifBlank { profile?.email ?: "" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = "Missed-day emails are sent only to this signed-in Google address.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Notification permission card (Android 13+ Spec Section 5)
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
                            "Alerts for wrong amounts, second deposits, missed days, and completions are active."
                        } else {
                            "Allow notifications for instant alerts. If denied, email alerts still work once backend SMTP is enabled."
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

            // Missed-day message editor (Spec Section 5)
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
                        text = "Tap a placeholder to insert into the email body. {amount_lost} shows the total of cleared cells — no actual bank money is lost.",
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
                        label = { Text("Email subject") },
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
                        label = { Text("Email body") },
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
                        label = { Text("Push notification text") },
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
                            enabled = isOnline && !isBusy,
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

            // Play Store compliance links (Spec Section 9)
            val privacyUrl = stringResource(R.string.privacy_policy_url)
            val deletionUrl = stringResource(R.string.account_deletion_url)
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = colorScheme.surfaceContainerLowest,
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, colorScheme.outlineVariant.copy(alpha = 0.6f), MaterialTheme.shapes.medium),
            ) {
                Column(modifier = Modifier.padding(8.dp)) {
                    TextButton(
                        onClick = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(privacyUrl)))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        Icon(Icons.Outlined.Policy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.privacy_policy_label), modifier = Modifier.weight(1f))
                        Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    HorizontalDivider(color = colorScheme.outlineVariant.copy(alpha = 0.4f))
                    TextButton(
                        onClick = {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(deletionUrl)))
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                    ) {
                        Icon(Icons.Outlined.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.data_deletion_web_label), modifier = Modifier.weight(1f))
                        Icon(Icons.Outlined.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                }
            }

            // Sign out & Delete Account
            OutlinedButton(
                onClick = onSignOut,
                enabled = !isBusy,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("sign_out_button"),
            ) {
                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Sign out")
            }

            Button(
                onClick = { showDeleteConfirm = true },
                enabled = isOnline && !isBusy,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colorScheme.errorContainer,
                    contentColor = colorScheme.onErrorContainer,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("delete_account_button"),
            ) {
                Icon(Icons.Outlined.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Delete account & all data")
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete account permanently?") },
            text = {
                Text(
                    text = "This permanently deletes your Google-linked profile, all active and completed savings grids, your activity log, and your sign-in account. Local PNG certificates already saved to Pictures stay on your device.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteAccount()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colorScheme.error,
                        contentColor = colorScheme.onError,
                    ),
                    modifier = Modifier.testTag("confirm_delete_account_button"),
                ) {
                    Text("Delete forever")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}
