package com.faire.product

import com.faire.badges.BadgesService
import com.faire.badges.toBadgeServiceProductList
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.proto.badges.Badge
import com.faire.proto.badges.BadgeList
import com.faire.proto.data.Product
import com.faire.scope.LegacyRenderingConfig
import com.faire.users.AbstractUserTester
import com.faire.users.RetailerUserTester

fun AbstractUserTester.getProductByToken(productToken: String): Product {
    return callService<TestProductFetcher, Product> { fetchProduct(productToken.toToken()) }
}

fun RetailerUserTester.getProductBadges(productToken: Token<PRODUCT>): List<Badge> {
    val product = getProductByToken(productToken.id)
    return callService<BadgesService, Map<String, BadgeList>> {
        getBadgesForProducts(
            products = listOf(product).toBadgeServiceProductList(),
            renderingConfig = LegacyRenderingConfig.PRODUCT_DETAILS_PAGE_PRODUCT,
        )
    }.getValue(productToken.id).badges
}

fun RetailerUserTester.getProductBadges(productToken: String): List<Badge> {
    return this.getProductBadges(productToken.toToken())
}
