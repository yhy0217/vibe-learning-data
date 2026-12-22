@file:TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)

package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductDormantStatus
import com.faire.catalogs.persistence.entities.DbCatalogProductDormantStatusTable
import com.faire.catalogs.persistence.entities.DbCatalogProductDormantStatusTableDef
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.EntityWithTokenQueries
import com.faire.yawn.YawnDef
import com.faire.yawn.criteria.builder.DetachedYawnBuilder
import com.faire.yawn.criteria.query.BaseYawnQueryScope

object ProductDormantStatusQueries :
    EntityWithTokenQueries<DbCatalogProductDormantStatus, PRODUCT>(
        DbCatalogProductDormantStatus::class.java,
    )

/**
 * Correlated subquery matching the dormant-eligible [DbCatalogProductDormantStatus] row for [productToken], for use
 * with `addExists` / `addNotExists`. A primary-key point lookup, so it needs no brand narrowing. A product with no
 * row is not dormant, so `addNotExists` keeps it.
 */
fun <SOURCE : Any> BaseYawnQueryScope<SOURCE, *, *>.dormantEligibleProductSubQuery(
    productToken: YawnDef<SOURCE, *>.YawnColumnDef<Token<PRODUCT>>,
): DetachedYawnBuilder<SOURCE, DbCatalogProductDormantStatus, DbCatalogProductDormantStatusTableDef<SOURCE>> =
    createSubQuery(DbCatalogProductDormantStatusTable.forSubQuery<SOURCE>()) { status ->
        addEq(status.token, productToken)
        addEq(status.isDormantEligible, true)
    }
