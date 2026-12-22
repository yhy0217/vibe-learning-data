package com.faire.carts

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.proto.carts.BrandCart
import com.faire.proto.carts.BrandCartWithoutItemsField
import com.faire.proto.data.FulfilledByFaireBenefitsType
import com.faire.yawn.project.YawnProjection
import org.joda.time.DateTime

/**
 * Projection data class for BrandCart that contains only the essential fields needed for proto conversion.
 * This avoids loading the full DbBrandCart entity with all its relationships.
 */
@YawnProjection
internal data class BrandCartProtoData(
    val token: Token<BRAND_CART>,
    val brandToken: Token<BRAND>,
    val state: BrandCart.State,
    val checkedOutAt: DateTime?,
    val requestedShipDate: DateTime?,
    val eligibleForInsider: Boolean,
    val nudgeShowTime: DateTime?,
    val lastUpdatedByRetailerAt: DateTime,
    val lastItemAddedAt: DateTime?,
    val fulfilledByFaireBenefitsType: FulfilledByFaireBenefitsType?,
) {
    /**
     * Converts the projection data to a BrandCart proto (without items field).
     */
    fun toBrandCartWithoutItemsField(): BrandCartWithoutItemsField {
        return BrandCartWithoutItemsField(
            BrandCart(
                token = token.id,
                brandToken = brandToken.id,
                state = state,
                checkedOutAt = checkedOutAt?.millis,
                requestedShipDate = requestedShipDate?.millis,
                eligibleForInsider = eligibleForInsider,
                nudgeAcknowledgedAt = nudgeShowTime?.millis,
                lastUpdatedByRetailerAt = lastUpdatedByRetailerAt.millis,
                lastItemAddedAt = lastItemAddedAt?.millis,
                fulfilledByFaireBenefitsType = fulfilledByFaireBenefitsType,
            ),
        )
    }
}
