package com.faire.unlisted_products

import com.faire.api.requireRequest
import com.faire.carts.CartSetting.UNLISTED_PRODUCTS_REQUESTS_MAX_REQUESTED_PRICE_CENTS
import com.faire.carts.proto.UnlistedProduct
import com.faire.core.session.SessionData
import com.faire.orders.brand_orders.InternalBrandOrdersForBrandApiConstants.MAX_ORDER_ITEM_QUANTITY_IN_REQUEST
import com.faire.settings.Settings
import com.faire.settings.definitions.SettingIdentifierType

internal fun UnlistedProduct.validate(settings: Settings, sessionData: SessionData) {
    requireRequest(name != null) { "unlisted_product must have a name" }
    requireRequest(url != null) { "unlisted_product must have a url" }
    requireRequest(quantity != null && quantity!! > 0) { "unlisted_product must have a quantity" }
    requireRequest(quantity != null && quantity!! <= MAX_ORDER_ITEM_QUANTITY_IN_REQUEST) {
        "unlisted_product must have a quantity less than or equal to $MAX_ORDER_ITEM_QUANTITY_IN_REQUEST"
    }
    requireRequest(wholesalePrice != null) { "unlisted_product must have a wholesale_price" }
    requireRequest(wholesalePrice!!.amountCents != null && wholesalePrice!!.amountCents!! >= 0L) {
        "unlisted_product must have a wholesale_price.amount_cents"
    }
    val maxWholesalePriceCents = settings.get(
        SettingIdentifierType.RetailerTokenOrBrandTokenOrLoggedOutSessionToken.getFromSession(sessionData),
        UNLISTED_PRODUCTS_REQUESTS_MAX_REQUESTED_PRICE_CENTS,
    )
    requireRequest(wholesalePrice!!.amountCents!! <= maxWholesalePriceCents) {
        "unlisted_product must have a wholesale_price.amount_cents less than or equal to $maxWholesalePriceCents cents"
    }
    requireRequest(wholesalePrice!!.currency != null) {
        "unlisted_product must have a wholesale_price.currency"
    }
}
