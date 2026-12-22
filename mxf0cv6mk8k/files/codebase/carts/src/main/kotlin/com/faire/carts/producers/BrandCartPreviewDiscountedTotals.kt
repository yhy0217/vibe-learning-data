package com.faire.carts.producers

import com.faire.proto.data.FaireMoney

internal data class BrandCartPreviewDiscountedTotals(
    val itemTotal: FaireMoney,
    val originalItemTotal: FaireMoney,
    val totalAfterAllBrandPromos: FaireMoney,
)
