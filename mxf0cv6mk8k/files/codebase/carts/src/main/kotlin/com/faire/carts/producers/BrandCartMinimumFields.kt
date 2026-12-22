package com.faire.carts.producers

import com.faire.carts.v2.BrandCartShipment
import com.faire.proto.data.FaireMoney

internal data class BrandCartMinimumFields(
    val total: FaireMoney,
    val amountBelowMinimum: FaireMoney,
    val featuredSubtotal: FaireMoney,
    val featuredShipmentGroupIdentifier: String?,
    val featuredShipment: BrandCartShipment?,
)
