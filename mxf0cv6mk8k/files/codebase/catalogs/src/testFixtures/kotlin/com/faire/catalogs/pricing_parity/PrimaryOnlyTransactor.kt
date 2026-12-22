package com.faire.catalogs.pricing_parity

import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.ReadSession
import com.faire.persistence.TransactionRetryStrategy
import com.faire.persistence.Transactor

class PrimaryOnlyTransactor(
    private val delegate: Transactor,
) : Transactor by delegate {
    var primaryReadCount: Int = 0
        private set

    override fun <T> callPrimaryReadOnly(
        retryStrategy: TransactionRetryStrategy,
        block: KReadOnlySessionCall<T>,
    ): T {
        primaryReadCount++
        return delegate.callPrimaryReadOnly(retryStrategy, block)
    }

    override fun <T> callReplicaReadOnly(block: KReadOnlySessionCall<T>): T =
        throw IllegalStateException("Expected primary read, not replica read")

    override fun <T> callFollowerReadOnly(block: KReadOnlySessionCall<T>): T =
        throw IllegalStateException("Expected primary read, not follower read")

    override fun <T> runOnChunkedListReplica(
        inputList: Iterable<T>,
        chunkSize: Int,
        operation: (ReadSession, T) -> Unit,
    ): Unit = throw IllegalStateException("Expected primary read, not replica read")
}
