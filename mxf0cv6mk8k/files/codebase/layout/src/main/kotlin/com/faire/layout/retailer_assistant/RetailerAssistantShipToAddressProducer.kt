package com.faire.layout.retailer_assistant

import com.faire.core.session.SessionData
import com.faire.layout.shipments.RetailerShipToAddressResolver
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Retailer
import com.faire.shipments.data.ShippingCostAddressData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RetailerAssistantShipToAddressProducer @Inject constructor(
    private val shipToAddressResolver: RetailerShipToAddressResolver,
) : Producer {
    @Produces
    fun produces(sessionData: SessionData, retailer: Retailer?): ShippingCostAddressData? {
        return retailer?.let { shipToAddressResolver.resolve(it, sessionData.userToken) }
    }
}
