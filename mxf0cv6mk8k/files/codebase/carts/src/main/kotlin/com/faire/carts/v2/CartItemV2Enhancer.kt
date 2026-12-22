package com.faire.carts.v2

import com.faire.brand.promos.BrandProductPromoPriceCalculator
import com.faire.brand.promos.CartItemData
import com.faire.brand.promos.CoreBrandPromoSetting.PRODUCT_PROMO_FETCHING_ENABLED
import com.faire.brand.promos.singleItemPromoPrice
import com.faire.brand.promos.testerPromoPrice
import com.faire.brand.promos.totalPromoPrice
import com.faire.carts.CartSetting
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.getAllIfPresent
import com.faire.common.mapNotNullToSet
import com.faire.common.toToken
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionDataProvider
import com.faire.enrichment.products.ProductAvailabilityInfoProvider
import com.faire.product.AutoCapitalization
import com.faire.product.ProductDescriptionSettings.PRODUCT_TEXT_CAPITALIZATION_ENABLED_FOR_RETAILER_220613
import com.faire.proto.badges.BadgeList
import com.faire.proto.carts.CartItemV2
import com.faire.settings.Settings
import com.faire.wire.response_filters.ProductBadgeContainerXPComputer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@Singleton
internal class CartItemV2Enhancer @Inject internal constructor(
    private val settings: Settings,
    private val productAvailabilityInfoProvider: ProductAvailabilityInfoProvider,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun enhance(
        cartItemsV2: List<CartItemV2>,
        badgesByProduct: Map<Token<PRODUCT>, BadgeList>,
        currency: CurrencyUnit,
        retailerToken: Token<RETAILER>,
        autoCapitalization: AutoCapitalization,
        brandProductPromoPriceCalculator: BrandProductPromoPriceCalculator?,
    ): List<CartItemV2> {
        val cartItemsByBrandToken = cartItemsV2.groupBy { it.brandToken!!.toToken<BRAND>() }
        val isPromoFetchingEnabled = settings.get(PRODUCT_PROMO_FETCHING_ENABLED)
        val capitalizeProductNames = settings.get(
            retailerToken,
            PRODUCT_TEXT_CAPITALIZATION_ENABLED_FOR_RETAILER_220613,
        )
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionDataProvider.get())
        val isLowStockLabelEnabled = retailerSessionData?.let {
            settings.get(it, CartSetting.STOCK_LABEL_IN_CART_XP_260420)
        } ?: false
        return cartItemsByBrandToken.flatMap { (_, cartItems) ->
            val settingNamesToPropagateByCartItemToken = computeCartItemTokensForAssignment(
                badgeListByProductInOrder = badgesByProduct.getAllIfPresent(
                    cartItems.mapNotNullToSet { it.productToken?.toToken() },
                ),
                cartItems = cartItems,
            )
            cartItems.map { cartItem ->
                val cartItemData = CartItemData.fromCartItemV2(cartItem)
                val cartItemPromoPrices = if (isPromoFetchingEnabled) {
                    brandProductPromoPriceCalculator?.calculateCartItemTotalPrices(cartItemData, currency)
                } else {
                    null
                }

                var settingsToAssignOnView = settingNamesToPropagateByCartItemToken[cartItem.token?.toToken()]
                    ?: cartItem.settingsToAssignOnView
                val stockLabel = getProductAvailabilityInfo(cartItem)
                if (stockLabel != null) {
                    settingsToAssignOnView = settingsToAssignOnView + CartSetting.STOCK_LABEL_IN_CART_XP_260420.name
                }
                cartItem.copy(
                    settingsToAssignOnView = settingsToAssignOnView,
                    promoPrice = cartItemPromoPrices?.singleItemPromoPrice() ?: cartItem.promoPrice,
                    testerPromoPrice = cartItemPromoPrices?.testerPromoPrice() ?: cartItem.testerPromoPrice,
                    totalPriceWithPromos = cartItemPromoPrices?.totalPromoPrice() ?: cartItem.totalPriceWithPromos,
                    name = autoCapitalization.capitalize(cartItem.productToken!!.toToken(), capitalizeProductNames).name,
                    stockLabel = if (isLowStockLabelEnabled) stockLabel else null,
                )
            }
        }
    }

    private fun getProductAvailabilityInfo(
        cartItem: CartItemV2,
    ): String? {
        if (cartItem.allowSalesWhenOutOfStock == true) return null

        return productAvailabilityInfoProvider.getLowInventoryString(
            availableUnits = cartItem.availableUnits,
            caseSize = cartItem.unitMultiplier ?: 1L,
        )
    }

    // For each the settings listed in the cart items' badgeLists, find the first item that specifies that setting
    private fun computeCartItemTokensForAssignment(
        badgeListByProductInOrder: Map<Token<PRODUCT>, BadgeList>,
        cartItems: List<CartItemV2>,
    ): Map<Token<CART_ITEM>, List<String>> {
        val settingNamesToPropagateByProductToken = ProductBadgeContainerXPComputer.computeTokensForAssignment(
            badgeListByProductInOrder = badgeListByProductInOrder,
        )

        return cartItems.mapNotNull { cartItem ->
            val cartItemToken = cartItem.token?.toToken<CART_ITEM>() ?: return@mapNotNull null
            val settingsToPropagate = settingNamesToPropagateByProductToken[cartItem.productToken?.toToken()]
                ?: return@mapNotNull null
            cartItemToken to settingsToPropagate
        }.toMap()
    }
}
