package com.faire.layout.badges

import com.faire.badges.BadgesService
import com.faire.badges.BadgesService.Product.BrandAge
import com.faire.badges.fetchers.BadgeDataFactory
import com.faire.badges.fetchers.BadgeFetcher.BadgeData
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.search.RecentlyViewedProductTokenFetcher
import com.faire.localization.StringTranslator
import com.faire.proto.badges.Badge.BadgeType.MISSION_PREVIOUSLY_VIEWED
import com.faire.proto.badges.ResponsiveBadgeText
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.layout.LayoutRetailer
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BADGES)
internal class LayoutPreviouslyViewedBadgeFetcherTest {

    private val layoutRetailerProvider = mockk<ActionScopedOptional<LayoutRetailer>>()
    private val recentlyViewedProductTokenFetcher = mockk<RecentlyViewedProductTokenFetcher>()
    private val stringTranslator = mockk<StringTranslator>()
    private val badgeDataFactory = mockk<BadgeDataFactory>()

    private val retailerToken = "r_test".toToken<RETAILER>()
    private val viewedProduct = product()
    private val unviewedProduct = product()

    private val viewedBadge = BadgeData(
        badgeType = MISSION_PREVIOUSLY_VIEWED,
        translatedBadgeMessage = "Previously viewed",
        iconType = null,
        responsiveBadgeMessage = ResponsiveBadgeText(
            mobileAndAbove = "Viewed",
            desktopAndAbove = "Previously viewed",
        ),
        textColor = ColorTokenKey.CORE_TEXT_PRIMARY_INVERSE,
        backgroundColor = ColorTokenKey.CORE_ICON_PRIMARY,
    )

    private val fetcher = LayoutPreviouslyViewedBadgeFetcher(
        layoutRetailerProvider = layoutRetailerProvider,
        recentlyViewedProductTokenFetcher = recentlyViewedProductTokenFetcher,
        badgeDataFactory = badgeDataFactory,
        stringTranslator = stringTranslator,
    )

    @BeforeEach
    fun setUp() {
        every { layoutRetailerProvider.getIfInScope() } returns LayoutRetailer(token = retailerToken.id)
        every {
            recentlyViewedProductTokenFetcher.getProductTokens(
                retailerToken = retailerToken,
                maxTokens = LayoutPreviouslyViewedBadgeFetcher.MAX_RECENTLY_VIEWED,
            )
        } returns listOf(viewedProduct.token.id)
        every { stringTranslator.get("badges.previously_viewed.mobile") } returns "Viewed"
        every { stringTranslator.get("badges.previously_viewed") } returns "Previously viewed"
        every { badgeDataFactory.create(any(), any(), any(), any(), any(), any()) } returns viewedBadge
    }

    @Test
    fun `produces MISSION_PREVIOUSLY_VIEWED badge for viewed product`() {
        val result = fetcher.fetch(listOf(viewedProduct))

        val badge = result.getValue(viewedProduct.token).single()
        assertThat(badge).isEqualTo(viewedBadge)
    }

    @Test
    fun `passes mobile and desktop badge text to factory`() {
        fetcher.fetch(listOf(viewedProduct))

        verify {
            badgeDataFactory.create(
                badgeType = MISSION_PREVIOUSLY_VIEWED,
                textColor = ColorTokenKey.CORE_TEXT_PRIMARY_INVERSE,
                backgroundColor = ColorTokenKey.CORE_ICON_PRIMARY,
                dynamicResponsiveBadgeMessage = ResponsiveBadgeText(
                    mobileAndAbove = "Viewed",
                    desktopAndAbove = "Previously viewed",
                ),
            )
        }
    }

    @Test
    fun `does not produce badge for unviewed product`() {
        val result = fetcher.fetch(listOf(unviewedProduct))

        assertThat(result.getValue(unviewedProduct.token)).isEmpty()
    }

    @Test
    fun `returns empty map when retailer is not in scope`() {
        every { layoutRetailerProvider.getIfInScope() } returns null

        val result = fetcher.fetch(listOf(viewedProduct))

        assertThat(result).isEmpty()
    }

    @Test
    fun `returns empty map when retailer has no token`() {
        every { layoutRetailerProvider.getIfInScope() } returns LayoutRetailer(token = null)

        val result = fetcher.fetch(listOf(viewedProduct))

        assertThat(result).isEmpty()
    }

    private fun product(): BadgesService.Product = BadgesService.Product(
        token = Token.generate<PRODUCT>(),
        brandToken = Token.generate<BRAND>(),
        firstPurchasableAt = null,
        isShowroomBrandApparelProduct = null,
        isNewBrand = BrandAge.NOT_NEW,
        taxonomyTypeToken = null,
    )
}
