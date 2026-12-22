package com.faire.product

import com.faire.common.toToken
import com.faire.product.api.FeatureTestProductBrandReviewsSummaryApi
import com.faire.proto.data.GetProductBrandReviewsSummaryResponse
import com.faire.users.AbstractUserTester

fun AbstractUserTester.getReviewSummaryForProductAndBrand(
    productToken: String,
): GetProductBrandReviewsSummaryResponse {
    return api<FeatureTestProductBrandReviewsSummaryApi>().getReviewsSummaryForProductAndBrand(productToken.toToken())
}
