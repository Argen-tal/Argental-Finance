package com.argental.finance.domain.csv

import com.argental.finance.core.money.SupportedCurrency
import com.argental.finance.data.local.entity.AccountEntity
import com.argental.finance.data.local.entity.CategoryEntity
import com.argental.finance.domain.model.CsvTargetField
import com.argental.finance.domain.model.FlowType
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale

enum class CsvColumnRole(val targetField: CsvTargetField? = null) {
    DATE(CsvTargetField.DATE),
    AMOUNT(CsvTargetField.AMOUNT),
    DEBIT(CsvTargetField.DEBIT),
    CREDIT(CsvTargetField.CREDIT),
    FLOW_TYPE(CsvTargetField.FLOW_TYPE),
    DESCRIPTION(CsvTargetField.DESCRIPTION),
    SOURCE_ACCOUNT(CsvTargetField.SOURCE_ACCOUNT),
    DESTINATION_ACCOUNT(CsvTargetField.DESTINATION_ACCOUNT),
    CATEGORY(CsvTargetField.CATEGORY),
    SUBCATEGORY(CsvTargetField.SUBCATEGORY),
    BANK_REFERENCE(CsvTargetField.BANK_REFERENCE),
    WEAK_REFERENCE(null),
    CURRENCY(CsvTargetField.CURRENCY),
    IGNORE_VALUE_DATE(null),
    IGNORE_RUNNING_BALANCE(null),
    IGNORE_CHANNEL(null),
    IGNORE_STATUS_OR_META(null)
}

enum class CategoryIntent(
    val flowType: FlowType,
    val preferredSeedIds: List<String>,
    val categoryNameKeywords: List<String>,
    val fallbackCategoryName: String
) {
    SALARY(
        flowType = FlowType.INCOME,
        preferredSeedIds = listOf("cat-sub-salary", "cat-parent-employment"),
        categoryNameKeywords = listOf("salary", "wages", "payroll", "employment"),
        fallbackCategoryName = "Salary & Wages"
    ),
    BONUSES(
        flowType = FlowType.INCOME,
        preferredSeedIds = listOf("cat-sub-bonuses", "cat-parent-employment"),
        categoryNameKeywords = listOf("bonus", "allowance", "stipend"),
        fallbackCategoryName = "Bonuses & Allowances"
    ),
    FREELANCE_BUSINESS(
        flowType = FlowType.INCOME,
        preferredSeedIds = listOf("cat-sub-freelance", "cat-parent-business"),
        categoryNameKeywords = listOf("freelance", "business", "consulting", "sales"),
        fallbackCategoryName = "Business & Freelance"
    ),
    GIFTS_REFUNDS(
        flowType = FlowType.INCOME,
        preferredSeedIds = listOf("cat-sub-gifts", "cat-parent-business"),
        categoryNameKeywords = listOf("gift", "refund", "reimbursement", "cashback"),
        fallbackCategoryName = "Gifts & Refunds"
    ),
    RENT_HOUSING(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = listOf("cat-sub-rent", "cat-parent-housing"),
        categoryNameKeywords = listOf("rent", "mortgage", "housing", "estate", "service charge"),
        fallbackCategoryName = "Rent / Mortgage"
    ),
    ELECTRICITY_POWER(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = listOf("cat-sub-electricity", "cat-parent-housing"),
        categoryNameKeywords = listOf("electricity", "power", "utility", "utilities"),
        fallbackCategoryName = "Electricity & Power"
    ),
    INTERNET_DATA_AIRTIME(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = listOf("cat-sub-internet", "cat-parent-housing"),
        categoryNameKeywords = listOf("internet", "data", "airtime", "telecom", "phone"),
        fallbackCategoryName = "Internet & Data"
    ),
    TUITION_EDUCATION(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = listOf("cat-sub-tuition", "cat-parent-commitments"),
        categoryNameKeywords = listOf("tuition", "school", "education", "training", "exam"),
        fallbackCategoryName = "Tuition & Training"
    ),
    INSURANCE_PROTECTION(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = listOf("cat-sub-insurance", "cat-parent-commitments"),
        categoryNameKeywords = listOf("insurance", "hmo", "protection"),
        fallbackCategoryName = "Insurance & HMO"
    ),
    GROCERIES_FOOD(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = listOf("cat-sub-groceries", "cat-parent-food"),
        categoryNameKeywords = listOf("groceries", "grocery", "food", "supermarket", "provisions"),
        fallbackCategoryName = "Groceries"
    ),
    COOKING_GAS_WATER(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = listOf("cat-sub-gas-water", "cat-parent-food"),
        categoryNameKeywords = listOf("cooking gas", "gas", "water"),
        fallbackCategoryName = "Cooking Gas & Water"
    ),
    HOUSEHOLD_SUPPLIES(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = listOf("cat-sub-household", "cat-parent-food"),
        categoryNameKeywords = listOf("household", "supplies", "toiletries", "cleaning"),
        fallbackCategoryName = "Household Supplies"
    ),
    FUEL_TRANSIT(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = listOf("cat-sub-transit", "cat-parent-transport"),
        categoryNameKeywords = listOf("fuel", "transit", "transport", "commute", "ride"),
        fallbackCategoryName = "Fuel & Transit"
    ),
    VEHICLE_MAINTENANCE(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = listOf("cat-sub-maintenance", "cat-parent-transport"),
        categoryNameKeywords = listOf("vehicle", "car maintenance", "mechanic", "auto"),
        fallbackCategoryName = "Vehicle Maintenance"
    ),
    MEDICAL_HEALTH(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = listOf("cat-sub-medical", "cat-parent-health"),
        categoryNameKeywords = listOf("medical", "pharmacy", "health", "hospital", "clinic"),
        fallbackCategoryName = "Medical & Pharmacy"
    ),
    DINING_OUT(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = listOf("cat-sub-dining", "cat-parent-lifestyle"),
        categoryNameKeywords = listOf("dining", "restaurant", "takeout", "eatery", "cafe"),
        fallbackCategoryName = "Dining Out & Takeout"
    ),
    ENTERTAINMENT_SUBSCRIPTIONS(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = listOf("cat-sub-entertainment", "cat-parent-lifestyle"),
        categoryNameKeywords = listOf("entertainment", "subscription", "streaming", "cinema"),
        fallbackCategoryName = "Entertainment & Subscriptions"
    ),
    SHOPPING(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = listOf("cat-sub-shopping", "cat-parent-lifestyle"),
        categoryNameKeywords = listOf("shopping", "clothing", "personal", "lifestyle"),
        fallbackCategoryName = "Personal Shopping"
    ),
    TRAVEL_LEISURE(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = listOf("cat-sub-travel", "cat-parent-lifestyle"),
        categoryNameKeywords = listOf("travel", "flight", "hotel", "leisure"),
        fallbackCategoryName = "Travel & Leisure"
    ),
    BANK_FEES_LEVIES(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = emptyList(),
        categoryNameKeywords = listOf("bank fee", "bank charge", "fees", "charges", "levy", "stamp duty"),
        fallbackCategoryName = "Bank Fees & Levies"
    ),
    LOAN_CREDIT_INTEREST(
        flowType = FlowType.EXPENSE,
        preferredSeedIds = listOf("cat-sub-loan-interest", "cat-parent-debt-interest"),
        categoryNameKeywords = listOf("interest", "finance charge"),
        fallbackCategoryName = "Loan & Credit Interest"
    )
}

enum class SweepClassificationKind {
    NONE,
    POSSIBLE_INTERNAL_TRANSFER,
    VERIFIED_PROVIDER_SWEEP
}

enum class VerifiedStatementFormat(
    val id: String,
    val displayName: String,
    val defaultWalletAccountName: String,
    val defaultSweepAccountName: String,
    val exactHeaders: List<String>
) {
    OPAY_WALLET_NGN_V1(
        id = "opay_wallet_ngn_v1",
        displayName = "OPay Wallet Statement",
        defaultWalletAccountName = "OPay",
        defaultSweepAccountName = "OWealth",
        exactHeaders = listOf(
            "Trans. Date",
            "Value Date",
            "Description",
            "Debit(₦)",
            "Credit(₦)",
            "Balance After(₦)",
            "Channel",
            "Transaction Reference"
        )
    );

    val headerSetFingerprint: String by lazy {
        CsvDictionaries.computeHeaderSetFingerprint(exactHeaders)
    }

    fun matchesHeaders(rawHeaders: List<String>): Boolean {
        if (rawHeaders.isEmpty()) return false
        return CsvDictionaries.computeHeaderSetFingerprint(rawHeaders) == headerSetFingerprint
    }
}

