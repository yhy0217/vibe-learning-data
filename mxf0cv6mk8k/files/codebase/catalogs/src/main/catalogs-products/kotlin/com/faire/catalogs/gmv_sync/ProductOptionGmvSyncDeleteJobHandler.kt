package com.faire.catalogs.gmv_sync

import com.faire.catalogs.persistence.queries.CatalogProductOptionGmvQueries
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.annotations.DataSciencePublishedJob
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.collections.mapOf

private val logger = Logger.getLogger(ProductArea.PRODUCT_PURCHASABILITY)

/*
    ETL batches 1000 tokens per SQS message
 */
@DataSciencePublishedJob
internal data class ProductOptionGmvSyncDeleteJob(
    val productOptionTokens: List<String>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class ProductOptionGmvSyncDeleteJobHandler @Inject constructor(
    private val transactor: Transactor,
) : JobHandler<ProductOptionGmvSyncDeleteJob> {
    override fun handle(job: ProductOptionGmvSyncDeleteJob): JobRun {
        transactor.callPrimary { session ->
            for (tokenString in job.productOptionTokens) {
                val productOptionToken = tokenString.toToken<PRODUCT_OPTION>()
                val dbCatalogProductOptionGmv = CatalogProductOptionGmvQueries.getGmvByProductOptionToken(
                    session = session,
                    productOptionToken = productOptionToken,
                )
                if (dbCatalogProductOptionGmv != null) {
                    session.delete(dbCatalogProductOptionGmv)
                }
            }
        }

        logger.info(
            message = "GMV sync delete job successfully finished: deleted stale GMV rows",
            metadata = mapOf(
                "Product option tokens" to job.productOptionTokens,
                "Count" to job.productOptionTokens.size,
            ),
        )
        return JobRun.done()
    }
}
