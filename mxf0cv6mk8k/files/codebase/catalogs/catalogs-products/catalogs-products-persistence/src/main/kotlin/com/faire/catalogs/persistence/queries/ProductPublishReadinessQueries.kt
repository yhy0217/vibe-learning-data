package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductPublishReadiness
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.EntityWithTokenQueries

object ProductPublishReadinessQueries :
    EntityWithTokenQueries<DbCatalogProductPublishReadiness, PRODUCT>(
        DbCatalogProductPublishReadiness::class.java,
    )