data class VerifiedProviderPhraseRule(
    val format: VerifiedStatementFormat,
    val exactNormalizedPhrase: String,
    val isSweepOutOfPrimaryWallet: Boolean,
    val defaultSweepAccountName: String
)

data class VerifiedProviderExpenseRule(
    val format: VerifiedStatementFormat,
    val exactNormalizedPhrase: String
)

data class SweepNarrationClassification(
    val kind: SweepClassificationKind,
    val matchedPhrase: String? = null,
    val verifiedFormat: VerifiedStatementFormat? = null,
    val isSweepOutOfPrimaryWallet: Boolean = true,
    val defaultSweepAccountName: String? = null,
    val message: String? = null
)

enum class TransferDirectionHint {
    OUTGOING,
    INCOMING
}

data class CounterpartyInfo(
    val direction: TransferDirectionHint,
    val counterpartyName: String,
    val normalizedCounterpartyName: String,
    val institutionName: String?,
    val normalizedInstitutionName: String?
)

enum class OwnNameMatchQuality {
    NONE,
    AMBIGUOUS,
    EXACT
}

sealed interface OwnAccountMatchResult {
    data object Unmatched : OwnAccountMatchResult
    data class Unambiguous(val account: AccountEntity) : OwnAccountMatchResult
    data class Ambiguous(
        val candidates: List<AccountEntity>,
        val reason: String
    ) : OwnAccountMatchResult
}

