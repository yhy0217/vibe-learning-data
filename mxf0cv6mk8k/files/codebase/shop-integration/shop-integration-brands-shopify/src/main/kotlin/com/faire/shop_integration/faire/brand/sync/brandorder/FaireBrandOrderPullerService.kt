package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.retailers.internal_service.InternalBrandOrder
import com.faire.shop_integration.faire.brand.FaireBrandProductOptionQueries
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.replication.EnsureProductReplicationToShopIntegrationService
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Singleton
internal class FaireBrandOrderPullerService @Inject internal constructor(
    private val transactor: Transactor,
    private val ensureProductReplicationToShopIntegrationService: EnsureProductReplicationToShopIntegrationService,
) {
    fun pullMissingProductsInOrders(orders: List<InternalBrandOrder>) {
        val missingProductOptionTokens = getUnpersistedProductOptionTokensFromOrders(orders)
        if (missingProductOptionTokens.isEmpty()) return

        ensureProductReplicationToShopIntegrationService.checkAndForceProductOptionReplication(missingProductOptionTokens)
    }

    /**
     * Given a list of orders, return the product option tokens from those orders that are not yet persisted —
     * either because their parent product is missing or the option itself is missing.
     */
    private fun getUnpersistedProductOptionTokensFromOrders(orders: List<InternalBrandOrder>): Set<Token<PRODUCT_OPTION>> {
        val productOptionTokenPairs = orders.flatMap { it.items }.map {
            it.productToken!!.toToken<PRODUCT>() to it.productOptionToken!!.toToken<PRODUCT_OPTION>()
        }
        if (productOptionTokenPairs.isEmpty()) return setOf()
        val productTokens = productOptionTokenPairs.mapToSet { it.first }

        return transactor.callPrimaryReadOnly { session ->
            val persistedProductTokens = FaireBrandProductQueries.findPersistedTokens(
                session = session,
                tokens = productTokens,
            )
            val persistedProductOptionTokens = FaireBrandProductOptionQueries.findPersistedTokens(
                session = session,
                tokens = productOptionTokenPairs.mapToSet { it.second },
            )
            val missingProductTokens = productTokens - persistedProductTokens
            productOptionTokenPairs
                .filter { (productToken, productOptionToken) ->
                    productToken in missingProductTokens || productOptionToken !in persistedProductOptionTokens
                }
                .mapToSet { (_, productOptionToken) -> productOptionToken }
        }
    }
}
