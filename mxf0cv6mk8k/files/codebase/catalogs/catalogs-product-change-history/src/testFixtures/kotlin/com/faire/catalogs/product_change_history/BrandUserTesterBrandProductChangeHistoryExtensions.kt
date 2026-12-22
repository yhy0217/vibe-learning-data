package com.faire.catalogs.product_change_history

import com.faire.catalogs.product_change_history.endpoint.GetProductChangeHistorySummaryAction
import com.faire.catalogs.product_change_history.endpoint.GetProductChangeHistoryVersionAction
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AnonymousUserTester
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.proto.data.GetProductChangeHistorySummaryResponse
import com.faire.proto.data.GetProductChangeHistoryVersionResponse

fun BrandUserTester.getProductChangeHistorySummary(
    productToken: Token<PRODUCT>,
    maxVersionId: String? = null,
    maxChangedAtTimestamp: Long? = null,
    pageSize: Int = 20,
): GetProductChangeHistorySummaryResponse {
    return action<GetProductChangeHistorySummaryAction>().getProductChangeHistorySummary(
        brandToken = this.getBrandToken(),
        productToken = productToken,
        maxVersionId = maxVersionId,
        maxChangedAtTimestamp = maxChangedAtTimestamp,
        pageSize = pageSize,
    )
}

fun AnonymousUserTester.getProductChangeHistorySummary(
    brandToken: Token<TokenType.BRAND>,
    productToken: Token<PRODUCT>,
    maxVersionId: String? = null,
    maxChangedAtTimestamp: Long? = null,
    pageSize: Int = 20,
): GetProductChangeHistorySummaryResponse {
    return action<GetProductChangeHistorySummaryAction>().getProductChangeHistorySummary(
        brandToken = brandToken,
        productToken = productToken,
        maxVersionId = maxVersionId,
        maxChangedAtTimestamp = maxChangedAtTimestamp,
        pageSize = pageSize,
    )
}

fun BrandUserTester.getProductChangeHistoryVersion(
    productToken: Token<PRODUCT>,
    versionId: String,
): GetProductChangeHistoryVersionResponse {
    return action<GetProductChangeHistoryVersionAction>().getProductChangeHistoryVersion(
        brandToken = this.getBrandToken(),
        productToken = productToken,
        versionId = versionId,
    )
}

fun AnonymousUserTester.getProductChangeHistoryVersion(
    brandToken: Token<TokenType.BRAND>,
    productToken: Token<PRODUCT>,
    versionId: String,
): GetProductChangeHistoryVersionResponse {
    return action<GetProductChangeHistoryVersionAction>().getProductChangeHistoryVersion(
        brandToken = brandToken,
        productToken = productToken,
        versionId = versionId,
    )
}
