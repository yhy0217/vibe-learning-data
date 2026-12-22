package com.faire.shipping.pickups.actions

import com.faire.api.ApiException.Companion.unauthorized
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Checks that every shipment in a pickup request belongs to the brand, reading shipment owners through the
 * `@CrdbDefaultCustom` transactor.
 */
@TagProductArea(ProductArea.SHIPPING)
@Singleton
internal class PickupShipmentOwnershipVerifier @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
) {
    fun verifyShipmentsOwnership(shipmentTokens: List<Token<SHIPMENT>>, brandToken: Token<BRAND>) {
        val ownerByShipmentToken = transactor.callPrimaryReadOnly { session ->
            ShippingShipmentQueries.findOwnerByShipmentTokens(session, shipmentTokens)
        }
        if (shipmentTokens.any { ownerByShipmentToken[it] != brandToken }) {
            throw unauthorized()
        }
    }
}
