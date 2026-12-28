package com.example.data

import androidx.room.withTransaction
import com.example.domain.DisciplineEngine
import com.example.domain.DisciplineEvent
import com.example.domain.DisciplineEventType
import com.example.domain.GridStatus
import com.example.domain.IstDateUtil
import com.example.domain.MissTemplate
import com.example.domain.SavingsGrid
import com.example.domain.ServerClock
import com.example.domain.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

sealed interface DepositActionResult {
    data class Struck(
        val cell: Int,
        val amount: Long,
        val completed: Boolean,
        val missResetApplied: Boolean,
        val missedDate: String? = null,
        val cellsLost: Int = 0,
        val amountLost: Long = 0L,
    ) : DepositActionResult

    data class Rejected(
        val reason: DisciplineEngine.RejectReason,
        val message: String,
        val missResetApplied: Boolean,
        val missedDate: String? = null,
        val cellsLost: Int = 0,
        val amountLost: Long = 0L,
    ) : DepositActionResult

    data class DuplicateIgnored(val requestId: String) : DepositActionResult
}

data class MissCheckNotification(
    val missedDate: String,
    val cellsLost: Int,
    val amountLost: Long,
    val n: Int,
    val subject: String,
    val body: String,
    val pushText: String,
)

class SystemServerClock : ServerClock {
    override fun nowEpochMillis(): Long = System.currentTimeMillis()
}

