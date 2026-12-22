package com.faire.shop_integration.shopify_sales_channel.oauth

import com.faire.core.env.Env
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.requests.RequestCookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class ShopifyIosInstallCookieTest {
    @Test
    fun `hasInstallCookie matches value 1 case-insensitively using last cookie`() {
        val matching = listOf(
            RequestCookie(name = ShopifyIosInstallCookie.COOKIE_NAME, value = ""),
            RequestCookie(name = "SHOPIFY_IOS_INSTALL", value = "1"),
        )
        val cleared = listOf(
            RequestCookie(name = ShopifyIosInstallCookie.COOKIE_NAME, value = "1"),
            RequestCookie(name = ShopifyIosInstallCookie.COOKIE_NAME, value = ""),
        )
        val unexpectedValue = listOf(RequestCookie(name = ShopifyIosInstallCookie.COOKIE_NAME, value = "true"))

        assertThat(ShopifyIosInstallCookie.hasInstallCookie(matching)).isTrue()
        assertThat(ShopifyIosInstallCookie.hasInstallCookie(listOf())).isFalse()
        assertThat(ShopifyIosInstallCookie.hasInstallCookie(cleared)).isFalse()
        assertThat(ShopifyIosInstallCookie.hasInstallCookie(unexpectedValue)).isFalse()
    }

    @Test
    fun `createSetCookieHeader sets host-only lax httponly attributes and toggles Secure by env`() {
        val prodHeader = ShopifyIosInstallCookie.createSetCookieHeader(FakeEnv(name = Env.PRODUCTION))
        val devHeader = ShopifyIosInstallCookie.createSetCookieHeader(FakeEnv(name = Env.DEVELOPMENT))

        assertThat(prodHeader)
            .startsWith("shopify_ios_install=1;")
            .contains("Path=/retailers-pos-api/shopify/oauth-result", "Max-Age=600", "HttpOnly", "Secure", "SameSite=Lax")
            .doesNotContain("Domain=")
        assertThat(devHeader)
            .startsWith("shopify_ios_install=1;")
            .contains("Path=/retailers-pos-api/shopify/oauth-result", "Max-Age=600", "HttpOnly", "SameSite=Lax")
            .doesNotContain("Secure", "Domain=")
    }

    @Test
    fun `createClearCookieHeader sets Max-Age 0 and toggles Secure by env`() {
        val prodHeader = ShopifyIosInstallCookie.createClearCookieHeader(FakeEnv(name = Env.PRODUCTION))
        val devHeader = ShopifyIosInstallCookie.createClearCookieHeader(FakeEnv(name = Env.DEVELOPMENT))

        assertThat(prodHeader)
            .startsWith("shopify_ios_install=;")
            .contains("Path=/retailers-pos-api/shopify/oauth-result", "Max-Age=0", "HttpOnly", "Secure", "SameSite=Lax")
            .doesNotContain("Domain=")
        assertThat(devHeader)
            .startsWith("shopify_ios_install=;")
            .contains("Max-Age=0")
            .doesNotContain("Secure", "Domain=")
    }
}
