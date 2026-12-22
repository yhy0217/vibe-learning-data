// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.wire.response_filters

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.cache.getProductsByTokens
import com.faire.core.wire.WireMessageFilter
import com.faire.product.wire.response_filters.ProductOptionProductDataFilter.ProductData
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * This WireFilter aims to fix outdated fields in ProductOption that are caused by FD-274609.
 * The ProductOption proto has some fields that are populated with data from the DbBackendProduct (and not DbBackendProductOption),
 * which breaks caching as we don't invalidate the cached ProductOption when the DbBackendProduct changes.
 *
 * This is a band-aid until we can fix that underlying issue.
 */
@Singleton
internal class ProductOptionProductDataFilter @Inject constructor(
    private val wireCache: WireCache,
) : WireMessageFilter<ProductOption, Map<Token<PRODUCT>, ProductData>> {

    override fun messageTypes(): Set<Class<out ProductOption>> = setOf(ProductOption::class.java)

    override fun batchWarmup(values: List<ProductOption>): Map<Token<PRODUCT>, ProductData> {
        val productTokens = values.mapNotNull { it.productToken?.toToken<PRODUCT>() }.distinct()
        val products = wireCache.getProductsByTokens(productTokens)
        return products.mapValues { (_, product) ->
            ProductData(
                unitMultiplier = product.unitMultiplier,
                minOrderQuantity = product.minOrderQuantity,
                testerPriceCents = product.testerPriceCents,
                testerPrice = product.testerPrice,
            )
        }
    }

    override fun filter(value: ProductOption, warmupResults: Map<Token<PRODUCT>, ProductData>): ProductOption {
        val productToken = value.productToken?.toToken<PRODUCT>() ?: return value
        val productData = warmupResults[productToken] ?: return value
        val hasTesters = value.hasTesters ?: false

        // Pre-pack options override the product's order sizes, so we should not change them here.
        return if (value.type == ProductOption.Type.PRE_PACK) {
            value.copy(
                testerPriceCents = if (hasTesters) productData.testerPriceCents else null,
                testerPrice = if (hasTesters) productData.testerPrice else null,
            )
        } else {
            value.copy(
                unitMultiplier = productData.unitMultiplier,
                minOrderQuantity = productData.minOrderQuantity,
                testerPriceCents = if (hasTesters) productData.testerPriceCents else null,
                testerPrice = if (hasTesters) productData.testerPrice else null,
            )
        }
    }

    data class ProductData(
        val unitMultiplier: Long?,
        val minOrderQuantity: Long?,
        val testerPriceCents: Long?,
        val testerPrice: FaireMoney?,
    )
}
