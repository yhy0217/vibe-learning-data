@file:TagProductArea(ProductArea.BRAZE)

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_USER_NOTIFICATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import okhttp3.HttpUrl

private const val NOTIFICATION_TOKEN_QUERY_PARAM = "notificationToken"

internal object BackInStockBrazeProductUrl {
    fun withOptionalNotificationToken(
        productUrl: HttpUrl,
        notificationToken: Token<RETAILER_USER_NOTIFICATION>?,
    ): HttpUrl {
        return notificationToken?.let { token ->
            productUrl.newBuilder()
                .addQueryParameter(NOTIFICATION_TOKEN_QUERY_PARAM, token.id)
                .build()
        } ?: productUrl
    }
}
