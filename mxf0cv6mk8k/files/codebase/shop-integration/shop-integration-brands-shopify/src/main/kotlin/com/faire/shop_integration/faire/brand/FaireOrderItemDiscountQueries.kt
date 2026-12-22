package com.faire.shop_integration.faire.brand

import com.faire.common.TokenType.BRAND_DISCOUNT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityWithTokenQueries

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal object FaireOrderItemDiscountQueries :
    EntityWithTokenQueries<DbFaireBrandOrderItemDiscount, BRAND_DISCOUNT>(DbFaireBrandOrderItemDiscount::class.java)
