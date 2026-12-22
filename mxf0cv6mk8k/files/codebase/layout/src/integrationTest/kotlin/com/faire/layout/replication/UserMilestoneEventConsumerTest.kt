package com.faire.layout.replication

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.USER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbUserMilestoneTable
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
internal class UserMilestoneEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `consuming event creates a user milestone`() {
        val userToken = Token.generate<USER>()
        val createdAt = DateTime(2024, 2, 8, 0, 0)

        eventBus.simulatePublish(
            UserMilestoneEvent(
                version = 1L,
                retailerToken = Token.generate<RETAILER>(),
                retailerMilestone = UserMilestone.RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN,
                userToken = userToken,
                count = 3,
                createdAt = createdAt,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val result = session.createYawnCriteria(DbUserMilestoneTable) { milestones ->
                addEq(milestones.cid.userToken, userToken)
                addEq(milestones.cid.retailerMilestone, UserMilestone.RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN)
            }.uniqueResult()
            assertThat(result).isNotNull()
            assertThat(result!!.count).isEqualTo(3)
            assertThat(result.createdAt).isEqualTo(createdAt)
        }
    }

    @Test
    fun `events with null retailerMilestone are ignored`() {
        val userToken = Token.generate<USER>()
        eventBus.simulatePublish(
            UserMilestoneEvent(
                version = 1L,
                retailerToken = Token.generate<RETAILER>(),
                retailerMilestone = null,
                userToken = userToken,
                count = 1,
                createdAt = DateTime(2024, 2, 8, 0, 0),
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val result = session.createYawnCriteria(DbUserMilestoneTable) { milestones ->
                addEq(milestones.cid.userToken, userToken)
            }.list()
            assertThat(result).isEmpty()
        }
    }

    @Test
    fun `consuming events for same milestone across different users persists all`() {
        val userToken1 = Token.generate<USER>()
        val userToken2 = Token.generate<USER>()
        val createdAt = DateTime(2024, 2, 8, 0, 0)
        val milestone = UserMilestone.RetailerMilestone.INSIDER_BADGE_TOOLTIP_SEEN

        eventBus.simulatePublish(
            UserMilestoneEvent(
                version = 1L,
                retailerToken = Token.generate<RETAILER>(),
                retailerMilestone = milestone,
                userToken = userToken1,
                count = 2,
                createdAt = createdAt,
            ),
        )
        eventBus.simulatePublish(
            UserMilestoneEvent(
                version = 1L,
                retailerToken = Token.generate<RETAILER>(),
                retailerMilestone = milestone,
                userToken = userToken2,
                count = 5,
                createdAt = createdAt,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            val results = session.createYawnCriteria(DbUserMilestoneTable) { milestones ->
                addIn(milestones.cid.userToken, setOf(userToken1, userToken2))
                addEq(milestones.cid.retailerMilestone, milestone)
            }.list()
            assertThat(results).hasSize(2)
            assertThat(results.maxOf { it.count }).isEqualTo(5)
        }
    }
}
