package com.faire.carts

import com.faire.proto.data.FaireMoney

internal class PrepackPrices(
    val price: FaireMoney,
    val retailPrice: FaireMoney,
    val perUnitWholesalePrice: FaireMoney,
    val perUnitRetailPrice: FaireMoney,
    val totalPrice: FaireMoney,
)
