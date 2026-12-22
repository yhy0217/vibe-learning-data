package com.faire.shipments.backend_views

import com.faire.common.TokenType
import com.faire.persistence.EntityWithTokenQueries

object ShippingRetailerQueries : EntityWithTokenQueries<DbShippingRetailerView, TokenType.RETAILER>(
    DbShippingRetailerView::class.java,
)
