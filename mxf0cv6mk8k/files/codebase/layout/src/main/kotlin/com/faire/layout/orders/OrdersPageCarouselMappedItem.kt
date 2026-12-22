package com.faire.layout.orders

import com.faire.proto.data.BrandOrderStateInfoV3.BrandOrderClientState
import com.faire.proto.data.OrdersPageBannerCarouselComponent.OrdersPageBannerCarouselItem

internal data class OrdersPageCarouselMappedItem(
    val item: OrdersPageBannerCarouselItem,
    val brandOrderStatus: BrandOrderClientState?,
    val fulfillmentOrderToken: String?,
    val isInMultiBrandFaireSourceOrder: Boolean,
)
