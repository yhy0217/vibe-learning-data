package com.faire.shop_integration.shopify_sales_channel.oauth

import com.faire.core.env.Env
import com.faire.core.requests.RequestCookie
import com.faire.core.requests.ResponseCookie
import com.faire.core.session.FaireCookieFinder
import com.faire.misk.web.toSetCookieHeaderValue
import com.faire.shop_integration.pos.shopify.ShopifyOAuthRedirectUrl

internal object ShopifyIosInstallCookie {
    const val COOKIE_NAME = "shopify_ios_install"
    private const val COOKIE_VALUE = "1"
    private const val COOKIE_MAX_AGE_SECONDS = 600L
    private val COOKIE_PATH = ShopifyOAuthRedirectUrl.Location.RPOS_SALES_CHANNEL_ENDPOINT.path

    fun hasInstallCookie(cookies: List<RequestCookie>): Boolean {
        return FaireCookieFinder.findCookieValue(cookies, COOKIE_NAME) == COOKIE_VALUE
    }

    fun createSetCookieHeader(env: Env): String {
        return buildCookieHeader(
            value = COOKIE_VALUE,
            maxAgeSeconds = COOKIE_MAX_AGE_SECONDS,
            env = env,
        )
    }

    fun createClearCookieHeader(env: Env): String {
        return buildCookieHeader(
            value = "",
            maxAgeSeconds = 0L,
            env = env,
        )
    }

    private fun buildCookieHeader(
        value: String,
        maxAgeSeconds: Long,
        env: Env,
    ): String {
        return ResponseCookie(
            name = COOKIE_NAME,
            value = value,
            domain = null,
            path = COOKIE_PATH,
            maxAgeSeconds = maxAgeSeconds,
            secure = !env.isDevelopment,
            httpOnly = true,
            sameSite = ResponseCookie.SameSite.LAX,
        ).toSetCookieHeaderValue()
    }
}
