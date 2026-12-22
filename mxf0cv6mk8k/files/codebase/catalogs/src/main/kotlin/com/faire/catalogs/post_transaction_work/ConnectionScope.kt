package com.faire.catalogs.post_transaction_work

import java.sql.Connection

/**
 * Provides a short-lived JDBC connection for store operations.
 *
 * In production, the implementation bridges through the service's
 * [Transactor][com.faire.persistence.Transactor] and
 * [WriteSession][com.faire.persistence.WriteSession].
 * In tests, a fake store ignores the connection.
 */
interface ConnectionScope {
    fun <T> execute(block: (Connection) -> T): T
}
