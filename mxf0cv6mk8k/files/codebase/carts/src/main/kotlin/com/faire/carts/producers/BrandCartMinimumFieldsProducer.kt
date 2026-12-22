package com.faire.carts.producers

import com.faire.carts.producers.qualifiers.EditedCartItemTokens
import com.faire.carts.v2.BrandCartShipment
import com.faire.carts.v2.BrandCartShipmentKey
import com.faire.carts.v2.BrandStats
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.mapToSet
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.ShipmentGroup
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@Dependency(VisitFeaturedCartItemsProducer::class)
internal class BrandCartMinimumFieldsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        brandStatsByBrandToken: Map<Token<BRAND>, BrandStats>,
        shipmentGroupsByBrandToken: Map<Token<BRAND>, List<ShipmentGroup>>,
        @EditedCartItemTokens editedCartItemTokens: Set<Token<CART_ITEM>>,
        editedShipmentKeysByBrand: Map<Token<BRAND>, Set<BrandCartShipmentKey>>,
        visitFeaturedCartItems: VisitFeaturedCartItems,
    ): Map<Token<BRAND>, BrandCartMinimumFields> {
        return brandStatsByBrandToken.mapValues { (brandToken, brandStats) ->
            createMinimumFields(
                brandStats = brandStats,
                shipmentGroups = shipmentGroupsByBrandToken[brandToken].orEmpty(),
                editedCartItemTokens = editedCartItemTokens,
                editedShipmentKeys = editedShipmentKeysByBrand[brandToken].orEmpty(),
                visitCartItemToken = visitFeaturedCartItems.cartItemTokenByBrand[brandToken],
            )
        }
    }

    private fun createMinimumFields(
        brandStats: BrandStats,
        shipmentGroups: List<ShipmentGroup>,
        editedCartItemTokens: Set<Token<CART_ITEM>>,
        editedShipmentKeys: Set<BrandCartShipmentKey>,
        visitCartItemToken: Token<CART_ITEM>?,
    ): BrandCartMinimumFields {
        val totals = brandStats.featuredShipmentTotals(visitCartItemToken, editedCartItemTokens, editedShipmentKeys)
        return BrandCartMinimumFields(
            total = totals.checkoutTotal,
            amountBelowMinimum = totals.amountBelowMinimum,
            featuredSubtotal = totals.featuredSubtotal,
            featuredShipmentGroupIdentifier = totals.featured?.let { featuredShipmentGroupIdentifier(it, shipmentGroups) },
            featuredShipment = totals.featured,
        )
    }

    private fun featuredShipmentGroupIdentifier(featured: BrandCartShipment, shipmentGroups: List<ShipmentGroup>): String? {
        val featuredItemTokens = featured.cartItemTokens.mapToSet { it.id }
        return shipmentGroups
            .singleOrNull { group -> group.cartItemTokens.any { it in featuredItemTokens } }
            ?.takeIf { group -> group.cartItemTokens.all { it in featuredItemTokens } }
            ?.identifier
    }
}
