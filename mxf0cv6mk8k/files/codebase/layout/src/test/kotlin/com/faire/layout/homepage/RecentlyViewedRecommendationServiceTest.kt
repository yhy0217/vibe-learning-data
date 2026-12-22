package com.faire.layout.homepage

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.inference.features.LastKVisitedProduct
import com.faire.inference.features.LastKVisitedProductsFetcher
import com.faire.layout.LayoutHomeFeedSettings.HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022
import com.faire.layout.search.RecentlyViewedProductTokenFetcher
import com.faire.layout.translator.LayoutElementTranslator
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage
import com.faire.proto.data.LayoutElement.Type.PRODUCT_TILE_CAROUSEL
import com.faire.proto.data.SeeMoreRecommenderType
import com.faire.settings.Settings
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.LOGGED_IN_HOMEPAGE)
internal class RecentlyViewedRecommendationServiceTest {
    @get:Rule val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val layoutElementTranslator = mockk<LayoutElementTranslator>(relaxed = true)
    private val layoutRecommenderUtils = mockk<LayoutRecommenderUtils>()
    private val seeMoreLayoutRecommenderUtils = mockk<SeeMoreLayoutRecommenderUtils>()
    private val recentlyViewedProductTokenFetcher = mockk<RecentlyViewedProductTokenFetcher>()
    private val lastKVisitedProductsFetcher = mockk<LastKVisitedProductsFetcher>()
    private val settings = mockk<Settings>()

    private val retailerToken: Token<RETAILER> = "r_test".toToken()
    private val retailerSessionData = mockk<RetailerSessionData>(relaxed = true)
    private val context = mockk<LayoutCompilerContext>()
    private val sessionData = mockk<SessionData>(relaxed = true)

    private lateinit var service: RecentlyViewedRecommendationService

