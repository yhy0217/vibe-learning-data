package com.faire.catalogs.inventory.service

import com.faire.catalogs.persistence.entities.DbCatalogEventSubscriptionsMetrics
import com.faire.catalogs.persistence.queries.CatalogEventSubscriptionsMetricsQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.BRAND_INVENTORY_LIFECYCLE_STATES
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
internal class CatalogEventSubscriptionsMetricsService @Inject constructor(
    private val eventSubscriptionCounter: EventSubscriptionCounter,
) {
    fun calculateMetricsForProductOption(
        productOptionToken: Token<PRODUCT_OPTION>,
        session: ReadSession,
    ): CatalogEventSubscriptionsMetrics? {
        val dbProductOption = ProductOptionQueries.getProductOptionByTokenAndLifecycleStates(
            session = session,
            productOptionToken = productOptionToken,
            lifecycleStates = Product.LifecycleState.BRAND_INVENTORY_LIFECYCLE_STATES,
        ) ?: return null

        return CatalogEventSubscriptionsMetrics(
            productOptionToken = dbProductOption.token,
            brandToken = dbProductOption.brandToken,
            backInStockSubscriptionsCount = getOosRequestCountByProductOption(dbProductOption.token),
        )
    }

    fun saveEventSubscriptionsMetrics(
        catalogEventSubscriptionsMetrics: CatalogEventSubscriptionsMetrics,
        session: WriteSession,
    ) {
        val dbCatalogEventSubscriptionsMetrics = CatalogEventSubscriptionsMetricsQueries.getMetricsByProductOptionToken(
            session = session,
            productOptionToken = catalogEventSubscriptionsMetrics.productOptionToken,
        )
        if (dbCatalogEventSubscriptionsMetrics == null) {
            val newMetrics = DbCatalogEventSubscriptionsMetrics(
                productOptionToken = catalogEventSubscriptionsMetrics.productOptionToken,
                brandToken = catalogEventSubscriptionsMetrics.brandToken,
                backInStockSubscriptionsCount = catalogEventSubscriptionsMetrics.backInStockSubscriptionsCount,
            )
            session.save(newMetrics)
        } else {
            dbCatalogEventSubscriptionsMetrics.backInStockSubscriptionsCount =
                catalogEventSubscriptionsMetrics.backInStockSubscriptionsCount
            session.update(dbCatalogEventSubscriptionsMetrics)
        }
    }

    private fun getOosRequestCountByProductOption(
        poToken: Token<PRODUCT_OPTION>,
    ): Long {
        return eventSubscriptionCounter
            .getBackInStockCounts(listOf(poToken))
            .getOrDefault(poToken, 0L)
    }

    data class CatalogEventSubscriptionsMetrics(
        val productOptionToken: Token<PRODUCT_OPTION>,
        val brandToken: Token<BRAND>,
        val backInStockSubscriptionsCount: Long,
    )
}
