package com.faire.product.attribute_coverage

import com.faire.proto.product.ProductAttributeCoverageSummaryResponse
import com.faire.users.RetailerUserTester

fun RetailerUserTester.getProductAttributeCoverageSummary(): ProductAttributeCoverageSummaryResponse {
    return api<BrandProductAttributeCoverageApi>().getProductAttributeCoverageSummaryForBrand()
}
