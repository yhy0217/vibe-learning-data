package com.faire.catalogs.products

import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.KSessionCall
import com.faire.persistence.ReadSession
import com.faire.persistence.SerializablePrimaryKeyClassResolver
import com.faire.persistence.TransactionRetryStrategy
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.entityset.EntitySet
import java.lang.reflect.Proxy

/**
 * In-memory [Transactor] fake for unit tests covering transaction retry and rollback boundaries.
 */
class FakeRetryingTransactor(
    private val retryOnceOnIllegalState: Boolean = false,
) : Transactor {
    private val unsupportedSession: WriteSession = Proxy.newProxyInstance(
        WriteSession::class.java.classLoader,
        arrayOf(WriteSession::class.java),
    ) { _, method, _ ->
        error("Unexpected WriteSession.${method.name} call in FakeRetryingTransactor")
    } as WriteSession

    override fun inTransaction(): Boolean = false

    override fun inWritableTransaction(): Boolean = error("Not implemented")

    override fun inReadOnlyTransaction(): Boolean = error("Not implemented")

    override fun inFollowerReadTransaction(): Boolean = error("Not implemented")

    override fun <T> callPrimary(retryStrategy: TransactionRetryStrategy, block: KSessionCall<T>): T {
        return if (retryOnceOnIllegalState) {
            try {
                block(unsupportedSession)
            } catch (_: IllegalStateException) {
                block(unsupportedSession)
            }
        } else {
            block(unsupportedSession)
        }
    }

    override fun <T> callPrimaryReadOnly(
        retryStrategy: TransactionRetryStrategy,
        block: KReadOnlySessionCall<T>,
    ): T = error("Not implemented")

    override fun <T> callReplicaReadOnly(block: KReadOnlySessionCall<T>): T = error("Not implemented")

    override fun <T> callFollowerReadOnly(block: KReadOnlySessionCall<T>): T = error("Not implemented")

    override fun joinReadWrite(): WriteSession? = null

    override fun joinReadOnly(): ReadSession? = null

    override fun entitySet(): EntitySet = error("Not implemented")

    override fun serializablePrimaryKeyClassResolver(): SerializablePrimaryKeyClassResolver {
        error("Not implemented")
    }
}
