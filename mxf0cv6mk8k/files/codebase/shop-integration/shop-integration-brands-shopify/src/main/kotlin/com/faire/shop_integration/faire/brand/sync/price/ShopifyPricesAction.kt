package com.faire.shop_integration.faire.brand.sync.price

import com.faire.capabilities.RequiredCapabilities
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.UserSession
import com.faire.proto.data.UserRole
import com.faire.shop_integration.GetShopifyPricesResponse
import com.faire.shop_integration.ShopifyOptionPrice
import com.faire.shop_integration.web.WebConstants.API_BRAND_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.web.Get
import misk.web.PathParam
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import org.jetbrains.annotations.VisibleForTesting

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class ShopifyPricesAction @Inject constructor(
    private val allProductOptionPriceSyncPreviewFetcher: AllProductOptionPriceSyncPreviewFetcher,
) : WebAction {
    @Get("$API_BRAND_PATH/products/{productId}/shopify-prices")
    @ResponseContentType(MediaTypes.APPLICATION_JSON)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @UserSession(allowedRoles = [UserRole.MAKER])
    @RequiredCapabilities([CapabilityEnum.READ_CATALOG_PRODUCTS])
    fun getShopifyPrices(
        @PathParam("productId") productToken: Token<PRODUCT>,
    ): GetShopifyPricesResponse {
        return handleRequest(productToken)
    }

    @VisibleForTesting
    internal fun handleRequest(productToken: Token<PRODUCT>): GetShopifyPricesResponse {
        val pricesResult = allProductOptionPriceSyncPreviewFetcher.fetchProductShopifyPrices(
            productToken = productToken,
        )
        return GetShopifyPricesResponse(
            optionPrices = pricesResult?.optionPrices?.mapValues { (_, optionPrices) ->
                ShopifyOptionPrice(
                    retailPrice = optionPrices.retailPrice,
                    wholesalePrice = optionPrices.wholesalePrice,
                )
            } ?: mapOf(),
        )
    }
}
