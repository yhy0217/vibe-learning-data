// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.delisting

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.persistence.EntityQueries
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.persistence.listWithTotalResults
import com.faire.persistence.sortOrder
import com.faire.product.safety.DbBackendAdminDelistedProduct
import com.faire.product.safety.DbBackendAdminDelistedProductTable
import com.faire.proto.data.SortOrder
import com.faire.proto.product_delisting.AdminGetDelistedProductsRequest
import com.faire.proto.product_delisting.DelistedProduct
import com.faire.yawn.pagination.Page
import com.faire.yawn.pagination.PageNumber
import com.faire.yawn.query.YawnQueryOrder
import org.hibernate.criterion.MatchMode

internal object AdminDelistedProductQueries : EntityQueries<DbBackendAdminDelistedProduct>(DbBackendAdminDelistedProduct::class.java) {
    fun findLatestByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbBackendAdminDelistedProduct? {
        return session.createYawnCriteria(DbBackendAdminDelistedProductTable) { delistedProducts ->
            val products = join(delistedProducts.product)
            addEq(products.token, productToken)
        }.maxBy { createdAt }
    }

    fun findDelistedProductCountByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Int {
        return session.createYawnCriteria(DbBackendAdminDelistedProductTable) { delistedProducts ->
            val brands = join(delistedProducts.brand)
            addEq(brands.token, brandToken)
            addIsNull(delistedProducts.relistedAt)
        }.rowCount().toInt()
    }

    fun isProductDelisted(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): Boolean {
        return session.createYawnCriteria(DbBackendAdminDelistedProductTable) { delistedProducts ->
            addEq(delistedProducts.productToken, productToken)
            addIsNull(delistedProducts.relistedAt)
        }.exists()
    }

    fun findDelistedProductsByProductTokens(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Set<Token<PRODUCT>> {
        return session.createYawnProjectedCriteria(DbBackendAdminDelistedProductTable) { delistedProducts ->
            val products = join(delistedProducts.product)
            addIn(products.token, productTokens)
            addIsNull(delistedProducts.relistedAt)
            project(products.token)
        }.set()
    }

    fun findPaginatedDelistedProductsForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        pageNumber: Int,
        pageSize: Int,
    ): QueryResultWithTotalCount<DbBackendAdminDelistedProduct> {
        return session.createYawnCriteria(DbBackendAdminDelistedProductTable) { delistedProducts ->
            val brands = join(delistedProducts.brand)
            addEq(brands.token, brandToken)
            addIsNull(delistedProducts.relistedAt)
        }.listWithTotalResults(
            page = Page(PageNumber.oneIndexed(pageNumber), pageSize),
            orders = listOf { YawnQueryOrder.desc(delistedAt) },
            uniqueColumn = { id },
        )
    }

    fun findPaginatedDelistedProductsForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        query: String?,
        reasonFilter: DelistedProduct.Reason?,
        sortBy: AdminGetDelistedProductsRequest.SortBy?,
        sortOrder: SortOrder?,
        pageNumber: Int,
        pageSize: Int,
    ): QueryResultWithTotalCount<DbBackendAdminDelistedProduct> {
        val criteria = session.createYawnCriteria(DbBackendAdminDelistedProductTable)
        val productsRef = criteria.joinRef { product }

        return criteria.applyFilter { delistedProducts ->
            val products = productsRef.get(delistedProducts)
            addEq(products.brandToken, brandToken)
            addIsNull(delistedProducts.relistedAt)

            if (query != null) {
                if (query.isValidTokenOf(PRODUCT)) {
                    addEq(delistedProducts.productToken, query.toToken())
                } else {
                    addILike(products.name, query, MatchMode.ANYWHERE)
                }
            }

            if (reasonFilter != null) {
                addEq(delistedProducts.delistReason, reasonFilter)
            }
        }.listWithTotalResults(
            page = Page(PageNumber.oneIndexed(pageNumber), pageSize),
            orders = listOf({
                val delistedProducts = this
                val products = productsRef.get(delistedProducts)
                when (sortBy) {
                    AdminGetDelistedProductsRequest.SortBy.NAME -> YawnQueryOrder.sortOrder(products.name, sortOrder)
                    AdminGetDelistedProductsRequest.SortBy.DELISTED_AT,
                    AdminGetDelistedProductsRequest.SortBy.SORT_BY_UNKNOWN,
                    null,
                    -> YawnQueryOrder.sortOrder(delistedProducts.delistedAt, sortOrder)
                }
            }),
            uniqueColumn = { id },
        )
    }
}
