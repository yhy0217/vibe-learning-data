// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product.delisting

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.QueryResultWithTotalCount
import com.faire.persistence.Transactor
import com.faire.proto.data.SortOrder
import com.faire.proto.product_delisting.AdminGetDelistedProductsRequest
import com.faire.proto.product_delisting.AdminProductWithDelistingMetadata
import com.faire.proto.product_delisting.DelistedProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCT_DELISTING)
class DelistedProductsForBrandFetcher @Inject internal constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) {
    fun getDelistedProductsForBrand(
        brandToken: Token<BRAND>,
        query: String?,
        reasonFilter: DelistedProduct.Reason?,
        sortBy: AdminGetDelistedProductsRequest.SortBy?,
        sortOrder: SortOrder?,
        pageNumber: Int,
        pageSize: Int,
    ): QueryResultWithTotalCount<AdminProductWithDelistingMetadata> {
        return transactor.callReplicaReadOnly { session ->
            AdminDelistedProductQueries.findPaginatedDelistedProductsForBrand(
                session = session,
                brandToken = brandToken,
                query = query,
                reasonFilter = reasonFilter,
                sortBy = sortBy,
                sortOrder = sortOrder,
                pageNumber = pageNumber,
                pageSize = pageSize,
            ).mapResults { delistedProduct ->
                val wiredDelistedProduct = wireAdapter.toWire(delistedProduct)
                AdminProductWithDelistingMetadata(
                    product = wiredDelistedProduct.product,
                    reason = wiredDelistedProduct.reason,
                    delistedAt = delistedProduct.delistedAt.millis,
                )
            }
        }
    }
}
