@file:TagProductArea(ProductArea.PRODUCTS_PLATFORM)

package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionInventorySignals
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityWithTokenQueries

object ProductOptionInventorySignalsQueries :
    EntityWithTokenQueries<DbCatalogProductOptionInventorySignals, PRODUCT_OPTION>(
        DbCatalogProductOptionInventorySignals::class.java,
    )
