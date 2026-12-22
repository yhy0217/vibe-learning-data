package com.faire.product

import com.faire.common.toToken
import com.faire.product.api.ProductApi
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.RearrangeProductsRequest
import com.faire.users.BrandUserTester

fun BrandUserTester.rearrangeProducts(request: RearrangeProductsRequest, brandToken: String = this.brandToken) {
    api<ProductApi>().rearrangeProducts(brandToken.toToken(), request)
}

fun BrandUserTester.getProductPromoMessages(
    productToken: String,
): ProductPromoMessagesResponse {
    return api<ProductApi>().getProductPromoMessages(productToken = productToken.toToken(), optionToken = null)
}
