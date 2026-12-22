package com.faire.catalogs.inventory.persistence.queries

import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionAvailableInventoryUnit
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityWithTokenQueries

object ProductOptionAvailableInventoryUnitQueries :
    EntityWithTokenQueries<DbCatalogsProductOptionAvailableInventoryUnit, PRODUCT_OPTION>(
        DbCatalogsProductOptionAvailableInventoryUnit::class.java,
    )
