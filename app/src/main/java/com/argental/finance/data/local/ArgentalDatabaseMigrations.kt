package com.argental.finance.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object ArgentalDatabaseMigrations {

    val MIGRATION_1_2: Migration = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE transactions ADD COLUMN reconciliationAccountDirection TEXT"
            )

            db.execSQL(
                """
                UPDATE transactions
                SET reconciliationAccountDirection = COALESCE(
                    (
                        SELECT le.direction
                        FROM ledger_entries le
                        WHERE le.transactionId = transactions.id
                          AND le.ledgerAccountKind = 'ASSET_OR_LIABILITY_ACCOUNT'
                        ORDER BY le.entryIndex ASC
                        LIMIT 1
                    ),
                    CASE
                        WHEN flowType = 'INCOME' THEN 'DEBIT'
                        ELSE 'CREDIT'
                    END
                )
                WHERE origin = 'RECONCILIATION_ADJUSTMENT'
                """.trimIndent()
            )

            db.execSQL(
                """
                UPDATE transactions
                SET flowType = 'RECONCILIATION_ADJUSTMENT',
                    note = CASE
                        WHEN note = 'Unreconciled Cash Leak' THEN 'Reconciliation Adjustment'
                        ELSE note
                    END
                WHERE origin = 'RECONCILIATION_ADJUSTMENT'
                """.trimIndent()
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS reconciliation_records_v2 (
                    id TEXT NOT NULL PRIMARY KEY,
                    accountId TEXT NOT NULL,
                    reconciledAtEpochMillis INTEGER NOT NULL,
                    effectiveDateEpochDay INTEGER NOT NULL,
                    currencyCode TEXT NOT NULL,
                    calculatedBalanceMinorUnits INTEGER NOT NULL,
                    actualBalanceMinorUnits INTEGER NOT NULL,
                    discrepancyMinorUnits INTEGER NOT NULL,
                    reason TEXT NOT NULL,
                    status TEXT NOT NULL,
                    note TEXT NOT NULL,
                    adjustmentTransactionId TEXT,
                    reversedAtEpochMillis INTEGER,
                    reversalTransactionId TEXT,
                    FOREIGN KEY(accountId) REFERENCES accounts(id) ON UPDATE NO ACTION ON DELETE RESTRICT,
                    FOREIGN KEY(adjustmentTransactionId) REFERENCES transactions(id) ON UPDATE NO ACTION ON DELETE RESTRICT,
                    FOREIGN KEY(reversalTransactionId) REFERENCES transactions(id) ON UPDATE NO ACTION ON DELETE RESTRICT
                )
                """.trimIndent()
            )

            db.execSQL(
                """
                INSERT INTO reconciliation_records_v2 (
                    id,
                    accountId,
                    reconciledAtEpochMillis,
                    effectiveDateEpochDay,
                    currencyCode,
                    calculatedBalanceMinorUnits,
                    actualBalanceMinorUnits,
                    discrepancyMinorUnits,
                    reason,
                    status,
                    note,
                    adjustmentTransactionId,
                    reversedAtEpochMillis,
                    reversalTransactionId
                )
                SELECT
                    r.id,
                    r.accountId,
                    r.reconciledAtEpochMillis,
                    COALESCE(
                        (
                            SELECT t.occurredDateEpochDay
                            FROM transactions t
                            WHERE t.id = r.adjustmentTransactionId
                        ),
                        CAST(r.reconciledAtEpochMillis / 86400000 AS INTEGER)
                    ),
                    COALESCE(
                        (
                            SELECT a.currencyCode
                            FROM accounts a
                            WHERE a.id = r.accountId
                        ),
                        'NGN'
                    ),
                    r.calculatedBalanceMinorUnits,
                    r.actualBalanceMinorUnits,
                    r.discrepancyMinorUnits,
                    CASE
                        WHEN r.discrepancyMinorUnits = 0 THEN 'BALANCE_MATCHED'
                        ELSE 'UNIDENTIFIED_DIFFERENCE'
                    END,
                    CASE
                        WHEN r.discrepancyMinorUnits = 0 THEN 'MATCHED'
                        ELSE 'ADJUSTMENT_POSTED'
                    END,
                    '',
                    r.adjustmentTransactionId,
                    NULL,
                    NULL
                FROM reconciliation_records r
                """.trimIndent()
            )

            db.execSQL("DROP TABLE reconciliation_records")
            db.execSQL(
                "ALTER TABLE reconciliation_records_v2 RENAME TO reconciliation_records"
            )

            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_reconciliation_records_accountId ON reconciliation_records(accountId)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_reconciliation_records_adjustmentTransactionId ON reconciliation_records(adjustmentTransactionId)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_reconciliation_records_reversalTransactionId ON reconciliation_records(reversalTransactionId)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_reconciliation_records_reconciledAtEpochMillis ON reconciliation_records(reconciledAtEpochMillis)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_reconciliation_records_effectiveDateEpochDay ON reconciliation_records(effectiveDateEpochDay)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_reconciliation_records_status ON reconciliation_records(status)"
            )
        }
    }

    val MIGRATION_2_3: Migration = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE recurring_schedules ADD COLUMN anchorDayOfMonth INTEGER NOT NULL DEFAULT 1"
            )
            db.execSQL(
                "ALTER TABLE recurring_schedules ADD COLUMN status TEXT NOT NULL DEFAULT 'ACTIVE'"
            )
            db.execSQL(
                "ALTER TABLE recurring_schedules ADD COLUMN lastConfirmedDueEpochDay INTEGER"
            )

            db.execSQL(
                """
                UPDATE recurring_schedules
                SET anchorDayOfMonth = CAST(strftime('%d', date(nextDueEpochDay * 86400, 'unixepoch')) AS INTEGER),
                    status = CASE
                        WHEN isActive = 1 THEN 'ACTIVE'
                        ELSE 'PAUSED'
                    END
                """.trimIndent()
            )
        }
    }

    val MIGRATION_3_4: Migration = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE transactions ADD COLUMN importBatchId TEXT"
            )
            db.execSQL(
                "ALTER TABLE transactions ADD COLUMN modifiedAfterImport INTEGER NOT NULL DEFAULT 0"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_transactions_importBatchId ON transactions(importBatchId)"
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS csv_import_staging_batches (
                    id TEXT NOT NULL PRIMARY KEY,
                    fileName TEXT NOT NULL,
                    sourceUriString TEXT,
                    sourceFormat TEXT NOT NULL,
                    schemaVersion TEXT,
                    detectedDelimiter TEXT NOT NULL,
                    serializedHeaders TEXT NOT NULL,
                    status TEXT NOT NULL,
                    committedBatchId TEXT,
                    createdAtEpochMillis INTEGER NOT NULL,
                    updatedAtEpochMillis INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_csv_import_staging_batches_status ON csv_import_staging_batches(status)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_csv_import_staging_batches_updatedAtEpochMillis ON csv_import_staging_batches(updatedAtEpochMillis)"
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS csv_import_staging_rows (
                    id TEXT NOT NULL PRIMARY KEY,
                    stagingBatchId TEXT NOT NULL,
                    rowIndex INTEGER NOT NULL,
                    rawCsvRow TEXT NOT NULL,
                    rawSchemaVersion TEXT,
                    rawTransactionId TEXT,
                    rawFlowType TEXT,
                    rawAmountMinorUnits TEXT,
                    rawCurrencyCode TEXT,
                    rawOccurredDate TEXT,
                    rawSourceAccountId TEXT,
                    rawSourceAccountName TEXT,
                    rawDestinationAccountId TEXT,
                    rawDestinationAccountName TEXT,
                    rawCategoryId TEXT,
                    rawCategoryName TEXT,
                    rawSubcategoryId TEXT,
                    rawSubcategoryName TEXT,
                    rawNote TEXT NOT NULL,
                    rawOrigin TEXT,
                    rawTransferLinkId TEXT,
                    rawRecurringScheduleId TEXT,
                    rawReconciliationDirection TEXT,
                    rawCreatedAtEpochMillis INTEGER,
                    rawUpdatedAtEpochMillis INTEGER,
                    resolvedTransactionId TEXT NOT NULL,
                    flowType TEXT,
                    amountMinorUnits INTEGER,
                    occurredDateEpochDay INTEGER,
                    resolvedSourceAccountId TEXT,
                    resolvedDestinationAccountId TEXT,
                    resolvedCategoryId TEXT,
                    note TEXT NOT NULL,
                    origin TEXT NOT NULL,
                    transferLinkId TEXT,
                    recurringScheduleId TEXT,
                    validationState TEXT NOT NULL,
                    isAlreadyImported INTEGER NOT NULL,
                    validationMessages TEXT NOT NULL,
                    isWarningAcknowledged INTEGER NOT NULL,
                    isIncludedForCommit INTEGER NOT NULL,
                    committedTransactionId TEXT,
                    FOREIGN KEY(stagingBatchId) REFERENCES csv_import_staging_batches(id) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_csv_import_staging_rows_stagingBatchId ON csv_import_staging_rows(stagingBatchId)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_csv_import_staging_rows_validationState ON csv_import_staging_rows(validationState)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_csv_import_staging_rows_resolvedTransactionId ON csv_import_staging_rows(resolvedTransactionId)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_csv_import_staging_rows_transferLinkId ON csv_import_staging_rows(transferLinkId)"
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS import_batches (
                    id TEXT NOT NULL PRIMARY KEY,
                    stagingBatchId TEXT,
                    fileName TEXT NOT NULL,
                    sourceFormat TEXT NOT NULL,
                    committedAtEpochMillis INTEGER NOT NULL,
                    committedRowCount INTEGER NOT NULL,
                    skippedAlreadyImportedCount INTEGER NOT NULL,
                    status TEXT NOT NULL,
                    undoneAtEpochMillis INTEGER
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_import_batches_committedAtEpochMillis ON import_batches(committedAtEpochMillis)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_import_batches_status ON import_batches(status)"
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS import_batch_items (
                    id TEXT NOT NULL PRIMARY KEY,
                    batchId TEXT NOT NULL,
                    transactionId TEXT NOT NULL,
                    snapshotFlowType TEXT NOT NULL,
                    snapshotAmountMinorUnits INTEGER NOT NULL,
                    snapshotSourceAccountId TEXT NOT NULL,
                    snapshotDestinationAccountId TEXT,
                    snapshotCategoryId TEXT,
                    snapshotOccurredDateEpochDay INTEGER NOT NULL,
                    snapshotNote TEXT NOT NULL,
                    snapshotLinkedGroupId TEXT,
                    committedUpdatedAtEpochMillis INTEGER NOT NULL,
                    FOREIGN KEY(batchId) REFERENCES import_batches(id) ON UPDATE NO ACTION ON DELETE CASCADE
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_import_batch_items_batchId ON import_batch_items(batchId)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_import_batch_items_transactionId ON import_batch_items(transactionId)"
            )
        }
    }

    val MIGRATION_4_5: Migration = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE transactions ADD COLUMN externalReference TEXT"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_transactions_externalReference ON transactions(externalReference)"
            )

            db.execSQL(
                "ALTER TABLE csv_import_staging_batches ADD COLUMN rawCsvContent TEXT"
            )
            db.execSQL(
                "ALTER TABLE csv_import_staging_batches ADD COLUMN headerFingerprint TEXT NOT NULL DEFAULT ''"
            )
            db.execSQL(
                "ALTER TABLE csv_import_staging_batches ADD COLUMN matchedProfileId TEXT"
            )
            db.execSQL(
                "ALTER TABLE csv_import_staging_batches ADD COLUMN matchedProfileName TEXT"
            )
            db.execSQL(
                "ALTER TABLE csv_import_staging_batches ADD COLUMN delimiterOption TEXT NOT NULL DEFAULT 'AUTO'"
            )
            db.execSQL(
                "ALTER TABLE csv_import_staging_batches ADD COLUMN dateFormatOption TEXT NOT NULL DEFAULT 'AUTO'"
            )
            db.execSQL(
                "ALTER TABLE csv_import_staging_batches ADD COLUMN resolvedDateFormatName TEXT"
            )
            db.execSQL(
                "ALTER TABLE csv_import_staging_batches ADD COLUMN isDateFormatAmbiguous INTEGER NOT NULL DEFAULT 0"
            )
            db.execSQL(
                "ALTER TABLE csv_import_staging_batches ADD COLUMN numberFormatOption TEXT NOT NULL DEFAULT 'AUTO'"
            )
            db.execSQL(
                "ALTER TABLE csv_import_staging_batches ADD COLUMN resolvedNumberFormatName TEXT"
            )
            db.execSQL(
                "ALTER TABLE csv_import_staging_batches ADD COLUMN debitCreditConvention TEXT NOT NULL DEFAULT 'NEGATIVE_EXPENSE_POSITIVE_INCOME'"
            )
            db.execSQL(
                "ALTER TABLE csv_import_staging_batches ADD COLUMN defaultAccountId TEXT"
            )
            db.execSQL(
                "ALTER TABLE csv_import_staging_batches ADD COLUMN serializedColumnMappings TEXT NOT NULL DEFAULT ''"
            )
            db.execSQL(
                "ALTER TABLE csv_import_staging_batches ADD COLUMN serializedColumnConfidences TEXT NOT NULL DEFAULT ''"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_csv_import_staging_batches_headerFingerprint ON csv_import_staging_batches(headerFingerprint)"
            )

            db.execSQL(
                "ALTER TABLE csv_import_staging_rows ADD COLUMN rawBankReference TEXT"
            )
            db.execSQL(
                "ALTER TABLE csv_import_staging_rows ADD COLUMN resolvedBankReference TEXT"
            )
            db.execSQL(
                "ALTER TABLE csv_import_staging_rows ADD COLUMN duplicateMatchTier INTEGER"
            )
            db.execSQL(
                "ALTER TABLE csv_import_staging_rows ADD COLUMN duplicateEvidenceSummary TEXT"
            )

            db.execSQL(
                "ALTER TABLE import_batch_items ADD COLUMN snapshotExternalReference TEXT"
            )

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS csv_mapping_profiles (
                    id TEXT NOT NULL PRIMARY KEY,
                    name TEXT NOT NULL,
                    headerFingerprint TEXT NOT NULL,
                    headerPreview TEXT NOT NULL,
                    delimiterOption TEXT NOT NULL,
                    dateFormatOption TEXT NOT NULL,
                    numberFormatOption TEXT NOT NULL,
                    debitCreditConvention TEXT NOT NULL,
                    defaultAccountId TEXT,
                    serializedColumnMappings TEXT NOT NULL,
                    createdAtEpochMillis INTEGER NOT NULL,
                    updatedAtEpochMillis INTEGER NOT NULL,
                    lastUsedAtEpochMillis INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_csv_mapping_profiles_headerFingerprint ON csv_mapping_profiles(headerFingerprint)"
            )
            db.execSQL(
                "CREATE INDEX IF NOT EXISTS index_csv_mapping_profiles_lastUsedAtEpochMillis ON csv_mapping_profiles(lastUsedAtEpochMillis)"
            )
        }
    }
}