object CsvDictionaries {

    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val PAREN_UNIT_REGEX = Regex(
        """[\(\[]\s*(?:NGN|USD|GBP|EUR|GHS|KES|ZAR|XOF|JPY|KWD|KSH|CFA|KD|INR|CAD|AUD|CHF|UTC|GMT|WAT|EST|PST|[₦$£€₵¥₹])+\s*[\)\]]""",
        RegexOption.IGNORE_CASE
    )
    private val CURRENCY_SYMBOL_REGEX = Regex("""[₦$£€₵¥₹]""")
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9]+")
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val TRAILING_CCY_CODE_REGEX = Regex(
        """\s+\b(?:ngn|usd|gbp|eur|ghs|kes|zar|xof|jpy|kwd|ksh|cfa|inr|cad|aud|chf)\b$"""
    )
    private val MASKED_OR_NUMERIC_SEGMENT_REGEX = Regex("""^[0-9xX*:\-\s]+$""")
    private val PERSON_TITLE_NOISE: Set<String> = setOf(
        "mr", "mrs", "miss", "ms", "dr", "prof", "chief", "alhaji", "alhaja",
        "pastor", "bishop", "rev", "engr", "ltd", "limited", "plc", "inc",
        "ventures", "enterprise", "enterprises", "services", "nigeria", "nig"
    )

    // ---------------------------------------------------------------------
    // 1. Normalization Helpers
    // ---------------------------------------------------------------------

    fun normalizeHeader(raw: String): String {
        val noBom = raw.removePrefix("\uFEFF").trim()
        val decomposed = Normalizer.normalize(noBom, Normalizer.Form.NFD)
        var cleaned = DIACRITICS_REGEX.replace(decomposed, "")
            .lowercase(Locale.ROOT)
        cleaned = PAREN_UNIT_REGEX.replace(cleaned, " ")
        cleaned = CURRENCY_SYMBOL_REGEX.replace(cleaned, " ")
        cleaned = NON_ALNUM_REGEX.replace(cleaned, " ")
        cleaned = MULTI_SPACE_REGEX.replace(cleaned, " ").trim()
        if (cleaned.contains(' ')) {
            cleaned = TRAILING_CCY_CODE_REGEX.replace(cleaned, "").trim()
        }
        return cleaned
    }

    fun normalizeText(raw: String): String {
        val noBom = raw.removePrefix("\uFEFF").trim()
        val decomposed = Normalizer.normalize(noBom, Normalizer.Form.NFD)
        val ascii = DIACRITICS_REGEX.replace(decomposed, "").lowercase(Locale.ROOT)
        return MULTI_SPACE_REGEX.replace(NON_ALNUM_REGEX.replace(ascii, " "), " ").trim()
    }

    fun computeHeaderSetFingerprint(rawHeaders: List<String>): String {
        val canonicalSet = rawHeaders
            .asSequence()
            .map { normalizeHeader(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .sorted()
            .joinToString(separator = "\u001F")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonicalSet.toByteArray(Charsets.UTF_8))
        return digest.joinToString(separator = "") { byte -> "%02x".format(byte.toInt() and 0xFF) }
    }

    // ---------------------------------------------------------------------
    // 2. Column Header Dictionary
    // ---------------------------------------------------------------------

    val HEADER_DICTIONARY: Map<String, CsvColumnRole> by lazy { buildHeaderDictionary() }

    val AMBIGUOUS_HEADER_ROLES: Map<String, List<CsvColumnRole>> = mapOf(
        "debit credit" to listOf(CsvColumnRole.AMOUNT, CsvColumnRole.FLOW_TYPE),
        "debit or credit" to listOf(CsvColumnRole.FLOW_TYPE, CsvColumnRole.AMOUNT),
        "dr cr" to listOf(CsvColumnRole.FLOW_TYPE, CsvColumnRole.AMOUNT),
        "cr dr" to listOf(CsvColumnRole.FLOW_TYPE, CsvColumnRole.AMOUNT),
        "type" to listOf(CsvColumnRole.FLOW_TYPE, CsvColumnRole.IGNORE_CHANNEL, CsvColumnRole.CATEGORY),
        "transaction type" to listOf(CsvColumnRole.FLOW_TYPE, CsvColumnRole.IGNORE_CHANNEL, CsvColumnRole.CATEGORY),
        "trans type" to listOf(CsvColumnRole.FLOW_TYPE, CsvColumnRole.IGNORE_CHANNEL, CsvColumnRole.CATEGORY),
        "tx type" to listOf(CsvColumnRole.FLOW_TYPE, CsvColumnRole.IGNORE_CHANNEL),
        "txn type" to listOf(CsvColumnRole.FLOW_TYPE, CsvColumnRole.IGNORE_CHANNEL),
        "account" to listOf(CsvColumnRole.SOURCE_ACCOUNT, CsvColumnRole.IGNORE_CHANNEL),
        "value" to listOf(CsvColumnRole.AMOUNT, CsvColumnRole.IGNORE_RUNNING_BALANCE),
        "balance" to listOf(CsvColumnRole.IGNORE_RUNNING_BALANCE, CsvColumnRole.AMOUNT),
        "reference" to listOf(CsvColumnRole.BANK_REFERENCE, CsvColumnRole.DESCRIPTION)
    )

    fun lookupHeaderRole(rawHeader: String): CsvColumnRole? {
        val norm = normalizeHeader(rawHeader)
        if (norm.isEmpty()) return null
        return HEADER_DICTIONARY[norm]
    }

    fun lookupAmbiguousRoles(rawHeader: String): List<CsvColumnRole> {
        val norm = normalizeHeader(rawHeader)
        if (norm.isEmpty()) return emptyList()
        return AMBIGUOUS_HEADER_ROLES[norm].orEmpty()
    }

    private fun buildHeaderDictionary(): Map<String, CsvColumnRole> {
        val map = LinkedHashMap<String, CsvColumnRole>(3200)

        fun putSingle(norm: String, role: CsvColumnRole) {
            if (norm.isEmpty()) return
            val existing = map[norm]
            if (existing != null && existing != role) {
                error("Header dictionary conflict for '$norm': $existing vs $role")
            }
            map[norm] = role
        }

        fun putAll(role: CsvColumnRole, vararg items: String) {
            for (item in items) {
                putSingle(normalizeHeader(item), role)
            }
        }

        fun putCross(role: CsvColumnRole, prefixes: List<String>, suffixes: List<String>) {
            for (p in prefixes) {
                for (s in suffixes) {
                    putSingle(normalizeHeader("$p $s"), role)
                }
            }
        }

        // --- DATE (Primary Transaction Dates) ---
        putAll(
            CsvColumnRole.DATE,
            "date", "dt", "day", "timestamp", "datetime", "date time", "occurred",
            "occurred at", "created", "created at", "posted", "settled", "completed",
            "completed date", "started date", "authorized date", "authorised date",
            "purchase date", "order date", "execution date", "processing date",
            "fecha", "fecha operacion", "fecha de operacion", "fecha contable",
            "fecha movimiento", "fecha transaccion", "fecha de transaccion", "fec oper",
            "date operation", "date d operation", "date comptable", "date de l operation",
            "buchungstag", "buchungsdatum", "belegdatum", "transaktionsdatum", "datum",
            "data", "data lancamento", "data do lancamento", "data movimento",
            "data operazione", "data contabile", "data registrazione",
            "boekdatum", "transactiedatum", "islem tarihi", "tarih", "bogforingsdato",
            "bokforingsdatum", "kirjauspaiva", "data ksiegowania"
        )
        putCross(
            CsvColumnRole.DATE,
            prefixes = listOf(
                "trans", "transaction", "tx", "txn", "tran", "trxn", "posting", "post",
                "posted", "occurred", "settled", "booking", "booked",
                "entry", "effective", "execution", "activity", "ledger", "statement",
                "payment", "transfer", "debit", "credit", "card", "account", "record",
                "operation", "accounting", "process", "processed", "local", "utc", "gmt",
                "initiated", "actual", "event"
            ),
            suffixes = listOf(
                "date", "dt", "day", "time", "timestamp", "datetime", "date time", "at", "on"
            )
        )

        // --- IGNORE_VALUE_DATE (Secondary Clearing / Settlement / Value Dates) ---
        putAll(
            CsvColumnRole.IGNORE_VALUE_DATE,
            "value date", "val date", "clearing date", "cleared date", "avail date",
            "available date", "maturity date", "interest date", "fecha valor",
            "fecha de valor", "date valeur", "date de valeur", "wertstellung",
            "wertstellungsdatum", "valutadatum", "data valuta",
            "data valor", "rentedatum", "valordato", "waluta data"
        )
        putCross(
            CsvColumnRole.IGNORE_VALUE_DATE,
            prefixes = listOf("value", "val", "clearing", "cleared", "settlement", "maturity", "valuta"),
            suffixes = listOf("date", "dt", "day", "time", "stamp")
        )

        // --- AMOUNT (Single Monetary Amount Column) ---
        putAll(
            CsvColumnRole.AMOUNT,
            "amount", "amt", "sum", "total", "value", "money", "figure", "price",
            "debit credit", "debit credit amount", "amount debit credit",
            "amount minor units", "minor units", "net", "gross", "principal",
            "importe", "monto", "valor", "cuantia", "cantidad", "total importe",
            "montant", "somme", "betrag", "umsatz", "wert", "summe",
            "importo", "ammontare", "bedrag", "tutar", "miktar", "kwota",
            "belopp", "belob", "summa", "summe eur", "amount local", "amount billing",
            "billing amount", "local amount", "original amount", "settled amount",
            "signed amount", "net amount", "gross amount", "total amount"
        )
        putCross(
            CsvColumnRole.AMOUNT,
            prefixes = listOf(
                "tx", "txn", "trans", "tran", "transaction", "trxn", "net", "gross",
                "total", "payment", "transfer", "settled", "settlement", "billing",
                "card", "account", "wallet", "ledger", "posted", "booking", "entry",
                "order", "purchase", "local", "base", "primary", "foreign", "original",
                "converted", "statement", "cash", "bank", "invoice", "actual", "final",
                "signed", "movement", "operation"
            ),
            suffixes = listOf(
                "amount", "amt", "value", "val", "sum", "total", "figure", "size"
            )
        )

        // --- DEBIT (Unambiguous Money Out / Withdrawal / Expense Column) ---
        putAll(
            CsvColumnRole.DEBIT,
            "debit", "debits", "dr", "db", "deb", "withdrawal", "withdrawals",
            "outflow", "outflows", "money out", "paid out", "cash out", "spent",
            "spend", "expense", "expenses", "charge", "charges", "deduction",
            "deductions", "payment out", "outgoing", "disbursement", "payout",
            "cargo", "cargos", "debe", "retiro", "retiros", "egreso", "egresos",
            "gasto", "gastos", "salida", "salidas",
            "debit eur", "retrait", "retraits", "sortie", "sorties", "depense",
            "soll", "ausgabe", "ausgaben", "abbuchung", "lastschrift", "belastung",
            "debito", "debitos", "saida", "saidas", "dare", "uscite", "addebito",
            "af", "afschrijving", "uitgaven", "borc", "giden", "obciazenie", "wyplata",
            "uttag", "udbetaling"
        )
        putCross(
            CsvColumnRole.DEBIT,
            prefixes = listOf(
                "debit", "dr", "withdrawal", "withdraw", "outflow", "outgoing",
                "out", "money out", "paid out", "cash out", "expense", "spent"
            ),
            suffixes = listOf("amount", "amt", "value", "val", "total", "sum")
        )

        // --- CREDIT (Unambiguous Money In / Deposit / Income Column) ---
        putAll(
            CsvColumnRole.CREDIT,
            "credit", "credits", "cr", "crd", "deposit", "deposits", "inflow",
            "inflows", "money in", "paid in", "cash in", "received", "receipt",
            "receipts", "income", "incomes", "lodgement", "lodgements", "lodgment",
            "lodgments", "payment in", "incoming", "refund", "refunds", "reembolso",
            "topup", "top up", "funding", "abono", "abonos", "haber", "ingreso",
            "ingresos", "deposito", "depositos", "entrada", "entradas",
            "versement", "entree", "entrees", "recette", "recettes",
            "haben", "einnahme", "einnahmen", "gutschrift", "eingang", "einzahlung",
            "credito", "creditos", "avere", "entrate", "accredito",
            "bij", "bijschrijving", "inkomsten", "alacak", "gelen",
            "uznanie", "wplata", "insattning", "indbetaling"
        )
        putCross(
            CsvColumnRole.CREDIT,
            prefixes = listOf(
                "credit", "cr", "deposit", "inflow", "incoming", "in", "money in",
                "paid in", "cash in", "income", "receipt", "lodgement", "lodgment",
                "refund", "topup", "top up"
            ),
            suffixes = listOf("amount", "amt", "value", "val", "total", "sum")
        )

        // --- IGNORE_RUNNING_BALANCE (Running / Closing Account Balance) ---
        putAll(
            CsvColumnRole.IGNORE_RUNNING_BALANCE,
            "balance", "bal", "balance after", "running balance", "closing balance",
            "available balance", "ledger balance", "book balance", "current balance",
            "account balance", "acct balance", "ending balance", "new balance",
            "post balance", "after balance", "remaining balance", "open balance",
            "opening balance", "saldo", "saldo actual", "saldo disponible",
            "saldo contable", "saldo posterior", "saldo final", "solde",
            "nouveau solde", "solde apres", "solde comptable", "solde disponible",
            "kontostand", "endsaldo", "aktueller saldo", "saldo nuovo", "saldo iniziale",
            "saldo finale", "bakiye", "son bakiye", "saldo po", "saldo koncowe"
        )
        putCross(
            CsvColumnRole.IGNORE_RUNNING_BALANCE,
            prefixes = listOf(
                "running", "closing", "ending", "available", "avail", "ledger", "book",
                "current", "account", "acct", "wallet", "card", "bank", "after", "post",
                "new", "remaining", "net", "cleared", "projected", "effective", "opening",
                "brought", "carried"
            ),
            suffixes = listOf("balance", "bal", "saldo", "solde", "kontostand")
        )

        // --- FLOW_TYPE (Explicit Direction / Entry Type) ---
        putAll(
            CsvColumnRole.FLOW_TYPE,
            "type", "flow type", "entry type", "direction", "polarity", "side",
            "dr cr", "cr dr", "debit or credit", "cr or dr", "dr or cr",
            "credit debit", "in out", "inflow outflow", "af bij", "sign", "kind",
            "nature", "movement type", "dc", "cd", "ind", "indicator", "d c", "c d",
            "tipo", "tipo movimiento", "tipo de movimiento", "naturaleza", "sentido",
            "sens", "type operation", "art", "buchungsart", "umsatzart",
            "tipo operazione", "segno", "richting", "rodzaj", "tur", "islem turu"
        )
        putCross(
            CsvColumnRole.FLOW_TYPE,
            prefixes = listOf(
                "tx", "txn", "trans", "tran", "transaction", "flow", "entry",
                "record", "movement", "debit credit", "dr cr", "amount", "payment"
            ),
            suffixes = listOf("type", "direction", "polarity", "indicator", "flag", "side", "sign")
        )

        // --- DESCRIPTION (Narration / Memo / Counterparty) ---
        putAll(
            CsvColumnRole.DESCRIPTION,
            "description", "desc", "narration", "narrative", "memo", "note", "notes",
            "details", "particulars", "remarks", "remark", "comment", "comments",
            "summary", "label", "title", "payee", "merchant", "beneficiary",
            "counterparty", "name", "recipient", "sender", "originator", "vendor",
            "merchant name", "payee name", "counterparty name", "beneficiary name",
            "recipient name", "sender name", "vendor name", "purpose", "reason", "subject",
            "naam omschrijving", "auftraggeber empfanger",
            "descripcion", "concepto", "detalle", "detalles", "observaciones",
            "glosa", "referencia ampliada", "comercio", "beneficiario",
            "libelle", "libelle operation", "intitule", "motif", "tiers",
            "verwendungszweck", "buchungstext", "beschreibung", "empfanger",
            "empfaenger", "auftraggeber", "vorgang", "text",
            "historico", "descricao", "favorecido", "causale", "descrizione",
            "omschrijving", "mededelingen", "naam", "tegenpartij", "aciklama",
            "tytul", "opis", "nadawca", "odbiorca", "beskrivning", "tekst"
        )
        putCross(
            CsvColumnRole.DESCRIPTION,
            prefixes = listOf(
                "tx", "txn", "trans", "tran", "transaction", "payment", "transfer",
                "entry", "posting", "bank", "statement", "card", "merchant", "payee",
                "beneficiary", "counterparty", "recipient", "sender", "line", "item",
                "extended", "full", "short", "original", "user"
            ),
            suffixes = listOf(
                "description", "desc", "narration", "narrative", "memo", "note",
                "notes", "details", "detail", "particulars", "remarks", "remark",
                "info", "text", "summary", "title", "label"
            )
        )

        // --- BANK_REFERENCE (Strong Unique Transaction Reference / ID) ---
        putAll(
            CsvColumnRole.BANK_REFERENCE,
            "reference", "ref", "bank reference", "session id", "fitid", "utr",
            "external id", "external ref", "external reference", "unique id", "id",
            "uuid", "nip ref", "nip reference", "clearing ref", "referencia",
            "nro referencia", "num referencia", "folio", "clave rastreo",
            "belegnummer", "referenz", "mandatsreferenz", "kundenreferenz",
            "transaktions id", "numero operazione", "trn", "referentie", "referans",
            "numer referencyjny"
        )
        putCross(
            CsvColumnRole.BANK_REFERENCE,
            prefixes = listOf(
                "tx", "txn", "trans", "tran", "transaction", "trxn", "bank", "payment",
                "transfer", "session", "nip", "clearing", "settlement", "external",
                "provider", "gateway", "order", "posting", "entry", "record",
                "system", "unique"
            ),
            suffixes = listOf(
                "reference", "ref", "ref no", "ref number", "reference no",
                "reference number", "id", "no", "number", "num", "code", "key"
            )
        )

        // --- WEAK_REFERENCE (Non-Unique / Constant Device, Auth, Cheque or Voucher Refs) ---
        putAll(
            CsvColumnRole.WEAK_REFERENCE,
            "tid", "stan", "rrn", "arn", "cro", "auth code", "authorization code",
            "authorisation code", "approval code", "terminal id", "doc no",
            "document no", "document number", "cheque no", "check no",
            "cheque number", "check number", "num cheque", "numero cheque",
            "receipt no", "receipt number", "voucher no", "voucher number",
            "trace no", "trace id", "trace number", "kenmerk", "dekon no"
        )
        putCross(
            CsvColumnRole.WEAK_REFERENCE,
            prefixes = listOf(
                "pos", "atm", "terminal", "trace", "batch", "voucher", "receipt",
                "cheque", "check", "merchant", "doc", "document", "auth",
                "authorization", "approval"
            ),
            suffixes = listOf(
                "reference", "ref", "ref no", "ref number", "reference no",
                "reference number", "id", "no", "number", "num", "code", "key"
            )
        )

        // --- SOURCE_ACCOUNT (Account / Wallet / Card Name or Number) ---
        putAll(
            CsvColumnRole.SOURCE_ACCOUNT,
            "account", "acct", "account name", "account number", "account no",
            "acct name", "acct no", "acct number", "source account", "from account",
            "primary account", "wallet", "wallet name", "wallet id", "card",
            "card number", "card no", "card name", "iban", "nuban", "bban",
            "paying account", "origin account", "sender account", "cuenta",
            "numero de cuenta", "nro cuenta", "nombre cuenta", "compte",
            "numero compte", "konto", "kontonummer", "kontoname", "conta",
            "numero da conta", "conto", "rekening", "rekeningnummer", "hesap",
            "hesap no", "konto nadawcy", "rachunek"
        )
        putCross(
            CsvColumnRole.SOURCE_ACCOUNT,
            prefixes = listOf(
                "source", "from", "primary", "origin", "originating", "debit",
                "paying", "payer", "sender", "my", "own", "home", "bank", "card",
                "wallet", "savings", "checking", "current"
            ),
            suffixes = listOf(
                "account", "acct", "account name", "account no", "account number",
                "acct no", "wallet", "iban", "nuban"
            )
        )

        // --- DESTINATION_ACCOUNT ---
        putAll(
            CsvColumnRole.DESTINATION_ACCOUNT,
            "destination account", "to account", "target account", "dest account",
            "recipient account", "beneficiary account", "counterparty account",
            "credit account", "receiving account", "destination wallet",
            "counterparty iban", "beneficiary iban", "gegenkonto", "empfangerkonto",
            "empfaengerkonto", "tegenrekening", "cuenta destino", "compte destinataire",
            "conta destino", "conto beneficiario"
        )
        putCross(
            CsvColumnRole.DESTINATION_ACCOUNT,
            prefixes = listOf(
                "destination", "dest", "to", "target", "recipient", "beneficiary",
                "counterparty", "receiving", "credit", "payee"
            ),
            suffixes = listOf(
                "account", "acct", "account name", "account no", "account number",
                "acct no", "wallet", "iban", "nuban"
            )
        )

        // --- CATEGORY & SUBCATEGORY ---
        putAll(
            CsvColumnRole.CATEGORY,
            "category", "cat", "category name", "main category", "primary category",
            "parent category", "expense category", "income category", "budget category",
            "group", "classification", "categoria", "rubro", "categorie",
            "kategorie", "gruppe", "categoria spesa", "kategori", "kategoria"
        )
        putCross(
            CsvColumnRole.CATEGORY,
            prefixes = listOf("main", "parent", "primary", "tx", "txn", "transaction", "expense", "income", "budget"),
            suffixes = listOf("category", "cat", "category name", "group")
        )

        putAll(
            CsvColumnRole.SUBCATEGORY,
            "subcategory", "sub category", "subcategory name", "sub cat", "child category",
            "secondary category", "subcategoria", "sub categoria", "sous categorie",
            "unterkategorie", "sottocategoria", "subkategori", "podkategoria"
        )

        // --- CURRENCY ---
        putAll(
            CsvColumnRole.CURRENCY,
            "currency", "ccy", "curr", "cur", "currency code", "iso currency",
            "account currency", "transaction currency", "tx currency", "txn currency",
            "billing currency", "local currency", "original currency", "settlement currency",
            "moneda", "divisa", "devise", "wahrung", "waehrung", "valuta", "moeda",
            "waluta", "para birimi", "doviz"
        )

        // --- IGNORE_CHANNEL (Payment Rail / Channel / Terminal) ---
        putAll(
            CsvColumnRole.IGNORE_CHANNEL,
            "channel", "channel type", "channel name", "payment channel", "transaction channel",
            "tx channel", "txn channel", "trans channel", "originating channel",
            "service channel", "medium", "payment medium", "transaction medium",
            "originating medium", "method", "payment method", "mode", "payment mode",
            "platform", "source channel", "terminal", "device", "pos terminal",
            "rail", "network", "canal", "medio de pago", "canal de pago", "kanal",
            "zahlungsart", "canale", "kanaal", "odeme kanali", "kanal platnosci"
        )

        // --- IGNORE_STATUS_OR_META (Row Numbers / Status / Branch / Fee Flags) ---
        putAll(
            CsvColumnRole.IGNORE_STATUS_OR_META,
            "s n", "sn", "no", "sr no", "serial", "serial no", "serial number",
            "row", "row no", "index", "status", "state", "tx status", "txn status",
            "transaction status", "branch", "branch name", "branch code", "location",
            "city", "country", "tags", "tag", "mcc", "merchant category code",
            "exchange rate", "fx rate", "rate", "estado", "statut", "stand",
            "stato", "durum", "filiale", "sucursal", "agencia"
        )

        return map
    }

    // ---------------------------------------------------------------------
    // 3. Row-Level Dictionaries (Metadata, Summary Skip, Polarity, Channels)
    // ---------------------------------------------------------------------

    val EMPTY_CELL_PLACEHOLDERS: Set<String> = setOf(
        "", "-", "--", "---", "—", "–", "n/a", "na", "nil", "none", "null", ".", "*"
    )

    fun isEmptyPlaceholder(raw: String): Boolean {
        val trimmed = raw.trim().lowercase(Locale.ROOT)
        return trimmed in EMPTY_CELL_PLACEHOLDERS
    }

    val METADATA_KEY_PHRASES: Set<String> = setOf(
        "bank", "bank name", "institution", "financial institution", "provider", "issuer",
        "account name", "acct name", "account holder", "customer name", "holder name",
        "account title", "client name", "owner", "account number", "account no", "acct no",
        "acct number", "iban", "nuban", "card number", "account type", "acct type",
        "product", "product name", "account category", "currency", "ccy",
        "account currency", "currency code", "statement period", "period",
        "reporting period", "date range", "statement date range", "from date",
        "start date", "period start", "to date", "end date", "period end",
        "date printed", "printed date", "generated on", "generated date", "export date",
        "opening balance", "beginning balance", "start balance", "open balance",
        "closing balance", "ending balance", "end balance", "close balance",
        "available balance", "ledger balance", "total debit", "total debits",
        "total withdrawal", "total withdrawals", "total outflow", "total credit",
        "total credits", "total deposit", "total deposits", "total inflow",
        "debit count", "credit count", "transaction count", "total transactions",
        "branch", "branch name", "sort code", "swift", "bic", "address", "email", "phone"
    )

    val SUMMARY_ROW_PREFIXES: List<String> = listOf(
        "opening balance", "closing balance", "available balance", "ledger balance",
        "beginning balance", "ending balance", "open balance", "close balance",
        "balance b f", "balance c f", "brought forward", "carried forward",
        "balance brought forward", "balance carried forward",
        "total debit", "total debits", "total credit", "total credits",
        "total withdrawal", "total withdrawals", "total deposit", "total deposits",
        "total transaction", "total transactions", "total amount",
        "total", "totals", "sub total", "subtotal", "grand total", "summary",
        "statement summary", "end of statement", "end of report", "no transactions",
        "disclaimer", "generated on", "printed on", "page "
    )

    val BALANCE_ROW_PREFIXES: List<String> = listOf(
        "opening balance", "closing balance", "balance b f", "balance c f",
        "brought forward", "carried forward", "balance brought forward",
        "balance carried forward", "open balance", "close balance",
        "saldo inicial", "saldo final", "solde initial", "solde final",
        "anfangssaldo", "endsaldo"
    )

    val OPENING_BALANCE_ROW_PREFIXES: List<String> = listOf(
        "opening balance", "balance b f", "brought forward",
        "balance brought forward", "open balance",
        "saldo inicial", "solde initial", "anfangssaldo"
    )

    val CLOSING_BALANCE_ROW_PREFIXES: List<String> = listOf(
        "closing balance", "balance c f", "carried forward",
        "balance carried forward", "close balance",
        "saldo final", "solde final", "endsaldo"
    )

    val CHANNEL_VALUE_TOKENS: Set<String> = setOf(
        "mobile", "mobile app", "mobile banking", "mobile channel", "mobile transfer",
        "app", "opay app", "opay web", "pos", "pos terminal", "web", "webpay",
        "web pay", "online", "internet banking", "ussd", "ussd channel", "atm",
        "atm withdrawal", "nip", "neft", "rtgs", "eft", "ach", "wire", "sepa",
        "faster payments", "wallet", "card", "debit card", "credit card", "qr",
        "branch", "e channel", "echannel", "cash", "cheque", "check", "api",
        "instant", "bank transfer", "bank app", "transfer", "direct debit", "standing order"
    )

    val EXPLICIT_DEBIT_WORDS: Set<String> = setOf(
        "debit", "debits", "dr", "d", "deb", "outflow", "withdrawal", "withdrawals",
        "expense", "paid out", "money out", "out", "charge", "purchase", "debit memo",
        "soll", "af", "debe", "cargo", "retiro", "sortie", "retrait", "dare", "debito"
    )

    val EXPLICIT_CREDIT_WORDS: Set<String> = setOf(
        "credit", "credits", "cr", "c", "crd", "inflow", "deposit", "deposits",
        "income", "paid in", "money in", "in", "lodgement", "lodgment", "credit memo",
        "haben", "bij", "haber", "abono", "entree", "versement", "avere", "credito"
    )

    val CURRENCY_PREFIX_OR_TOKEN_MAP: Map<String, SupportedCurrency> = mapOf(
        "ngn" to SupportedCurrency.NGN,
        "₦" to SupportedCurrency.NGN,
        "usd" to SupportedCurrency.USD,
        "$" to SupportedCurrency.USD,
        "gbp" to SupportedCurrency.GBP,
        "£" to SupportedCurrency.GBP,
        "eur" to SupportedCurrency.EUR,
        "€" to SupportedCurrency.EUR,
        "ghs" to SupportedCurrency.GHS,
        "₵" to SupportedCurrency.GHS,
        "kes" to SupportedCurrency.KES,
        "ksh" to SupportedCurrency.KES,
        "zar" to SupportedCurrency.ZAR,
        "xof" to SupportedCurrency.XOF,
        "cfa" to SupportedCurrency.XOF,
        "jpy" to SupportedCurrency.JPY,
        "¥" to SupportedCurrency.JPY,
        "kwd" to SupportedCurrency.KWD,
        "kd" to SupportedCurrency.KWD
    )

    // ---------------------------------------------------------------------
    // 4. Row Meaning & Narration Dictionaries (Sweeps, Debt, Self-Transfers, Categories)
    // ---------------------------------------------------------------------

    val GENERIC_TRANSFER_CUES: List<String> = listOf(
        "internal transfer",
        "own account transfer",
        "self transfer",
        "transfer to self",
        "transfer from self",
        "trf to self",
        "trf from self",
        "between own accounts",
        "savings sweep",
        "sweep to savings"
    )

    val VERIFIED_PROVIDER_PHRASE_RULES: List<VerifiedProviderPhraseRule> = listOf(
        VerifiedProviderPhraseRule(
            format = VerifiedStatementFormat.OPAY_WALLET_NGN_V1,
            exactNormalizedPhrase = "auto save to owealth balance",
            isSweepOutOfPrimaryWallet = true,
            defaultSweepAccountName = "OWealth"
        )
    )

    val VERIFIED_PROVIDER_EXPENSE_RULES: List<VerifiedProviderExpenseRule> = listOf(
        VerifiedProviderExpenseRule(
            format = VerifiedStatementFormat.OPAY_WALLET_NGN_V1,
            exactNormalizedPhrase = "withdrawal and payment"
        )
    )

    val DEBT_REPAYMENT_PHRASES: List<String> = listOf(
        "loan repayment",
        "loan payment",
        "debt repayment",
        "debt payment",
        "principal repayment",
        "credit card payment",
        "card repayment",
        "mortgage payment",
        "mortgage repayment",
        "installment payment",
        "emi payment",
        "overdraft repayment",
        "loan settlement",
        "repay loan",
        "loan recovery"
    )

    val KNOWN_FINANCIAL_INSTITUTIONS: List<String> = listOf(
        "opay", "owealth", "gtbank", "guaranty trust bank", "access bank", "zenith bank",
        "uba", "united bank for africa", "first bank", "firstbank", "firstmonie",
        "fcmb", "fidelity", "stanbic", "stanbic ibtc", "sterling", "wema", "alat",
        "union bank", "polaris", "ecobank", "keystone", "unity bank", "jaiz",
        "taj bank", "kuda", "moniepoint", "monie point", "palmpay", "fairmoney",
        "smartcash", "smartcash payment service bank", "vfd", "carbon", "mintyn",
        "paystack", "paystack titan", "providus", "globus", "parallex", "lotus",
        "suntrust", "revolut", "monzo", "wise", "starling", "barclays", "hsbc",
        "lloyds", "natwest", "chase", "citibank", "bank of america", "wells fargo",
        "capital one", "amex", "paypal"
    )

    private val INSTITUTION_ALIAS_GROUPS: List<Set<String>> = listOf(
        setOf("gtbank", "guaranty trust bank", "gtb", "guaranty trust"),
        setOf("uba", "united bank for africa"),
        setOf("first bank", "firstbank", "first bank of nigeria", "fbn"),
        setOf("fcmb", "first city monument bank"),
        setOf("smartcash", "smartcash payment service bank", "smartcash psb"),
        setOf("moniepoint", "monie point", "moniepoint mfb"),
        setOf("opay", "opay digital services", "opay wallet"),
        setOf("owealth", "o wealth"),
        setOf("access bank", "access"),
        setOf("zenith bank", "zenith"),
        setOf("stanbic", "stanbic ibtc", "stanbic ibtc bank"),
        setOf("wema", "wema bank", "alat", "alat by wema"),
        setOf("kuda", "kuda bank", "kuda mfb")
    )

    val OUTGOING_TRANSFER_CUES: List<String> = listOf(
        "outward transfer to ", "transfer to ", "trf to ", "xfer to ",
        "nip to ", "sent to ", "paid to ", "payment to "
    )

    val INCOMING_TRANSFER_CUES: List<String> = listOf(
        "inward transfer from ", "transfer from ", "trf from ", "xfer from ",
        "nip from ", "received from ", "deposit from "
    )

    data class NarrationRule(
        val intent: CategoryIntent,
        val keywords: List<String>
    )

    val NARRATION_CATEGORY_RULES: List<NarrationRule> = listOf(
        NarrationRule(
            intent = CategoryIntent.BANK_FEES_LEVIES,
            keywords = listOf(
                "stamp duty", "electronic money transfer levy", "emtl", "transfer levy",
                "sms alert", "sms charge", "card maintenance", "maintenance fee",
                "account fee", "monthly fee", "nip charge", "transfer fee", "bank charge",
                "vat on", "cbn levy", "commission on", "atm fee", "service fee",
                "overdraft fee", "card levy", "withholding tax"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.INTERNET_DATA_AIRTIME,
            keywords = listOf(
                "mobile data", "data bundle", "data plan", "airtime", "vtu", "recharge",
                "mtn", "glo", "airtel", "9mobile", "etisalat", "spectranet",
                "starlink", "smile communications", "fibre", "fiber", "wifi", "internet",
                "broadband", "comcast", "verizon", "at t", "t mobile", "vodafone"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.ELECTRICITY_POWER,
            keywords = listOf(
                "electricity", "electric", "prepaid", "postpaid", "meter", "power",
                "ikedc", "ekedc", "ibedc", "aedc", "kedco", "phed", "eedc", "kaedco",
                "yedc", "bedc", "jedc", "nepa", "phcn", "token"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.TUITION_EDUCATION,
            keywords = listOf(
                "school fees", "sch fees", "tuition", "defense fee", "acceptance fee",
                "exam fee", "waec", "neco", "jamb", "coursera", "udemy", "edx",
                "university", "polytechnic", "college", "academy", "futa", "unilag",
                "oau", "covenant", "babcock", "textbook", "course"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.INSURANCE_PROTECTION,
            keywords = listOf(
                "insurance", "insurance premium", "hmo", "reliance hmo", "hygeia",
                "axa mansard", "leadway", "aiico", "custodian", "allianz", "geico",
                "progressive"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.FUEL_TRANSIT,
            keywords = listOf(
                "oil & gas", "oil and gas", "filling station", "petrol", "diesel",
                "fuel", "nnpc", "totalenergies", "conoil", "oando", "ardova", "mrs oil",
                "bovas", "uber", "bolt", "indrive", "lagride", "lyft", "brt", "cowry",
                "train", "rail", "airline", "flight", "air peace", "ibom air", "arik",
                "dana air", "valuejet", "green africa", "toll", "parking", "bus", "taxi"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.VEHICLE_MAINTENANCE,
            keywords = listOf(
                "mechanic", "auto repair", "car service", "oil change", "tyre", "tire",
                "spare parts", "car wash", "alignment", "brake", "vulcanizer"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.MEDICAL_HEALTH,
            keywords = listOf(
                "pharmacy", "medplus", "healthplus", "hospital", "clinic", "medical",
                "dental", "dentist", "optician", "optical", "lab test", "diagnostic",
                "synlab", "reddington", "lagoon hospital", "chemist", "medicine", "drug"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.COOKING_GAS_WATER,
            keywords = listOf(
                "cooking gas", "lpg", "gas refill", "cylinder", "dispenser water",
                "water bill", "water corp", "aquafina", "eva water", "pure water"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.GROCERIES_FOOD,
            keywords = listOf(
                "groceries", "grocery", "supermarket", "food", "market", "provisions",
                "foodstuff", "shoprite", "spar", "justrite", "hubmart", "ebeano",
                "blenco", "bokku", "renny", "addide", "pricepally", "walmart", "aldi",
                "tesco", "sainsbury", "kroger", "costco", "trader joe", "whole foods",
                "carrefour"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.DINING_OUT,
            keywords = listOf(
                "restaurant", "eatery", "bistro", "cafe", "coffee", "starbucks",
                "chicken republic", "kfc", "dominos", "domino", "cold stone", "pizza",
                "burger", "kilimanjaro", "tantalizers", "mr biggs", "sweet sensation",
                "chowdeck", "glovo", "jumia food", "uber eats", "doordash", "shawarma",
                "suya", "bakery", "takeout"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.ENTERTAINMENT_SUBSCRIPTIONS,
            keywords = listOf(
                "netflix", "spotify", "apple music", "apple.com", "youtube", "prime video",
                "showmax", "dstv", "gotv", "startimes", "multichoice", "cinema",
                "filmhouse", "genesis", "silverbird", "playstation", "xbox", "steam",
                "icloud", "google one", "chatgpt", "openai", "canva", "adobe", "bet9ja",
                "sportybet", "betking", "1xbet"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.RENT_HOUSING,
            keywords = listOf(
                "rent", "mortgage", "house rent", "apartment", "service charge",
                "estate dues", "caution fee", "tenancy", "landlord"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.TRAVEL_LEISURE,
            keywords = listOf(
                "hotel", "airbnb", "booking.com", "resort", "vacation", "trip",
                "lounge", "beach"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.SHOPPING,
            keywords = listOf(
                "jumia", "konga", "amazon", "aliexpress", "temu", "shein", "zara",
                "nike", "adidas", "clothing", "fashion", "boutique", "electronics",
                "gadgets", "slot", "pointek", "3c hub", "hair", "salon", "barber",
                "cosmetics", "skincare"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.SALARY,
            keywords = listOf(
                "salary", "payroll", "wages", "monthly pay", "net pay", "stipend",
                "nysc", "allawee"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.BONUSES,
            keywords = listOf(
                "bonus", "allowance", "commission", "incentive", "13th month"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.FREELANCE_BUSINESS,
            keywords = listOf(
                "freelance", "retainer", "consulting", "invoice", "contract pay",
                "upwork", "fiverr", "payoneer", "deel", "client payment", "sales"
            )
        ),
        NarrationRule(
            intent = CategoryIntent.GIFTS_REFUNDS,
            keywords = listOf(
                "refund", "reimbursement", "reimburse", "cashback", "reversal",
                "chargeback", "gift", "with love", "love dear", "birthday"
            )
        )
    )

    // ---------------------------------------------------------------------
    // 5. Public Evaluation & Classification Helpers
    // ---------------------------------------------------------------------

    fun isSummaryOrBalanceRow(firstNonBlank: String, description: String): Boolean {
        val normFirst = normalizeText(firstNonBlank)
        val normDesc = normalizeText(description)
        return SUMMARY_ROW_PREFIXES.any { prefix ->
            normFirst == prefix || normFirst.startsWith("$prefix ") ||
                normDesc == prefix || normDesc.startsWith("$prefix ")
        }
    }

    fun isBalanceCarryRow(firstNonBlank: String, description: String): Boolean {
        val normFirst = normalizeText(firstNonBlank)
        val normDesc = normalizeText(description)
        return BALANCE_ROW_PREFIXES.any { prefix ->
            normFirst == prefix || normFirst.startsWith("$prefix ") ||
                normDesc == prefix || normDesc.startsWith("$prefix ")
        }
    }

    fun isOpeningBalanceCarryRow(firstNonBlank: String, description: String): Boolean {
        val normFirst = normalizeText(firstNonBlank)
        val normDesc = normalizeText(description)
        return OPENING_BALANCE_ROW_PREFIXES.any { prefix ->
            normFirst == prefix || normFirst.startsWith("$prefix ") ||
                normDesc == prefix || normDesc.startsWith("$prefix ")
        }
    }

    fun isClosingBalanceCarryRow(firstNonBlank: String, description: String): Boolean {
        val normFirst = normalizeText(firstNonBlank)
        val normDesc = normalizeText(description)
        return CLOSING_BALANCE_ROW_PREFIXES.any { prefix ->
            normFirst == prefix || normFirst.startsWith("$prefix ") ||
                normDesc == prefix || normDesc.startsWith("$prefix ")
        }
    }

    fun isChannelLikeValue(raw: String): Boolean {
        val norm = normalizeText(raw)
        return norm.isNotEmpty() && norm in CHANNEL_VALUE_TOKENS
    }

    fun parseExplicitFlowType(raw: String): FlowType? {
        val norm = normalizeText(raw)
        if (norm.isEmpty()) return null
        if (norm in EXPLICIT_DEBIT_WORDS) return FlowType.EXPENSE
        if (norm in EXPLICIT_CREDIT_WORDS) return FlowType.INCOME
        return when (norm) {
            "internal transfer", "transfer", "xfer", "trf", "between accounts" -> FlowType.INTERNAL_TRANSFER
            "debt principal repayment", "debt repayment", "loan repayment" -> FlowType.DEBT_PRINCIPAL_REPAYMENT
            else -> null
        }
    }

    fun parseCurrencyToken(raw: String): SupportedCurrency? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase(Locale.ROOT)
        CURRENCY_PREFIX_OR_TOKEN_MAP[lower]?.let { return it }
        for ((token, ccy) in CURRENCY_PREFIX_OR_TOKEN_MAP) {
            if (lower.startsWith(token) || lower.endsWith(token)) {
                return ccy
            }
        }
        val lettersOnly = normalizeText(trimmed).uppercase(Locale.ROOT)
        return SupportedCurrency.entries.firstOrNull { it.code == lettersOnly }
    }

    fun detectVerifiedStatementFormat(rawHeaders: List<String>): VerifiedStatementFormat? {
        if (rawHeaders.isEmpty()) return null
        return VerifiedStatementFormat.entries.firstOrNull { it.matchesHeaders(rawHeaders) }
    }

    fun isVerifiedProviderOutgoingExpense(
        description: String,
        rawHeaders: List<String> = emptyList()
    ): Boolean {
        val normDesc = normalizeText(description)
        if (normDesc.isEmpty()) return false
        val matchedFormat = detectVerifiedStatementFormat(rawHeaders) ?: return false
        return VERIFIED_PROVIDER_EXPENSE_RULES.any { rule ->
            rule.format == matchedFormat && normDesc == rule.exactNormalizedPhrase
        }
    }

    fun classifySweepOrTransferNarration(
        description: String,
        channel: String = "",
        rawHeaders: List<String> = emptyList()
    ): SweepNarrationClassification {
        if (isVerifiedProviderOutgoingExpense(description = description, rawHeaders = rawHeaders)) {
            return SweepNarrationClassification(kind = SweepClassificationKind.NONE)
        }

        val normDesc = normalizeText(description)
        val normChan = normalizeText(channel)
        val combined = "$normDesc $normChan".trim()
        if (combined.isEmpty()) {
            return SweepNarrationClassification(kind = SweepClassificationKind.NONE)
        }

        val matchedFormat = detectVerifiedStatementFormat(rawHeaders)
        if (matchedFormat != null && normDesc.isNotEmpty()) {
            val exactRule = VERIFIED_PROVIDER_PHRASE_RULES.firstOrNull { rule ->
                rule.format == matchedFormat && normDesc == rule.exactNormalizedPhrase
            }
            if (exactRule != null) {
                val directionLabel = if (exactRule.isSweepOutOfPrimaryWallet) {
                    "into ${exactRule.defaultSweepAccountName}"
                } else {
                    "from ${exactRule.defaultSweepAccountName} to cover payment"
                }
                return SweepNarrationClassification(
                    kind = SweepClassificationKind.VERIFIED_PROVIDER_SWEEP,
                    matchedPhrase = exactRule.exactNormalizedPhrase,
                    verifiedFormat = matchedFormat,
                    isSweepOutOfPrimaryWallet = exactRule.isSweepOutOfPrimaryWallet,
                    defaultSweepAccountName = exactRule.defaultSweepAccountName,
                    message = "${matchedFormat.displayName} automatic savings movement ($directionLabel)."
                )
            }
        }

        val paddedCombined = " $combined "

        for (cue in GENERIC_TRANSFER_CUES) {
            val cleanCue = normalizeText(cue)
            if (cleanCue.isNotEmpty() && paddedCombined.contains(" $cleanCue ")) {
                return SweepNarrationClassification(
                    kind = SweepClassificationKind.POSSIBLE_INTERNAL_TRANSFER,
                    matchedPhrase = cleanCue,
                    message = "Description suggests an internal transfer between your accounts — select destination account or acknowledge."
                )
            }
        }

        return SweepNarrationClassification(kind = SweepClassificationKind.NONE)
    }

    fun extractCounterpartyInfo(rawDescription: String): CounterpartyInfo? {
        val trimmed = rawDescription.trim()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase(Locale.ROOT)

        var direction: TransferDirectionHint? = null
        var remainder: String? = null

        for (cue in OUTGOING_TRANSFER_CUES) {
            if (lower.startsWith(cue)) {
                direction = TransferDirectionHint.OUTGOING
                remainder = trimmed.substring(cue.length).trim()
                break
            }
        }
        if (direction == null) {
            for (cue in INCOMING_TRANSFER_CUES) {
                if (lower.startsWith(cue)) {
                    direction = TransferDirectionHint.INCOMING
                    remainder = trimmed.substring(cue.length).trim()
                    break
                }
            }
        }
        if (direction == null || remainder.isNullOrEmpty()) return null

        val parts = remainder.split('|').map { it.trim() }.filter { it.isNotEmpty() }
        val rawParty = parts.firstOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        val normParty = normalizeText(rawParty)
        if (normParty.isEmpty()) return null

        var institution: String? = null
        for (part in parts.drop(1)) {
            if (MASKED_OR_NUMERIC_SEGMENT_REGEX.matches(part)) continue
            val normPart = normalizeText(part)
            if (normPart.isEmpty() || normPart == normParty) continue
            if (part.contains(':') && normParty.split(' ').all { it.length >= 3 && normPart.contains(it) }) {
                continue
            }
            if (KNOWN_FINANCIAL_INSTITUTIONS.any { normPart == it || normPart.contains(it) || it.contains(normPart) } ||
                part.contains("bank", ignoreCase = true) ||
                part.contains("mfb", ignoreCase = true) ||
                part.contains("psb", ignoreCase = true)
            ) {
                institution = part
                break
            } else if (institution == null) {
                institution = part
            }
        }

        return CounterpartyInfo(
            direction = direction,
            counterpartyName = rawParty,
            normalizedCounterpartyName = normParty,
            institutionName = institution,
            normalizedInstitutionName = institution?.let(::normalizeText)?.takeIf { it.isNotEmpty() }
        )
    }

    fun extractDisplayGroupKey(rawDescription: String): Pair<String, String>? {
        val cp = extractCounterpartyInfo(rawDescription)
        if (cp != null) {
            return cp.normalizedCounterpartyName to cp.counterpartyName
        }
        val trimmed = rawDescription.trim()
        if (trimmed.isEmpty()) return null
        val firstSegment = trimmed.split('|')
            .map { it.trim() }
            .filter { it.isNotEmpty() && !MASKED_OR_NUMERIC_SEGMENT_REGEX.matches(it) }
            .take(2)
            .joinToString(" • ")
            .ifBlank { trimmed }
        val normKey = normalizeText(firstSegment)
        if (normKey.isEmpty()) return null
        return normKey to firstSegment
    }

    fun evaluateOwnNameMatch(
        ownerName: String?,
        counterpartyName: String?,
        ownerNameIsFromMetadata: Boolean = true
    ): OwnNameMatchQuality {
        val ownerTokens = significantNameTokens(ownerName)
        val cpTokens = significantNameTokens(counterpartyName)
        if (ownerTokens.size < 2 || cpTokens.size < 2) return OwnNameMatchQuality.NONE

        val smaller = if (ownerTokens.size <= cpTokens.size) ownerTokens else cpTokens
        val larger = if (ownerTokens.size <= cpTokens.size) cpTokens else ownerTokens
        val matchedCount = smaller.count { it in larger }

        return when {
            matchedCount >= 2 && matchedCount == smaller.size && ownerNameIsFromMetadata ->
                OwnNameMatchQuality.EXACT
            matchedCount >= 2 ->
                OwnNameMatchQuality.AMBIGUOUS
            else ->
                OwnNameMatchQuality.NONE
        }
    }

    fun isOwnNameMatch(ownerName: String?, counterpartyName: String?): Boolean {
        val ownerTokens = significantNameTokens(ownerName)
        val cpTokens = significantNameTokens(counterpartyName)
        if (ownerTokens.size < 2 || cpTokens.size < 2) return false
        val smaller = if (ownerTokens.size <= cpTokens.size) ownerTokens else cpTokens
        val larger = if (ownerTokens.size <= cpTokens.size) cpTokens else ownerTokens
        val matchedCount = smaller.count { it in larger }
        return matchedCount >= 2 && matchedCount == smaller.size
    }

    private fun significantNameTokens(raw: String?): Set<String> {
        if (raw.isNullOrBlank()) return emptySet()
        return normalizeText(raw)
            .split(' ')
            .asSequence()
            .filter { it.length >= 2 && it !in PERSON_TITLE_NOISE }
            .toSet()
    }

    fun institutionNamesMatch(a: String?, b: String?): Boolean {
        val normA = normalizeText(a.orEmpty())
        val normB = normalizeText(b.orEmpty())
        if (normA.isEmpty() || normB.isEmpty()) return false
        if (normA == normB) return true
        val paddedA = " $normA "
        val paddedB = " $normB "
        if (normA.length >= 4 && paddedB.contains(paddedA)) return true
        if (normB.length >= 4 && paddedA.contains(paddedB)) return true
        return INSTITUTION_ALIAS_GROUPS.any { group ->
            val aHit = group.any { normA == it || paddedA.contains(" $it ") }
            val bHit = group.any { normB == it || paddedB.contains(" $it ") }
            aHit && bHit
        }
    }

    fun evaluateOwnAccountMatch(
        institutionName: String?,
        counterpartyName: String?,
        ownNameQuality: OwnNameMatchQuality,
        excludedAccountId: String?,
        activeAccounts: List<AccountEntity>
    ): OwnAccountMatchResult {
        if (ownNameQuality == OwnNameMatchQuality.NONE) {
            return OwnAccountMatchResult.Unmatched
        }
        val liquidOtherAccounts = activeAccounts.filter {
            !it.isArchived && it.type.isLiquidCash && it.id != excludedAccountId
        }
        if (liquidOtherAccounts.isEmpty()) {
            return OwnAccountMatchResult.Unmatched
        }

        val normInst = normalizeText(institutionName.orEmpty())
        if (normInst.isNotEmpty()) {
            val instMatches = liquidOtherAccounts.filter { account ->
                institutionNamesMatch(account.name, institutionName)
            }
            return when {
                instMatches.size > 1 -> OwnAccountMatchResult.Ambiguous(
                    candidates = instMatches,
                    reason = "Multiple accounts match '$institutionName' — select which account to link or keep external."
                )
                instMatches.size == 1 && ownNameQuality == OwnNameMatchQuality.EXACT ->
                    OwnAccountMatchResult.Unambiguous(instMatches.first())
                instMatches.size == 1 -> OwnAccountMatchResult.Ambiguous(
                    candidates = instMatches,
                    reason = "Name match for '${instMatches.first().name}' requires confirmation before converting to an internal transfer."
                )
                else -> OwnAccountMatchResult.Unmatched
            }
        }

        val normCp = normalizeText(counterpartyName.orEmpty())
        val cpMatches = if (normCp.isNotEmpty()) {
            liquidOtherAccounts.filter { account ->
                val accNorm = normalizeText(account.name)
                accNorm.isNotEmpty() && (accNorm == normCp || institutionNamesMatch(accNorm, normCp))
            }
        } else {
            emptyList()
        }

        return if (cpMatches.isNotEmpty()) {
            OwnAccountMatchResult.Ambiguous(
                candidates = cpMatches,
                reason = "Institution was not explicitly identified — confirm whether this is an internal transfer."
            )
        } else {
            OwnAccountMatchResult.Ambiguous(
                candidates = liquidOtherAccounts,
                reason = "Own-name transfer without an explicit bank name — confirm destination/source account or keep uncategorized."
            )
        }
    }

    fun findMatchingExistingAccount(
        institutionName: String?,
        counterpartyName: String?,
        excludedAccountId: String?,
        activeAccounts: List<AccountEntity>
    ): AccountEntity? {
        val liquidOtherAccounts = activeAccounts.filter {
            !it.isArchived && it.type.isLiquidCash && it.id != excludedAccountId
        }
        if (liquidOtherAccounts.isEmpty()) return null

        val normInst = normalizeText(institutionName.orEmpty())
        if (normInst.isNotEmpty()) {
            val instMatches = liquidOtherAccounts.filter { account ->
                institutionNamesMatch(account.name, institutionName)
            }
            if (instMatches.size == 1) return instMatches.first()
        }

        val normCp = normalizeText(counterpartyName.orEmpty())
        if (normCp.isNotEmpty()) {
            val cpMatches = liquidOtherAccounts.filter { account ->
                val accNorm = normalizeText(account.name)
                accNorm.isNotEmpty() && (accNorm == normCp || institutionNamesMatch(accNorm, normCp))
            }
            if (cpMatches.size == 1) return cpMatches.first()
        }
        return null
    }

    fun isDebtRepaymentNarration(description: String): Boolean {
        val norm = normalizeText(description)
        if (norm.isEmpty()) return false
        val padded = " $norm "
        return DEBT_REPAYMENT_PHRASES.any { padded.contains(" ${normalizeText(it)} ") }
    }

    fun matchNarrationCategoryIntent(
        description: String,
        flowType: FlowType?
    ): CategoryIntent? {
        if (flowType != FlowType.EXPENSE && flowType != FlowType.INCOME) return null
        val norm = normalizeText(description)
        if (norm.isEmpty()) return null

        val padded = " $norm "
        var bestIntent: CategoryIntent? = null
        var bestKeywordLength = -1

        for (rule in NARRATION_CATEGORY_RULES) {
            if (rule.intent.flowType != flowType) continue
            for (kw in rule.keywords) {
                val cleanKw = normalizeText(kw)
                if (cleanKw.isNotEmpty() &&
                    cleanKw.length > bestKeywordLength &&
                    padded.contains(" $cleanKw ")
                ) {
                    bestKeywordLength = cleanKw.length
                    bestIntent = rule.intent
                }
            }
        }
        return bestIntent
    }

    fun resolveCategoryIdForIntent(
        intent: CategoryIntent,
        activeCategories: List<CategoryEntity>
    ): String? {
        val matchingFlow = activeCategories.filter { !it.isArchived && it.flowType == intent.flowType }
        if (matchingFlow.isEmpty()) return null

        val byId = matchingFlow.associateBy { it.id }
        for (seedId in intent.preferredSeedIds) {
            byId[seedId]?.let { return it.id }
        }

        val fallbackNorm = normalizeText(intent.fallbackCategoryName)
        matchingFlow.firstOrNull { normalizeText(it.name) == fallbackNorm }?.let { return it.id }

        for (kw in intent.categoryNameKeywords) {
            val cleanKw = normalizeText(kw)
            val found = matchingFlow.firstOrNull { cat ->
                val normCat = normalizeText(cat.name)
                normCat == cleanKw || " $normCat ".contains(" $cleanKw ")
            }
            if (found != null) return found.id
        }

        return null
    }

    fun totalHeaderEntryCount(): Int = HEADER_DICTIONARY.size
}
