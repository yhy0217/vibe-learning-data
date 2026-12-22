package com.faire.product_detail_page.producers

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.layout.LayoutRetailer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class RetailerCountryProducerTest {

    private val producer = RetailerCountryProducer()

    @Test
    fun `produces resolves the retailer country from its alpha-3 country code`() {
        val retailer = LayoutRetailer(token = "r_retailer", countryCode = "USA")

        assertThat(producer.produces(retailer)).isEqualTo(Country.USA)
    }

    @Test
    fun `produces returns null when there is no retailer`() {
        assertThat(producer.produces(null)).isNull()
    }

    @Test
    fun `produces returns null when the retailer country code is not a known iso code`() {
        val retailer = LayoutRetailer(token = "r_retailer", countryCode = "ZZZ")

        assertThat(producer.produces(retailer)).isNull()
    }
}
