package com.faire.pdp.producers.suggested_orders

import com.faire.common.Token
import com.faire.common.TokenType.PREPACK
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.protos.getActivePreorderShippingWindow
import com.faire.core.protos.getStyleName
import com.faire.core.protos.isOptionNotForIndividualSale
import com.faire.core.protos.isPurchasable
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.Clock
import com.faire.pdp.PdpSetting.QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersProductView.Listing
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product.ProductOptionPriceProvider
import com.faire.proto.data.Product
import com.faire.proto.data.Product.SellingMethod
import com.faire.proto.data.ProductCollection
import com.faire.proto.data.ProductOption
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Maps the PDP [Product] graph inputs into the [SuggestedOrdersProductView] contract, shared by the
 * monolith and Layout graphs. Loading those inputs is what differs between the two runtimes; once
 * they are protos there is nothing runtime-specific left to map, so both graphs register this.
 *
 * Option prices come from [ProductOptionPriceProvider] rather than the single price fields, which
 * `CountrySpecificPricingFilter` only fills in on the way out of the response — so the contract
 * carries the same region price the client sees on `PdpProduct.options`. Resolving them costs a
 * brand catalog currency lookup and the session's location, so this emits null rather than doing
 * that work when there is no retailer session or the data-loading toggle is off.
 *
 * The options input is expected to carry `availableUnits` already resolved from inventory, so the
 * contract reports the stock the client sees on `PdpProduct.options` rather than whatever
 * [Product.options] happens to hold, and to include the fake `pc_…` prepack options whose price,
 * stock and sale state the catalog has aggregated over each pack's members.
 *
 * Only published packs are mapped, so a pack the brand retired resolves to nothing rather than to
 * a row that cannot be added.
 */
