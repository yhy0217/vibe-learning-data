package com.faire.carts.retailer_engagement_signals

import com.faire.carts.v2.CartBrandLoader
import com.faire.carts.v2.CartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.mapNotNullValues
import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.vendor.braze.BrazeEventProperties
import com.faire.vendor.braze.client_data.BrandCartEngagementItem
import com.faire.vendor.braze.client_data.BrandEngagementData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

private const val MAX_BRAND_CART_ITEMS = 6

@Singleton
internal class BrandEngagementBrazeCompiler @Inject constructor(
    private val cartBrandLoader: CartBrandLoader,
    private val cartProductLoader: CartProductLoader,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) {
    fun compile(
        brandToken: Token<BRAND>,
        brandCartProductTokens: List<Token<PRODUCT>>,
        interactionCount: Long,
        isRepeatInteraction: Boolean,
        toProperties: (BrandEngagementData) -> BrazeEventProperties,
    ): BrazeCompilationResult {
        val brandName = cartBrandLoader.loadCartBrands(listOf(brandToken), allowStale = true)[brandToken]
            ?.name
            ?.takeIf { it.isNotBlank() }
            ?: return BrazeCompilationResult.Skip("Brand $brandToken was not found")
        val productNames = cartProductLoader
            .loadCartProductsForRetrieval(brandCartProductTokens, localeKeyProvider.get())
            .mapNotNullValues { (_, product) -> product.name?.takeIf { it.isNotBlank() } }
        val brandCartItems = brandCartProductTokens
            .mapNotNull { productToken ->
                productNames[productToken]?.let { productName ->
                    BrandCartEngagementItem(productToken = productToken.id, productName = productName)
                }
            }
            .take(MAX_BRAND_CART_ITEMS)
        if (brandCartItems.isEmpty()) {
            return BrazeCompilationResult.Skip("Brand $brandToken has no named products in the cart")
        }

        return BrazeCompilationResult.Success(
            toProperties(
                BrandEngagementData(
                    brandToken = brandToken.id,
                    brandName = brandName,
                    brandCartItems = brandCartItems,
                    interactionCount = interactionCount,
                    isRepeatInteraction = isRepeatInteraction,
                ),
            ),
        )
    }
}
