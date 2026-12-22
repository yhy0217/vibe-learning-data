package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.product.delisting.AdminProductsDelistingApi
import com.faire.proto.data.SortOrder
import com.faire.proto.product_delisting.AdminDelistedProductsResponse
import com.faire.proto.product_delisting.AdminGetDelistedProductsRequest
import com.faire.proto.product_delisting.DelistProductsRequest
import com.faire.proto.product_delisting.DelistedProduct
import com.faire.proto.product_delisting.GetReportingPartiesResponse
import com.faire.proto.product_delisting.RelistProductsRequest
import com.faire.proto.product_delisting.ReportingParty
import com.faire.users.AdminUserTester

fun AdminUserTester.delistProduct(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    delistingReason: DelistedProduct.Reason,
    comment: String?,
    reportingParty: ReportingParty? = null,
) {
    delistProducts(
        productTokens = listOf(productToken),
        brandToken = brandToken,
        delistingReason = delistingReason,
        comment = comment,
        reportingParty = reportingParty,
    )
}

fun AdminUserTester.relistProduct(
    productToken: Token<PRODUCT>,
    brandToken: Token<BRAND>,
    comment: String?,
) {
    relistProducts(
        productTokens = listOf(productToken),
        brandToken = brandToken,
        comment = comment,
    )
}

fun AdminUserTester.delistProducts(
    productTokens: List<Token<PRODUCT>>,
    brandToken: Token<BRAND>,
    delistingReason: DelistedProduct.Reason,
    comment: String?,
    reportingParty: ReportingParty? = null,
) {
    api<AdminProductsDelistingApi>().delistProducts(
        DelistProductsRequest(
            productTokens = productTokens.map { it.id },
            brandToken = brandToken.id,
            reason = delistingReason,
            comment = comment,
            reportingParty = reportingParty,
        ),
    )
}

fun AdminUserTester.relistProducts(
    productTokens: List<Token<PRODUCT>>,
    brandToken: Token<BRAND>,
    comment: String?,
) {
    api<AdminProductsDelistingApi>().relistProducts(
        RelistProductsRequest(
            productTokens = productTokens.map { it.id },
            brandToken = brandToken.id,
            comment = comment,
        ),
    )
}

fun AdminUserTester.getDelistedProducts(
    brandToken: Token<BRAND>,
    pageNumber: Long? = null,
    pageSize: Long? = null,
    query: String? = null,
    reasonFilter: DelistedProduct.Reason? = null,
    sortBy: AdminGetDelistedProductsRequest.SortBy? = null,
    sortOrder: SortOrder? = null,
): AdminDelistedProductsResponse {
    return api<AdminProductsDelistingApi>().getDelistedProducts(
        brandToken = brandToken,
        pageNumber = pageNumber,
        pageSize = pageSize,
        query = query,
        reasonFilter = reasonFilter,
        sortBy = sortBy,
        sortOrder = sortOrder,
    )
}

fun AdminUserTester.getReportingParties(
    query: String? = null,
    pageNumberParam: Long? = null,
    pageSizeParam: Long? = null,
): GetReportingPartiesResponse {
    return api<AdminProductsDelistingApi>().getReportingParties(
        query = query,
        pageNumberParam = pageNumberParam,
        pageSizeParam = pageSizeParam,
    )
}
