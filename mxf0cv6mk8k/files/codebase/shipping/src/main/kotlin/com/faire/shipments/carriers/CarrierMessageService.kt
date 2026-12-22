package com.faire.shipments.carriers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.shipping.CarrierMessage
import com.faire.proto.shipping.Parcel
import com.faire.shipments.addresses.data.ExpandedAddress

internal interface CarrierMessageService {
    fun handleCarrierMessages(
        carrierMessages: List<CarrierMessage>,
        carriersWithRates: Set<String>,
        fromAddress: ExpandedAddress,
        toAddress: ExpandedAddress,
        parcels: List<Parcel>? = null,
        brandToken: Token<BRAND>,
    ): List<CarrierMessage>
}
