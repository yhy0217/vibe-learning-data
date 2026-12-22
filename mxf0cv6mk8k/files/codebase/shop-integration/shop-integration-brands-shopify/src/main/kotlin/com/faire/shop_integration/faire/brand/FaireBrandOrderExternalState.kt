package com.faire.shop_integration.faire.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal enum class FaireBrandOrderExternalState {
    NEW,
    PROCESSING,
    PRE_TRANSIT,
    IN_TRANSIT,
    DELIVERED,
    CANCELED,
    BACKORDERED,
}
