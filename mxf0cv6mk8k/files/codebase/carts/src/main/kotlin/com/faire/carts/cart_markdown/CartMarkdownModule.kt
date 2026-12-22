package com.faire.carts.cart_markdown

import com.faire.comms_planner.braze.eventsender.BrazeEventConfiguration
import com.faire.core.misk.inject.KAbstractModule
import com.faire.vendor.braze.BrazeEventName

internal object CartMarkdownModule : KAbstractModule() {
    override fun configure() {
        install(
            BrazeEventConfiguration
                .builder<CartItemPriceDropEventParameters>()
                .eventName(BrazeEventName.CART_ITEM_PRICE_DROP)
                .senderClass<CartItemPriceDropBrazeEventSender>()
                .buildModule(),
        )
    }
}
