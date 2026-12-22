package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.session.SessionData
import com.faire.enrichment.products.QuickAddProduct
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus
import com.faire.enrichment.products.producers.BackInStockUserSubscriptionTileStatus.INELIGIBLE
import com.faire.layout.persistence.BackInStockSubscriptionQueries
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Product.State.SALES_PAUSED
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBackInStockNotificationProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produce(
        sessionData: SessionData,
        quickAddProducts: List<QuickAddProduct>,
    ): Map<Token<PRODUCT>, BackInStockUserSubscriptionTileStatus> {
        val userToken = sessionData.userToken ?: return mapOf()

        val subscribableOptionByProduct = quickAddProducts
            .filter { it.state == SALES_PAUSED }
            .mapNotNull { product ->
                product.onlyProductOptionToken?.let { product.productToken to it.toToken<PRODUCT_OPTION>() }
            }
            .toMap()
        val subscribedOptions = if (subscribableOptionByProduct.isEmpty()) {
            setOf()
        } else {
            transactor.callReplicaReadOnly { session ->
                BackInStockSubscriptionQueries.getActivelySubscribedProductOptions(session, userToken, subscribableOptionByProduct.values)
            }
        }

        return quickAddProducts.associate { product ->
            val status = subscribableOptionByProduct[product.productToken]
                ?.let { BackInStockUserSubscriptionTileStatus.fromBoolean(it in subscribedOptions) }
                ?: INELIGIBLE
            product.productToken to status
        }
    }
}
