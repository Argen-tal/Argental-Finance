package com.argental.finance.domain.accounting

import com.argental.finance.data.local.entity.RecurringScheduleEntity
import com.argental.finance.domain.model.RecurrenceFrequency
import com.argental.finance.domain.model.RecurringScheduleStatus
import java.time.LocalDate
import java.time.YearMonth

enum class CommitmentDueBucket(val displayName: String) {
    OVERDUE("Overdue"),
    DUE_TODAY("Due Today"),
    UPCOMING("Upcoming"),
    PAUSED("Paused"),
    INACTIVE("Inactive")
}

data class CommitmentDueEvaluation(
    val schedule: RecurringScheduleEntity,
    val effectiveStatus: RecurringScheduleStatus,
    val bucket: CommitmentDueBucket,
    val daysDeltaFromToday: Long
) {
    val isActionableForConfirmation: Boolean
        get() = effectiveStatus == RecurringScheduleStatus.ACTIVE

    val daysOverdue: Long
        get() = if (bucket == CommitmentDueBucket.OVERDUE) -daysDeltaFromToday else 0L

    val daysUntilDue: Long
        get() = if (bucket == CommitmentDueBucket.UPCOMING) daysDeltaFromToday else 0L
}

object RecurrenceScheduler {

    fun anchorDayFromEpochDay(epochDay: Long): Int {
        return LocalDate.ofEpochDay(epochDay).dayOfMonth
    }

    fun resolveEffectiveStatus(schedule: RecurringScheduleEntity): RecurringScheduleStatus {
        return when {
            schedule.status == RecurringScheduleStatus.INACTIVE -> RecurringScheduleStatus.INACTIVE
            schedule.status == RecurringScheduleStatus.PAUSED || !schedule.isActive ->
                RecurringScheduleStatus.PAUSED
            else -> RecurringScheduleStatus.ACTIVE
        }
    }

    fun nextDueEpochDay(
        currentDueEpochDay: Long,
        frequency: RecurrenceFrequency,
        anchorDayOfMonth: Int
    ): Long {
        val current = LocalDate.ofEpochDay(currentDueEpochDay)
        val clampedAnchor = anchorDayOfMonth.coerceIn(1, 31)

        val nextDate = when (frequency) {
            RecurrenceFrequency.DAILY -> current.plusDays(1L)
            RecurrenceFrequency.WEEKLY -> current.plusWeeks(1L)
            RecurrenceFrequency.MONTHLY -> {
                val targetMonth = YearMonth.from(current).plusMonths(1L)
                targetMonth.atDay(clampedAnchor.coerceAtMost(targetMonth.lengthOfMonth()))
            }
            RecurrenceFrequency.QUARTERLY -> {
                val targetMonth = YearMonth.from(current).plusMonths(3L)
                targetMonth.atDay(clampedAnchor.coerceAtMost(targetMonth.lengthOfMonth()))
            }
            RecurrenceFrequency.YEARLY -> {
                val targetMonth = YearMonth.from(current).plusYears(1L)
                targetMonth.atDay(clampedAnchor.coerceAtMost(targetMonth.lengthOfMonth()))
            }
        }
        return nextDate.toEpochDay()
    }

    fun evaluate(
        schedule: RecurringScheduleEntity,
        todayEpochDay: Long
    ): CommitmentDueEvaluation {
        val effectiveStatus = resolveEffectiveStatus(schedule)
        val delta = schedule.nextDueEpochDay - todayEpochDay
        val bucket = when (effectiveStatus) {
            RecurringScheduleStatus.PAUSED -> CommitmentDueBucket.PAUSED
            RecurringScheduleStatus.INACTIVE -> CommitmentDueBucket.INACTIVE
            RecurringScheduleStatus.ACTIVE -> when {
                delta < 0L -> CommitmentDueBucket.OVERDUE
                delta == 0L -> CommitmentDueBucket.DUE_TODAY
                else -> CommitmentDueBucket.UPCOMING
            }
        }
        return CommitmentDueEvaluation(
            schedule = schedule,
            effectiveStatus = effectiveStatus,
            bucket = bucket,
            daysDeltaFromToday = delta
        )
    }

    fun previewUpcomingDates(
        startDueEpochDay: Long,
        frequency: RecurrenceFrequency,
        anchorDayOfMonth: Int,
        count: Int
    ): List<Long> {
        if (count <= 0) return emptyList()
        val result = ArrayList<Long>(count)
        var cursor = startDueEpochDay
        repeat(count) {
            result.add(cursor)
            cursor = nextDueEpochDay(cursor, frequency, anchorDayOfMonth)
        }
        return result
    }
}
