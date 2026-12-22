package com.faire.shipments.backend_views

import com.faire.common.TokenType.BRAND_ORDER
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity

interface DbMigratingShippingShipmentItemsViewInterface : DbEntity {
    val brandOrder: DbExposedEntity<BRAND_ORDER>?
}
