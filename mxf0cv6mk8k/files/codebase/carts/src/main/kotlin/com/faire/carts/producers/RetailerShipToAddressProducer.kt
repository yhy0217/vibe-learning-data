package com.faire.carts.producers

import com.faire.carts.v2.CartRetailer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.shipments.client.ShipToAddressClient
import com.faire.shipments.data.ShippingCostAddressData
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Producer-graph type wrapper around the resolved retailer ship-to address.
 *
 * Wrapping the nullable [ShippingCostAddressData] in a distinct type lets us bind it as a Producer
 * dependency without colliding with other producers that also emit `ShippingCostAddressData?`.
 */
@JvmInline
internal value class RetailerShipToAddress(val value: ShippingCostAddressData?)

/**
 * Resolves the retailer's ship-to address used by shipping-critical cart producers.
 *
 * A logged-in user resolves their own active address via [ShipToAddressClient.getActiveAddress] and nothing
 * else, so the estimate agrees with the address checkout preselects.
 *
 * Otherwise the address is fetched via [ShipToAddressClient.getDefaultShipToAddress] (which calls the
 * monolith's `ShipToAddressResolver`), falling back to [CartRetailer.bestLocation] — the legacy
 * `AddressUtils.bestLocation()` value materialized from `RetailerEvent.bestLocation` — when the
 * resolver returns `null`.
 *
 * Producer-framework per-execution caching guarantees the resolver is called at most once per cart
 * retrieval regardless of how many downstream consumers depend on it.
 */
@Singleton
@TagProductArea(ProductArea.CART)
internal class RetailerShipToAddressProducer @Inject internal constructor(
    private val shipToAddressClient: ShipToAddressClient,
) : Producer {
    @Produces
    fun produces(
        cartRetailer: CartRetailer,
        sessionData: SessionData,
    ): RetailerShipToAddress {
        val actingUserToken = sessionData.userToken
        if (actingUserToken != null) {
            return RetailerShipToAddress(
                shipToAddressClient.getActiveAddress(actingUserToken)
                    ?.let { ShippingCostAddressData.fromAddress(it) },
            )
        }

        val resolved = shipToAddressClient.getDefaultShipToAddress(cartRetailer.token)
            ?.let { ShippingCostAddressData.fromAddress(it) }
            ?: cartRetailer.bestLocation
        return RetailerShipToAddress(resolved)
    }
}
