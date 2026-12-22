@file:TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)

package com.faire.catalogs.products

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

private val PRODUCT_LEAD_TIME by eventIdentifier<
    Token<PRODUCT>,
    ProductLeadTimeEvent,
    >()

fun ServiceEventFixture.createProductLeadTime(
    productToken: Token<PRODUCT>,
    lowerBoundLeadTimeDays: Long?,
    upperBoundLeadTimeDays: Long?,
    deleted: Boolean = false,
    version: Long = 1L,
): ProductLeadTimeEvent {
    return createEvent(PRODUCT_LEAD_TIME, productToken) {
        ProductLeadTimeEvent(
            version = version,
            productToken = productToken,
            deleted = deleted,
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
        )
    }
}

fun ServiceEventFixture.updateProductLeadTime(
    productToken: Token<PRODUCT>,
    eventModifier: (event: ProductLeadTimeEvent) -> ProductLeadTimeEvent,
): ProductLeadTimeEvent {
    return updateEvent(PRODUCT_LEAD_TIME, productToken, eventModifier)
}

fun ServiceEventFixture.productLeadTimeOrNull(productToken: Token<PRODUCT>): ProductLeadTimeEvent? {
    return getEventOrNull(PRODUCT_LEAD_TIME, productToken)
}

/**
 * Upsert must update the existing event in place (including after a soft delete) so version stays
 * monotonic: create v1 → update v2 → delete v3 → restore v4. A fresh create after delete would
 * restart at v1, and replicas that already consumed the delete would drop the restore as stale.
 */
fun ServiceEventFixture.updateProductLeadTime(
    productToken: Token<PRODUCT>,
    lowerBoundLeadTimeDays: Long?,
    upperBoundLeadTimeDays: Long?,
) {
    val existingLeadTime = productLeadTimeOrNull(productToken)
    if (existingLeadTime == null) {
        createProductLeadTime(
            productToken = productToken,
            lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
            upperBoundLeadTimeDays = upperBoundLeadTimeDays,
        )
    } else {
        updateProductLeadTime(productToken) { existingEvent ->
            existingEvent.copy(
                lowerBoundLeadTimeDays = lowerBoundLeadTimeDays,
                upperBoundLeadTimeDays = upperBoundLeadTimeDays,
                deleted = false,
            )
        }
    }
}

/**
 * Soft-deletes the existing event in place. Later restores must go through [updateProductLeadTime]
 * so they bump version instead of inserting a new v1 event.
 */
fun ServiceEventFixture.softDeleteProductLeadTimeIfPresent(productToken: Token<PRODUCT>) {
    val existingLeadTime = productLeadTimeOrNull(productToken)
    if (existingLeadTime != null && !existingLeadTime.deleted) {
        updateProductLeadTime(productToken) { existingEvent ->
            existingEvent.copy(deleted = true)
        }
    }
}
