package com.example

import com.example.domain.DisciplineEngine
import com.example.domain.GridStatus
import com.example.domain.InrFormatter
import com.example.domain.IstDateUtil
import com.example.domain.MissTemplate
import com.example.domain.SavingsGrid
import com.example.domain.ServerClock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Automated verification of Spec Section 10 Acceptance Tests using an injectable IST server clock.
 */
class DisciplineAcceptanceTest {

    private class FixedClock(isoIstDateTime: String) : ServerClock {
        private val epoch: Long = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).apply {
            timeZone = IstDateUtil.IST_TIME_ZONE
        }.parse(isoIstDateTime)!!.time

        override fun nowEpochMillis(): Long = epoch
    }

    private fun baseGrid(
        n: Int = 20,
        startDate: String = "2026-12-01",
        struck: Map<String, String> = emptyMap(),
        lastStrikeDate: String? = null,
        awaitingRestart: Boolean = false,
        status: GridStatus = GridStatus.ACTIVE,
    ) = SavingsGrid(
        id = "grid_1",
        n = n.toLong(),
        status = status.name,
        startDate = startDate,
        struck = struck,
        lastStrikeDate = lastStrikeDate,
        awaitingRestart = awaitingRestart,
    )

    @Test
    fun test01_gridAmountsAndIndianGrouping() {
        val n = 20
        assertEquals(20L, DisciplineEngine.cellAmount(1, n))
        assertEquals(2000L, DisciplineEngine.cellAmount(100, n))
        assertEquals(101_000L, DisciplineEngine.totalForGrid(n))
        assertEquals("₹1,01,000", InrFormatter.format(101_000L))
        assertEquals("₹10,00,000", InrFormatter.format(1_000_000L))
    }

    @Test
    fun test02_validDepositStrikesMatchingCell() {
        val grid = baseGrid(n = 20, startDate = "2026-12-10")
        val outcome = DisciplineEngine.evaluateDeposit(
            grid = grid,
            userLastStrikeDate = null,
            lastProcessedRequestId = null,
            amount = 60L,
            requestId = "req-1",
            todayIst = "2026-12-10",
        )
        assertTrue(outcome is DisciplineEngine.DepositOutcome.Struck)
        val struck = outcome as DisciplineEngine.DepositOutcome.Struck
        assertEquals(3, struck.cell)
        assertEquals("2026-12-10", struck.updatedGrid.cellStrikeDate(3))
        assertFalse(struck.completed)
    }

    @Test
    fun test03_secondDepositSameDayRejected() {
        val grid = baseGrid(
            n = 20,
            startDate = "2026-12-09",
            struck = mapOf("3" to "2026-12-10"),
            lastStrikeDate = "2026-12-10",
        )
        val outcome = DisciplineEngine.evaluateDeposit(
            grid = grid,
            userLastStrikeDate = "2026-12-10",
            lastProcessedRequestId = "req-1",
            amount = 20L,
            requestId = "req-2",
            todayIst = "2026-12-10",
        )
        assertTrue(outcome is DisciplineEngine.DepositOutcome.Rejected)
        val rejected = outcome as DisciplineEngine.DepositOutcome.Rejected
        assertEquals(DisciplineEngine.RejectReason.ALREADY_STRUCK_TODAY, rejected.reason)
    }

    @Test
    fun test04_wrongAmountRejectedAndDayStaysOpen() {
        val grid = baseGrid(n = 20, startDate = "2026-12-10")
        val outcome = DisciplineEngine.evaluateDeposit(
            grid = grid,
            userLastStrikeDate = null,
            lastProcessedRequestId = null,
            amount = 30L,
            requestId = "req-bad",
            todayIst = "2026-12-10",
        )
        assertTrue(outcome is DisciplineEngine.DepositOutcome.Rejected)
        val rejected = outcome as DisciplineEngine.DepositOutcome.Rejected
        assertEquals(DisciplineEngine.RejectReason.AMOUNT_NOT_FOUND_OR_USED, rejected.reason)
        assertTrue(rejected.gridAfterMissCheck.struck.isEmpty())
        assertNull(rejected.gridAfterMissCheck.lastStrikeDate)
    }

    @Test
    fun test05_alreadyStruckCellAmountRejected() {
        val grid = baseGrid(
            n = 20,
            startDate = "2026-12-09",
            struck = mapOf("3" to "2026-12-09"),
            lastStrikeDate = "2026-12-09",
        )
        val outcome = DisciplineEngine.evaluateDeposit(
            grid = grid,
            userLastStrikeDate = "2026-12-09",
            lastProcessedRequestId = "req-old",
            amount = 60L,
            requestId = "req-dup-cell",
            todayIst = "2026-12-10",
        )
        assertTrue(outcome is DisciplineEngine.DepositOutcome.Rejected)
        assertEquals(
            DisciplineEngine.RejectReason.AMOUNT_NOT_FOUND_OR_USED,
            (outcome as DisciplineEngine.DepositOutcome.Rejected).reason,
        )
    }

    @Test
    fun test06_lateNightIstDepositCountsForThatDay() {
        val clock = FixedClock("2026-12-10 23:59:59")
        val serverDate = IstDateUtil.formatDateIst(clock.nowEpochMillis())
        assertEquals("2026-12-10", serverDate)

        val grid = baseGrid(n = 20, startDate = "2026-12-10")
        val outcome = DisciplineEngine.evaluateDeposit(
            grid = grid,
            userLastStrikeDate = null,
            lastProcessedRequestId = null,
            amount = 20L,
            requestId = "req-last-sec",
            todayIst = serverDate,
        )
        assertTrue(outcome is DisciplineEngine.DepositOutcome.Struck)
        assertEquals("2026-12-10", (outcome as DisciplineEngine.DepositOutcome.Struck).updatedUserLastStrikeDate)
    }

    @Test
    fun test07_test08_test09_missedDayResetAndIdempotency() {
        val ninetyEight = (1..98).associate { it.toString() to "2026-12-08" }
        val grid = baseGrid(
            n = 20,
            startDate = "2026-09-01",
            struck = ninetyEight,
            lastStrikeDate = "2026-12-08",
        )
        val expectedLost = (1..98).sumOf { it.toLong() * 20L }

        // Test 7: 00:00 check on 2026-12-10 (yesterday 2026-12-09 missed)
        val firstRun = DisciplineEngine.evaluateMissedDay(grid, todayIst = "2026-12-10")
        assertTrue(firstRun.wasReset)
        assertTrue(firstRun.shouldNotify)
        assertEquals(98, firstRun.cellsLost)
        assertEquals(expectedLost, firstRun.amountLost)
        assertEquals(20L, firstRun.updatedGrid.n)
        assertTrue(firstRun.updatedGrid.struck.isEmpty())
        assertEquals("2026-12-10", firstRun.updatedGrid.startDate)
        assertTrue(firstRun.updatedGrid.awaitingRestart)

        // Test 9: Scheduler runs twice same day -> no second reset, no second alert
        val secondRunSameDay = DisciplineEngine.evaluateMissedDay(firstRun.updatedGrid, todayIst = "2026-12-10")
        assertFalse(secondRunSameDay.wasReset)
        assertFalse(secondRunSameDay.shouldNotify)

        // Test 8: Next day still idle -> no new alert spam
        val nextDayRun = DisciplineEngine.evaluateMissedDay(firstRun.updatedGrid, todayIst = "2026-12-11")
        assertFalse(nextDayRun.shouldNotify)
        assertEquals("2026-12-11", nextDayRun.updatedGrid.startDate)
    }

    @Test
    fun test10_hundredthStrikeCompletesAndNeverResets() {
        val ninetyNine = (1..99).associate { it.toString() to "2026-12-09" }
        val grid = baseGrid(
            n = 20,
            startDate = "2026-09-01",
            struck = ninetyNine,
            lastStrikeDate = "2026-12-09",
        )
        val outcome = DisciplineEngine.evaluateDeposit(
            grid = grid,
            userLastStrikeDate = "2026-12-09",
            lastProcessedRequestId = "req-99",
            amount = 2000L, // cell 100
            requestId = "req-100",
            todayIst = "2026-12-10",
        )
        assertTrue(outcome is DisciplineEngine.DepositOutcome.Struck)
        val struck = outcome as DisciplineEngine.DepositOutcome.Struck
        assertTrue(struck.completed)
        assertEquals(GridStatus.COMPLETED, struck.updatedGrid.gridStatus)

        // Later missed-day check must NEVER reset completed grid
        val laterCheck = DisciplineEngine.evaluateMissedDay(struck.updatedGrid, todayIst = "2027-01-15")
        assertFalse(laterCheck.wasReset)
        assertFalse(laterCheck.shouldNotify)
        assertEquals(100, laterCheck.updatedGrid.struckCount)
    }

    @Test
    fun test11_reloadAfterDepositStartsTomorrow() {
        val startDate = DisciplineEngine.computeStartDate(
            todayIst = "2026-12-10",
            userLastStrikeDate = "2026-12-10",
        )
        assertEquals("2026-12-11", startDate)

        // Attempting deposit today on that tomorrow-started grid must reject
        val newGrid = baseGrid(n = 50, startDate = startDate)
        val outcome = DisciplineEngine.evaluateDeposit(
            grid = newGrid,
            userLastStrikeDate = "2026-12-10",
            lastProcessedRequestId = null,
            amount = 50L,
            requestId = "req-early",
            todayIst = "2026-12-10",
        )
        assertTrue(outcome is DisciplineEngine.DepositOutcome.Rejected)
        assertEquals(
            DisciplineEngine.RejectReason.NOT_STARTED,
            (outcome as DisciplineEngine.DepositOutcome.Rejected).reason,
        )
    }

    @Test
    fun test13_serverClockOverridesDeviceDate() {
        val serverClock = FixedClock("2026-12-10 08:00:00")
        val authoritativeToday = IstDateUtil.formatDateIst(serverClock.nowEpochMillis())
        // Device pretends it's 2026-12-09, server says 2026-12-10
        assertEquals("2026-12-10", authoritativeToday)
        val grid = baseGrid(n = 20, startDate = "2026-12-08", struck = mapOf("1" to "2026-12-08"), lastStrikeDate = "2026-12-08")
        val outcome = DisciplineEngine.evaluateDeposit(
            grid = grid,
            userLastStrikeDate = "2026-12-08",
            lastProcessedRequestId = null,
            amount = 40L,
            requestId = "req-tampered-device",
            todayIst = authoritativeToday,
        )
        assertTrue(outcome is DisciplineEngine.DepositOutcome.Struck)
        val struck = outcome as DisciplineEngine.DepositOutcome.Struck
        assertTrue(struck.missResetBeforeStrike.wasReset) // 2026-12-09 was missed on server clock
        assertEquals("2026-12-10", struck.updatedGrid.cellStrikeDate(2))
    }

    @Test
    fun test14_duplicateRequestIdIgnored() {
        val grid = baseGrid(n = 20, startDate = "2026-12-10")
        val outcome = DisciplineEngine.evaluateDeposit(
            grid = grid,
            userLastStrikeDate = null,
            lastProcessedRequestId = "same-req-id",
            amount = 20L,
            requestId = "same-req-id",
            todayIst = "2026-12-10",
        )
        assertTrue(outcome is DisciplineEngine.DepositOutcome.DuplicateIgnored)
    }

    @Test
    fun missTemplateValidationAndRendering() {
        val def = MissTemplate.default()
        assertNull(MissTemplate.validate(def))
        assertNotNull(MissTemplate.validate(def.copy(subject = "  ")))
        assertNotNull(MissTemplate.validate(def.copy(subject = "a".repeat(101))))
        assertNotNull(MissTemplate.validate(def.copy(body = "a".repeat(1001))))

        val rendered = MissTemplate.render(
            templateText = "Hi {name}, missed {missed_date}, lost {cells_lost} ({amount_lost}), n={n}",
            name = "Aarav",
            missedDate = "2026-12-09",
            cellsLost = 10,
            amountLostInr = 1100L,
            n = 20,
        )
        assertEquals("Hi Aarav, missed 2026-12-09, lost 10 (₹1,100), n=20", rendered)
    }
}
