package com.faire.catalogs.products

import com.faire.catalogs.products.actions.GetProductAction
import com.faire.catalogs.products.endpoint.GetProductsBatchAction
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AbstractUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.proto.data.Product
import com.faire.proto.data.SearchMakerProductsResponse
import com.faire.proto.products.GetProductResponse
import org.junit.Assert

fun AbstractUserTester.getProductByToken(productToken: String): Product {
    return getProduct(productToken.toToken())
}

fun AbstractUserTester.getProductByToken(productToken: Token<PRODUCT>): Product {
    if (this is BrandUserTester) {
        Assert.fail("Use BrandUserTester.getProduct() instead")
    }

    return action<GetProductAction>().getProduct(productToken.id).product!!
}

fun AbstractUserTester.getProduct(productToken: String): Product {
    return getProductByToken(productToken.toToken())
}

fun AbstractUserTester.getProduct(productToken: Token<PRODUCT>): Product {
    return getProductByToken(productToken)
}

/**
 * This function only exists as a way to fetch all products for a given brand for tests.  There's not really a catalogs
 * API for it.
 */
internal fun AbstractUserTester.searchMakerProducts(
    brandToken: String,
    includeInactive: Boolean,
): SearchMakerProductsResponse {
    return action<SearchMakerProductAction>().searchMakerProducts(brandToken, includeInactive)
}

internal fun AbstractUserTester.getProductResponseByToken(
    productToken: String,
    includeInactivePrepacks: Boolean? = null,
    includeNotForIndividualSaleOptions: Boolean? = null,
): GetProductResponse {
    if (this is BrandUserTester) {
        Assert.fail("Use BrandUserTester.getProductResponse() instead")
    }

    return action<GetProductAction>().getProduct(
        productToken,
        includeInactivePrepacks,
        includeNotForIndividualSaleOptions,
    )
}

internal fun AbstractUserTester.getProducts(tokenStrings: List<String>): List<Product> {
    return action<GetProductsBatchAction>().getBatchProducts(tokenStrings).products
}
