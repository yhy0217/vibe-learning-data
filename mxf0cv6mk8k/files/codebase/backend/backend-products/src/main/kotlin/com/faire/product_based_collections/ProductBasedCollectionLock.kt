package com.faire.product_based_collections

import com.faire.api.ApiException.Companion.conflict
import com.faire.cluster.lock.GlobalLock
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ProductBasedCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val PBC_UPSERT_LOCK_DURATION_MS = 30_000L

@Singleton
@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class ProductBasedCollectionLock @Inject constructor(private val globalLock: GlobalLock) {
    fun withLock(
        brandToken: Token<BRAND>,
        transactionFunction: () -> ProductBasedCollection,
    ): ProductBasedCollection {
        return acquireLockAndRun(brandToken = brandToken, transactionFunction = transactionFunction)
    }

    fun <T> acquireLockAndRun(
        brandToken: Token<BRAND>,
        giveUpTimeMillis: Long? = null,
        transactionFunction: () -> T,
    ): T {
        val lockName = "ProductBasedCollectionUpsert:$brandToken"
        val result = globalLock.tryRunWithLock(
            lockName = lockName,
            lockDurationMillis = PBC_UPSERT_LOCK_DURATION_MS,
            giveUpTimeMillis = giveUpTimeMillis,
        ) {
            transactionFunction()
        }

        if (result is GlobalLock.RunResult.Executed) {
            return result.result
        } else {
            throw conflict("There's a concurrently product based collection upsert for $brandToken.")
        }
    }
}
