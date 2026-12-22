package com.faire.catalogs.inventory

import com.faire.catalogs.inventory.service.CatalogEventSubscriptionsMetricsService
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class CalculateBackInStockCatalogEventSubscriptionsJob(
    val productOptionToken: Token<TokenType.PRODUCT_OPTION>,
) : MqJob

@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class CalculateBackInStockCatalogEventSubscriptionsJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val catalogEventSubscriptionsMetricsService: CatalogEventSubscriptionsMetricsService,
) : JobHandler<CalculateBackInStockCatalogEventSubscriptionsJob> {
    override fun handle(job: CalculateBackInStockCatalogEventSubscriptionsJob): JobRun {
        return transactor.callPrimary { session ->
            val catalogEventSubscriptionsMetrics =
                catalogEventSubscriptionsMetricsService.calculateMetricsForProductOption(
                    productOptionToken = job.productOptionToken,
                    session = session,
                )

            if (catalogEventSubscriptionsMetrics == null) {
                return@callPrimary JobRun.skip("Product option ${job.productOptionToken} not in inventory")
            }

            catalogEventSubscriptionsMetricsService.saveEventSubscriptionsMetrics(
                catalogEventSubscriptionsMetrics = catalogEventSubscriptionsMetrics,
                session = session,
            )
            JobRun.done()
        }
    }
}
