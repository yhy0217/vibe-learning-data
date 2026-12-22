package com.faire.product_detail_page.producers

import com.faire.badges.BadgesService
import com.faire.badges.toBadgeServiceProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireCache
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.badges.BadgeList
import com.faire.scope.LegacyRenderingConfig.PRODUCT_DETAILS_PAGE_PRODUCT
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductBadgesProducer @Inject constructor(
    private val badgesService: BadgesService,
    private val wireCache: WireCache,
) : Producer {
    @Produces
    fun produces(productToken: Token<PRODUCT>): BadgeList? {
        val product = wireCache.getProductsByTokens(listOf(productToken))[productToken]?.toBadgeServiceProduct()

        val badges = badgesService.getBadgesForProducts(
            products = listOfNotNull(product),
            renderingConfig = PRODUCT_DETAILS_PAGE_PRODUCT,
        )

        return badges[productToken.id]
    }
}
