package com.faire.brand.promos.producers

import com.faire.address.Country
import com.faire.brand.promos.BrandPromoCollectionFilteringServiceRetailer
import com.faire.carts.CartRetailerFixture
import com.faire.common.Token
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Membership
import com.faire.proto.data.MembershipBenefit
import com.faire.retailers.insider.LeanMembership
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CART)
internal class BrandPromoCollectionFilteringServiceRetailerProducerTest {
    private val producer = BrandPromoCollectionFilteringServiceRetailerProducer()

    @Test
    fun `produces returns BrandPromoCollectionFilteringServiceRetailer for non-insider retailer`() {
        val cartRetailer = CartRetailerFixture.create(
            token = "r_test123".toToken(),
            country = Country.USA,
            currencyUnit = CurrencyUnit.USD,
            insiderMemberships = listOf(),
        )

        val result = producer.produces(cartRetailer)

        assertThat(result).isEqualTo(
            BrandPromoCollectionFilteringServiceRetailer(
                token = "r_test123".toToken(),
                country = Country.USA,
                currency = CurrencyUnit.USD,
                isInsiderRetailer = false,
            ),
        )
    }

    @Test
    fun `produces returns BrandPromoCollectionFilteringServiceRetailer for insider retailer`() {
        val insiderMembership = LeanMembership(
            token = Token.generate(),
            membershipVersion = 123L,
            state = Membership.State.ACTIVE,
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
            token = "r_insider123".toToken(),
            country = Country.CAN,
            currencyUnit = CurrencyUnit.CAD,
            insiderMemberships = listOf(insiderMembership),
        )

        val result = producer.produces(cartRetailer)

        assertThat(result).isEqualTo(
            BrandPromoCollectionFilteringServiceRetailer(
                token = "r_insider123".toToken(),
                country = Country.CAN,
                currency = CurrencyUnit.CAD,
                isInsiderRetailer = true,
            ),
        )
    }
}
