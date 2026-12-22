package com.faire.layout.badges

import com.faire.badges.BadgesService
import com.faire.badges.ProductBadgeConstants.BADGE_MESSAGE_KEY
import com.faire.badges.fetchers.BadgeDataFactory
import com.faire.badges.fetchers.BadgeFetcher
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.inject.ActionScopedOptional
import com.faire.layout.retailers.retailerToken
import com.faire.layout.search.RecentlyViewedProductTokenFetcher
import com.faire.localization.StringTranslator
import com.faire.proto.badges.Badge.BadgeType
import com.faire.proto.badges.Badge.BadgeType.MISSION_PREVIOUSLY_VIEWED
import com.faire.proto.badges.ResponsiveBadgeText
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutPreviouslyViewedBadgeFetcher @Inject constructor(
    private val layoutRetailerProvider: ActionScopedOptional<LayoutRetailer>,
    private val recentlyViewedProductTokenFetcher: RecentlyViewedProductTokenFetcher,
    private val badgeDataFactory: BadgeDataFactory,
    private val stringTranslator: StringTranslator,
) : BadgeFetcher() {
    override val supportedBadgeTypes: Set<BadgeType> = setOf(MISSION_PREVIOUSLY_VIEWED)

    override fun compute(
        products: Collection<BadgesService.Product>,
    ): Map<Token<PRODUCT>, List<BadgeData>> {
        val retailerToken = layoutRetailerProvider.getIfInScope()?.retailerToken() ?: return mapOf()

        val viewedProductTokens = recentlyViewedProductTokenFetcher
            .getProductTokens(retailerToken = retailerToken, maxTokens = MAX_RECENTLY_VIEWED)
            .toSet()

        val responsiveText = ResponsiveBadgeText(
            mobileAndAbove = stringTranslator.get("badges.previously_viewed.mobile"),
            desktopAndAbove = stringTranslator.get(BADGE_MESSAGE_KEY.getValue(MISSION_PREVIOUSLY_VIEWED)),
        )
        return products.associate { product ->
            val badges = if (product.token.id in viewedProductTokens) {
                listOf(
                    badgeDataFactory.create(
                        badgeType = MISSION_PREVIOUSLY_VIEWED,
                        textColor = ColorTokenKey.CORE_TEXT_PRIMARY_INVERSE,
                        backgroundColor = ColorTokenKey.CORE_ICON_PRIMARY,
                        dynamicResponsiveBadgeMessage = responsiveText,
                    ),
                )
            } else {
                listOf()
            }
            product.token to badges
        }
    }

    companion object {
        internal const val MAX_RECENTLY_VIEWED = 100
    }
}
