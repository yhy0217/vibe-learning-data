package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbRetailerMilestoneTable
import com.faire.layout.persistence.RetailerMilestoneQueries
import com.faire.layout.retailers.RetailerMilestoneDataLoader
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.UserMilestone
import com.faire.users.UserMilestoneEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class RetailerMilestoneEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var layoutRetailerMilestoneDataLoader: RetailerMilestoneDataLoader

    @Test
    fun `only allowed milestones sync`() {
        val retailerToken = Token.generate<RETAILER>()

        eventBus.simulatePublish(
            UserMilestoneEvent(
                version = 1L,
                retailerToken = retailerToken,
                retailerMilestone = UserMilestone.RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN,
                userToken = Token.generate(),
                count = 1,
                createdAt = DateTime(2024, 2, 8, 0, 0),
            ),
        )
        eventBus.simulatePublish(
            UserMilestoneEvent(
                version = 1L,
                retailerToken = retailerToken,
                retailerMilestone = UserMilestone.RetailerMilestone.HAS_SEEN_INVENTORY_LEVEL_TOOLTIP,
                userToken = Token.generate(),
                count = 1,
                createdAt = DateTime(2024, 2, 8, 0, 0),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val hasAllowedRetailerMilestone = RetailerMilestoneQueries.hasRetailerMilestone(
                session,
                retailerToken,
                UserMilestone.RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN,
            )
            assertThat(hasAllowedRetailerMilestone).isTrue()

            val hasDisallowedRetailerMilestone = RetailerMilestoneQueries.hasRetailerMilestone(
                session,
                retailerToken,
                UserMilestone.RetailerMilestone.HAS_SEEN_INVENTORY_LEVEL_TOOLTIP,
            )
            assertThat(hasDisallowedRetailerMilestone).isFalse()
        }
    }

    @Test
    fun `events with no retailers are noop`() {
        val rowCountBefore = transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                createYawnCriteria(DbRetailerMilestoneTable).rowCount()
            }
        }

        eventBus.simulatePublish(
            UserMilestoneEvent(
                version = 1L,
                retailerToken = null,
                retailerMilestone = UserMilestone.RetailerMilestone.BRAND_LOCATION_FILTER_SEEN,
                userToken = Token.generate(),
                count = 1,
                createdAt = DateTime(2024, 2, 8, 0, 0),
            ),
        )

        val rowCountAfter = transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                createYawnCriteria(DbRetailerMilestoneTable).rowCount()
            }
        }

        assertThat(rowCountBefore).isEqualTo(rowCountAfter)
    }

    @Test
    fun `RetailerMilestoneDataLoader works correctly`() {
        val retailerToken = Token.generate<RETAILER>()
        val retailerToken2 = Token.generate<RETAILER>()
        val milestones = listOf(
            UserMilestone.RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN,
            UserMilestone.RetailerMilestone.BRAND_LOCATION_FILTER_SEEN, // Not in [LayoutMilestones.ALLOWED_MILESTONES]
        )

        milestones.map { milestone ->
            eventBus.simulatePublish(
                UserMilestoneEvent(
                    version = 1L,
                    retailerToken = retailerToken,
                    retailerMilestone = milestone,
                    userToken = Token.generate(),
                    count = 1,
                    createdAt = DateTime(2024, 2, 8, 0, 0),
                    countUpdatedAt = DateTime(2025, 2, 8, 0, 0),
                ),
            )
        }
        eventBus.simulatePublish(
            UserMilestoneEvent(
                version = 1L,
                retailerToken = retailerToken2,
                retailerMilestone = UserMilestone.RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN,
                userToken = Token.generate(),
                count = 1,
                createdAt = DateTime(2024, 2, 8, 0, 0),
                countUpdatedAt = DateTime(2025, 2, 8, 0, 0),
            ),
        )

        // Not in [LayoutMilestones.ALLOWED_MILESTONES]
        assertThat(
            layoutRetailerMilestoneDataLoader.getRetailerMilestone(
                retailerToken,
                UserMilestone.RetailerMilestone.BRAND_LOCATION_FILTER_SEEN,
            ),
        ).isNull()

        assertThat(
            layoutRetailerMilestoneDataLoader.getRetailerMilestone(
                retailerToken2,
                UserMilestone.RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN,
            ),
        ).isEqualTo(
            RetailerMilestoneDataLoader.RetailerMilestoneData(
                retailerMilestone = UserMilestone.RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN,
                createdAt = DateTime(2024, 2, 8, 0, 0),
                countUpdatedAt = DateTime(2025, 2, 8, 0, 0),
                count = 1,
            ),
        )
    }

    @Test
    fun `image carousel hint seen count milestones sync and are readable from data loader`() {
        val retailerToken = Token.generate<RETAILER>()

        eventBus.simulatePublish(
            UserMilestoneEvent(
                version = 1L,
                retailerToken = retailerToken,
                retailerMilestone = UserMilestone.RetailerMilestone.PRODUCT_TILE_IMAGE_CAROUSEL_HINT_WEB_SEEN_COUNT,
                userToken = Token.generate(),
                count = 12,
                createdAt = DateTime(2024, 2, 8, 0, 0),
                countUpdatedAt = DateTime(2025, 2, 8, 0, 0),
            ),
        )

        assertThat(
            layoutRetailerMilestoneDataLoader.getRetailerMilestone(
                retailerToken,
                UserMilestone.RetailerMilestone.PRODUCT_TILE_IMAGE_CAROUSEL_HINT_WEB_SEEN_COUNT,
            ),
        ).isEqualTo(
            RetailerMilestoneDataLoader.RetailerMilestoneData(
                retailerMilestone = UserMilestone.RetailerMilestone.PRODUCT_TILE_IMAGE_CAROUSEL_HINT_WEB_SEEN_COUNT,
                createdAt = DateTime(2024, 2, 8, 0, 0),
                countUpdatedAt = DateTime(2025, 2, 8, 0, 0),
                count = 12,
            ),
        )
    }

    @Test
    fun `find similar education seen count milestones sync and are readable from data loader`() {
        val retailerToken = Token.generate<RETAILER>()

        eventBus.simulatePublish(
            UserMilestoneEvent(
                version = 1L,
                retailerToken = retailerToken,
                retailerMilestone = UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_EDUCATION_APPS_SEEN,
                userToken = Token.generate(),
                count = 2,
                createdAt = DateTime(2024, 2, 8, 0, 0),
                countUpdatedAt = DateTime(2025, 2, 8, 0, 0),
            ),
        )

        assertThat(
            layoutRetailerMilestoneDataLoader.getRetailerMilestone(
                retailerToken,
                UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_EDUCATION_APPS_SEEN,
            ),
        ).isEqualTo(
            RetailerMilestoneDataLoader.RetailerMilestoneData(
                retailerMilestone = UserMilestone.RetailerMilestone.SEARCH_FIND_SIMILAR_EDUCATION_APPS_SEEN,
                createdAt = DateTime(2024, 2, 8, 0, 0),
                countUpdatedAt = DateTime(2025, 2, 8, 0, 0),
                count = 2,
            ),
        )
    }
}
