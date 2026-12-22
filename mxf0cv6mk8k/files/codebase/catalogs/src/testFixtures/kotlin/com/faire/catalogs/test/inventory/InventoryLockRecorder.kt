package com.faire.catalogs.test.inventory

import com.faire.common.test.ResettableFake
import com.faire.persistence.queryinterceptor.QueryInterceptor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val LOCKED_TABLE_PATTERN = Regex("\\bfrom\\s+(\\w+)", RegexOption.IGNORE_CASE)

data class InventoryLockStatement(val table: String, val productOptionTokens: Set<String>)

@Singleton
class InventoryLockRecorder @Inject constructor() : QueryInterceptor, ResettableFake {
    companion object {
        const val ROLLUP_TABLE = "product_option_available_inventory_units"
        const val ON_HAND_TABLE = "product_option_location_on_hand_inventory_units"
        const val COMMITTED_TABLE = "product_option_location_committed_inventory_units"
        const val AVAILABLE_TABLE = "product_option_location_available_inventory_units"

        val TABLES_IN_LOCK_ORDER = listOf(ROLLUP_TABLE, AVAILABLE_TABLE, ON_HAND_TABLE, COMMITTED_TABLE)
        val ON_HAND_WRITE_LOCK_ORDER = listOf(ROLLUP_TABLE, AVAILABLE_TABLE, ON_HAND_TABLE)
        val COMMITTED_WRITE_LOCK_ORDER = listOf(ROLLUP_TABLE, AVAILABLE_TABLE, COMMITTED_TABLE)
    }

    @Volatile
    private var statements: MutableList<InventoryLockStatement>? = null

    @Volatile
    private var recordingThread: Thread? = null

    fun record(write: () -> Unit): List<InventoryLockStatement> {
        val recorded = mutableListOf<InventoryLockStatement>()
        recordingThread = Thread.currentThread()
        statements = recorded
        try {
            write()
        } finally {
            reset()
        }
        return recorded
    }

    override fun reset() {
        statements = null
        recordingThread = null
    }

    override fun beforeQueryRun(beforeQueryRunParam: QueryInterceptor.BeforeQueryRunParam) = Unit

    override fun afterQueryRun(afterQueryRunParam: QueryInterceptor.AfterQueryRunParam) {
        val recorded = statements ?: return
        if (Thread.currentThread() !== recordingThread) return
        val sql = afterQueryRunParam.originalSql
        if (!sql.contains("for update", ignoreCase = true)) return
        val table = LOCKED_TABLE_PATTERN.find(sql)?.groupValues?.get(1)?.lowercase() ?: return
        if (table !in TABLES_IN_LOCK_ORDER) return
        recorded += InventoryLockStatement(
            table = table,
            productOptionTokens = afterQueryRunParam.parameters
                .mapNotNull { it?.toString() }
                .filterTo(mutableSetOf()) { it.startsWith("po_") },
        )
    }
}
