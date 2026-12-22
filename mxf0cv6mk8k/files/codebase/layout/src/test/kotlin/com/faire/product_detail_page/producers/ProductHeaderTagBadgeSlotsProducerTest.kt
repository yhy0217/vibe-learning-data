package com.faire.product_detail_page.producers

import com.faire.badges.BadgesService
import com.faire.badges.toBadgeServiceProduct
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_ATF_260810
import com.faire.pdp.producers.ProductHeaderTagBadgeSections.DEMAND_SIGNAL_BADGE_TYPES
import com.faire.proto.badges.Badge
import com.faire.proto.badges.BadgeList
import com.faire.proto.data.LayoutProduct
import com.faire.scope.LegacyRenderingConfig.PRODUCT_DETAILS_PAGE_PRODUCT
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductHeaderTagBadgeSlotsProducerTest {
    private val badgesService = mockk<BadgesService>()
    private val wireCache = mockk<WireCache>()
    private val settings = mockk<Settings>()
    private val sessionData = mockk<RetailerSessionData>()

    private val producer = ProductHeaderTagBadgeSlotsProducer(
        badgesService = badgesService,
        wireCache = wireCache,
        settings = settings,
    )

    private val productToken: Token<PRODUCT> = "p_test_product".toToken()
    private val layoutProduct = LayoutProduct(token = productToken.id, brandToken = "b_test_brand")

    @BeforeEach
    fun setUp() {
        mockkObject(DbProduct.Companion)
        every { settings.get(sessionData, PDP_INFO_HIERARCHY_REDESIGN_ATF_260810) } returns true
        every { wireCache.getProductsByTokens(listOf(productToken)) } returns mapOf(productToken to layoutProduct)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(DbProduct.Companion)
    }

    // Each slot is stubbed on its own badge-type set, so a shared fetch — which would let
    // PREVIOUSLY_ORDERED outrank the demand signals and collapse the two slots into one — leaves the
    // call unstubbed and fails rather than silently returning one badge.
    @Test
    fun `fetches each slot with its own badge types`() {
        val demandSignalBadges = BadgeList(badges = listOf(Badge(priority = 1, type = Badge.BadgeType.NEW_BADGE)))
        val previouslyOrderedBadges = BadgeList(
            badges = listOf(Badge(priority = 2, type = Badge.BadgeType.PREVIOUSLY_ORDERED)),
        )
        stubBadgesOfTypes(DEMAND_SIGNAL_BADGE_TYPES, demandSignalBadges)
        stubBadgesOfTypes(setOf(Badge.BadgeType.PREVIOUSLY_ORDERED), previouslyOrderedBadges)

        val result = producer.produces(productToken, sessionData)

        assertThat(result.demandSignals).isEqualTo(demandSignalBadges)
        assertThat(result.previouslyOrdered).isEqualTo(previouslyOrderedBadges)
    }

    @Test
    fun `produces no slots when the session has no retailer`() {
        val visitorSessionData = mockk<SessionData>()
        every { visitorSessionData.retailerToken } returns null

        assertThat(producer.produces(productToken, visitorSessionData))
            .isEqualTo(ProductHeaderTagBadgeSlots.EMPTY)
    }

    @Test
    fun `produces no slots when the above-the-fold redesign is off`() {
        every { settings.get(sessionData, PDP_INFO_HIERARCHY_REDESIGN_ATF_260810) } returns false

        assertThat(producer.produces(productToken, sessionData)).isEqualTo(ProductHeaderTagBadgeSlots.EMPTY)
    }

    @Test
    fun `produces no slots when the product is absent from the wire cache`() {
        every { wireCache.getProductsByTokens(listOf(productToken)) } returns mapOf()

        assertThat(producer.produces(productToken, sessionData)).isEqualTo(ProductHeaderTagBadgeSlots.EMPTY)
    }

    @Test
    fun `produces an empty slot when the badges service omits the product`() {
        stubBadgesOfTypes(DEMAND_SIGNAL_BADGE_TYPES, badgeList = null)
        stubBadgesOfTypes(setOf(Badge.BadgeType.PREVIOUSLY_ORDERED), badgeList = null)

        val result = producer.produces(productToken, sessionData)

        assertThat(result.demandSignals).isNull()
        assertThat(result.previouslyOrdered).isNull()
    }

    private fun stubBadgesOfTypes(badgeTypes: Set<Badge.BadgeType>, badgeList: BadgeList?) {
        val badgesByProductToken: Map<String, BadgeList> = when (badgeList) {
            null -> mapOf()
            else -> mapOf(productToken.id to badgeList)
        }

        every {
            badgesService.getBadgesForProductsOfTypes(
                products = listOf(layoutProduct.toBadgeServiceProduct()),
                renderingConfig = PRODUCT_DETAILS_PAGE_PRODUCT,
                badgeTypes = badgeTypes,
            )
        } returns badgesByProductToken
    }
}
