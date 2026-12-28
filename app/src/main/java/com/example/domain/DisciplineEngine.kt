package com.example.domain

/**
 * Pure, deterministic rule engine implementing Sections 4.1–4.7 of the spec.
 * Both the Android app and local acceptance tests execute this exact logic
 * with an injectable [ServerClock].
 */
object DisciplineEngine {
    const val GRID_SIZE = 100
    const val GRID_COLUMNS = 10
    const val TOTAL_MULTIPLIER = 5050L // 1 + 2 + ... + 100 = 5050
    const val MIN_N = 1
    const val MAX_N = 10_000 // Section 12 #1 default

    fun validateN(n: Long): String? = when {
        n < MIN_N -> "Base amount must be at least ₹1."
        n > MAX_N -> "Maximum base amount is ${InrFormatter.format(MAX_N)} (largest cell ${InrFormatter.format(MAX_N * 100L)})."
        else -> null
    }

    fun cellAmount(cell: Int, n: Int): Long {
        require(cell in 1..GRID_SIZE) { "Cell must be between 1 and $GRID_SIZE" }
        return cell.toLong() * n.toLong()
    }

    fun totalForGrid(n: Int): Long = TOTAL_MULTIPLIER * n.toLong()

    /**
     * Resolves cell index (1..100) for an exact whole-rupee deposit amount.
     * Returns null if amount is not an exact positive multiple of n in 1..100.
     */
    fun findCellForAmount(amount: Long, n: Int): Int? {
        if (n <= 0 || amount <= 0L) return null
        if (amount % n.toLong() != 0L) return null
        val cell = amount / n.toLong()
        return if (cell in 1L..GRID_SIZE.toLong()) cell.toInt() else null
    }

    /**
     * Section 4.7: If the user already struck a cell today, a newly created or
     * reloaded grid starts tomorrow IST.
     */
    fun computeStartDate(todayIst: String, userLastStrikeDate: String?): String {
        return if (userLastStrikeDate == todayIst) {
            IstDateUtil.addDays(todayIst, 1)
        } else {
            todayIst
        }
    }

    data class MissCheckResult(
        val updatedGrid: SavingsGrid,
        val wasReset: Boolean,
        val shouldNotify: Boolean,
        val missedDate: String? = null,
        val cellsLost: Int = 0,
        val amountLost: Long = 0L,
    )

    /**
     * Section 4.4 missed-day rule:
     * coveredThrough = lastStrikeDate if present, else startDate - 1.
     * Miss if coveredThrough < yesterday.
     * Completed grids are never reset.
     * Already-reset idle grids (awaitingRestart == true) do NOT send duplicate alerts.
     */
    fun evaluateMissedDay(
        grid: SavingsGrid,
        todayIst: String,
    ): MissCheckResult {
        if (grid.gridStatus != GridStatus.ACTIVE) {
            return MissCheckResult(updatedGrid = grid, wasReset = false, shouldNotify = false)
        }
        val yesterdayIst = IstDateUtil.addDays(todayIst, -1)
        val coveredThrough = grid.lastStrikeDate ?: IstDateUtil.addDays(grid.startDate, -1)

        if (!IstDateUtil.isBefore(coveredThrough, yesterdayIst)) {
            return MissCheckResult(updatedGrid = grid, wasReset = false, shouldNotify = false)
        }

        // Already reset after a prior miss and user has not recorded a deposit since -> no spam.
        if (grid.awaitingRestart && grid.struck.isEmpty()) {
            val advancedGrid = if (grid.startDate != todayIst) {
                grid.copy(startDate = todayIst)
            } else {
                grid
            }
            return MissCheckResult(
                updatedGrid = advancedGrid,
                wasReset = advancedGrid != grid,
                shouldNotify = false,
            )
        }

        val cellsLost = grid.struckCount
        val amountLost = grid.savedAmount
        val resetGrid = grid.copy(
            struck = emptyMap(),
            lastStrikeDate = null,
            startDate = todayIst,
            awaitingRestart = true,
        )
        return MissCheckResult(
            updatedGrid = resetGrid,
            wasReset = true,
            shouldNotify = true,
            missedDate = yesterdayIst,
            cellsLost = cellsLost,
            amountLost = amountLost,
        )
    }

    enum class RejectReason {
        NOT_STARTED,
        ALREADY_STRUCK_TODAY,
        AMOUNT_NOT_FOUND_OR_USED,
    }

    sealed interface DepositOutcome {
        data class DuplicateIgnored(val requestId: String) : DepositOutcome

