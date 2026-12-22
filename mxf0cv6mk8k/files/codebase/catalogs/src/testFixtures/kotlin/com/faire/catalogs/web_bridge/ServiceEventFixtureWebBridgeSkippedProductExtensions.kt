@file:TagProductArea(ProductArea.WEB_BRIDGE)

package com.faire.catalogs.web_bridge

import com.faire.catalogs.web_bridge.persistence.entities.DbCatalogWebBridgeSkippedProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.event.brands.web_bridge.WebBridgeSkippedProductEvent
import com.faire.persistence.Id
import com.faire.proto.web_bridge.DismissReason

private val WEB_BRIDGE_SKIPPED_PRODUCT_EVENTS by
    eventIdentifier<String, WebBridgeSkippedProductEvent>()

fun ServiceEventFixture.createWebBridgeSkippedProduct(
    id: Id<DbCatalogWebBridgeSkippedProduct> = Id.generate(),
    brandToken: Token<BRAND>,
    pageOptionToken: String,
    dismissReason: DismissReason? = null,
    dismissReasonNotes: String? = null,
): WebBridgeSkippedProductEvent {
    return createEvent(WEB_BRIDGE_SKIPPED_PRODUCT_EVENTS, id.longValue().toString()) {
        WebBridgeSkippedProductEvent(
            skippedProductId = id.longValue().toString(),
            version = 1,
            brandToken = brandToken,
            pageOptionToken = pageOptionToken,
            skippedAt = clock.currentDateTime(),
            dismissReason = dismissReason,
            dismissReasonNotes = dismissReasonNotes,
        )
    }
}
