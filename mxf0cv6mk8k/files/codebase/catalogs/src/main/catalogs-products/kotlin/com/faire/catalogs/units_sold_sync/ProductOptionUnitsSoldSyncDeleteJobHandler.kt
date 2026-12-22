package com.faire.catalogs.units_sold_sync

import com.faire.catalogs.persistence.queries.ProductOptionUnitsSoldQueries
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

private val logger = Logger.getLogger(ProductArea.INVENTORY)

/*
    ETL batches 1000 tokens per SQS message
 */
@DataSciencePublishedJob
internal data class ProductOptionUnitsSoldSyncDeleteJob(
    val productOptionTokens: List<String>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class ProductOptionUnitsSoldSyncDeleteJobHandler @Inject constructor(
    private val transactor: Transactor,
) : JobHandler<ProductOptionUnitsSoldSyncDeleteJob> {
    override fun handle(job: ProductOptionUnitsSoldSyncDeleteJob): JobRun {
        transactor.callPrimary { session ->
            for (tokenString in job.productOptionTokens) {
                val productOptionToken = tokenString.toToken<PRODUCT_OPTION>()
                val existing = ProductOptionUnitsSoldQueries.findByTokenOrNull(
                    session = session,
                    token = productOptionToken,
                )
                if (existing != null) {
                    session.delete(existing)
                }
            }
        }

        logger.info(
            message = "Units sold sync delete job successfully finished: deleted stale units sold rows",
            metadata = mapOf(
                "Product option tokens" to job.productOptionTokens,
                "Count" to job.productOptionTokens.size,
            ),
        )
        return JobRun.done()
    }
}
