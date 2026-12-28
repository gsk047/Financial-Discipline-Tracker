package com.example.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.R
import com.example.data.DisciplineRepository
import com.example.data.NetworkMonitor
import com.example.domain.InrFormatter
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth

enum class AppTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    GRID("grid", R.string.nav_grid, Icons.Filled.GridView, Icons.Outlined.GridView),
    HISTORY("history", R.string.nav_history, Icons.Filled.History, Icons.Outlined.History),
    SETTINGS("settings", R.string.nav_settings, Icons.Filled.Settings, Icons.Outlined.Settings),
}

sealed interface AppScreen {
    data class Tab(val tab: AppTab) : AppScreen
    data class SetAmount(val isReload: Boolean) : AppScreen
}

@Composable
fun FinTrackerApp() {
    var currentUser by remember { mutableStateOf(Firebase.auth.currentUser) }

    DisposableEffect(Unit) {
        val listener = FirebaseAuth.AuthStateListener { auth ->
            Log.d("Auth", "AuthStateListener fired: uid=${auth.currentUser?.uid}")
            currentUser = auth.currentUser
        }
        Firebase.auth.addAuthStateListener(listener)
        onDispose {
            Firebase.auth.removeAuthStateListener(listener)
        }
    }

    val user = currentUser
    if (user == null) {
        AuthScreen(onAuthSuccess = { currentUser = Firebase.auth.currentUser })
    } else {
        key(user.uid) {
            AuthenticatedShell(
                currentUserId = user.uid,
                userEmail = user.email ?: "",
                onSignedOut = { currentUser = Firebase.auth.currentUser },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AuthenticatedShell(
    currentUserId: String,
    userEmail: String,
    onSignedOut: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val viewModel: MainViewModel = viewModel(
        key = currentUserId,
        factory = viewModelFactory {
            initializer {
                val app = checkNotNull(this[APPLICATION_KEY]) {
                    "APPLICATION_KEY missing from CreationExtras"
                }
                MainViewModel(
                    repository = DisciplineRepository(app),
                    networkMonitor = NetworkMonitor(app),
                    appContext = app.applicationContext,
                    currentUserId = currentUserId,
                )
            }
        },
    )

    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var currentScreen by remember { mutableStateOf<AppScreen>(AppScreen.Tab(AppTab.GRID)) }
    val activeTab = (currentScreen as? AppScreen.Tab)?.tab ?: AppTab.GRID

    val handleSignOut: () -> Unit = {
        performSignOut(
            credentialManager = credentialManager,
            scope = scope,
            onSignOutComplete = onSignedOut,
        )
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 600.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = when (currentScreen) {
                                is AppScreen.SetAmount -> "Set Amount"
                                is AppScreen.Tab -> when (activeTab) {
                                    AppTab.GRID -> stringResource(R.string.app_name)
                                    AppTab.HISTORY -> stringResource(R.string.nav_history)
                                    AppTab.SETTINGS -> stringResource(R.string.nav_settings)
                                }
                            },
                            style = MaterialTheme.typography.titleLarge,
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                )
            },
            bottomBar = {
                if (!useNavigationRail && currentScreen is AppScreen.Tab) {
                    NavigationBar(
                        windowInsets = WindowInsets.navigationBars,
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { currentScreen = AppScreen.Tab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag("nav_${tab.route}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useNavigationRail && currentScreen is AppScreen.Tab) {
                    NavigationRail(
                        modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars),
                    ) {
                        AppTab.entries.forEach { tab ->
                            val selected = activeTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { currentScreen = AppScreen.Tab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = stringResource(tab.labelRes),
                                    )
                                },
                                label = { Text(stringResource(tab.labelRes)) },
                                modifier = Modifier.testTag("rail_${tab.route}"),
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    when (val screen = currentScreen) {
                        is AppScreen.SetAmount -> {
                            SetAmountScreen(
                                isReload = screen.isReload,
                                struckToday = uiState.struckToday,
                                serverTodayIst = uiState.serverTodayIst,
                                isOnline = uiState.isOnline,
                                isBusy = uiState.isBusy,
                                onConfirm = { n ->
                                    viewModel.createOrReloadGrid(
                                        n = n,
                                        isReload = screen.isReload,
                                        onSuccess = {
                                            currentScreen = AppScreen.Tab(AppTab.GRID)
                                        },
                                    )
                                },
                                onBack = { currentScreen = AppScreen.Tab(AppTab.GRID) },
                            )
                        }

                        is AppScreen.Tab -> {
                            when (screen.tab) {
                                AppTab.GRID -> HomeScreen(
                                    uiState = uiState,
                                    onOpenSetAmount = { isReload ->
                                        currentScreen = AppScreen.SetAmount(isReload)
                                    },
                                    onRecordDeposit = { amount, requestId ->
                                        viewModel.recordDeposit(amount, requestId)
                                    },
                                    onSaveCompletedPng = { grid ->
                                        viewModel.exportCompletedGridPng(grid, shareToDriveAfter = false)
                                    },
                                    onShareCompletedToDrive = { grid ->
                                        viewModel.shareExistingExportToDrive(grid)
                                    },
                                    onDismissError = { viewModel.clearError() },
                                )

                                AppTab.HISTORY -> HistoryScreen(
                                    completedGrids = uiState.completedGrids,
                                    recentEvents = uiState.recentEvents,
                                    isBusy = uiState.isBusy,
                                    onSavePng = { grid ->
                                        viewModel.exportCompletedGridPng(grid, shareToDriveAfter = false)
                                    },
                                    onShareToDrive = { grid ->
                                        viewModel.shareExistingExportToDrive(grid)
                                    },
                                )

                                AppTab.SETTINGS -> SettingsScreen(
                                    profile = uiState.profile,
                                    userEmail = userEmail,
                                    isOnline = uiState.isOnline,
                                    isBusy = uiState.isBusy,
                                    onSaveTemplate = { tpl ->
                                        viewModel.saveMissTemplate(tpl, onSaved = {})
                                    },
                                    onSignOut = handleSignOut,
                                    onDeleteAccount = {
                                        viewModel.deleteAccount(onComplete = handleSignOut)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Global outcome dialogs (Spec Section 5: in-app dialog + push for rejections & completion)
    when (val dialog = uiState.alertDialog) {
        is AlertDialogState.DepositStruck -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismissAlert() },
                title = {
                    Text(if (dialog.completed) "100-day grid completed!" else "Cell #${dialog.cell} struck")
                },
                text = {
                    Column {
                        Text(
                            text = if (dialog.completed) {
                                "Congratulations! You struck all 100 cells and logged ${InrFormatter.format(dialog.totalAmount)}. Save your PNG certificate from the grid screen or History."
                            } else {
                                "Recorded ${InrFormatter.format(dialog.amount)} for today (IST). See you tomorrow before midnight IST."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        if (dialog.missResetSummary != null) {
                            Text(
                                text = "\n${dialog.missResetSummary}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { viewModel.dismissAlert() },
                        modifier = Modifier.testTag("alert_ok_button"),
                    ) {
                        Text("OK")
                    }
                },
            )
        }

        is AlertDialogState.DepositRejected -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismissAlert() },
                title = { Text(dialog.title) },
                text = {
                    Column {
                        Text(dialog.message, style = MaterialTheme.typography.bodyMedium)
                        if (dialog.missResetSummary != null) {
                            Text(
                                text = "\n${dialog.missResetSummary}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { viewModel.dismissAlert() },
                        modifier = Modifier.testTag("alert_ok_button"),
                    ) {
                        Text("Got it")
                    }
                },
            )
        }

        is AlertDialogState.MissedDayReset -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismissAlert() },
                title = { Text(dialog.title) },
                text = { Text(dialog.message, style = MaterialTheme.typography.bodyMedium) },
                confirmButton = {
                    Button(
                        onClick = { viewModel.dismissAlert() },
                        modifier = Modifier.testTag("alert_ok_button"),
                    ) {
                        Text("Start Day 1 again")
                    }
                },
            )
        }

        is AlertDialogState.InfoMessage -> {
            AlertDialog(
                onDismissRequest = { viewModel.dismissAlert() },
                title = { Text(dialog.title) },
                text = { Text(dialog.message, style = MaterialTheme.typography.bodyMedium) },
                confirmButton = {
                    TextButton(onClick = { viewModel.dismissAlert() }) {
                        Text("OK")
                    }
                },
            )
        }

        null -> Unit
    }
}
