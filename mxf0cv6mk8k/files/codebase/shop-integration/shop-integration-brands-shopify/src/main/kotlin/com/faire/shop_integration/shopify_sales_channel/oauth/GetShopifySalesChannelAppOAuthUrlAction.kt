package com.faire.shop_integration.shopify_sales_channel.oauth

import com.faire.core.common.OperationalDoc
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority.CRITICAL
import com.faire.shop_integration.link.brand.ShopifyBrandOAuthService
import com.faire.shop_integration.pos.shopify.ShopifyOAuthSource
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.web.WebConstants.SHOPIFY_API_URL_PATH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.BadRequestException
import misk.security.authz.Unauthenticated
import misk.web.Get
import misk.web.QueryParam
import misk.web.Response
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.Headers
import java.net.HttpURLConnection

@OperationalDoc(
    purpose = """
        Validates the Shopify shop domain and redirects the merchant to Shopify's OAuth consent screen for the Faire
        Sales Channel app, after storing a CSRF token for the shop. First step of installing the app for a brand.
    """,
    failureImpact = """
        The brand merchant sees an error and cannot start installing or reauthorizing the Sales Channel app. Safe to
        retry because the only side effect is a short-lived CSRF token. No downstream impact.
    """,
)
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class GetShopifySalesChannelAppOAuthUrlAction @Inject constructor(
    private val shopifyBrandOAuthService: ShopifyBrandOAuthService,
) : WebAction {
    @Get("$SHOPIFY_API_URL_PATH/oauth-url")
    @ResponseContentType(MediaTypes.TEXT_HTML)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @EndpointPriority(CRITICAL)
    @Unauthenticated
    fun getOAuthUrl(
        @QueryParam("shop") shopUrl: String?,
        @QueryParam("source") source: String? = null,
    ): Response<String> {
        val validatedShopUrl = validateShopParameter(shopUrl)

        val redirectUrl = shopifyBrandOAuthService.getShopifySalesChannelOAuthUrl(
            shopifyStoreId = ShopifyStoreId.fromShopUrl(validatedShopUrl),
            source = ShopifyOAuthSource.entries.firstOrNull { it.name.equals(source, ignoreCase = true) },
        )

        return Response(
            body = "",
            statusCode = HttpURLConnection.HTTP_SEE_OTHER,
            headers = Headers.headersOf("Location", redirectUrl.toString()),
        )
    }

    private fun validateShopParameter(shop: String?): String {
        // Check for null or blank
        if (shop.isNullOrBlank()) {
            throw BadRequestException("Shop parameter is required")
        }

        // Shopify shop domain validation:
        // - Must start with alphanumeric character
        // - Can contain alphanumeric characters and hyphens
        // - Must end with .myshopify.com
        // - Cannot contain consecutive dots, start with hyphen, or special chars
        val shopPattern = Regex("^[a-zA-Z0-9][a-zA-Z0-9-]*\\.myshopify\\.com$")

        if (!shopPattern.matches(shop) || shop.contains("..")) {
            throw BadRequestException(
                "Invalid shop parameter format. Expected format: {shop-name}.myshopify.com",
            )
        }

        // Validate subdomain length (DNS label maximum is 63 characters)
        val subdomain = shop.removeSuffix(".myshopify.com")
        if (subdomain.length > 63) {
            throw BadRequestException(
                "Invalid shop parameter format. Shop name must be at most 63 characters.",
            )
        }

        return shop
    }
}
