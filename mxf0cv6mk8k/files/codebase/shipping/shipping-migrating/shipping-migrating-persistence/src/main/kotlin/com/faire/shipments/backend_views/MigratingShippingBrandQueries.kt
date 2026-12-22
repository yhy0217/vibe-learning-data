package com.faire.shipments.backend_views

import com.faire.common.TokenType.BRAND
import com.faire.persistence.EntityWithTokenQueries

object MigratingShippingBrandQueries : EntityWithTokenQueries<DbMigratingShippingBrandView, BRAND>(
    DbMigratingShippingBrandView::class.java,
)

object MigratingShippingBrandByIdQueries : EntityWithTokenQueries<DbMigratingShippingBrandViewById, BRAND>(
    DbMigratingShippingBrandViewById::class.java,
)
