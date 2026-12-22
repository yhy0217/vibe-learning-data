package com.faire.shipments.backend_views

import com.faire.common.TokenType.BRAND_ORDER
import com.faire.persistence.EntityWithTokenQueries

object ShippingBrandOrderViewQueries : EntityWithTokenQueries<DbShippingBrandOrderView, BRAND_ORDER>(
    DbShippingBrandOrderView::class.java,
)
