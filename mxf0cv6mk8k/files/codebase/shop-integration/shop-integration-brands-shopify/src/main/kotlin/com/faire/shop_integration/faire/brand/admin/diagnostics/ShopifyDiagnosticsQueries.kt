package com.faire.shop_integration.faire.brand.admin.diagnostics

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.faire.brand.catalog.DbBrandCatalogImport
import com.faire.shop_integration.faire.brand.catalog.DbBrandCatalogImportTable
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLinkTable
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink

internal object ShopifyDiagnosticsQueries {
    fun findBrandLinksByPosLinkId(session: ReadSession, posLinkId: Id<DbPosLink>): List<DbBrandLink> {
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            addEq(brandLinks.pos_link.foreignKey, posLinkId)
            orderAsc(brandLinks.id)
        }.list()
    }

    fun findRecentCatalogImports(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        maxResults: Int,
    ): List<DbBrandCatalogImport> {
        return session.createYawnCriteria(DbBrandCatalogImportTable) { imports ->
            addEq(imports.brand_link, brandLinkId)
            orderDesc(imports.id)
        }
            .maxResults(maxResults)
            .list()
    }
}
