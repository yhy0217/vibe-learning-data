package com.faire.brand

import com.faire.proto.data.Address

data class BrandPageFreeShippingInfo(
    val freeShippingThreshold: String,
    val shippingAddress: Address,
)

data class BrandPageFreeShippingData(
    val hasFaireDirect: Boolean,
    val appendFreeShippingThresholdToMessage: Boolean,
    val freeShippingInfo: BrandPageFreeShippingInfo?,
)
