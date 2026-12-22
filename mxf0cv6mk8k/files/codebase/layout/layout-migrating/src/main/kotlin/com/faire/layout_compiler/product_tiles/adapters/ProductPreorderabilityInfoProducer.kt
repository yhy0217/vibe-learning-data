package com.faire.layout_compiler.product_tiles.adapters

import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.protos.ShippingWindow
import com.faire.enrichment.products.ProductPreorderabilityInfo
import com.faire.layout.purchasableOptions
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.State.SALES_PAUSED
import com.faire.proto.data.ProductOption.OrderabilityType.IMMEDIATE
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Fetch ProductPreorderabilityInfo for product list.
 */
@Singleton
@RunOnRequestThread
class ProductPreorderabilityInfoProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(layoutProducts: List<LayoutProduct>): List<ProductPreorderabilityInfo> {
        return layoutProducts.map { product ->
            // LayoutProduct.options includes non-purchasable options by design; filter for ship-date logic.
            val options = product.purchasableOptions()
            val isPreorderable = if (options.size <= 1) {
                product.preorderable
            } else {
                options.any { it.isForSale() && it.isPreorder() }
            }
            val hasAts = if (options.size <= 1) {
                product.preorderable != true
            } else {
                options.any { it.isForSale() && it.orderabilityType == IMMEDIATE }
            }
            val hasMixedShipDates = when {
                isPreorderable != true -> false
                hasAts -> true
                else -> {
                    options
                        .mapNotNullToSet { ShippingWindow.from(it.expectedShipDate, it.expectedShipWindowDays) }
                        .size > 1
                }
            }
            ProductPreorderabilityInfo(
                token = product.token!!.toToken(),
                brandToken = product.brandToken!!.toToken(),
                preorderable = isPreorderable == true,
                isOnlyPreorderable = (isPreorderable == true) && !hasAts,
                hasAts = hasAts,
                hasMixedShipDates = hasMixedShipDates,
            )
        }
    }
}

private fun LayoutProductOption.isForSale(): Boolean = lifecycleState == PUBLISHED && state != SALES_PAUSED

private fun LayoutProductOption.isPreorder(): Boolean = orderabilityType == PREORDER
