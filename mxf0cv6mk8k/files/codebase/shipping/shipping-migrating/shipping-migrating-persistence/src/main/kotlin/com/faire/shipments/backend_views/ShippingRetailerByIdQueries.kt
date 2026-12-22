package com.faire.shipments.backend_views

import com.faire.common.TokenType
import com.faire.persistence.EntityWithTokenQueries

object ShippingRetailerByIdQueries : EntityWithTokenQueries<DbShippingRetailerViewById, TokenType.RETAILER>(
    DbShippingRetailerViewById::class.java,
)
