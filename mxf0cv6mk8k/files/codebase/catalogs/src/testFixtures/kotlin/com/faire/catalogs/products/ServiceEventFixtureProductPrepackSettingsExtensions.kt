@file:TagProductArea(ProductArea.PREPACKS)

package com.faire.catalogs.products

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

private val PRODUCT_PREPACK_SETTINGS by eventIdentifier<
    Token<PRODUCT>,
    ProductPrepackSettingsEvent,
    >()

fun ServiceEventFixture.createProductPrepackSettings(
    productToken: Token<PRODUCT>,
    enableOpenSizingForUnpublishedPrePacks: Boolean,
    version: Long = 1L,
): ProductPrepackSettingsEvent {
    return createEvent(PRODUCT_PREPACK_SETTINGS, productToken) {
        ProductPrepackSettingsEvent(
            version = version,
            productToken = productToken,
            enableOpenSizingForUnpublishedPrePacks = enableOpenSizingForUnpublishedPrePacks,
        )
    }
}

fun ServiceEventFixture.updateProductPrepackSettings(
    productToken: Token<PRODUCT>,
    eventModifier: (event: ProductPrepackSettingsEvent) -> ProductPrepackSettingsEvent,
): ProductPrepackSettingsEvent {
    return updateEvent(PRODUCT_PREPACK_SETTINGS, productToken, eventModifier)
}
