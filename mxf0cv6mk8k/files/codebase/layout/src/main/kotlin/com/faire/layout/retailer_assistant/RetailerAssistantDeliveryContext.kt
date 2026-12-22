package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.RETAILER
import com.faire.shipments.data.ShippingCostAddressData

internal data class RetailerAssistantDeliveryContext(
    val retailerToken: Token<RETAILER>?,
    val shipsTo: ShippingCostAddressData?,
    val shipsFromByAddressToken: Map<Token<ADDRESS>, ShippingCostAddressData>,
)
