package com.faire.catalogs.post_transaction_work

import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.sql.Connection

/**
 * Bridges the service's [Transactor] to the [ConnectionScope] contract.
 *
 * Each [execute] call opens a short primary read-write transaction, extracts the JDBC
 * [Connection], runs the block, and commits or rolls back. Workers use this for claim
 * and outcome writes that must run in their own transactions, separate from the business
 * transaction that published the work.
 */
@Singleton
internal class TransactorConnectionScope @Inject constructor(
    private val transactor: Transactor,
) : ConnectionScope {
    override fun <T> execute(block: (Connection) -> T): T {
        return transactor.callPrimary { session ->
            session.doWork { connection ->
                block(connection)
            }
        }
    }
}
