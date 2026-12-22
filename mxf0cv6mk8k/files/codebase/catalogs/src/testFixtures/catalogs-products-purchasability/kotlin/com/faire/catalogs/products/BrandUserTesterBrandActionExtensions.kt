package com.faire.catalogs.products

import com.faire.catalogs.brand.endpoint.GetBackInStockSubscribedUsersCountAction
import com.faire.catalogs.brand.endpoint.GetRecentlyOosProductOptionsAction
import com.faire.catalogs.proto.GetRecentlyOosProductOptionsResponse
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND

internal fun BrandUserTester.getBackInStockSubscribedUsersCount(
    brandToken: Token<BRAND>,
): Long {
    return action<GetBackInStockSubscribedUsersCountAction>().getBackInStockSubscribedUsersCount(brandToken).count ?: 0
}

internal fun BrandUserTester.getRecentlyOosProductOptions(): GetRecentlyOosProductOptionsResponse {
    return action<GetRecentlyOosProductOptionsAction>().getRecentlyOosProductOptions()
}
