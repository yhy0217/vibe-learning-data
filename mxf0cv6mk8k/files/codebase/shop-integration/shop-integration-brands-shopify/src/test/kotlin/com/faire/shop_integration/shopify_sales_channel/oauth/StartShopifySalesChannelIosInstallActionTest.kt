package com.faire.shop_integration.shopify_sales_channel.oauth

import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.FakeSettings
import com.faire.shop_integration.CoreShopIntegrationSetting
import com.faire.shop_integration.CoreShopIntegrationSetting.SHOPIFY_FAIRE_SELL_WHOLESALE_APP_LINK
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.net.HttpURLConnection

private const val DEV_INSTALL_URL = "https://dev.shopify.com/dashboard/129379764/apps/331025317889"
private val EXPIRES_ATTRIBUTE = Regex("; Expires=[^;]*")

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class StartShopifySalesChannelIosInstallActionTest {
    private val settings = FakeSettings.create(definitions = setOf(CoreShopIntegrationSetting))
    private val defaultListingUrl = SHOPIFY_FAIRE_SELL_WHOLESALE_APP_LINK.metadata.defaultValue

    private fun createAction(envName: String = Env.PRODUCTION): StartShopifySalesChannelIosInstallAction {
        return StartShopifySalesChannelIosInstallAction(settings = settings, env = FakeEnv(name = envName))
    }

    @Test
    fun `returns bounce html with cookie and security headers for default url in production`() {
        val response = createAction(Env.PRODUCTION).startIosInstall()

        with(response) {
            assertThat(statusCode).isEqualTo(HttpURLConnection.HTTP_OK)
            assertThat(body).contains(
                """<meta http-equiv="refresh" content="0;url=$defaultListingUrl" />""",
                """data-url="$defaultListingUrl"""",
                "<script>",
                """window.location.replace(document.getElementById("shopify-install-link").dataset.url);""",
            )
        }
        with(response.headers) {
            assertThat(this["Cache-Control"]).isEqualTo("no-store")
            assertThat(this["Referrer-Policy"]).isEqualTo("no-referrer")
            assertThat(this["Set-Cookie"]?.withoutExpires()).isEqualTo(
                ShopifyIosInstallCookie.createSetCookieHeader(FakeEnv(name = Env.PRODUCTION)).withoutExpires(),
            )
        }
    }

    @Test
    fun `allows dev shopify host in non-prod and falls back to default in production`() {
        settings.writeSingleValue(SHOPIFY_FAIRE_SELL_WHOLESALE_APP_LINK, DEV_INSTALL_URL)

        val staging2Response = createAction(Env.STAGING2).startIosInstall()
        val prodResponse = createAction(Env.PRODUCTION).startIosInstall()

        assertThat(staging2Response.body).contains(
            """content="0;url=$DEV_INSTALL_URL"""",
            """data-url="$DEV_INSTALL_URL"""",
        )
        assertThat(prodResponse.body).contains(
            """content="0;url=$defaultListingUrl"""",
            """data-url="$defaultListingUrl"""",
        )
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "",
            "http://apps.shopify.com/faire-sell-wholesale",
            "https://evil.example.com/faire-sell-wholesale",
            "https://apps.shopify.com.evil.com/faire-sell-wholesale",
            "javascript:alert(1)",
            "not-a-url",
        ],
    )
    fun `falls back to default url when configured url is invalid or untrusted`(invalidUrl: String) {
        settings.writeSingleValue(SHOPIFY_FAIRE_SELL_WHOLESALE_APP_LINK, invalidUrl)

        val response = createAction().startIosInstall()

        assertThat(response.body)
            .contains("""content="0;url=$defaultListingUrl"""", """data-url="$defaultListingUrl"""")
    }

    @Test
    fun `html-escapes target url attributes`() {
        settings.writeSingleValue(
            SHOPIFY_FAIRE_SELL_WHOLESALE_APP_LINK,
            "https://apps.shopify.com/faire-sell-wholesale?a=1&b=2",
        )

        val response = createAction().startIosInstall()
        val escapedUrl = "https://apps.shopify.com/faire-sell-wholesale?a=1&amp;b=2"

        assertThat(response.body).contains(
            """content="0;url=$escapedUrl"""",
            """href="$escapedUrl"""",
            """data-url="$escapedUrl"""",
        )
    }

    private fun String.withoutExpires(): String = replace(EXPIRES_ATTRIBUTE, "")
}
