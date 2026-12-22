package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.session.ExternalApiAuthType
import com.faire.core.session.ExternalApiAuthentication
import com.faire.proto.data.Product

internal object ExternalApiChangeActorResolver {
    fun actingUserToken(authentication: ExternalApiAuthentication): Token<USER>? {
        if (authentication.type != ExternalApiAuthType.OAUTH_2_1) {
            return null
        }
        return authentication.impersonatorUserToken ?: authentication.userToken
    }

    fun changeSource(
        authentication: ExternalApiAuthentication,
        requestedSource: Product.CreatedWith,
    ): Product.CreatedWith =
        if (authentication.type == ExternalApiAuthType.OAUTH_2_1) Product.CreatedWith.BRAND_MCP else requestedSource
}
