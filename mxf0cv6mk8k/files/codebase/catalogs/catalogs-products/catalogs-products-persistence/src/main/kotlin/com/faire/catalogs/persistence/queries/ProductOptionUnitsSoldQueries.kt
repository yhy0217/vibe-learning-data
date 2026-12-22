package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionUnitsSold
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityWithTokenQueries

object ProductOptionUnitsSoldQueries :
    EntityWithTokenQueries<DbCatalogProductOptionUnitsSold, PRODUCT_OPTION>(
        DbCatalogProductOptionUnitsSold::class.java,
    )
