package com.example.ui

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.DepositActionResult
import com.example.data.DisciplineRepository
import com.example.data.NetworkMonitor
import com.example.domain.DisciplineEvent
import com.example.domain.GridStatus
import com.example.domain.InrFormatter
import com.example.domain.IstDateUtil
import com.example.domain.MissTemplate
import com.example.domain.SavingsGrid
import com.example.domain.UserProfile
import com.example.export.NotificationHelper
import com.example.export.PngExporter
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

sealed interface AlertDialogState {
    data class DepositStruck(
        val cell: Int,
        val amount: Long,
        val completed: Boolean,
        val totalAmount: Long,
        val missResetSummary: String? = null,
    ) : AlertDialogState

    data class DepositRejected(
        val title: String,
        val message: String,
        val missResetSummary: String? = null,
    ) : AlertDialogState

    data class MissedDayReset(
        val title: String,
        val message: String,
    ) : AlertDialogState

    data class InfoMessage(
        val title: String,
        val message: String,
    ) : AlertDialogState
}

data class LastExportedPng(
    val gridId: String,
    val uri: Uri,
    val displayPath: String,
)

data class AppUiState(
    val isLoading: Boolean = true,
    val isOnline: Boolean = true,
    val isBusy: Boolean = false,
    val serverTodayIst: String? = null,
    val profile: UserProfile? = null,
    val activeGrid: SavingsGrid? = null,
    val completedGrids: List<SavingsGrid> = emptyList(),
    val recentEvents: List<DisciplineEvent> = emptyList(),
    val errorMessage: String? = null,
    val alertDialog: AlertDialogState? = null,
    val lastExportedPng: LastExportedPng? = null,
    val accountDeleted: Boolean = false,
) {
    val struckToday: Boolean
        get() {
            val today = serverTodayIst ?: return false
            return profile?.lastStrikeDate == today || activeGrid?.lastStrikeDate == today
        }

    val activeGridStartsTomorrow: Boolean
        get() {
            val today = serverTodayIst ?: return false
            val start = activeGrid?.startDate ?: return false
            return IstDateUtil.isAfter(start, today)
        }

    val latestCompletedUnsaved: Boolean
        get() {
            if (activeGrid != null) return false
            val latest = completedGrids.firstOrNull() ?: return false
            return !latest.savedPngExported
        }
}

