package com.faire.product

import com.faire.product.delisting.BrandProductsDelistingApi
import com.faire.proto.product_delisting.DelistedProductsResponse
import com.faire.proto.product_delisting.FetchDelistedProductsRequest
import com.faire.users.BrandUserTester

fun BrandUserTester.getDelistedProducts(brandToken: String = this.brandToken): DelistedProductsResponse {
    return api<BrandProductsDelistingApi>().getPaginatedDelistedProducts(
        brandTokenString = brandToken,
        request = FetchDelistedProductsRequest(),
    )
}

fun BrandUserTester.getPaginatedDelistedProducts(
    brandToken: String = this.brandToken,
    request: FetchDelistedProductsRequest,
): DelistedProductsResponse {
    return api<BrandProductsDelistingApi>().getPaginatedDelistedProducts(
        brandTokenString = brandToken,
        request = request,
    )
}
