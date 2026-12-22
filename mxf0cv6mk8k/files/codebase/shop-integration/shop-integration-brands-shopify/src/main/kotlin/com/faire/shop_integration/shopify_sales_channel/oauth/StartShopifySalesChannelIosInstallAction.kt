package com.faire.shop_integration.shopify_sales_channel.oauth

import com.faire.core.common.OperationalDoc
import com.faire.core.env.Env
import com.faire.core.logging.Logger
import com.faire.core.logging.RateLimitAccessLogging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.priority.EndpointPriority
import com.faire.priority.Priority.CRITICAL
import com.faire.settings.Settings
import com.faire.shop_integration.CoreShopIntegrationSetting.SHOPIFY_FAIRE_SELL_WHOLESALE_APP_LINK
import com.faire.shop_integration.web.WebConstants.SHOPIFY_API_URL_PATH
import com.google.common.html.HtmlEscapers
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.security.authz.Unauthenticated
import misk.web.Get
import misk.web.Response
import misk.web.ResponseContentType
import misk.web.actions.WebAction
import misk.web.mediatype.MediaTypes
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.net.HttpURLConnection

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_SETUP)

private const val SHOPIFY_APP_STORE_HOST = "apps.shopify.com"
private val PROD_ALLOWED_HOSTS = setOf(SHOPIFY_APP_STORE_HOST)
private val NON_PROD_ALLOWED_HOSTS = setOf(SHOPIFY_APP_STORE_HOST, "dev.shopify.com")

@OperationalDoc(
    purpose = """
        Sets a short-lived host-only marker cookie on shop-integration and returns an HTML bounce page that navigates
        the iOS Brand app's ASWebAuthenticationSession to the Faire Sales Channel listing on Shopify so oauth-result
        can return the merchant directly to the iOS app after OAuth.
    """,
    failureImpact = """
        The brand merchant cannot start the listing-first Shopify install from the iOS app. Low impact and safe to
        retry because the endpoint is stateless apart from setting a short-lived marker cookie.
    """,
)
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class StartShopifySalesChannelIosInstallAction @Inject constructor(
    private val settings: Settings,
    private val env: Env,
) : WebAction {
    @Get("$SHOPIFY_API_URL_PATH/ios-install-start")
    @ResponseContentType(MediaTypes.TEXT_HTML)
    @RateLimitAccessLogging(ratePerSecond = 10)
    @EndpointPriority(CRITICAL)
    @Unauthenticated
    fun startIosInstall(): Response<String> {
        val targetUrl = resolveTargetInstallUrl()
        return Response(
            body = buildRedirectHtml(targetUrl),
            statusCode = HttpURLConnection.HTTP_OK,
            headers = Headers.headersOf(
                "Set-Cookie",
                ShopifyIosInstallCookie.createSetCookieHeader(env),
                "Cache-Control",
                "no-store",
                "Referrer-Policy",
                "no-referrer",
            ),
        )
    }

    private fun resolveTargetInstallUrl(): String {
        val configuredUrl = settings.get(SHOPIFY_FAIRE_SELL_WHOLESALE_APP_LINK)
        val parsedUrl = configuredUrl.toHttpUrlOrNull()
        val allowedHosts = if (env.isProduction) PROD_ALLOWED_HOSTS else NON_PROD_ALLOWED_HOSTS
        val isValidUrl = parsedUrl != null && parsedUrl.scheme == "https" && parsedUrl.host in allowedHosts
        if (!isValidUrl) {
            logger.warn(
                "Invalid Shopify iOS install URL configured; falling back to default [configuredUrl=$configuredUrl]",
            )
            return SHOPIFY_FAIRE_SELL_WHOLESALE_APP_LINK.metadata.defaultValue
        }

        return parsedUrl.toString()
    }

    private fun buildRedirectHtml(targetUrl: String): String {
        val escapedUrl = HtmlEscapers.htmlEscaper().escape(targetUrl)
        return """
            <!DOCTYPE html>
            <html>
              <head>
                <meta charset="utf-8" />
                <meta http-equiv="refresh" content="0;url=$escapedUrl" />
                <title>Redirecting to Shopify</title>
              </head>
              <body>
                <a id="shopify-install-link" href="$escapedUrl" data-url="$escapedUrl">Continue to Shopify</a>
                <script>
                  window.location.replace(document.getElementById("shopify-install-link").dataset.url);
                </script>
              </body>
            </html>
        """.trimIndent()
    }
}
