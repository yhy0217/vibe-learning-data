package com.faire.catalogs.external.service

import com.faire.common.Token
import com.faire.common.TokenType.BATCH_OPERATION
import com.faire.common.TokenType.PRODUCT
import com.faire.core.time.Clock
import com.faire.external.BatchOperationItemQueries
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl

/**
 * A manager to modify batch operations for catalogs
 */
@Singleton
internal class BatchOperationStateChanger @Inject constructor(
    private val clock: Clock,
) {
    fun completeBatchOperation(
        session: WriteSession,
        batchOperationToken: Token<BATCH_OPERATION>,
        productToken: Token<PRODUCT>,
        url: HttpUrl,
    ) {
        val batchOperationItem = BatchOperationItemQueries.singleByBatchOperationAndItemToken(
            session,
            batchOperationToken,
            productToken.id,
        )

        batchOperationItem.complete(clock, url)
    }

    fun failBatchOperation(
        session: WriteSession,
        batchOperationToken: Token<BATCH_OPERATION>,
        productToken: Token<PRODUCT>,
        errorMessage: String,
    ) {
        val batchOperationItem = BatchOperationItemQueries.singleByBatchOperationAndItemToken(
            session,
            batchOperationToken,
            productToken.id,
        )

        if (batchOperationItem.completedAt == null) {
            batchOperationItem.fail(clock, errorMessage)
        }
    }
}
