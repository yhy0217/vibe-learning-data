// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.wire.response_filters

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.session.SessionDataProvider
import com.faire.core.wire.WireMessageFilter
import com.faire.product.AutoCapitalization
import com.faire.product.AutoCapitalization.DescriptionCapitalizationState.ALL_UPPER_OR_LOWER_CASE_ONLY
import com.faire.product.AutoCapitalizationFactory
import com.faire.product.ProductDescriptionSettings.PRODUCT_TEXT_CAPITALIZATION_ENABLED_FOR_RETAILER_220613
import com.faire.proto.bia.client.BuyItAgainListProduct
import com.faire.proto.bia.client.ClientBuyItAgainProductTile
import com.faire.proto.data.EnhancedOrderItem
import com.faire.proto.data.FlashSaleItem
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.OrderDetailsResponse
import com.faire.proto.data.PreviouslyOrderedProductsResponse.PreviouslyOrderedProductTile
import com.faire.proto.data.Product
import com.faire.proto.data.ProductTile
import com.faire.proto.data.ProductsResponse
import com.faire.proto.data.SuggestedProduct
import com.faire.proto.tiles.presentation.RenderableProductTile
import com.faire.settings.Settings
import com.squareup.wire.Message
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.jvm.java

@Singleton
internal class ProductTextCapitalizationFilter @Inject constructor(
    private val settings: Settings,
    private val sessionDataProvider: SessionDataProvider,
    private val autoCapitalizationFactory: AutoCapitalizationFactory<
        Token<PRODUCT>,
        BackendAutoCapitalizationFactoryDataLoader,
        >,
) : WireMessageFilter<Message<*, *>, ProductTextCapitalizationFilter.WarmupData> {
    internal data class WarmupData(
        val isEnabled: Boolean,
        val autoCapitalization: AutoCapitalization?,
    ) {
        companion object {
            val DISABLED = WarmupData(isEnabled = false, autoCapitalization = null)
        }
    }

    override fun messageTypes(): Set<Class<out Message<*, *>>> = setOf(
        Product::class.java,
        SuggestedProduct::class.java,
        FlashSaleItem::class.java,
        LeanProductTile.LeanProduct::class.java,
        ProductTile::class.java,
        ProductsResponse::class.java,
        PreviouslyOrderedProductTile::class.java,
        EnhancedOrderItem::class.java,
        ClientBuyItAgainProductTile.BuyItAgainProduct::class.java,
        OrderDetailsResponse.BrandOrderData.ItemData::class.java,
        BuyItAgainListProduct::class.java,
        RenderableProductTile::class.java,
    )

    override fun batchWarmup(values: List<Message<*, *>>): WarmupData {
        val retailerToken = sessionDataProvider.getOrThrow().retailerToken
        if (retailerToken == null ||
            !settings.get(retailerToken, PRODUCT_TEXT_CAPITALIZATION_ENABLED_FOR_RETAILER_220613)
        ) {
            return WarmupData.DISABLED
        }

        val productTokens = values.mapNotNullToSet { getProductToken(it)?.toToken<PRODUCT>() }
        val autoCapitalization = autoCapitalizationFactory.computeCapitalization(
            products = productTokens,
            retailerToken = retailerToken,
            shouldLoadDescription = false,
        )
        return WarmupData(isEnabled = true, autoCapitalization = autoCapitalization)
    }

    private fun getProductToken(value: Message<*, *>): String? {
        return when (value) {
            is LeanProductTile.LeanProduct -> value.token!!
            is ProductTile -> value.productToken!!
            is Product -> value.token!!
            is SuggestedProduct -> value.token!!
            is FlashSaleItem -> value.productToken!!
            is PreviouslyOrderedProductTile -> value.productToken!!
            is ProductsResponse -> null // this type contains Map<Token, Product>, which will recursively get called
            is EnhancedOrderItem -> value.productToken
            is ClientBuyItAgainProductTile.BuyItAgainProduct -> value.token
            is BuyItAgainListProduct -> value.productToken
            is OrderDetailsResponse.BrandOrderData.ItemData -> value.productToken
            is RenderableProductTile -> value.metadata?.productToken
            else -> error("Unexpected type ${value.javaClass}")
        }
    }

    override fun filter(value: Message<*, *>, warmupResults: WarmupData): Message<*, *> {
        if (!warmupResults.isEnabled) return value

        val descriptionCapitalizationState = ALL_UPPER_OR_LOWER_CASE_ONLY
        val autoCapitalization = warmupResults.autoCapitalization ?: return value

        return when (value) {
            is Product -> filterValue(value, autoCapitalization, descriptionCapitalizationState)
            is SuggestedProduct -> filterValue(value, autoCapitalization)
            is FlashSaleItem -> filterValue(value, autoCapitalization, descriptionCapitalizationState)
            is LeanProductTile.LeanProduct -> filterValue(value, autoCapitalization)
            is ProductTile -> filterValue(value, autoCapitalization)
            is PreviouslyOrderedProductTile -> filterValue(value, autoCapitalization)
            is ProductsResponse -> filterValue(value, autoCapitalization, descriptionCapitalizationState)
            is EnhancedOrderItem -> filterValue(value, autoCapitalization)
            is ClientBuyItAgainProductTile.BuyItAgainProduct -> filterValue(value, autoCapitalization)
            is BuyItAgainListProduct -> filterValue(value, autoCapitalization)
            is OrderDetailsResponse.BrandOrderData.ItemData -> filterValue(value, autoCapitalization)
            is RenderableProductTile -> filterValue(value, autoCapitalization)
            else -> error("Unexpected type ${value.javaClass}")
        }
    }

    private fun filterValue(
        product: Product,
        autoCapitalization: AutoCapitalization,
        descriptionCapitalizationState: AutoCapitalization.DescriptionCapitalizationState,
    ): Product {
        val context by lazy(LazyThreadSafetyMode.NONE) {
            autoCapitalization.capitalize(
                productToken = product.token!!.toToken(),
                capitalizeDescription = descriptionCapitalizationState,
            )
        }
        return product.copy(
            name = product.name?.let { context.name },
            description = context.description,
        )
    }

    private fun filterValue(
        orderItem: EnhancedOrderItem,
        autoCapitalization: AutoCapitalization,
    ): EnhancedOrderItem {
        if (orderItem.productToken == null) {
            return orderItem
        }

        val context by lazy(LazyThreadSafetyMode.NONE) {
            autoCapitalization.capitalize(
                productToken = orderItem.productToken!!.toToken(),
            )
        }

        return orderItem.copy(
            productName = orderItem.productName?.let { context.name },
        )
    }

    private fun filterValue(
        itemData: OrderDetailsResponse.BrandOrderData.ItemData,
        autoCapitalization: AutoCapitalization,
    ): OrderDetailsResponse.BrandOrderData.ItemData {
        if (itemData.productToken == null) {
            return itemData
        }

        val context by lazy(LazyThreadSafetyMode.NONE) {
            autoCapitalization.capitalize(
                productToken = itemData.productToken!!.toToken(),
            )
        }

        return itemData.copy(
            productName = itemData.productName?.let { context.name },
        )
    }

    private fun filterValue(
        productsResponse: ProductsResponse,
        autoCapitalization: AutoCapitalization,
        descriptionCapitalizationState: AutoCapitalization.DescriptionCapitalizationState,
    ): ProductsResponse {
        val context by lazy(LazyThreadSafetyMode.NONE) {
            autoCapitalization.capitalize(
                productToken = productsResponse.products.keys.first().toToken(),
                capitalizeDescription = descriptionCapitalizationState,
            )
        }

        val updatedProductName = productsResponse.productName?.copy(translated = context.name)
        val updatedProductDescription = productsResponse.productDescription?.copy(
            translated = context.description,
        )

        return productsResponse.copy(
            productName = updatedProductName,
            productDescription = updatedProductDescription,
        )
    }

    private fun filterValue(
        suggestedProduct: SuggestedProduct,
        autoCapitalization: AutoCapitalization,
    ): SuggestedProduct {
        return suggestedProduct.copy(
            name = suggestedProduct.name?.let {
                val context = autoCapitalization.capitalize(
                    productToken = suggestedProduct.token!!.toToken(),
                )
                context.name
            },
        )
    }

    private fun filterValue(
        flashSaleItem: FlashSaleItem,
        autoCapitalization: AutoCapitalization,
        descriptionCapitalizationState: AutoCapitalization.DescriptionCapitalizationState,
    ): FlashSaleItem {
        val context = autoCapitalization.capitalize(
            productToken = flashSaleItem.productToken!!.toToken(),
            capitalizeDescription = descriptionCapitalizationState,
        )
        return flashSaleItem.copy(
            productName = flashSaleItem.productName?.let { context.name },
            productDescription = context.description,
        )
    }

    private fun filterValue(
        product: LeanProductTile.LeanProduct,
        autoCapitalization: AutoCapitalization,
    ): LeanProductTile.LeanProduct {
        return product.copy(
            name = product.name?.let {
                val context = autoCapitalization.capitalize(
                    productToken = product.token!!.toToken(),
                )
                context.name
            },
        )
    }

    private fun filterValue(
        product: PreviouslyOrderedProductTile,
        autoCapitalization: AutoCapitalization,
    ): PreviouslyOrderedProductTile {
        return product.copy(
            productName = product.productName?.let {
                val context = autoCapitalization.capitalize(
                    productToken = product.productToken!!.toToken(),
                )
                context.name
            },
        )
    }

    private fun filterValue(
        productTile: ProductTile,
        autoCapitalization: AutoCapitalization,
    ): ProductTile {
        return productTile.copy(
            productName = productTile.productName?.let {
                val context = autoCapitalization.capitalize(
                    productToken = productTile.productToken!!.toToken(),
                )
                context.name
            },
        )
    }

    private fun filterValue(
        buyItAgainProduct: ClientBuyItAgainProductTile.BuyItAgainProduct,
        autoCapitalization: AutoCapitalization,
    ): ClientBuyItAgainProductTile.BuyItAgainProduct {
        val context = autoCapitalization.capitalize(
            productToken = buyItAgainProduct.token!!.toToken(),
        )

        return buyItAgainProduct.copy(
            name = buyItAgainProduct.name?.let { context.name },
        )
    }

    private fun filterValue(
        buyItAgainListProduct: BuyItAgainListProduct,
        autoCapitalization: AutoCapitalization,
    ): BuyItAgainListProduct {
        val context = autoCapitalization.capitalize(
            productToken = buyItAgainListProduct.productToken!!.toToken(),
        )

        return buyItAgainListProduct.copy(
            name = buyItAgainListProduct.name?.let { context.name },
        )
    }

    private fun filterValue(
        tile: RenderableProductTile,
        autoCapitalization: AutoCapitalization,
    ): RenderableProductTile {
        val productToken = tile.metadata?.productToken?.toToken<PRODUCT>() ?: return tile
        val productInfo = tile.productInfo ?: return tile
        val name = productInfo.name ?: return tile
        if (name.value_ == null || !autoCapitalization.canCapitalizeProduct(productToken)) {
            return tile
        }

        return tile.copy(
            productInfo = productInfo.copy(
                name = name.copy(value_ = autoCapitalization.capitalize(productToken = productToken).name),
            ),
        )
    }
}
