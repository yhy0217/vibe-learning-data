package com.faire.catalogs.inventory.persistence.queries

import com.faire.catalogs.inventory.persistence.entities.DbCatalogsBrandShippingOrigin
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsBrandShippingOriginTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shipments.ShippingOriginManagedBy

object CatalogsBrandShippingOriginQueries :
    EntityWithTokenQueries<DbCatalogsBrandShippingOrigin, BRAND_SHIPPING_ORIGIN>(
        DbCatalogsBrandShippingOrigin::class.java,
    ) {

    fun findLiveDefault(
        session: ReadSession,
        brandToken: Token<BRAND>,
        managedBy: ShippingOriginManagedBy,
    ): DbCatalogsBrandShippingOrigin? {
        return session.createYawnCriteria(DbCatalogsBrandShippingOriginTable) { origins ->
            addEq(origins.brandToken, brandToken)
            addIsNull(origins.deletedAt)
            addEq(origins.isDefault, true)
            addEq(origins.managedBy, managedBy)
            orderDesc(origins.sourceCreatedAt)
            orderDesc(origins.token)
        }.maxResults(1)
            .uniqueResult()
    }
}
