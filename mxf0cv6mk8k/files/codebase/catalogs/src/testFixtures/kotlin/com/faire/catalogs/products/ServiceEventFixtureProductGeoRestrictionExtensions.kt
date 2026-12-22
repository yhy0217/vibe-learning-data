@file:TagProductArea(ProductArea.PRODUCT_GEO_AVAILABILITY)

package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.StateOrProvince
import com.faire.proto.products.ProductGeoRestrictionScope

/**
 * Key for uniquely identifying a ProductGeoRestrictionEvent.
 * A restriction is uniquely identified by the combination of product, country, and optionally state/province.
 */
private data class ProductGeoRestrictionKey(
    val productToken: Token<PRODUCT>,
    val country: Country,
    val stateOrProvince: StateOrProvince?,
)

private val PRODUCT_GEO_RESTRICTIONS by eventIdentifier<
    ProductGeoRestrictionKey,
    ProductGeoRestrictionEvent,
    >()

/**
 * Creates and publishes a ProductGeoRestrictionEvent.
 */
fun ServiceEventFixture.createProductGeoRestriction(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    country: Country,
    stateOrProvince: StateOrProvince? = null,
    isActive: Boolean = true,
): ProductGeoRestrictionEvent {
    val restrictionScope = if (stateOrProvince != null) {
        ProductGeoRestrictionScope.STATE_OR_PROVINCE
    } else {
        ProductGeoRestrictionScope.COUNTRY
    }

    val key = ProductGeoRestrictionKey(
        productToken = productToken,
        country = country,
        stateOrProvince = stateOrProvince,
    )

    return createEvent(PRODUCT_GEO_RESTRICTIONS, key) {
        ProductGeoRestrictionEvent(
            version = 0L,
            productToken = productToken,
            brandToken = brandToken,
            country = country,
            stateOrProvince = stateOrProvince,
            restrictionScope = restrictionScope,
            isActive = isActive,
        )
    }
}

/**
 * Updates an existing ProductGeoRestrictionEvent.
 */
fun ServiceEventFixture.updateProductGeoRestriction(
    productToken: Token<PRODUCT>,
    country: Country,
    stateOrProvince: StateOrProvince? = null,
    eventModifier: (event: ProductGeoRestrictionEvent) -> ProductGeoRestrictionEvent,
): ProductGeoRestrictionEvent {
    val key = ProductGeoRestrictionKey(
        productToken = productToken,
        country = country,
        stateOrProvince = stateOrProvince,
    )

    return updateEvent(PRODUCT_GEO_RESTRICTIONS, key, eventModifier)
}

/**
 * Every ProductGeoRestrictionEvent published for a product, active or not.
 *
 * Inactive rows are included because `isActive` is a soft delete — a lifted restriction is deactivated in
 * place and reactivated later rather than deleted, so a fake replaying the replace has to see them.
 */
fun ServiceEventFixture.getProductGeoRestrictions(
    productToken: Token<PRODUCT>,
): List<ProductGeoRestrictionEvent> {
    return getEvents(PRODUCT_GEO_RESTRICTIONS).filter { it.productToken == productToken }
}
