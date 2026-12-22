package com.faire.carts.producers

import com.faire.carts.CartRetailerFixture
import com.faire.carts.ShippingCostAddressFixture
import com.faire.common.Token
import com.faire.common.TokenType.MEMBERSHIP
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Membership
import com.faire.proto.data.StateOrProvince
import com.faire.retailers.insider.LeanMembership
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INSIDER)
internal class CartsCheckoutInsiderRetailerProducerTest {
    private val producer = CartsCheckoutInsiderRetailerProducer()

    @Test
    fun `maps CartRetailer bestLocation state and memberships into CheckoutInsiderRetailer`() {
        val retailerToken = Token.generate<RETAILER>()
        val membership = LeanMembership(
            token = Token.generate<MEMBERSHIP>(),
            state = Membership.State.ACTIVE,
            active = true,
            type = Membership.Type.SELECT,
            membershipVersion = 2L,
            currentPeriodStartAt = 100L,
            currentPeriodEndAt = 200L,
            createdAt = 50L,
            membershipBenefit = null,
        )
        val cartRetailer = CartRetailerFixture.create(
            token = retailerToken,
            bestLocation = ShippingCostAddressFixture.create(state = StateOrProvince.USA_NY),
            insiderExperimentState = "CA",
            insiderMemberships = listOf(membership),
        )

        val result = producer.produce(cartRetailer)

        with(result.benefitServiceRetailer) {
            assertThat(token).isEqualTo(retailerToken)
            assertThat(stateForInsider).isEqualTo("NY")
            assertThat(latestMembershipState).isEqualTo(Membership.State.ACTIVE)
            assertThat(latestMembershipVersion).isEqualTo(2L)
        }
        assertThat(result.insiderMemberships).containsExactly(membership)
    }

    @Test
    fun `drops non-SELECT memberships so they are never treated as Insider`() {
        val selectMembership = leanMembership(Membership.Type.SELECT)
        val elevateMembership = leanMembership(Membership.Type.ELEVATE)
        val cartRetailer = CartRetailerFixture.create(
            insiderMemberships = listOf(elevateMembership, selectMembership),
        )

        val result = producer.produce(cartRetailer)

        assertThat(result.insiderMemberships).containsExactly(selectMembership)
    }

    private fun leanMembership(type: Membership.Type): LeanMembership {
        return LeanMembership(
            token = Token.generate<MEMBERSHIP>(),
            state = Membership.State.ACTIVE,
            active = true,
            type = type,
            membershipVersion = 1L,
            currentPeriodStartAt = 100L,
            currentPeriodEndAt = 200L,
            createdAt = 50L,
            membershipBenefit = null,
        )
    }
}
