package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.persistence.EntityWithTokenQueries

object ProductCustomizationQueries :
    EntityWithTokenQueries<DbCatalogProductCustomization, PRODUCT_CUSTOMIZATION>(
        DbCatalogProductCustomization::class.java,
    )
