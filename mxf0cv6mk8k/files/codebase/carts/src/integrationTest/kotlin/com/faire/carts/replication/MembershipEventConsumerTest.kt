package com.faire.carts.replication

import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbMembershipTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.common.Token
import com.faire.common.TokenType.MEMBERSHIP
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Membership
import com.faire.proto.data.MembershipBenefit
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class MembershipEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Test
    fun `upserting membership`() {
        val membershipToken = Token.generate<MEMBERSHIP>()
        val retailerToken = Token.generate<RETAILER>()
        val startAt = clock.currentDateTime()
        val endAt = clock.currentDateTime().plusHours(5)
        val event = testSetupHelper
            .createMembership(
                membershipToken = membershipToken,
                currentPeriodStartAt = startAt,
                currentPeriodEndAt = endAt,
                retailerToken = retailerToken,
            )

        transactor.callPrimaryReadOnly { session ->
            val dbMembership = session.createYawnCriteria(DbMembershipTable) { memberships ->
                addEq(memberships.token, membershipToken)
            }.uniqueResult()!!

            with(dbMembership) {
                assertThat(token).isEqualTo(membershipToken)
                assertThat(type).isEqualTo(Membership.Type.SELECT)
                assertThat(state).isEqualTo(Membership.State.ACTIVE)
                assertThat(membershipVersion).isEqualTo(4L)
                assertThat(sourceVersion).isEqualTo(0L)
                assertThat(currentPeriodStartAt).isEqualTo(startAt)
                assertThat(currentPeriodEndAt).isEqualTo(endAt)
                assertThat(active).isTrue()
                assertThat(localFreeShippingType)
                    .isEqualTo(MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_TYPE_UNKNOWN)
                assertThat(xbFreeShippingType)
                    .isEqualTo(MembershipBenefit.XBFreeShippingType.XB_FREE_SHIPPING_ALL)
                assertThat(freeDutyType).isEqualTo(MembershipBenefit.FreeDutyType.FREE_DUTY_SELECTED)
                assertThat(discountBps).isEqualTo(0L)
                assertThat(retailerToken).isEqualTo(retailerToken)
            }
        }

        testSetupHelper
            .updateMembership(event.token) { event -> event.copy(active = false) }

        transactor.callPrimaryReadOnly { session ->
            val dbMembership = session.createYawnCriteria(DbMembershipTable) { memberships ->
                addEq(memberships.token, membershipToken)
            }.uniqueResult()!!

            with(dbMembership) {
                assertThat(token).isEqualTo(membershipToken)
                assertThat(type).isEqualTo(Membership.Type.SELECT)
                assertThat(state).isEqualTo(Membership.State.ACTIVE)
                assertThat(membershipVersion).isEqualTo(4L)
                assertThat(sourceVersion).isEqualTo(1)
                assertThat(currentPeriodStartAt).isEqualTo(startAt)
                assertThat(currentPeriodEndAt).isEqualTo(endAt)
                assertThat(active).isFalse()
                assertThat(localFreeShippingType)
                    .isEqualTo(MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_TYPE_UNKNOWN)
                assertThat(xbFreeShippingType)
                    .isEqualTo(MembershipBenefit.XBFreeShippingType.XB_FREE_SHIPPING_ALL)
                assertThat(freeDutyType).isEqualTo(MembershipBenefit.FreeDutyType.FREE_DUTY_SELECTED)
                assertThat(discountBps).isEqualTo(0L)
                assertThat(retailerToken).isEqualTo(retailerToken)
            }
        }
    }

    @Test
    fun `a membership without retailer token should not be replicated`() {
        val membershipToken = Token.generate<MEMBERSHIP>()
        val startAt = clock.currentDateTime()
        val endAt = clock.currentDateTime().plusHours(5)
        testSetupHelper
            .createMembership(
                membershipToken = membershipToken,
                currentPeriodStartAt = startAt,
                currentPeriodEndAt = endAt,
            )

        transactor.callPrimaryReadOnly { session ->
            val dbMembership = session.createYawnCriteria(DbMembershipTable) { memberships ->
                addEq(memberships.token, membershipToken)
            }.uniqueResult()
            assertThat(dbMembership).isNull()
        }
    }

    @Test
    fun `replicating a membership publishes a batch upsert flattened retailer job`() {
        val retailerUserTester = retailerUserTesterFactory.create()

        jobPublisher.clearJobs<BatchUpsertDbRetailerFlattenedJob>()

        testSetupHelper.createMembership(retailerToken = retailerUserTester.retailerToken)

        assertThat(jobPublisher.publishedJobs<BatchUpsertDbRetailerFlattenedJob>().single().retailerTokens)
            .containsExactly(retailerUserTester.retailerToken)
    }
}
