package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.proto.data.Retailer
import com.faire.shipments.data.ShippingCostAddressData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@RunOnRequestThread
internal class RetailerAssistantDeliveryContextProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        retailer: Retailer?,
        shipsTo: ShippingCostAddressData?,
        shipsFromByAddressToken: Map<Token<ADDRESS>, ShippingCostAddressData>,
    ): RetailerAssistantDeliveryContext {
        return RetailerAssistantDeliveryContext(
            retailerToken = retailer?.token?.toToken<RETAILER>(),
            shipsTo = shipsTo,
            shipsFromByAddressToken = shipsFromByAddressToken,
        )
    }
}
