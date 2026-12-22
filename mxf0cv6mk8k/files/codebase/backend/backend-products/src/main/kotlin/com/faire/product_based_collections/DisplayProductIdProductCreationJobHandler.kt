package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.BackendDatabase
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

data class DisplayProductIdProductCreationJob(
    val productTokens: List<Token<PRODUCT>>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class DisplayProductIdProductCreationJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val backendDatabase: BackendDatabase,
) : JobHandler<DisplayProductIdProductCreationJob> {
    override fun handle(job: DisplayProductIdProductCreationJob): JobRun {
        val productTokens = job.productTokens.map { it.id }
        return transactor.callPrimary { _ ->
            val replicatedProductsCount = backendDatabase.displayProductsQueries
                .countReplicatedProductsForBackfill(productTokens)
                .executeAsOne()

            if (replicatedProductsCount != productTokens.size.toLong()) {
                return@callPrimary JobRun.tryLater(
                    "Missing ${productTokens.size - replicatedProductsCount} products for backfill," +
                        " expected ${productTokens.size}.",
                )
            }

            backendDatabase.displayProductsQueries.backfillProductIds(productTokens)
            JobRun.done()
        }
    }
}
