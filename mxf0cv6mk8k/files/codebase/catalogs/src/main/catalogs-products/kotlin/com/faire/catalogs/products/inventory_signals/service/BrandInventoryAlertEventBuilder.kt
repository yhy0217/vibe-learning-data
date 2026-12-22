package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.client.events.BrandInventoryAlertEvent
import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransition
import com.faire.catalogs.persistence.queries.CatalogProductOptionGmvQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.persistence.WriteSession

internal object BrandInventoryAlertEventBuilder {

    fun buildEvent(
        session: WriteSession,
        brandToken: Token<BRAND>,
        digestToken: String,
        alertable: List<DbProductInventoryStatusTransition>,
    ): BrandInventoryAlertEvent? {
        if (alertable.isEmpty()) {
            return null
        }
        val productsByToken = ProductQueries.findByTokens(session, alertable.mapToSet { it.productToken })
            .associateBy { it.token }
        val publishedProductTokens = productsByToken.values
            .filter { it.isPublishedAndNotDeleted() }
            .mapToSet { it.token }
        val alertableForPublished = alertable.filter { it.productToken in publishedProductTokens }
        if (alertableForPublished.isEmpty()) {
            return null
        }
        val oldestStatusChangedAt = alertableForPublished.minOf { it.createdAt }
        val latestPerProduct = alertableForPublished
            .groupBy { it.productToken }
            .map { (_, transitions) ->
                transitions.maxWith(
                    compareBy<DbProductInventoryStatusTransition> { it.createdAt }
                        .thenBy { it.token.id },
                )
            }
        val namesByProduct = productsByToken.filterKeys { it in publishedProductTokens }
            .mapValues { it.value.name }
        val gmvByProduct = CatalogProductOptionGmvQueries.sumGmv30dByProductTokens(session, publishedProductTokens)
        val ranked = latestPerProduct.sortedWith(
            compareByDescending<DbProductInventoryStatusTransition> { gmvByProduct[it.productToken] ?: 0.0 }
                .thenBy { it.createdAt }
                .thenBy { it.productToken.id },
        )
        return BrandInventoryAlertEvent(
            brandToken = brandToken,
            digestToken = digestToken,
            products = ranked.map { transition ->
                BrandInventoryAlertEvent.Product(
                    productToken = transition.productToken,
                    productName = namesByProduct.getValue(transition.productToken),
                    status = transition.toStatus.toAlertStatus(),
                )
            },
            oldestStatusChangedAt = oldestStatusChangedAt,
        )
    }

    private fun ProductInventoryStatus.toAlertStatus(): BrandInventoryAlertEvent.Status = when (this) {
        ProductInventoryStatus.LOW_STOCK -> BrandInventoryAlertEvent.Status.LOW_STOCK
        ProductInventoryStatus.OUT_OF_STOCK,
        ProductInventoryStatus.IN_STOCK,
        ProductInventoryStatus.UNKNOWN,
        -> BrandInventoryAlertEvent.Status.OUT_OF_STOCK
    }
}
