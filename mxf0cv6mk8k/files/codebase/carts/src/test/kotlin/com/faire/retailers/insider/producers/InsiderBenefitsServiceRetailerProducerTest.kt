package com.faire.retailers.insider.producers

import com.faire.address.AddressFixtures
import com.faire.carts.CartRetailerFixture
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Membership
import com.faire.proto.data.Membership.State
import com.faire.proto.data.MembershipBenefit
import com.faire.retailers.insider.LeanMembership
import com.faire.shipments.data.ShippingCostAddressData
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class InsiderBenefitsServiceRetailerProducerTest {
    private val producer = InsiderBenefitsServiceRetailerProducer()

    @Test
    fun `produces returns InsiderBenefitServiceRetailer when given valid CartRetailer`() {
        val cartRetailer = CartRetailerFixture.create()

        with(producer.produces(cartRetailer)!!) {
            assertThat(token).isEqualTo(cartRetailer.token)
            assertThat(country).isEqualTo(cartRetailer.country.iso3166alpha3.name)
            assertThat(shippingCountry).isEqualTo(cartRetailer.shippingCountry?.name)
            assertThat(stateForInsider).isNull()
            assertThat(latestMembershipVersion).isNull()
            assertThat(latestMembershipState).isNull()
            assertThat(latestMembershipFreeShippingAll).isFalse()
        }
    }

    @Test
    fun `produces returns InsiderBenefitServiceRetailer with latest membership data`() {
        val leanMembership = LeanMembership(
            token = Token.generate(),
            membershipVersion = 123L,
            state = State.ACTIVE,
            createdAt = 1234567890L,
            currentPeriodStartAt = 1234567890L,
            currentPeriodEndAt = 1234567890L,
            active = true,
            type = Membership.Type.SELECT,
            membershipBenefit = MembershipBenefit(
                localFreeShippingType = MembershipBenefit.LocalFreeShippingType.LOCAL_FREE_SHIPPING_ALL,
                xbFreeShippingType = MembershipBenefit.XBFreeShippingType.XB_FREE_SHIPPING_ALL,
            ),
        )
        val cartRetailer = CartRetailerFixture.create(
            insiderMemberships = listOf(leanMembership),
            bestLocation = ShippingCostAddressData.fromAddress(AddressFixtures.USA_ADDRESS),
        )

        with(producer.produces(cartRetailer)!!) {
            assertThat(token).isEqualTo(cartRetailer.token)
            assertThat(country).isEqualTo(cartRetailer.country.iso3166alpha3.name)
            assertThat(shippingCountry).isEqualTo(cartRetailer.shippingCountry?.name)
            assertThat(stateForInsider).isEqualTo(cartRetailer.bestLocation?.state?.name)
            assertThat(latestMembershipVersion).isEqualTo(123L)
            assertThat(latestMembershipState).isEqualTo(State.ACTIVE)
            assertThat(latestMembershipFreeShippingAll).isTrue()
        }
    }

    @Test
    fun `produces returns InsiderBenefitServiceRetailer with null membership data when no memberships`() {
        val cartRetailer = CartRetailerFixture.create(insiderMemberships = listOf())

        with(producer.produces(cartRetailer)!!) {
            assertThat(latestMembershipVersion).isNull()
            assertThat(latestMembershipState).isNull()
            assertThat(latestMembershipFreeShippingAll).isFalse()
        }
    }

    @Test
    fun `produces uses insiderExperimentState when bestLocation state is null`() {
        val cartRetailer = CartRetailerFixture.create(
            bestLocation = null,
            insiderExperimentState = "test_experiment_state",
        )

        assertThat(producer.produces(cartRetailer)!!.stateForInsider).isEqualTo("test_experiment_state")
    }
}
