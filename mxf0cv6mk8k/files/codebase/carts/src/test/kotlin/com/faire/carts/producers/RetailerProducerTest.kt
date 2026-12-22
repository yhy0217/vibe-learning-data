package com.faire.carts.producers

import com.faire.address.Country
import com.faire.carts.CartRetailerFixture
import com.faire.common.Token
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Membership
import com.faire.proto.data.StateOrProvince
import com.faire.retailers.insider.LeanMembership
import com.faire.taxes.CoreTaxInformationGenerator
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class RetailerProducerTest {
    private val producer = RetailerProducer()

    @Test
    fun `produces Retailer proto from CartRetailer`() {
        val cartRetailer = CartRetailerFixture.create(
            shippingCountry = Country.USA,
            shippingStateOrProvince = StateOrProvince.USA_NY,
            addressCountry = Country.CAN,
            addressStateOrProvince = StateOrProvince.CAN_ON,
            insiderMemberships = listOf(
                LeanMembership(
                    token = Token.generate(),
                    state = Membership.State.ACTIVE,
                    active = true,
                    type = Membership.Type.SELECT,
                    membershipVersion = 5,
                    currentPeriodStartAt = 0,
                    currentPeriodEndAt = 0,
                    createdAt = 0,
                    membershipBenefit = null,
                ),
            ),
        )
        val result = producer.produce(cartRetailer)

        assertThat(result.token).isEqualTo(cartRetailer.token.toString())
        assertThat(result.country).isEqualTo("USA")
        assertThat(result.defaultShippingAddress?.active).isTrue()
        assertThat(result.defaultShippingAddress?.country).isEqualTo("USA")
        assertThat(result.defaultShippingAddress?.state).isEqualTo("NY")
        assertThat(result.defaultShippingAddress?.stateOrProvince).isEqualTo(StateOrProvince.USA_NY)
        assertThat(result.address?.active).isTrue()
        assertThat(result.address?.country).isEqualTo("CAN")
        assertThat(result.address?.state).isEqualTo("ON")
        assertThat(result.address?.stateOrProvince).isEqualTo(StateOrProvince.CAN_ON)
        assertThat(result.memberships).hasSize(1)
        assertThat(result.memberships.first().type).isEqualTo(Membership.Type.SELECT)
        assertThat(result.memberships.first().active).isTrue()
    }

    @Test
    fun `retailer tax information resolves the shipping address, not the business address, when they differ`() {
        val cartRetailer = CartRetailerFixture.create(
            country = Country.USA,
            shippingCountry = Country.USA,
            shippingStateOrProvince = StateOrProvince.USA_NY,
            addressCountry = Country.CAN,
            addressStateOrProvince = StateOrProvince.CAN_ON,
        )
        val result = producer.produce(cartRetailer)

        val retailerTaxInformation = CoreTaxInformationGenerator.getRetailerTaxInformation(result)

        assertThat(retailerTaxInformation?.taxableCountry).isEqualTo(Country.USA)
        assertThat(retailerTaxInformation?.shipToAddress?.country).isEqualTo("USA")
        assertThat(retailerTaxInformation?.shipToAddress?.stateOrProvince).isEqualTo(StateOrProvince.USA_NY)
    }
}
