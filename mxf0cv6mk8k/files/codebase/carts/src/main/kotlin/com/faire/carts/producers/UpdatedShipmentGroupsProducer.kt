package com.faire.carts.producers

import com.faire.carts.ReachedMinimumCalculator
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FetchAfterCartUpdateParams
import com.faire.carts.v2.BrandCartShipmentKey
import com.faire.carts.v2.BrandStats
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.money.currencyUnit
import com.faire.core.money.sumOrZeroOf
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.ShipmentGroup
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class UpdatedShipmentGroupsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats>,
        shipmentGroupsByBrandToken: Map<Token<BRAND>, List<ShipmentGroup>>,
        minimumFieldsByBrandToken: Map<Token<BRAND>, BrandCartMinimumFields>,
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): Map<Token<BRAND>, UpdatedShipmentGroup> {
        val params = validatedGetCartRequest.retrievalParams as? FetchAfterCartUpdateParams ?: return mapOf()
        val amountAddedByCartItem = params.amountAddedByCartItem

        return brandStatsByBrandToken.mapNotNull { (brandToken, brandStats) ->
            val minimumFields = minimumFieldsByBrandToken[brandToken]
            val shipment = minimumFields?.featuredShipment ?: return@mapNotNull null
            val shipmentGroup = minimumFields.featuredShipmentGroupIdentifier?.let { identifier ->
                shipmentGroupsByBrandToken[brandToken].orEmpty().single { it.identifier == identifier }
            }
            val amountAdded = shipment.cartItemTokens
                .mapNotNull { amountAddedByCartItem[it] }
                .sumOrZeroOf(shipment.subtotal.currencyUnit())
            brandToken to UpdatedShipmentGroup(
                shipmentGroup = shipmentGroup,
                justReachedMinimum = ReachedMinimumCalculator.calculateJustReachedMinimum(
                    total = shipment.subtotal,
                    minimumOrderAmount = brandStats.minimumAmount,
                    amountAdded = amountAdded,
                ),
                featuredShipmentKeys = shipment.keys,
            )
        }.toMap()
    }
}

internal data class UpdatedShipmentGroup(
    val shipmentGroup: ShipmentGroup?,
    val justReachedMinimum: Boolean,
    val featuredShipmentKeys: Set<BrandCartShipmentKey>,
)
