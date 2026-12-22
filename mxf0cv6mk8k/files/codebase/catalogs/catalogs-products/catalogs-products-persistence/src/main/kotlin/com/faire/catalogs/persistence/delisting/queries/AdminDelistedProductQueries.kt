package com.faire.catalogs.persistence.delisting.queries

import com.faire.catalogs.persistence.delisting.entities.DbCatalogAdminDelistedProduct
import com.faire.catalogs.persistence.delisting.entities.DbCatalogAdminDelistedProductTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.EntityQueries
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.listWithTotalResults
import com.faire.yawn.pagination.Page
import com.faire.yawn.pagination.PageNumber
import com.faire.yawn.query.YawnQueryOrder
import org.joda.time.DateTime

object AdminDelistedProductQueries : EntityQueries<DbCatalogAdminDelistedProduct>(DbCatalogAdminDelistedProduct::class.java) {
    fun singleOrNullByProductTokenAndDelistedAt(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        delistedAt: DateTime,
    ): DbCatalogAdminDelistedProduct? {
        return session.createYawnCriteria(DbCatalogAdminDelistedProductTable) { delistedProducts ->
            addEq(delistedProducts.productToken, productToken)
            addEq(delistedProducts.delistedAt, delistedAt)
        }
            .uniqueResult()
    }

    fun isProductDelisted(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogAdminDelistedProductTable) { delistedProducts ->
            addEq(delistedProducts.productToken, productToken)
            addIsNull(delistedProducts.relistedAt)
        }
            .exists()
    }

    fun findPaginatedDelistedProductsForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        pageNumber: Int,
        pageSize: Int,
    ): QueryResultWithTotalCount<DbCatalogAdminDelistedProduct> {
        return session.createYawnCriteria(DbCatalogAdminDelistedProductTable) { delistedProducts ->
            addEq(delistedProducts.brandToken, brandToken)
            addIsNull(delistedProducts.relistedAt)
        }.listWithTotalResults(
            page = Page(PageNumber.oneIndexed(pageNumber), pageSize),
            orders = listOf { YawnQueryOrder.desc(delistedAt) },
            uniqueColumn = { id },
        )
    }

    fun findDelistedProductCountByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Int {
        return session.createYawnCriteria(DbCatalogAdminDelistedProductTable) { delistedProducts ->
            addEq(delistedProducts.brandToken, brandToken)
            addIsNull(delistedProducts.relistedAt)
        }
            .rowCount()
            .toInt()
    }
}
