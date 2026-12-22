package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.TokenType
import com.faire.common.toToken
import com.faire.enrichment.products.ProductEnrichmentBatchSizes.ENHANCED_PRODUCTS_PRODUCER_BATCH_SIZE
import com.faire.persistence.Transactor
import com.faire.persistence.toId
import com.faire.prepack.PrePackUtils
import com.faire.prepack.PrePackUtils.DataLoader.PrePackUtilsProduct
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product.State
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

@Singleton
class EnhancedProductsProducer @Inject internal constructor(
    private val transactor: Transactor,
    private val prePackUtils: PrePackUtils,
) : Producer {
    @Produces
    fun produce(
        @Batched(ENHANCED_PRODUCTS_PRODUCER_BATCH_SIZE) @InitialProducts initialProducts: List<LayoutProduct>,
        @ProductsAlreadyEnhanced productsAlreadyEnhanced: Boolean,
    ): List<LayoutProduct> {
        if (initialProducts.isEmpty()) return listOf()
        if (productsAlreadyEnhanced) return initialProducts

        return enhanceProducts(initialProducts)
    }

    private fun enhanceProducts(unenhancedProducts: List<LayoutProduct>): List<LayoutProduct> {
        val prePackUtilProducts = unenhancedProducts.map { it.toPrePackUtilsProduct() }
        val enhancedPrePackUtilsProductsByProductToken = transactor.callReplicaReadOnly { session ->
            prePackUtils.getPrePackEnhancementsByProduct(
                session = session,
                products = prePackUtilProducts,
            ).associateBy { it.productToken }
        }
        return unenhancedProducts.mapNotNull { product ->
            val productToken = product.token!!.toToken<TokenType.PRODUCT>()
            val enhancedProduct = enhancedPrePackUtilsProductsByProductToken[productToken] ?: return@mapNotNull null
            product.copy(
                hasPrePacksAvailable = enhancedProduct.hasPrePacksAvailable == true,
                options = enhancedProduct.options.map { it.toLayoutProductOption() },
            )
        }
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class InitialProducts

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class ProductsAlreadyEnhanced
}

// TODO(agith.y) Update this when we create LayoutProductOption
fun LayoutProduct.toPrePackUtilsProduct(): PrePackUtilsProduct {
    val options = this.options.map { option ->
        PrePackUtilsProduct.PrePackUtilsProductOption(
            id = option.id?.toId(),
            token = option.token!!,
            state = option.state,
            lifecycleState = option.lifecycleState,
            orderabilityType = option.orderabilityType,
            brandCode = option.brandCode,
            measurements = null,
            caseMeasurements = null,
            brandAvailability = null,
            soldInPrePacks = option.soldInPrePacks,
            variations = option.variations,
            productToken = this.token!!.toToken(),
            images = option.images,
            sizingQuantity = listOf(),
            type = option.type,
            minOrderQuantity = null,
            unitCountPerCartItem = option.unitCountPerCartItem,
            active = option.state == State.FOR_SALE,
            deleted = null,
            name = null,
            description = null,
            wholesalePriceCents = null,
            retailPriceCents = null,
            retailPrice = null,
            wholesalePrice = null,
            testerPrice = null,
            prices = option.prices,
            unitMultiplier = null,
            availableUnits = option.availableUnits,
            displayName = null,
            createdAt = null,
            updatedAt = null,
            gtin = null,
            backorderedUntilDate = null,
            brandToken = this.brandToken!!.toToken(),
            expectedShipDate = option.expectedShipDate,
            expectedShipWindowDays = option.expectedShipWindowDays,
            stopSellingAt = null,
            hasTesters = null,
            idempotenceToken = null,
            tariffCode = null,
        )
    }

    return PrePackUtilsProduct(
        productToken = this.token!!.toToken(),
        options = options,
        variationMap = this.variationMap,
        images = this.images,
        allowSalesWhenOutOfStock = this.allowSalesWhenOutOfStock,
        hasPrePacksAvailable = this.hasPrePacksAvailable,
    )
}

fun PrePackUtilsProduct.PrePackUtilsProductOption.toLayoutProductOption(): LayoutProductOption {
    return LayoutProductOption(
        token = this.token,
        state = this.state,
        lifecycleState = this.lifecycleState,
        orderabilityType = this.orderabilityType,
        brandCode = this.brandCode,
        soldInPrePacks = this.soldInPrePacks,
        productToken = this.productToken.id,
        images = this.images,
        type = this.type,
        prices = this.prices,
        variations = this.variations,
        brandToken = this.brandToken.id,
        expectedShipDate = this.expectedShipDate,
        expectedShipWindowDays = this.expectedShipWindowDays,
        availableUnits = this.availableUnits,
        unitCountPerCartItem = this.unitCountPerCartItem,
    )
}
