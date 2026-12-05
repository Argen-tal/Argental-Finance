package com.argental.finance.perf.data

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class DemoSeederManifest(
    val datasetVersion: String,
    val datasetSignature: String,
    val seededCurrencyCode: String,
    val loadedAtEpochMillis: Long,
    val createdAccountIds: List<String>,
    val createdCategoryIds: List<String>,
    val createdTransactionIds: List<String>,
    val createdReconciliationRecordIds: List<String>,
    val createdReconciliationTransactionIds: List<String>
) {
    val totalCreatedTransactionCount: Int
        get() = createdTransactionIds.size + createdReconciliationTransactionIds.size
}

interface DemoSeederStateStore {
    fun readManifest(): DemoSeederManifest?
    fun writeManifest(manifest: DemoSeederManifest)
    fun clearManifest()
}

class InMemoryDemoSeederStateStore(
    initialManifest: DemoSeederManifest? = null
) : DemoSeederStateStore {
    private var current: DemoSeederManifest? = initialManifest

    override fun readManifest(): DemoSeederManifest? = current

    override fun writeManifest(manifest: DemoSeederManifest) {
        current = manifest
    }

    override fun clearManifest() {
        current = null
    }
}

@Singleton
class SharedPrefsDemoSeederStateStore @Inject constructor(
    @ApplicationContext context: Context
) : DemoSeederStateStore {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun readManifest(): DemoSeederManifest? {
        val version = prefs.getString(KEY_DATASET_VERSION, null) ?: return null
        val signature = prefs.getString(KEY_DATASET_SIGNATURE, null) ?: return null
        val currencyCode = prefs.getString(KEY_CURRENCY_CODE, null) ?: return null
        val loadedAt = prefs.getLong(KEY_LOADED_AT_EPOCH_MILLIS, 0L)
        if (loadedAt <= 0L) return null

        return DemoSeederManifest(
            datasetVersion = version,
            datasetSignature = signature,
            seededCurrencyCode = currencyCode,
            loadedAtEpochMillis = loadedAt,
            createdAccountIds = decodeList(prefs.getString(KEY_ACCOUNT_IDS, "")),
            createdCategoryIds = decodeList(prefs.getString(KEY_CATEGORY_IDS, "")),
            createdTransactionIds = decodeList(prefs.getString(KEY_TRANSACTION_IDS, "")),
            createdReconciliationRecordIds = decodeList(
                prefs.getString(KEY_RECONCILIATION_RECORD_IDS, "")
            ),
            createdReconciliationTransactionIds = decodeList(
                prefs.getString(KEY_RECONCILIATION_TX_IDS, "")
            )
        )
    }

    override fun writeManifest(manifest: DemoSeederManifest) {
        prefs.edit()
            .putString(KEY_DATASET_VERSION, manifest.datasetVersion)
            .putString(KEY_DATASET_SIGNATURE, manifest.datasetSignature)
            .putString(KEY_CURRENCY_CODE, manifest.seededCurrencyCode)
            .putLong(KEY_LOADED_AT_EPOCH_MILLIS, manifest.loadedAtEpochMillis)
            .putString(KEY_ACCOUNT_IDS, encodeList(manifest.createdAccountIds))
            .putString(KEY_CATEGORY_IDS, encodeList(manifest.createdCategoryIds))
            .putString(KEY_TRANSACTION_IDS, encodeList(manifest.createdTransactionIds))
            .putString(
                KEY_RECONCILIATION_RECORD_IDS,
                encodeList(manifest.createdReconciliationRecordIds)
            )
            .putString(
                KEY_RECONCILIATION_TX_IDS,
                encodeList(manifest.createdReconciliationTransactionIds)
            )
            .commit()
    }

    override fun clearManifest() {
        prefs.edit().clear().commit()
    }

    private fun encodeList(values: List<String>): String = values.joinToString(SEPARATOR)

    private fun decodeList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.split(SEPARATOR).filter { it.isNotBlank() }
    }

    private companion object {
        const val PREFS_NAME = "argental_perf_demo_seeder_state"
        const val SEPARATOR = ","
        const val KEY_DATASET_VERSION = "dataset_version"
        const val KEY_DATASET_SIGNATURE = "dataset_signature"
        const val KEY_CURRENCY_CODE = "currency_code"
        const val KEY_LOADED_AT_EPOCH_MILLIS = "loaded_at_epoch_millis"
        const val KEY_ACCOUNT_IDS = "created_account_ids"
        const val KEY_CATEGORY_IDS = "created_category_ids"
        const val KEY_TRANSACTION_IDS = "created_transaction_ids"
        const val KEY_RECONCILIATION_RECORD_IDS = "created_reconciliation_record_ids"
        const val KEY_RECONCILIATION_TX_IDS = "created_reconciliation_tx_ids"
    }
}
