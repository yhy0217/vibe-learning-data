package com.faire.product

import com.faire.common.toToken
import com.faire.product.api.ProductApi
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.SubscribedBackInStockResponse
import com.faire.users.RetailerUserTester
import javax.ws.rs.core.Response

fun RetailerUserTester.getProductPromoMessages(
    productToken: String,
    optionToken: String? = null,
): ProductPromoMessagesResponse {
    return api<ProductApi>().getProductPromoMessages(
        productToken = productToken.toToken(),
        optionToken = optionToken,
    )
}

fun RetailerUserTester.notifyWhenBackInStock(itemToken: String): Response {
    return api<ProductApi>().notifyWhenBackInStock(itemToken.toToken<Any>(), retailerToken.toToken())
}

fun RetailerUserTester.deleteBackInStockNotification(itemToken: String): Response {
    return api<ProductApi>().deleteBackInStockNotification(itemToken.toToken(), retailerToken.toToken())
}

fun RetailerUserTester.getSubscribedBackInStock(productOptionTokens: List<String>): SubscribedBackInStockResponse {
    return api<ProductApi>().getSubscribedBackInStock(productOptionTokens.map { it.toToken() }, retailerToken.toToken())
}
