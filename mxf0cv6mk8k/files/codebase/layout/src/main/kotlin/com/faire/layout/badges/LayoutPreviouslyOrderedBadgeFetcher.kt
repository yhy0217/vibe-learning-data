package com.faire.layout.badges

import com.faire.badges.BadgesService
import com.faire.badges.fetchers.BadgeDataFactory
import com.faire.badges.fetchers.BadgeFetcher
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.inject.ActionScopedOptional
import com.faire.layout.retailers.retailerToken
import com.faire.proto.badges.Badge.BadgeType
import com.faire.proto.badges.Badge.BadgeType.PREVIOUSLY_ORDERED
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutPreviouslyOrderedBadgeFetcher @Inject constructor(
    private val layoutRetailerProvider: ActionScopedOptional<LayoutRetailer>,
    private val previouslyOrderedProductsFetcher: LayoutPreviouslyOrderedProductsFetcher,
    private val badgeDataFactory: BadgeDataFactory,
) : BadgeFetcher() {
    override val supportedBadgeTypes: Set<BadgeType> = setOf(PREVIOUSLY_ORDERED)

    override fun compute(
        products: Collection<BadgesService.Product>,
    ): Map<Token<PRODUCT>, List<BadgeData>> {
        val retailerToken = layoutRetailerProvider.getIfInScope()?.retailerToken() ?: return mapOf()

        val previouslyOrderedProductTokens = previouslyOrderedProductsFetcher.getPreviouslyOrderedProductTokens(
            retailerToken,
            products.map { it.token },
        )

        return products.associate { product ->
            val productToken = product.token

            val badges = if (productToken in previouslyOrderedProductTokens) {
                listOf(badgeDataFactory.create(badgeType = PREVIOUSLY_ORDERED))
            } else {
                listOf()
            }

            productToken to badges
        }
    }
}
