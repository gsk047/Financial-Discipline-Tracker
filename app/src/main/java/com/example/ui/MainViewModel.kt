package com.example.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.DepositActionResult
import com.example.data.LocalDisciplineRepository
import com.example.domain.DisciplineEngine
import com.example.domain.DisciplineEvent
import com.example.domain.GridStatus
import com.example.domain.InrFormatter
import com.example.domain.IstDateUtil
import com.example.domain.MissTemplate
import com.example.domain.SavingsGrid
import com.example.domain.UserProfile
import com.example.export.NotificationHelper
import com.example.export.PngExporter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    val isBusy: Boolean = false,
    val todayIst: String = "",
    val profile: UserProfile = UserProfile(),
    val activeGrid: SavingsGrid? = null,
    val completedGrids: List<SavingsGrid> = emptyList(),
    val recentEvents: List<DisciplineEvent> = emptyList(),
    val errorMessage: String? = null,
    val alertDialog: AlertDialogState? = null,
    val lastExportedPng: LastExportedPng? = null,
) {
    val struckToday: Boolean
        get() {
            if (todayIst.isBlank()) return false
            return profile.lastStrikeDate == todayIst || activeGrid?.lastStrikeDate == todayIst
        }

    val activeGridStartsTomorrow: Boolean
        get() {
            if (todayIst.isBlank()) return false
            val start = activeGrid?.startDate ?: return false
            return IstDateUtil.isAfter(start, todayIst)
        }
}

class MainViewModel(
    private val repository: LocalDisciplineRepository,
    private val appContext: Context,
) : ViewModel() {

    private val _isBusy = MutableStateFlow(false)
    private val _todayIst = MutableStateFlow(repository.todayIst())
    private val _alertDialog = MutableStateFlow<AlertDialogState?>(null)
    private val _errorMessage = MutableStateFlow<String?>(null)
    private val _lastExportedPng = MutableStateFlow<LastExportedPng?>(null)

    private var lastCheckedGridId: String? = null

    private val profileFlow = repository.observeProfile()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), UserProfile())

    private val gridsFlow = repository.observeGrids()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private val eventsFlow = repository.observeRecentEvents()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), emptyList())

    private val baseState = combine(profileFlow, gridsFlow, eventsFlow) { profile, grids, events ->
        val list = grids.orEmpty()
        val active = list.firstOrNull { it.gridStatus == GridStatus.ACTIVE }
        val completed = list.filter { it.gridStatus == GridStatus.COMPLETED }
        AppUiState(
            isLoading = grids == null,
            todayIst = _todayIst.value,
            profile = profile,
            activeGrid = active,
            completedGrids = completed,
            recentEvents = events,
        )
    }

    private val overlayState = combine(
        _isBusy,
        _todayIst,
        _alertDialog,
        _errorMessage,
        _lastExportedPng,
    ) { busy, today, alert, err, lastPng ->
        OverlaySnapshot(busy, today, alert, err, lastPng)
    }

    val uiState: StateFlow<AppUiState> = combine(baseState, overlayState) { base, overlay ->
        base.copy(
            isBusy = overlay.isBusy,
            todayIst = overlay.todayIst,
            alertDialog = overlay.alertDialog,
            errorMessage = overlay.errorMessage,
            lastExportedPng = overlay.lastExportedPng,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
        initialValue = AppUiState(isLoading = true, todayIst = repository.todayIst()),
    )

    init {
        viewModelScope.launch {
            repository.ensureLocalProfile()
            refreshDateAndCheckMiss()
        }
        observeActiveGridForMissCheck()
    }

    private fun observeActiveGridForMissCheck() {
        viewModelScope.launch {
            gridsFlow.collect { grids ->
                val active = grids?.firstOrNull { it.gridStatus == GridStatus.ACTIVE } ?: return@collect
                if (active.id == lastCheckedGridId) return@collect
                lastCheckedGridId = active.id
                runMissedDayCheck(active.id)
            }
        }
    }

    fun refreshDateAndCheckMiss() {
        _todayIst.value = repository.todayIst()
        val activeId = uiState.value.activeGrid?.id ?: return
        viewModelScope.launch {
            runMissedDayCheck(activeId)
        }
    }

    private suspend fun runMissedDayCheck(activeGridId: String) {
        val missNotification = repository.checkMissedDay(activeGridId) ?: return
        _todayIst.value = repository.todayIst()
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

    fun createOrReloadGrid(n: Long, isReload: Boolean, onSuccess: () -> Unit) {
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            _todayIst.value = repository.todayIst()
            val existingActiveId = uiState.value.activeGrid?.id
            repository.createOrReloadGrid(
                n = n,
                existingActiveGridId = existingActiveId,
                isReload = isReload,
            ).onSuccess { newGridId ->
                lastCheckedGridId = newGridId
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
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            _todayIst.value = repository.todayIst()
            repository.recordDeposit(
                gridId = activeGrid.id,
                amount = amount,
                requestId = requestId,
            ).onSuccess { result ->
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
                            DisciplineEngine.RejectReason.ALREADY_STRUCK_TODAY -> {
                                NotificationHelper.notifySecondDeposit(appContext, result.message)
                                "Second deposit rejected"
                            }
                            DisciplineEngine.RejectReason.NOT_STARTED -> {
                                "Grid starts tomorrow"
                            }
                            DisciplineEngine.RejectReason.AMOUNT_NOT_FOUND_OR_USED -> {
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
            val userName = uiState.value.profile.name.ifBlank { "Saver" }
            PngExporter.exportCompletedGridToDevice(appContext, grid, userName)
                .onSuccess { export ->
                    _lastExportedPng.value = LastExportedPng(grid.id, export.uri, export.displayPath)
                    repository.markGridPngExported(grid.id)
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

    fun saveProfileName(name: String) {
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            repository.updateProfileName(name)
                .onSuccess {
                    _alertDialog.value = AlertDialogState.InfoMessage(
                        title = "Name updated",
                        message = "Your display name has been saved locally.",
                    )
                }
                .onFailure { err ->
                    _errorMessage.value = err.localizedMessage ?: "Could not update name."
                }
            _isBusy.value = false
        }
    }

    fun saveMissTemplate(template: MissTemplate) {
        val validationError = MissTemplate.validate(template)
        if (validationError != null) {
            _errorMessage.value = validationError
            return
        }
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            repository.updateMissTemplate(template)
                .onSuccess {
                    _alertDialog.value = AlertDialogState.InfoMessage(
                        title = "Template saved",
                        message = "Your missed-day alert message has been saved locally.",
                    )
                }
                .onFailure { err ->
                    _errorMessage.value = err.localizedMessage ?: "Could not save message template."
                }
            _isBusy.value = false
        }
    }

    fun clearAllData() {
        viewModelScope.launch {
            _isBusy.value = true
            _errorMessage.value = null
            repository.clearAllLocalData()
            lastCheckedGridId = null
            _lastExportedPng.value = null
            _alertDialog.value = AlertDialogState.InfoMessage(
                title = "Data cleared",
                message = "All local grids, activity logs, and settings have been reset.",
            )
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
        val todayIst: String,
        val alertDialog: AlertDialogState?,
        val errorMessage: String?,
        val lastExportedPng: LastExportedPng?,
    )

    private companion object {
        const val STOP_TIMEOUT_MS = 5000L
    }
}
