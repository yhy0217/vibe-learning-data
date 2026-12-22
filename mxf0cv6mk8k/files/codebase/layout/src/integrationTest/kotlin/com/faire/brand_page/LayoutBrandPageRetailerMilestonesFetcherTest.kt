package com.faire.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.proto.data.UserMilestone.RetailerMilestone
import com.faire.test.DisableInjectorCache
import com.faire.users.UserMilestoneEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
@DisableInjectorCache
internal class LayoutBrandPageRetailerMilestonesFetcherTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var service: LayoutBrandPageRetailerMilestonesFetcher

    @Inject
    private lateinit var eventBus: TestEventBus

    private val userToken = Token.generate<USER>()
    private val createdAt = DateTime(2026, 9, 1, 12, 0)
    private val relevantMilestones = listOf(
        RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN,
        RetailerMilestone.INSIDER_THRESHOLD_BADGE_TOOLTIP_SEEN,
    )

    @Test
    fun `returns no rows for a user that never hit the milestones`() {
        assertThat(service.getRetailerMilestones(userToken, relevantMilestones)).isEmpty()
    }

    @Test
    fun `returns the user's rows for the requested milestones with their count and creation time`() {
        publish(userToken, RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN, count = 3)
        publish(userToken, RetailerMilestone.INSIDER_THRESHOLD_BADGE_TOOLTIP_SEEN, count = 1)

        val milestones = service.getRetailerMilestones(userToken, relevantMilestones)

        assertThat(milestones.map { it.retailerMilestone }).containsExactlyInAnyOrderElementsOf(relevantMilestones)
        assertThat(milestones.single { it.retailerMilestone == RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN }.count)
            .isEqualTo(3)
        assertThat(milestones.map { it.createdAt }).containsOnly(createdAt.millis)
    }

    @Test
    fun `does not return milestones that were not requested`() {
        publish(userToken, RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN, count = 1)
        publish(userToken, RetailerMilestone.DISMISS_BRAND_SEARCH_ALERT, count = 1)

        val milestones = service.getRetailerMilestones(userToken, relevantMilestones)

        assertThat(milestones.map { it.retailerMilestone }).containsExactly(RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN)
    }

    @Test
    fun `does not return another user's milestones`() {
        publish(Token.generate<USER>(), RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN, count = 1)

        assertThat(service.getRetailerMilestones(userToken, relevantMilestones)).isEmpty()
    }

    private fun publish(userToken: Token<USER>, milestone: RetailerMilestone, count: Long) {
        eventBus.simulatePublish(
            UserMilestoneEvent(
                version = 1L,
                retailerToken = Token.generate<RETAILER>(),
                retailerMilestone = milestone,
                userToken = userToken,
                count = count,
                createdAt = createdAt,
            ),
        )
    }
}