@Singleton
class SuggestedOrdersProductViewProducer @Inject internal constructor(
    private val clock: Clock,
    private val productOptionPriceProvider: ProductOptionPriceProvider,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        productPrepacks: ProductPrepacks,
        product: Product,
        productOptions: Map<Token<PRODUCT_OPTION>, ProductOption>,
        sessionData: SessionData,
    ): SuggestedOrdersProductView? {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return null
        if (!settings.get(retailerSessionData, QUICK_ADD_PREVIOUS_QUANTITIES_DATA_LOADING_260727)) return null

        val pricesByOptionTokenId = productOptionPriceProvider.get(productOptions.values.toList())
            .mapKeys { (token, _) -> token.id }
        val allowSalesWhenOutOfStock = product.allowSalesWhenOutOfStock == true
        val caseSize = product.unitMultiplier?.takeIf { it > 0L }
        val sizeSortIndexByOptionTokenId = sizeSortIndexByOptionTokenId(product)
        val sellingMethodByOptionTokenId = sellingMethodByOptionTokenId(product)
        val (prepackOptions, options) = productOptions.entries
            .partition { it.value.type == ProductOption.Type.PRE_PACK }

        return SuggestedOrdersProductView(
            optionsByToken = options.associate { (token, option) ->
                val price = pricesByOptionTokenId[token.id]
                token to Listing.Option(
                    token = token,
                    displayName = SuggestedOrderOptionTitleResolver.resolve(option),
                    variationsLabel = VariationsLabelResolver.resolve(option),
                    styleName = option.getStyleName(),
                    sizeSortIndex = sizeSortIndexByOptionTokenId[token.id] ?: Int.MAX_VALUE,
                    sellingMethod = sellingMethodByOptionTokenId[token.id],
                    wholesalePrice = price?.wholesalePrice,
                    retailPrice = price?.retailPrice,
                    images = option.images,
                    availableUnits = option.availableUnits,
                    minimumOrderQuantity = option.minOrderQuantity?.takeIf { it > 0L },
                    caseSize = caseSize,
                    isPurchasable = option.isPurchasable(allowSalesWhenOutOfStock),
                    isNotForIndividualSale = product.isOptionNotForIndividualSale(option),
                    preorderShippingWindow = option.getActivePreorderShippingWindow(product, clock.currentDateTime()),
                )
            },
            prepacksByToken = prepacksByToken(
                publishedPrepacks = productPrepacks.publishedPrepacks,
                product = product,
                allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
                prepackOptionsByTokenId = prepackOptions.associate { it.key.id to it.value },
                pricesByOptionTokenId = pricesByOptionTokenId,
            ),
            productName = product.name.orEmpty(),
            productImages = product.images,
            openSizingMinimumOrderQuantity = product.perStyleMinOrderQuantity?.takeIf { it > 0L },
            productMinimumOrderQuantity = product.minOrderQuantity?.takeIf { it > 0L },
            allowsSalesWhenOutOfStock = allowSalesWhenOutOfStock,
            hasCustomizations = product.customizations.isNotEmpty(),
        )
    }

    /**
     * A size's position in its style group's token list, which [Product.styleGroups] already orders
     * by the size value's index in the variation map.
     */
    private fun sizeSortIndexByOptionTokenId(product: Product): Map<String, Int> =
        product.styleGroups.values.asSequence()
            .flatMap { it.optionTokens.asSequence().withIndex() }
            .associate { it.value to it.index }

    /** How a style is sold, which a style group leaves unset when it sells by the item. */
    private fun sellingMethodByOptionTokenId(product: Product): Map<String, SellingMethod> =
        product.styleGroups.values.asSequence()
            .flatMap { styleGroup ->
                styleGroup.optionTokens.asSequence().mapNotNull { optionTokenId ->
                    styleGroup.sellingMethod?.let { optionTokenId to it }
                }
            }
            .toMap()

    /**
     * A published pack reaches the view only when the catalog also generated its synthetic option,
     * since that is where the pack's aggregated price, stock and sale state live. The two are
     * matched on the raw token string, because the synthetic option's token *is* the pack's.
     *
     * The pack's price needs no special handling: the catalog fills the synthetic option's price
     * list with each geo's member prices already summed at the pack's ratio, and the price provider
     * only picks the geo, so the pack is priced by exactly the path an option is.
     *
     * Composition is taken from the collection rather than from the synthetic option because only
     * the collection knows what the pack holds, which is what tells a previously ordered pack apart
     * from one the brand has since rebuilt.
     */
    private fun prepacksByToken(
        publishedPrepacks: List<ProductCollection>,
        product: Product,
        allowSalesWhenOutOfStock: Boolean,
        prepackOptionsByTokenId: Map<String, ProductOption>,
        pricesByOptionTokenId: Map<String, ProductOption.Price?>,
    ): Map<Token<PREPACK>, Listing.Prepack> = publishedPrepacks
        .mapNotNull { prepack ->
            val tokenId = prepack.token ?: return@mapNotNull null
            val option = prepackOptionsByTokenId[tokenId] ?: return@mapNotNull null
            val memberQuantities = memberQuantities(prepack)
            if (memberQuantities.isEmpty()) return@mapNotNull null

            val token = tokenId.toToken<PREPACK>()
            val price = pricesByOptionTokenId[tokenId]
            token to Listing.Prepack(
                token = token,
                memberQuantities = memberQuantities,
                displayName = SuggestedOrderOptionTitleResolver.resolve(option),
                variationsLabel = VariationsLabelResolver.resolve(option),
                styleName = option.getStyleName(),
                wholesalePrice = price?.wholesalePrice,
                retailPrice = price?.retailPrice,
                images = option.images,
                availableUnits = option.availableUnits,
                minimumOrderQuantity = option.minOrderQuantity?.takeIf { it > 0L },
                isPurchasable = option.isPurchasable(allowSalesWhenOutOfStock),
                preorderShippingWindow = option.getActivePreorderShippingWindow(product, clock.currentDateTime()),
            )
        }
        .toMap()

    private fun memberQuantities(prepack: ProductCollection): Map<Token<PRODUCT_OPTION>, Long> = prepack.items
        .mapNotNull { item ->
            val optionTokenId = item.productOptionToken ?: return@mapNotNull null
            val quantity = item.quantity?.takeIf { it > 0L } ?: return@mapNotNull null
            optionTokenId.toToken<PRODUCT_OPTION>() to quantity
        }
        .toMap()
}