class MainViewModel(
    private val repository: DisciplineRepository,
    private val networkMonitor: NetworkMonitor,
    private val appContext: Context,
    private val currentUserId: String,
) : ViewModel() {

    private val _isBusy = MutableStateFlow(false)
    private val _serverTodayIst = MutableStateFlow<String?>(null)
    private val _alertDialog = MutableStateFlow<AlertDialogState?>(null)
    private val _errorMessage = MutableStateFlow<String?>(null)
    private val _lastExportedPng = MutableStateFlow<LastExportedPng?>(null)
    private val _accountDeleted = MutableStateFlow(false)

    // Keep track of which active grid ID we already ran the startup missed-day check for
    private var lastCheckedGridId: String? = null

    private val _isOnline: StateFlow<Boolean> = networkMonitor.isOnline
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
            initialValue = networkMonitor.isCurrentlyOnline(),
        )

    private val remoteProfile: StateFlow<UserProfile?> = repository.observeUserProfile(currentUserId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing profile", firestoreError ?: error)
            _errorMessage.value = firestoreError?.message ?: "Unable to sync profile right now."
            emit(null)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private val cachedGrids: StateFlow<List<SavingsGrid>> = repository.observeCachedGrids(currentUserId)
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private val remoteGrids: StateFlow<Pair<Boolean, List<SavingsGrid>>> = repository.observeGrids(currentUserId)
        .map { true to it }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing grids", firestoreError ?: error)
            emit(false to emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false to emptyList())

    private val recentEvents: StateFlow<List<DisciplineEvent>> = repository.observeRecentEvents(currentUserId)
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            Log.w(TAG, "Error observing events", firestoreError ?: error)
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private val baseState = combine(
        _isOnline,
        remoteProfile,
        remoteGrids,
        cachedGrids,
        recentEvents,
    ) { online, profile, remotePair, cached, events ->
        val (hasRemoteLoaded, remoteList) = remotePair
        val effectiveGrids = if (online && hasRemoteLoaded) remoteList else {
            if (remoteList.isNotEmpty()) remoteList else cached
        }
        val active = effectiveGrids.firstOrNull { it.gridStatus == GridStatus.ACTIVE }
        val completed = effectiveGrids.filter { it.gridStatus == GridStatus.COMPLETED }
        val loading = online && !hasRemoteLoaded && cached.isEmpty()
        AppUiState(
            isLoading = loading,
            isOnline = online,
            profile = profile,
            activeGrid = active,
            completedGrids = completed,
            recentEvents = events,
        )
    }

    private val overlayState = combine(
        _isBusy,
        _serverTodayIst,
        _alertDialog,
        _errorMessage,
        _lastExportedPng,
    ) { busy, serverDate, alert, err, lastPng ->
        OverlaySnapshot(busy, serverDate, alert, err, lastPng)
    }

    val uiState: StateFlow<AppUiState> = combine(baseState, overlayState, _accountDeleted) { base, overlay, deleted ->
        base.copy(
            isBusy = overlay.isBusy,
            serverTodayIst = overlay.serverTodayIst,
            alertDialog = overlay.alertDialog,
            errorMessage = overlay.errorMessage,
            lastExportedPng = overlay.lastExportedPng,
            accountDeleted = deleted,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = AppUiState(isLoading = true, isOnline = networkMonitor.isCurrentlyOnline()),
    )

    init {
        initializeSession()
        observeActiveGridForMissCheck()
    }

    private fun initializeSession() {
        val currentUser = Firebase.auth.currentUser
        if (currentUser == null || currentUser.uid != currentUserId) return

        viewModelScope.launch {
            if (!networkMonitor.isCurrentlyOnline()) return@launch
            repository.ensureUserProfile(currentUser)
                .onFailure { _errorMessage.value = it.localizedMessage ?: "Failed to initialize account." }
            syncServerClock()
        }
    }

    private fun observeActiveGridForMissCheck() {
        viewModelScope.launch {
            combine(_isOnline, remoteGrids) { online, pair -> online to pair }
                .collect { (online, pair) ->
                    if (!online || !pair.first) return@collect
                    val active = pair.second.firstOrNull { it.gridStatus == GridStatus.ACTIVE } ?: return@collect
                    if (active.id == lastCheckedGridId) return@collect
                    lastCheckedGridId = active.id
                    runMissedDayCheck(active.id)
                }
        }
    }

    fun syncServerClock() {
        if (!networkMonitor.isCurrentlyOnline()) return
        viewModelScope.launch {
            repository.fetchServerTodayIst(currentUserId)
                .onSuccess { _serverTodayIst.value = it }
                .onFailure { Log.w(TAG, "Server clock sync failed", it) }
        }
    }

    private suspend fun runMissedDayCheck(activeGridId: String) {
        repository.checkMissedDay(currentUserId, activeGridId)
            .onSuccess { missNotification ->
                if (missNotification != null) {
                    NotificationHelper.notifyMissedDay(
                        context = appContext,
                        title = missNotification.subject,
                        body = missNotification.pushText,
                    )
                    _alertDialog.value = AlertDialogState.MissedDayReset(
                        title = missNotification.subject,
                        message = missNotification.body,
                    )
                }
                syncServerClock()
            }
            .onFailure {
                Log.w(TAG, "Missed-day check skipped", it)
            }
    }

    fun createOrReloadGrid(n: Long, isReload: Boolean, onSuccess: () -> Unit) {
        if (!networkMonitor.isCurrentlyOnline()) {
            _errorMessage.value = "Internet connection required to create or reload a grid."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            val existingActiveId = uiState.value.activeGrid?.id
            repository.createOrReloadGrid(
                userId = currentUserId,
                n = n,
                existingActiveGridId = existingActiveId,
                isReload = isReload,
            ).onSuccess { newGridId ->
                lastCheckedGridId = newGridId
                syncServerClock()
                onSuccess()
            }.onFailure { err ->
                _errorMessage.value = err.localizedMessage ?: "Failed to save grid."
            }
            _isBusy.value = false
        }
    }

    fun recordDeposit(amount: Long, requestId: String = UUID.randomUUID().toString()) {
        val activeGrid = uiState.value.activeGrid ?: run {
            _errorMessage.value = "Create a grid first."
            return
        }
        if (!networkMonitor.isCurrentlyOnline()) {
            _errorMessage.value = "You are offline. Connect to the internet to record a deposit."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            repository.recordDeposit(
                userId = currentUserId,
                gridId = activeGrid.id,
                amount = amount,
                requestId = requestId,
            ).onSuccess { result ->
                syncServerClock()
                when (result) {
                    is DepositActionResult.DuplicateIgnored -> Unit

                    is DepositActionResult.Struck -> {
                        val missSummary = if (result.missResetApplied && result.missedDate != null) {
                            "Note: Missed ${result.missedDate} cleared ${result.cellsLost} previous cells (${InrFormatter.format(result.amountLost)}) before today's deposit."
                        } else {
                            null
                        }
                        if (result.completed) {
                            NotificationHelper.notifyCompleted(
                                appContext,
                                "All 100 cells struck! Total saved: ${InrFormatter.format(activeGrid.totalAmount)}. Save your PNG certificate.",
                            )
                        }
                        _alertDialog.value = AlertDialogState.DepositStruck(
                            cell = result.cell,
                            amount = result.amount,
                            completed = result.completed,
                            totalAmount = activeGrid.totalAmount,
                            missResetSummary = missSummary,
                        )
                    }

                    is DepositActionResult.Rejected -> {
                        val missSummary = if (result.missResetApplied && result.missedDate != null) {
                            "Note: Missed ${result.missedDate} cleared ${result.cellsLost} previous cells (${InrFormatter.format(result.amountLost)})."
                        } else {
                            null
                        }
                        val title = when (result.reason) {
                            com.example.domain.DisciplineEngine.RejectReason.ALREADY_STRUCK_TODAY -> {
                                NotificationHelper.notifySecondDeposit(appContext, result.message)
                                "Second deposit rejected"
                            }
                            com.example.domain.DisciplineEngine.RejectReason.NOT_STARTED -> {
                                "Grid starts tomorrow"
                            }
                            com.example.domain.DisciplineEngine.RejectReason.AMOUNT_NOT_FOUND_OR_USED -> {
                                NotificationHelper.notifyWrongAmount(appContext, result.message)
                                "Wrong amount"
                            }
                        }
                        _alertDialog.value = AlertDialogState.DepositRejected(
                            title = title,
                            message = result.message,
                            missResetSummary = missSummary,
                        )
                    }
                }
            }.onFailure { err ->
                _errorMessage.value = err.localizedMessage ?: "Failed to record deposit."
            }
            _isBusy.value = false
        }
    }

    fun exportCompletedGridPng(grid: SavingsGrid, shareToDriveAfter: Boolean = false) {
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            val userName = uiState.value.profile?.name ?: Firebase.auth.currentUser?.displayName ?: "Saver"
            PngExporter.exportCompletedGridToDevice(appContext, grid, userName)
                .onSuccess { export ->
                    _lastExportedPng.value = LastExportedPng(grid.id, export.uri, export.displayPath)
                    if (networkMonitor.isCurrentlyOnline()) {
                        repository.markGridPngExported(currentUserId, grid.id)
                    }
                    if (shareToDriveAfter) {
                        val launched = PngExporter.launchShareToDrive(appContext, export.uri, grid)
                        _alertDialog.value = AlertDialogState.InfoMessage(
                            title = "Saved to device",
                            message = if (launched) {
                                "Saved at ${export.displayPath}. Opening share sheet for Google Drive."
                            } else {
                                "Saved at ${export.displayPath}. Google Drive could not be opened — your local PNG copy is safe."
                            },
                        )
                    } else {
                        _alertDialog.value = AlertDialogState.InfoMessage(
                            title = "PNG saved",
                            message = "Certificate saved to ${export.displayPath}.",
                        )
                    }
                }
                .onFailure { err ->
                    _errorMessage.value = err.localizedMessage ?: "Failed to export PNG."
                }
            _isBusy.value = false
        }
    }

    fun shareExistingExportToDrive(grid: SavingsGrid) {
        val last = _lastExportedPng.value
        if (last != null && last.gridId == grid.id) {
            val launched = PngExporter.launchShareToDrive(appContext, last.uri, grid)
            if (!launched) {
                _errorMessage.value = "Could not open Google Drive. Your saved PNG remains on this device."
            }
        } else {
            exportCompletedGridPng(grid, shareToDriveAfter = true)
        }
    }

    fun saveMissTemplate(template: MissTemplate, onSaved: () -> Unit) {
        if (!networkMonitor.isCurrentlyOnline()) {
            _errorMessage.value = "Internet connection required to save message settings."
            return
        }
        val validationError = MissTemplate.validate(template)
        if (validationError != null) {
            _errorMessage.value = validationError
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            repository.updateMissTemplate(currentUserId, template)
                .onSuccess {
                    onSaved()
                    _alertDialog.value = AlertDialogState.InfoMessage(
                        title = "Template saved",
                        message = "Your missed-day push and email message has been updated.",
                    )
                }
                .onFailure { err ->
                    _errorMessage.value = err.localizedMessage ?: "Could not save message template."
                }
            _isBusy.value = false
        }
    }

    fun deleteAccount(onComplete: () -> Unit) {
        if (!networkMonitor.isCurrentlyOnline()) {
            _errorMessage.value = "Internet connection required to delete your account."
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            repository.deleteAccount(currentUserId)
                .onSuccess {
                    _accountDeleted.value = true
                    onComplete()
                }
                .onFailure { err ->
                    _errorMessage.value = err.localizedMessage
                        ?: "Failed to delete account. You may need to sign out and sign in again first."
                }
            _isBusy.value = false
        }
    }

    fun dismissAlert() {
        _alertDialog.value = null
    }

    fun clearError() {
        _errorMessage.value = null
    }

    private data class OverlaySnapshot(
        val isBusy: Boolean,
        val serverTodayIst: String?,
        val alertDialog: AlertDialogState?,
        val errorMessage: String?,
        val lastExportedPng: LastExportedPng?,
    )

    private companion object {
        const val TAG = "MainViewModel"
        const val STOP_TIMEOUT_MS = 5000L
    }
}
