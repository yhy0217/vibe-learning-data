package com.faire.shop_integration.authentication.shopify.impersonation

import misk.web.HttpCall

private const val AUTHORIZATION_HEADER = "Authorization"
private const val BEARER_PREFIX = "Bearer"

/** Shared so an inline-authenticating route and [ShopifyImpersonationCallerAuthenticator] admit the same token shapes. */
internal object ImpersonationBearerToken {
    fun readBearerToken(httpCall: HttpCall): String? {
        val authHeaderValue = httpCall.requestHeaders[AUTHORIZATION_HEADER] ?: return null
        return authHeaderValue.removePrefix(BEARER_PREFIX).trim().takeIf { it.isNotEmpty() }
    }
}
