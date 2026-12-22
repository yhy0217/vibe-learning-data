package com.faire.carts.retailer_engagement_signals

import com.faire.carts.v2.CartBrandLoader
import com.faire.carts.v2.CartProductLoader
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.comms_planner.braze.eventsender.BrazeCompilationResult
import com.faire.comms_planner.braze.eventsender.BrazeEventParameters
import com.faire.comms_planner.braze.eventsender.BrazeEventSender
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.CurrentUser
import com.faire.localization.LocaleKey
import com.faire.vendor.braze.BrazeEventProperties
import com.faire.vendor.braze.client_data.ProductViewEngagementData
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.scope.ActionScoped

internal data class ProductViewEngagementEventParameters(
    val productToken: Token<PRODUCT>,
    val brandToken: Token<BRAND>,
    val interactionCount: Long,
    val isRepeatInteraction: Boolean,
) : BrazeEventParameters

@Singleton
@TagProductArea(ProductArea.RETAILER_MARKETING)
internal class ProductViewEngagementBrazeEventSender @Inject constructor(
    private val cartBrandLoader: CartBrandLoader,
    private val cartProductLoader: CartProductLoader,
    @CurrentUser private val localeKeyProvider: ActionScoped<LocaleKey>,
) : BrazeEventSender<ProductViewEngagementEventParameters>() {
    override fun compile(eventParameters: ProductViewEngagementEventParameters): BrazeCompilationResult {
        val productToken = eventParameters.productToken
        val productName = cartProductLoader
            .loadCartProductsForRetrieval(listOf(productToken), localeKeyProvider.get())[productToken]
            ?.name
            ?.takeIf { it.isNotBlank() }
            ?: return BrazeCompilationResult.Skip("Product $productToken was not found")
        val brandName = cartBrandLoader
            .loadCartBrands(listOf(eventParameters.brandToken), allowStale = true)[eventParameters.brandToken]
            ?.name
            ?: return BrazeCompilationResult.Skip("Brand ${eventParameters.brandToken} was not found")

        return BrazeCompilationResult.Success(
            BrazeEventProperties(
                productViewEngagementData = ProductViewEngagementData(
                    productToken = eventParameters.productToken.id,
                    productName = productName,
                    brandToken = eventParameters.brandToken.id,
                    brandName = brandName,
                    interactionCount = eventParameters.interactionCount,
                    isRepeatInteraction = eventParameters.isRepeatInteraction,
                ),
            ),
        )
    }
}
