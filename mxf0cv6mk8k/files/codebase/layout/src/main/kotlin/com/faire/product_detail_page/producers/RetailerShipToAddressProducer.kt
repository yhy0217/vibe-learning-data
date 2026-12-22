package com.faire.product_detail_page.producers

import com.faire.core.session.SessionData
import com.faire.layout.shipments.RetailerShipToAddressResolver
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Retailer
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
 * Resolves the retailer's ship-to address used for PDP shipping-time and delivery estimates from
 * Layout's replicated tables through [RetailerShipToAddressResolver].
 */
@Singleton
internal class RetailerShipToAddressProducer @Inject constructor(
    private val shipToAddressResolver: RetailerShipToAddressResolver,
) : Producer {
    @Produces
    fun produces(retailer: Retailer?, sessionData: SessionData): RetailerShipToAddress {
        return RetailerShipToAddress(shipToAddressResolver.resolve(retailer, sessionData.userToken))
    }
}