        data class Struck(
            val updatedGrid: SavingsGrid,
            val updatedUserLastStrikeDate: String,
            val cell: Int,
            val amount: Long,
            val completed: Boolean,
            val missResetBeforeStrike: MissCheckResult,
        ) : DepositOutcome

        data class Rejected(
            val reason: RejectReason,
            val message: String,
            val gridAfterMissCheck: SavingsGrid,
            val missResetBeforeReject: MissCheckResult,
        ) : DepositOutcome
    }

    /**
     * Section 4.3 deposit evaluation in the exact required order:
     * 0. Idempotency check on requestId.
     * 1. Apply any pending missed-day reset (4.4).
     * 2. Grid not started yet (starts tomorrow): reject.
     * 3. A cell was already struck today: reject and notify.
     * 4. Amount matches no open cell: reject and notify; day stays open.
     * 5. Strike cell; mark COMPLETED on 100th cell.
     */
    fun evaluateDeposit(
        grid: SavingsGrid,
        userLastStrikeDate: String?,
        lastProcessedRequestId: String?,
        amount: Long,
        requestId: String,
        todayIst: String,
    ): DepositOutcome {
        if (requestId.isNotBlank() && requestId == lastProcessedRequestId) {
            return DepositOutcome.DuplicateIgnored(requestId)
        }

        // Step 1: Pending missed-day reset
        val missResult = evaluateMissedDay(grid, todayIst)
        val workingGrid = missResult.updatedGrid

        if (workingGrid.gridStatus != GridStatus.ACTIVE) {
            return DepositOutcome.Rejected(
                reason = RejectReason.AMOUNT_NOT_FOUND_OR_USED,
                message = "This grid is already completed. Start a new grid to continue saving.",
                gridAfterMissCheck = workingGrid,
                missResetBeforeReject = missResult,
            )
        }

        // Step 2: Grid starts tomorrow
        if (IstDateUtil.isAfter(workingGrid.startDate, todayIst)) {
            return DepositOutcome.Rejected(
                reason = RejectReason.NOT_STARTED,
                message = "Your grid starts tomorrow (${IstDateUtil.formatDisplayDate(workingGrid.startDate)}). You already recorded a deposit today.",
                gridAfterMissCheck = workingGrid,
                missResetBeforeReject = missResult,
            )
        }

        // Step 3: Already struck today (cross-grid or on this grid)
        if (userLastStrikeDate == todayIst || workingGrid.lastStrikeDate == todayIst) {
            return DepositOutcome.Rejected(
                reason = RejectReason.ALREADY_STRUCK_TODAY,
                message = "You have already struck a cell today ($todayIst). Only one deposit per day IST is allowed.",
                gridAfterMissCheck = workingGrid,
                missResetBeforeReject = missResult,
            )
        }

        // Step 4: Match open cell
        val cell = findCellForAmount(amount, workingGrid.nInt)
        if (cell == null) {
            val validMin = InrFormatter.format(workingGrid.nInt)
            val validMax = InrFormatter.format(workingGrid.largestCellAmount)
            return DepositOutcome.Rejected(
                reason = RejectReason.AMOUNT_NOT_FOUND_OR_USED,
                message = "${InrFormatter.format(amount)} does not match any cell. Enter a multiple of $validMin between $validMin and $validMax. Today is still open.",
                gridAfterMissCheck = workingGrid,
                missResetBeforeReject = missResult,
            )
        }

        if (workingGrid.isCellStruck(cell)) {
            val prevDate = workingGrid.cellStrikeDate(cell) ?: "earlier"
            return DepositOutcome.Rejected(
                reason = RejectReason.AMOUNT_NOT_FOUND_OR_USED,
                message = "Cell $cell (${InrFormatter.format(amount)}) was already struck on $prevDate. Pick an open cell — today is still open.",
                gridAfterMissCheck = workingGrid,
                missResetBeforeReject = missResult,
            )
        }

        // Step 5: Strike cell
        val updatedStruck = workingGrid.struck.toMutableMap().apply {
            put(cell.toString(), todayIst)
        }
        val completed = updatedStruck.size >= GRID_SIZE
        val updatedGrid = workingGrid.copy(
            struck = updatedStruck,
            lastStrikeDate = todayIst,
            awaitingRestart = false,
            status = if (completed) GridStatus.COMPLETED.name else GridStatus.ACTIVE.name,
        )

        return DepositOutcome.Struck(
            updatedGrid = updatedGrid,
            updatedUserLastStrikeDate = todayIst,
            cell = cell,
            amount = amount,
            completed = completed,
            missResetBeforeStrike = missResult,
        )
    }
}
