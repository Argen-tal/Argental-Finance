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
}
