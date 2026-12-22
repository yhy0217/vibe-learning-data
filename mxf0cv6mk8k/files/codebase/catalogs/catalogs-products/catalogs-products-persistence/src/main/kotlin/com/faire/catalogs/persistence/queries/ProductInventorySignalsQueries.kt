package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductInventorySignals
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.EntityWithTokenQueries

object ProductInventorySignalsQueries :
    EntityWithTokenQueries<DbCatalogProductInventorySignals, PRODUCT>(
        DbCatalogProductInventorySignals::class.java,
    )