    @Before
    fun setUp() {
        service = RecentlyViewedRecommendationService(
            layoutElementTranslator = layoutElementTranslator,
            layoutRecommenderUtils = layoutRecommenderUtils,
            seeMoreLayoutRecommenderUtils = seeMoreLayoutRecommenderUtils,
            recentlyViewedProductTokenFetcher = recentlyViewedProductTokenFetcher,
            lastKVisitedProductsFetcher = lastKVisitedProductsFetcher,
            settings = settings,
        )

        every { context.retailerToken } returns retailerToken
        every { context.displayPage } returns DisplayPage.HOMEPAGE
        every { context.isMultiUserRetailer } returns false
        every { context.sessionData } returns sessionData
        every { sessionData.retailerToken } returns null
        every { retailerSessionData.retailerToken } returns retailerToken

        every { seeMoreLayoutRecommenderUtils.getMaxTokensForLayout(any()) } returns 20
        every {
            layoutRecommenderUtils.maybeAdjustLayoutElementForSeeMore(any(), any())
        } answers { firstArg() }
        every {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022)
        } returns false
    }

    @Test
    fun `uses fetched tokens`() {
        val tokens = listOf("p1", "p2", "p3")
        every {
            recentlyViewedProductTokenFetcher.getRecentlyViewedProducts(
                retailerToken = retailerToken,
                offlineRetrievedProductTokens = tokens,
                maxTokens = 20,
            )
        } returns tokens

        val layoutElement = LayoutElement(tokens = tokens)
        val updated = service.getRecentlyViewedCarousel(context, layoutElement)

        assertThat(updated).isNotNull()
        assertThat(updated!!.tokens).containsExactlyElementsOf(tokens)
        assertThat(updated.type).isEqualTo(PRODUCT_TILE_CAROUSEL)
        verify(exactly = 0) { lastKVisitedProductsFetcher.getLastKVisited(any(), any(), any()) }
        verify(exactly = 0) {
            settings.getAndRecordAssignment(any<RetailerSessionData>(), HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022)
        }
    }

    @Test
    fun `preserves existing layoutElementDataAssignSettingsOnClientView`() {
        val tokens = listOf("p1", "p2", "p3")
        every {
            recentlyViewedProductTokenFetcher.getRecentlyViewedProducts(any(), any(), any())
        } returns tokens

        val layoutElement = LayoutElement(
            tokens = tokens,
            layoutElementDataAssignSettingsOnClientView = listOf("SOME_OTHER_SETTING"),
        )
        val updated = service.getRecentlyViewedCarousel(context, layoutElement)

        assertThat(updated).isNotNull()
        assertThat(updated!!.layoutElementDataAssignSettingsOnClientView).containsExactly("SOME_OTHER_SETTING")
    }

    @Test
    fun `returns null when fewer than 3 tokens`() {
        every {
            recentlyViewedProductTokenFetcher.getRecentlyViewedProducts(any(), any(), any())
        } returns listOf("p1", "p2")

        val updated = service.getRecentlyViewedCarousel(context, LayoutElement(tokens = listOf("p1", "p2")))

        assertThat(updated).isNull()
    }

    @Test
    fun `multi-user retailer - mainText is overridden`() {
        every { context.isMultiUserRetailer } returns true
        every { layoutElementTranslator.get("layout.recently_viewed.multi_users_retailer_title") } returns
            "Your team's recently viewed"
        val tokens = listOf("p1", "p2", "p3")
        every {
            recentlyViewedProductTokenFetcher.getRecentlyViewedProducts(any(), any(), any())
        } returns tokens
        every {
            layoutRecommenderUtils.maybeAdjustLayoutElementForSeeMore(any(), SeeMoreRecommenderType.RECENTLY_VIEWED)
        } answers { firstArg() }

        val updated = service.getRecentlyViewedCarousel(context, LayoutElement(tokens = tokens))

        assertThat(updated).isNotNull()
        assertThat(updated!!.mainText).isEqualTo("Your team's recently viewed")
    }

    @Test
    fun `resolveCarousel returns Show with fetched tokens when threshold is met`() {
        val tokens = listOf("p1", "p2", "p3", "p4")
        every {
            recentlyViewedProductTokenFetcher.getRecentlyViewedProducts(any(), any(), any())
        } returns tokens

        val carousel = service.resolveCarousel(
            retailerToken = retailerToken,
            offlineRetrievedProductTokens = tokens,
            maxTokens = 20,
        )

        assertThat(carousel).isNotNull()
        assertThat(carousel!!.tokens).containsExactlyElementsOf(tokens)
        verify(exactly = 0) { lastKVisitedProductsFetcher.getLastKVisited(any(), any(), any()) }
    }

    @Test
    fun `resolveCarousel returns null when below threshold`() {
        every {
            recentlyViewedProductTokenFetcher.getRecentlyViewedProducts(any(), any(), any())
        } returns listOf("p1", "p2")

        val carousel = service.resolveCarousel(
            retailerToken = retailerToken,
            offlineRetrievedProductTokens = listOf("p1", "p2"),
            maxTokens = 20,
        )

        assertThat(carousel).isNull()
    }

    @Test
    fun `control with session records assignment and uses click non-features`() {
        val tokens = listOf("p1", "p2", "p3")
        every {
            recentlyViewedProductTokenFetcher.getRecentlyViewedProducts(any(), any(), any())
        } returns tokens

        val carousel = service.resolveCarousel(
            retailerToken = retailerToken,
            offlineRetrievedProductTokens = tokens,
            maxTokens = 20,
            retailerSessionData = retailerSessionData,
        )

        assertThat(carousel).isNotNull()
        assertThat(carousel!!.tokens).containsExactlyElementsOf(tokens)
        verify {
            settings.getAndRecordAssignment(retailerSessionData, HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022)
        }
        verify(exactly = 0) { lastKVisitedProductsFetcher.getLastKVisited(any(), any(), any()) }
        verify(exactly = 0) {
            recentlyViewedProductTokenFetcher.getRecentlyViewedProductsFromVisits(any(), any(), any(), any())
        }
    }

    @Test
    fun `treatment uses last-K visits then existing merge`() {
        val tokens = listOf("p_visit", "p2", "p3")
        val visitMillis = DateTime(2026, 10, 22, 12, 0, 0).millis
        every {
            settings.getAndRecordAssignment(retailerSessionData, HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022)
        } returns true
        every {
            lastKVisitedProductsFetcher.getLastKVisited(retailerToken, 100, any())
        } returns listOf(LastKVisitedProduct("p_visit", visitMillis))
        every {
            recentlyViewedProductTokenFetcher.getRecentlyViewedProductsFromVisits(any(), any(), any(), any())
        } returns tokens

        val carousel = service.resolveCarousel(
            retailerToken = retailerToken,
            offlineRetrievedProductTokens = tokens,
            maxTokens = 20,
            retailerSessionData = retailerSessionData,
        )

        assertThat(carousel).isNotNull()
        assertThat(carousel!!.tokens).containsExactlyElementsOf(tokens)
        verify {
            recentlyViewedProductTokenFetcher.getRecentlyViewedProductsFromVisits(
                retailerToken = retailerToken,
                visitedProductsWithTime = listOf("p_visit" to DateTime(visitMillis)),
                offlineRetrievedProductTokens = tokens,
                maxTokens = 20,
            )
        }
        verify {
            lastKVisitedProductsFetcher.getLastKVisited(
                retailerToken = retailerToken,
                k = 100,
                maxAgeDays = LastKVisitedProductsFetcher.DEFAULT_MAX_AGE_DAYS,
            )
        }
        verify(exactly = 0) {
            recentlyViewedProductTokenFetcher.getRecentlyViewedProducts(any(), any(), any())
        }
    }

    @Test
    fun `treatment records assignment even when carousel is hidden`() {
        every {
            settings.getAndRecordAssignment(retailerSessionData, HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022)
        } returns true
        every { lastKVisitedProductsFetcher.getLastKVisited(retailerToken, 100, any()) } returns listOf(
            LastKVisitedProduct("p1", 1L),
        )
        every {
            recentlyViewedProductTokenFetcher.getRecentlyViewedProductsFromVisits(any(), any(), any(), any())
        } returns listOf("p1")

        val carousel = service.resolveCarousel(
            retailerToken = retailerToken,
            offlineRetrievedProductTokens = listOf("p1"),
            maxTokens = 20,
            retailerSessionData = retailerSessionData,
        )

        assertThat(carousel).isNull()
        verify {
            settings.getAndRecordAssignment(retailerSessionData, HOMEPAGE_RECENTLY_VIEWED_LAST_K_VISIT_XP_261022)
        }
    }
}
