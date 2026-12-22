package com.faire.catalogs.products.perftest

import com.faire.persistence.RunningTransactionInfo

private const val NO_PHASE = "-"
private const val NO_TRANSACTION = "-"
private const val COUNT_COLUMN = 3

private val TRANSLATION_STATEMENT = """^\w+ (\w+_localized_data|translat\w*)$""".toRegex()

data class RecordedStatement(
    val phase: String?,
    val transaction: RecordedTransaction?,
    val statement: String,
    val rows: Int,
) {
    val isTranslation: Boolean
        get() = TRANSLATION_STATEMENT.matches(statement)
}

data class RecordedTransaction(
    val kind: TransactionKind,
    val ordinal: Int,
) {
    val label: String
        get() = "${kind.label}$ordinal"
}

enum class TransactionKind(val label: String) {
    READ_WRITE("rw"),
    READ_ONLY("ro"),
    REPLICA("replica"),
    ;

    companion object {
        fun of(info: RunningTransactionInfo): TransactionKind = when {
            info.replica -> REPLICA
            info.readOnly -> READ_ONLY
            else -> READ_WRITE
        }
    }
}

class SqlReport internal constructor(
    val statements: List<RecordedStatement>,
) {
    fun count(statement: String): Int = statements.count { it.statement == statement }

    fun render(): String {
        val withoutTranslations = statements.filterNot { it.isTranslation }
        val summary = listOf(
            "${statements.size} statements, ${withoutTranslations.size} excluding translations",
            "transactions: " + countByKind(statements.mapNotNull { it.transaction }.distinct().map { it.kind }),
            "statements excluding translations by transaction kind: " +
                countByKind(withoutTranslations.map { it.transaction?.kind }),
        )
        return (summary + "" + renderTable()).joinToString("\n")
    }

    private fun countByKind(kinds: List<TransactionKind?>): String {
        val counts = kinds.groupingBy { it }.eachCount()
        return (TransactionKind.entries + null)
            .filter { it in counts }
            .joinToString(", ") { kind -> "${kind?.label ?: "none"} ${counts.getValue(kind)}" }
    }

    private fun renderTable(): List<String> {
        val rows = statements
            .groupBy { TableRowKey(it.phase ?: NO_PHASE, it.transaction?.label ?: NO_TRANSACTION, it.statement) }
            .map { (key, group) ->
                val notes = listOfNotNull(
                    "translation".takeIf { group.first().isTranslation },
                    group.sumOf { it.rows }.takeIf { it != group.size }?.let { "$it rows" },
                )
                listOf(key.phase, key.transaction, key.statement, group.size.toString(), notes.joinToString(", "))
            }
        val table = listOf(listOf("phase", "txn", "statement", "count", "notes")) + rows
        return TextTable.render(table, rightAlignedColumns = setOf(COUNT_COLUMN))
    }

    private data class TableRowKey(
        val phase: String,
        val transaction: String,
        val statement: String,
    )
}
