package com.faire.shop_integration.faire.brand.catalog

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import com.faire.shop_integration.exception.EntityNotFoundException
import com.faire.shop_integration.link.brand.DbBrandLink
import org.joda.time.DateTime

internal object BrandCatalogImportQueries {
    val FINISHED_STATES = listOf(
        BrandCatalogImportState.SUCCEEDED,
        BrandCatalogImportState.FAILED,
        BrandCatalogImportState.CANCELLED,
        BrandCatalogImportState.EXPIRED,
    )

    fun countUnfinishedImports(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
    ): Long {
        return session.createYawnCriteria(DbBrandCatalogImportTable) { imports ->
            addEq(imports.brand_link, brandLinkId)
            addNotIn(imports.state, FINISHED_STATES)
        }.rowCount()
    }

    fun findNonExpiredByBrandTokenSortedByMostRecent(
        session: ReadSession,
        brandToken: Token<BRAND>,
        maxResults: Int,
    ): List<DbBrandCatalogImport> {
        return session.createYawnCriteria(DbBrandCatalogImportTable) { imports ->
            val brandLinks = join(imports.brand_link)
            val faireBrands = join(brandLinks.faire_brand)
            addEq(faireBrands.token, brandToken)
            addNotEq(imports.state, BrandCatalogImportState.EXPIRED)
            orderDesc(imports.createdAt)
        }
            .maxResults(maxResults)
            .list()
    }

    fun findByToken(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        token: Token<FAIRE_SYNC_CATALOG_IMPORT>,
    ): DbBrandCatalogImport {
        return session.createYawnCriteria(DbBrandCatalogImportTable) { imports ->
            addEq(imports.brand_link, brandLinkId)
            addEq(imports.token, token)
        }.uniqueResult() ?: throw EntityNotFoundException("BrandCatalogImport[token=$token] not found")
    }

    fun findAllUnfinishedImportsBeforeAt(
        session: ReadSession,
        beforeAt: DateTime,
        maxResults: Int,
    ): List<DbBrandCatalogImport> {
        return session.withoutIndexChecking {
            session.createYawnCriteria(DbBrandCatalogImportTable) { imports ->
                addNotIn(imports.state, FINISHED_STATES)
                addLe(imports.createdAt, beforeAt)
            }
                .maxResults(maxResults)
                .list()
        }
    }
}
