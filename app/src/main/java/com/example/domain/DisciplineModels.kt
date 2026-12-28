package com.example.domain

enum class GridStatus {
    ACTIVE,
    COMPLETED,
    DISCARDED;

    companion object {
        fun safeValueOf(raw: String?): GridStatus =
            entries.firstOrNull { it.name == raw } ?: ACTIVE
    }
}

enum class DisciplineEventType {
    STRIKE,
    REJECT,
    MISS,
    RELOAD,
    COMPLETE;

    companion object {
        fun safeValueOf(raw: String?): DisciplineEventType =
            entries.firstOrNull { it.name == raw } ?: REJECT
    }
}

data class MissTemplate(
    val subject: String = DEFAULT_SUBJECT,
    val body: String = DEFAULT_BODY,
    val push: String = DEFAULT_PUSH,
) {
    companion object {
        const val MAX_SUBJECT_LENGTH = 100
        const val MAX_BODY_LENGTH = 1000
        const val MAX_PUSH_LENGTH = 240

        const val DEFAULT_SUBJECT = "Savings grid reset after missed day ({missed_date})"
        const val DEFAULT_BODY =
            "Hi {name},\n\nYou missed recording a deposit on {missed_date}. Your 10×10 grid (n = ₹{n}) has been reset to Day 1.\n\nProgress cleared: {cells_lost} cells (total {amount_lost} recorded — no actual bank money was lost).\n\nRecord a deposit before midnight IST to rebuild your streak."
        const val DEFAULT_PUSH =
            "Missed {missed_date}: {cells_lost} cells ({amount_lost}) cleared. Grid reset to Day 1."

        val SUPPORTED_PLACEHOLDERS = listOf(
            "{name}",
            "{missed_date}",
            "{cells_lost}",
            "{amount_lost}",
            "{n}",
        )

        fun default() = MissTemplate()

        fun validate(template: MissTemplate): String? = when {
            template.subject.isBlank() -> "Message subject cannot be empty."
            template.subject.length > MAX_SUBJECT_LENGTH -> "Message subject must be $MAX_SUBJECT_LENGTH characters or fewer."
            template.body.isBlank() -> "Message body cannot be empty."
            template.body.length > MAX_BODY_LENGTH -> "Message body must be $MAX_BODY_LENGTH characters or fewer."
            template.push.isBlank() -> "Push message cannot be empty."
            template.push.length > MAX_PUSH_LENGTH -> "Push message must be $MAX_PUSH_LENGTH characters or fewer."
            else -> null
        }

        fun render(
            templateText: String,
            name: String,
            missedDate: String,
            cellsLost: Int,
            amountLostInr: Long,
            n: Int,
        ): String {
            return templateText
                .replace("{name}", name.ifBlank { "Saver" })
                .replace("{missed_date}", missedDate)
                .replace("{cells_lost}", cellsLost.toString())
                .replace("{amount_lost}", InrFormatter.format(amountLostInr))
                .replace("{n}", n.toString())
        }
    }
}

data class UserProfile(
    val id: String = LOCAL_PROFILE_ID,
    val name: String = "Saver",
    val lastStrikeDate: String? = null,
    val lastProcessedRequestId: String? = null,
    val missTemplate: MissTemplate = MissTemplate.default(),
) {
    companion object {
        const val LOCAL_PROFILE_ID = "local"
    }
}

data class SavingsGrid(
    val id: String = "",
    val n: Long = 0L,
    val status: String = GridStatus.ACTIVE.name,
    val startDate: String = "",
    val completedAtMillis: Long? = null,
    val struck: Map<String, String> = emptyMap(),
    val lastStrikeDate: String? = null,
    val awaitingRestart: Boolean = false,
    val savedPngExported: Boolean = false,
    val createdAtMillis: Long = 0L,
    val updatedAtMillis: Long = 0L,
) {
    val gridStatus: GridStatus
        get() = GridStatus.safeValueOf(status)

    val nInt: Int
        get() = n.toInt()

    val struckCount: Int
        get() = struck.size

    val totalAmount: Long
        get() = DisciplineEngine.totalForGrid(nInt)

    val largestCellAmount: Long
        get() = DisciplineEngine.cellAmount(100, nInt)

    val savedAmount: Long
        get() = struck.keys.sumOf { key ->
            val cell = key.toIntOrNull() ?: 0
            if (cell in 1..100) DisciplineEngine.cellAmount(cell, nInt) else 0L
        }

    val remainingAmount: Long
        get() = (totalAmount - savedAmount).coerceAtLeast(0L)

    fun isCellStruck(cell: Int): Boolean = struck.containsKey(cell.toString())

    fun cellStrikeDate(cell: Int): String? = struck[cell.toString()]
}

data class DisciplineEvent(
    val id: String = "",
    val type: String = DisciplineEventType.STRIKE.name,
    val amount: Long = 0L,
    val detail: String? = null,
    val requestId: String? = null,
    val gridId: String? = null,
    val createdAtMillis: Long = 0L,
) {
    val eventType: DisciplineEventType
        get() = DisciplineEventType.safeValueOf(type)
}
