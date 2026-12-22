package com.faire.layout.shipments

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Retailer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class InternationalShippingAndDutiesCountriesTest {
    @Test
    fun `shows international messaging to a retailer outside the US and Canada`() {
        assertThat(InternationalShippingAndDutiesCountries.messagingCountry(Retailer(country = "GBR")))
            .isEqualTo(Country.GBR)
    }

    @Test
    fun `shows no international messaging to a US or Canadian retailer`() {
        assertThat(InternationalShippingAndDutiesCountries.messagingCountry(Retailer(country = "USA"))).isNull()
        assertThat(InternationalShippingAndDutiesCountries.messagingCountry(Retailer(country = "CAN"))).isNull()
    }

    @Test
    fun `shows no international messaging to a retailer without a known country`() {
        assertThat(InternationalShippingAndDutiesCountries.messagingCountry(Retailer(country = null))).isNull()
    }
}
