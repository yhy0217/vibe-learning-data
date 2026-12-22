package com.faire.shop_integration.faire.brand.admin

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.IncludeLinkState
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductEntityQueryScope
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTableDefType
import com.faire.shop_integration.util.PosQueryUtils
import com.faire.yawn.pagination.PageNumber
import com.faire.yawn.pagination.PaginationResult
import com.faire.yawn.query.YawnQueryOrder
import com.faire.yawn.query.YawnRestrictions.eq
import com.faire.yawn.query.YawnRestrictions.iLike
import org.hibernate.criterion.MatchMode

internal object AdminBrandPosProductQueries {
    fun findPosProductsPaginated(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
        brandLinkId: Id<DbBrandLink>,
        query: String?,
        onlyIncludeDeleted: Boolean,
        pageNumber: Int,
        pageSize: Int,
        linkState: IncludeLinkState,
    ): PaginationResult<DbPosProduct> {
        return session.createYawnCriteria(DbPosProductTable) { posProducts ->
            addEq(posProducts.pos_link_id, posLinkId)
            addEq(posProducts.deleted, onlyIncludeDeleted)
            addNameOrExternalIdMatch(posProducts, query)
            addLinkStateFilter(posProducts, brandLinkId, posLinkId, linkState)
        }
            .listPaginatedWithTotalResults(
                page = PageNumber.zeroIndexed(pageNumber) / pageSize,
                orders = listOf { YawnQueryOrder.asc(name) },
                uniqueColumn = { id },
            )
    }
}

private fun DbPosProductEntityQueryScope.addNameOrExternalIdMatch(
    posProducts: DbPosProductTableDefType,
    query: String?,
) {
    if (query == null) return

    val escapedQuery = PosQueryUtils.sqlEscapeString(query)
    addOr(
        iLike(posProducts.name, escapedQuery, MatchMode.ANYWHERE),
        eq(posProducts.external_id, escapedQuery),
    )
}

private fun DbPosProductEntityQueryScope.addLinkStateFilter(
    posProducts: DbPosProductTableDefType,
    brandLinkId: Id<DbBrandLink>,
    posLinkId: Id<DbPosLink>,
    linkState: IncludeLinkState,
) {
    when (linkState) {
        IncludeLinkState.LINKED -> addIn(
            posProducts.id,
            BrandProductOptionMatchQueries.getLinkedProductIdsDetachedCriteria(brandLinkId, posLinkId),
        )
        IncludeLinkState.UNLINKED -> addNotIn(
            posProducts.id,
            BrandProductOptionMatchQueries.getLinkedProductIdsDetachedCriteria(brandLinkId, posLinkId),
        )
        IncludeLinkState.INCLUDE_LINK_STATE_UNKNOWN, IncludeLinkState.ANY -> Unit
    }
}