class LocalDisciplineRepository(
    private val db: LocalDisciplineDatabase,
    private val clock: ServerClock = SystemServerClock(),
) {
    private val profileDao = db.profileDao()
    private val gridDao = db.gridDao()
    private val eventDao = db.eventDao()

    fun todayIst(): String = IstDateUtil.formatDateIst(clock.nowEpochMillis())

    fun observeProfile(): Flow<UserProfile> =
        profileDao.observeProfile().map { it?.toDomain() ?: UserProfile() }

    fun observeGrids(): Flow<List<SavingsGrid>> =
        gridDao.observeGrids().map { list -> list.map { it.toDomain() } }

    fun observeRecentEvents(): Flow<List<DisciplineEvent>> =
        eventDao.observeRecentEvents().map { list -> list.map { it.toDomain() } }

    suspend fun ensureLocalProfile() {
        val existing = profileDao.getProfile()
        if (existing == null) {
            profileDao.upsert(LocalProfileEntity.fromDomain(UserProfile()))
        }
    }

    suspend fun checkMissedDay(activeGridId: String): MissCheckNotification? {
        val nowMs = clock.nowEpochMillis()
        val today = IstDateUtil.formatDateIst(nowMs)

        return db.withTransaction {
            val gridEntity = gridDao.getGridById(activeGridId) ?: return@withTransaction null
            val profile = profileDao.getProfile()?.toDomain() ?: UserProfile()
            val grid = gridEntity.toDomain()

            val missResult = DisciplineEngine.evaluateMissedDay(grid, today)
            if (!missResult.wasReset) return@withTransaction null

            val updatedGrid = missResult.updatedGrid.copy(updatedAtMillis = nowMs)
            gridDao.upsert(LocalGridEntity.fromDomain(updatedGrid))

            if (missResult.shouldNotify && missResult.missedDate != null) {
                eventDao.insert(
                    LocalEventEntity.fromDomain(
                        DisciplineEvent(
                            id = UUID.randomUUID().toString(),
                            type = DisciplineEventType.MISS.name,
                            amount = missResult.amountLost,
                            detail = "Missed ${missResult.missedDate}: ${missResult.cellsLost} cells cleared.",
                            gridId = activeGridId,
                            createdAtMillis = nowMs,
                        ),
                    ),
                )

                val tpl = profile.missTemplate
                MissCheckNotification(
                    missedDate = missResult.missedDate,
                    cellsLost = missResult.cellsLost,
                    amountLost = missResult.amountLost,
                    n = grid.nInt,
                    subject = MissTemplate.render(
                        tpl.subject, profile.name, missResult.missedDate, missResult.cellsLost, missResult.amountLost, grid.nInt,
                    ),
                    body = MissTemplate.render(
                        tpl.body, profile.name, missResult.missedDate, missResult.cellsLost, missResult.amountLost, grid.nInt,
                    ),
                    pushText = MissTemplate.render(
                        tpl.push, profile.name, missResult.missedDate, missResult.cellsLost, missResult.amountLost, grid.nInt,
                    ),
                )
            } else {
                null
            }
        }
    }

    suspend fun createOrReloadGrid(
        n: Long,
        existingActiveGridId: String?,
        isReload: Boolean,
    ): Result<String> = runCatching {
        val nError = DisciplineEngine.validateN(n)
        require(nError == null) { nError ?: "Invalid amount" }

        val nowMs = clock.nowEpochMillis()
        val today = IstDateUtil.formatDateIst(nowMs)
        val newGridId = UUID.randomUUID().toString()

        db.withTransaction {
            val profile = profileDao.getProfile()?.toDomain() ?: UserProfile().also {
                profileDao.upsert(LocalProfileEntity.fromDomain(it))
            }
            val startDate = DisciplineEngine.computeStartDate(today, profile.lastStrikeDate)

            if (existingActiveGridId != null) {
                val old = gridDao.getGridById(existingActiveGridId)?.toDomain()
                if (old != null && old.gridStatus == GridStatus.ACTIVE) {
                    gridDao.upsert(
                        LocalGridEntity.fromDomain(
                            old.copy(status = GridStatus.DISCARDED.name, updatedAtMillis = nowMs),
                        ),
                    )
                }
            }

            val newGrid = SavingsGrid(
                id = newGridId,
                n = n,
                status = GridStatus.ACTIVE.name,
                startDate = startDate,
                struck = emptyMap(),
                awaitingRestart = false,
                savedPngExported = false,
                createdAtMillis = nowMs,
                updatedAtMillis = nowMs,
            )
            gridDao.upsert(LocalGridEntity.fromDomain(newGrid))

            if (isReload) {
                eventDao.insert(
                    LocalEventEntity.fromDomain(
                        DisciplineEvent(
                            id = UUID.randomUUID().toString(),
                            type = DisciplineEventType.RELOAD.name,
                            amount = n,
                            detail = "Grid reloaded with base amount ₹$n (starts $startDate IST).",
                            gridId = newGridId,
                            createdAtMillis = nowMs,
                        ),
                    ),
                )
            }
        }

        newGridId
    }

    suspend fun recordDeposit(
        gridId: String,
        amount: Long,
        requestId: String,
    ): Result<DepositActionResult> = runCatching {
        require(gridId.isNotBlank()) { "No active grid found." }
        require(amount > 0L) { "Deposit amount must be greater than zero." }
        require(requestId.isNotBlank()) { "Request ID is required." }

        val nowMs = clock.nowEpochMillis()
        val today = IstDateUtil.formatDateIst(nowMs)

        db.withTransaction {
            val profile = profileDao.getProfile()?.toDomain() ?: UserProfile().also {
                profileDao.upsert(LocalProfileEntity.fromDomain(it))
            }
            val grid = gridDao.getGridById(gridId)?.toDomain()
                ?: error("Active grid no longer exists.")

            val eval = DisciplineEngine.evaluateDeposit(
                grid = grid,
                userLastStrikeDate = profile.lastStrikeDate,
                lastProcessedRequestId = profile.lastProcessedRequestId,
                amount = amount,
                requestId = requestId,
                todayIst = today,
            )

            when (eval) {
                is DisciplineEngine.DepositOutcome.DuplicateIgnored -> {
                    DepositActionResult.DuplicateIgnored(eval.requestId)
                }

                is DisciplineEngine.DepositOutcome.Rejected -> {
                    if (eval.missResetBeforeReject.wasReset) {
                        gridDao.upsert(
                            LocalGridEntity.fromDomain(
                                eval.gridAfterMissCheck.copy(updatedAtMillis = nowMs),
                            ),
                        )
                        if (eval.missResetBeforeReject.shouldNotify && eval.missResetBeforeReject.missedDate != null) {
                            eventDao.insert(
                                LocalEventEntity.fromDomain(
                                    DisciplineEvent(
                                        id = UUID.randomUUID().toString(),
                                        type = DisciplineEventType.MISS.name,
                                        amount = eval.missResetBeforeReject.amountLost,
                                        detail = "Missed ${eval.missResetBeforeReject.missedDate}: ${eval.missResetBeforeReject.cellsLost} cells cleared.",
                                        gridId = gridId,
                                        createdAtMillis = nowMs,
                                    ),
                                ),
                            )
                        }
                    }

                    eventDao.insert(
                        LocalEventEntity.fromDomain(
                            DisciplineEvent(
                                id = UUID.randomUUID().toString(),
                                type = DisciplineEventType.REJECT.name,
                                amount = amount,
                                detail = eval.message.take(240),
                                requestId = requestId,
                                gridId = gridId,
                                createdAtMillis = nowMs,
                            ),
                        ),
                    )
                    profileDao.upsert(
                        LocalProfileEntity.fromDomain(
                            profile.copy(lastProcessedRequestId = requestId),
                        ),
                    )

                    DepositActionResult.Rejected(
                        reason = eval.reason,
                        message = eval.message,
                        missResetApplied = eval.missResetBeforeReject.wasReset && eval.missResetBeforeReject.shouldNotify,
                        missedDate = eval.missResetBeforeReject.missedDate,
                        cellsLost = eval.missResetBeforeReject.cellsLost,
                        amountLost = eval.missResetBeforeReject.amountLost,
                    )
                }

                is DisciplineEngine.DepositOutcome.Struck -> {
                    if (eval.missResetBeforeStrike.shouldNotify && eval.missResetBeforeStrike.missedDate != null) {
                        eventDao.insert(
                            LocalEventEntity.fromDomain(
                                DisciplineEvent(
                                    id = UUID.randomUUID().toString(),
                                    type = DisciplineEventType.MISS.name,
                                    amount = eval.missResetBeforeStrike.amountLost,
                                    detail = "Missed ${eval.missResetBeforeStrike.missedDate}: ${eval.missResetBeforeStrike.cellsLost} cells cleared.",
                                    gridId = gridId,
                                    createdAtMillis = nowMs,
                                ),
                            ),
                        )
                    }

                    val finalGrid = eval.updatedGrid.copy(
                        completedAtMillis = if (eval.completed) nowMs else eval.updatedGrid.completedAtMillis,
                        updatedAtMillis = nowMs,
                    )
                    gridDao.upsert(LocalGridEntity.fromDomain(finalGrid))

                    profileDao.upsert(
                        LocalProfileEntity.fromDomain(
                            profile.copy(
                                lastStrikeDate = eval.updatedUserLastStrikeDate,
                                lastProcessedRequestId = requestId,
                            ),
                        ),
                    )

                    eventDao.insert(
                        LocalEventEntity.fromDomain(
                            DisciplineEvent(
                                id = UUID.randomUUID().toString(),
                                type = DisciplineEventType.STRIKE.name,
                                amount = eval.amount,
                                detail = "Cell ${eval.cell} struck on $today.",
                                requestId = requestId,
                                gridId = gridId,
                                createdAtMillis = nowMs,
                            ),
                        ),
                    )

                    if (eval.completed) {
                        eventDao.insert(
                            LocalEventEntity.fromDomain(
                                DisciplineEvent(
                                    id = UUID.randomUUID().toString(),
                                    type = DisciplineEventType.COMPLETE.name,
                                    amount = finalGrid.totalAmount,
                                    detail = "All 100 cells struck! Grid completed.",
                                    gridId = gridId,
                                    createdAtMillis = nowMs + 1L,
                                ),
                            ),
                        )
                    }

                    DepositActionResult.Struck(
                        cell = eval.cell,
                        amount = eval.amount,
                        completed = eval.completed,
                        missResetApplied = eval.missResetBeforeStrike.wasReset && eval.missResetBeforeStrike.shouldNotify,
                        missedDate = eval.missResetBeforeStrike.missedDate,
                        cellsLost = eval.missResetBeforeStrike.cellsLost,
                        amountLost = eval.missResetBeforeStrike.amountLost,
                    )
                }
            }
        }
    }

    suspend fun markGridPngExported(gridId: String) {
        val existing = gridDao.getGridById(gridId)?.toDomain() ?: return
        gridDao.upsert(
            LocalGridEntity.fromDomain(
                existing.copy(savedPngExported = true, updatedAtMillis = clock.nowEpochMillis()),
            ),
        )
    }

    suspend fun updateProfileName(name: String): Result<Unit> = runCatching {
        val trimmed = name.trim().ifBlank { "Saver" }.take(60)
        val existing = profileDao.getProfile()?.toDomain() ?: UserProfile()
        profileDao.upsert(LocalProfileEntity.fromDomain(existing.copy(name = trimmed)))
    }

    suspend fun updateMissTemplate(template: MissTemplate): Result<Unit> = runCatching {
        val error = MissTemplate.validate(template)
        require(error == null) { error ?: "Invalid message template" }
        val existing = profileDao.getProfile()?.toDomain() ?: UserProfile()
        profileDao.upsert(LocalProfileEntity.fromDomain(existing.copy(missTemplate = template)))
    }

    suspend fun clearAllLocalData() {
        db.withTransaction {
            gridDao.clearAll()
            eventDao.clearAll()
            profileDao.clearAll()
            profileDao.upsert(LocalProfileEntity.fromDomain(UserProfile()))
        }
    }
}
