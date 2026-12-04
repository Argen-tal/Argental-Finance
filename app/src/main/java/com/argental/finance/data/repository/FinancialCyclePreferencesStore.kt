package com.argental.finance.data.repository

import android.content.Context
import com.argental.finance.domain.model.BudgetPayFrequency
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton

data class FinancialCyclePreferences(
    val payFrequency: BudgetPayFrequency = BudgetPayFrequency.MONTHLY_CALENDAR,
    val customStartDayOfMonth: Int = 1,
    val cycleAnchorEpochDay: Long = LocalDate.of(2026, 1, 1).toEpochDay(),
    val onboardingCompletedOrDismissed: Boolean = false
)

@Singleton
class FinancialCyclePreferencesStore private constructor(
    private val storage: Storage
) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(SharedPrefsStorage(context))

    /** In-memory constructor for JVM unit tests without Android Context. */
    constructor(
        initialPreferences: FinancialCyclePreferences = FinancialCyclePreferences()
    ) : this(InMemoryStorage(initialPreferences))

    private val _preferences = MutableStateFlow(storage.read())
    val preferences: StateFlow<FinancialCyclePreferences> = _preferences.asStateFlow()

    fun updateCycleSettings(
        payFrequency: BudgetPayFrequency,
        customStartDayOfMonth: Int,
        cycleAnchorEpochDay: Long
    ) {
        val sanitizedDay = customStartDayOfMonth.coerceIn(1, 31)
        val updated = _preferences.value.copy(
            payFrequency = payFrequency,
            customStartDayOfMonth = sanitizedDay,
            cycleAnchorEpochDay = cycleAnchorEpochDay
        )
        storage.write(updated)
        _preferences.value = updated
    }

    fun markOnboardingCompletedOrDismissed() {
        val updated = _preferences.value.copy(onboardingCompletedOrDismissed = true)
        storage.write(updated)
        _preferences.value = updated
    }

    private interface Storage {
        fun read(): FinancialCyclePreferences
        fun write(preferences: FinancialCyclePreferences)
    }

    private class InMemoryStorage(
        private var current: FinancialCyclePreferences
    ) : Storage {
        override fun read(): FinancialCyclePreferences = current
        override fun write(preferences: FinancialCyclePreferences) {
            current = preferences
        }
    }

    private class SharedPrefsStorage(context: Context) : Storage {
        private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        override fun read(): FinancialCyclePreferences {
            val defaultAnchor = LocalDate.of(2026, 1, 1).toEpochDay()
            return FinancialCyclePreferences(
                payFrequency = BudgetPayFrequency.fromNameOrDefault(
                    prefs.getString(KEY_PAY_FREQUENCY, BudgetPayFrequency.MONTHLY_CALENDAR.name)
                ),
                customStartDayOfMonth = prefs.getInt(KEY_CUSTOM_DAY, 1).coerceIn(1, 31),
                cycleAnchorEpochDay = prefs.getLong(KEY_CYCLE_ANCHOR_EPOCH_DAY, defaultAnchor),
                onboardingCompletedOrDismissed = prefs.getBoolean(
                    KEY_ONBOARDING_DONE_OR_DISMISSED,
                    false
                )
            )
        }

        override fun write(preferences: FinancialCyclePreferences) {
            prefs.edit()
                .putString(KEY_PAY_FREQUENCY, preferences.payFrequency.name)
                .putInt(KEY_CUSTOM_DAY, preferences.customStartDayOfMonth)
                .putLong(KEY_CYCLE_ANCHOR_EPOCH_DAY, preferences.cycleAnchorEpochDay)
                .putBoolean(
                    KEY_ONBOARDING_DONE_OR_DISMISSED,
                    preferences.onboardingCompletedOrDismissed
                )
                .apply()
        }

        private companion object {
            const val PREFS_NAME = "argental_financial_cycle_prefs"
            const val KEY_PAY_FREQUENCY = "pay_frequency"
            const val KEY_CUSTOM_DAY = "custom_start_day_of_month"
            const val KEY_CYCLE_ANCHOR_EPOCH_DAY = "cycle_anchor_epoch_day"
            const val KEY_ONBOARDING_DONE_OR_DISMISSED = "onboarding_completed_or_dismissed"
        }
    }
}
