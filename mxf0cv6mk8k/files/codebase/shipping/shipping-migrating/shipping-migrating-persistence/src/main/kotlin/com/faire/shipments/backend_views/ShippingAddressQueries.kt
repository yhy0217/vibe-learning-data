package com.faire.shipments.backend_views

import com.faire.common.TokenType
import com.faire.persistence.EntityWithTokenQueries

object ShippingAddressQueries :
    EntityWithTokenQueries<DbMigratingShippingAddressView, TokenType.ADDRESS>(
        DbMigratingShippingAddressView::class.java,
    )

object ShippingAddressByIdQueries :
    EntityWithTokenQueries<DbMigratingShippingAddressViewById, TokenType.ADDRESS>(
        DbMigratingShippingAddressViewById::class.java,
    )
