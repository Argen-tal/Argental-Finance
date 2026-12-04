package com.argental.finance.data.repository

import android.content.Context
import com.argental.finance.core.money.SupportedCurrency
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

interface PrimaryCurrencyStore {
    val primaryCurrency: StateFlow<SupportedCurrency>
    fun setPrimaryCurrency(currency: SupportedCurrency)
}

@Singleton
class SharedPrefsPrimaryCurrencyStore @Inject constructor(
    @ApplicationContext context: Context
) : PrimaryCurrencyStore {

    private val preferences = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _primaryCurrency = MutableStateFlow(
        SupportedCurrency.fromCodeOrDefault(
            preferences.getString(KEY_PRIMARY_CURRENCY, SupportedCurrency.DEFAULT.code)
        )
    )
    override val primaryCurrency: StateFlow<SupportedCurrency> = _primaryCurrency.asStateFlow()

    override fun setPrimaryCurrency(currency: SupportedCurrency) {
        preferences.edit().putString(KEY_PRIMARY_CURRENCY, currency.code).apply()
        _primaryCurrency.value = currency
    }

    private companion object {
        const val PREFS_NAME = "argental_preferences"
        const val KEY_PRIMARY_CURRENCY = "primary_currency_code"
    }
}
