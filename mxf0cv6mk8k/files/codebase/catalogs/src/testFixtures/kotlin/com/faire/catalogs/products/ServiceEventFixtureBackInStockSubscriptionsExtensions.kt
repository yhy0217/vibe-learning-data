package com.faire.catalogs.products

import com.faire.catalogs.client.events.BackInStockNotificationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier

private val BACK_IN_STOCK_NOTIFICATION_SUBSCRIPTION by eventIdentifier<String, BackInStockNotificationEvent>()

fun ServiceEventFixture.createBackInStockNotification(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    productOptionToken: Token<PRODUCT_OPTION>? = null,
): BackInStockNotificationEvent = createEvent(
    id = BACK_IN_STOCK_NOTIFICATION_SUBSCRIPTION,
    storeKey = "${productToken.id}${productOptionToken?.id}",
) {
    BackInStockNotificationEvent(
        productToken = productToken,
        productOptionToken = productOptionToken,
        brandToken = brandToken,
    )
}
