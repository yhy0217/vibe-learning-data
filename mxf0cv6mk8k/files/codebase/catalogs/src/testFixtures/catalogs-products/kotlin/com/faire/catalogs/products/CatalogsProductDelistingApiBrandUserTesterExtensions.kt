package com.faire.catalogs.products

import com.faire.catalogs.products.delisting.endpoint.GetDelistedProductsAction
import com.faire.catalogs.products.delisting.endpoint.GetDelistedProductsCountAction
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.proto.product_delisting.DelistedProductsResponse

internal fun BrandUserTester.getDelistedProducts(
    brandToken: Token<BRAND> = this.getBrandToken(),
): DelistedProductsResponse {
    return getPaginatedDelistedProducts(brandToken = brandToken, pageNumber = null, pageSize = null)
}

internal fun BrandUserTester.getPaginatedDelistedProducts(
    brandToken: Token<BRAND> = this.getBrandToken(),
    pageNumber: Long? = null,
    pageSize: Long? = null,
): DelistedProductsResponse {
    return action<GetDelistedProductsAction>().getPaginatedDelistedProducts(
        brandTokenString = brandToken.id,
        requestPageNumber = pageNumber,
        requestPageSize = pageSize,
    )
}

internal fun BrandUserTester.getDelistedProductsCount(brandToken: Token<BRAND> = this.getBrandToken()): Int? {
    return action<GetDelistedProductsCountAction>().getDelistedProductsCount(brandToken.id).delistedProductsCount
}
