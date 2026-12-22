package com.faire.product_detail_page.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.proto.data.Brand
import com.faire.proto.data.Retailer
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val INTERNATIONAL_KEY = "pdp.shipping_and_policies.section_header_text.international"
private const val DEFAULT_KEY = "pdp.shipping_and_policies.section_header_text.default"
private const val INTERNATIONAL_TEXT = "Shipping and international policies"
private const val DEFAULT_TEXT = "Shipping and policies"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ShippingSectionHeaderTextProducerTest {
    private val stringTranslator = mockk<StringTranslator>()

    private val producer = ShippingSectionHeaderTextProducer(
        stringTranslator = stringTranslator,
    )

    @BeforeEach
    fun setUp() {
        every { stringTranslator.get(INTERNATIONAL_KEY) } returns INTERNATIONAL_TEXT
        every { stringTranslator.get(DEFAULT_KEY) } returns DEFAULT_TEXT
    }

    @Test
    fun `uses the international header when the retailer country differs from where the brand ships from`() {
        val result = producer.produce(Retailer(country = "CA"), Brand(shipsFromCountry = "US"))

        assertThat(result).isEqualTo(INTERNATIONAL_TEXT)
    }

    @Test
    fun `uses the default header when the retailer country matches where the brand ships from`() {
        val result = producer.produce(Retailer(country = "US"), Brand(shipsFromCountry = "US"))

        assertThat(result).isEqualTo(DEFAULT_TEXT)
    }

    @Test
    fun `uses the default header for a session with no retailer`() {
        val result = producer.produce(null, Brand(shipsFromCountry = "US"))

        assertThat(result).isEqualTo(DEFAULT_TEXT)
    }

    /**
     * `LayoutRetailer.countryCode` is optional, so the reconstructed retailer can reach this producer without a
     * country. That must read as domestic rather than international, matching the logged-out case.
     */
    @Test
    fun `uses the default header when the retailer has no country`() {
        val result = producer.produce(Retailer(country = null), Brand(shipsFromCountry = "US"))

        assertThat(result).isEqualTo(DEFAULT_TEXT)
    }

    @Test
    fun `uses the international header when the brand has no ships-from country`() {
        val result = producer.produce(Retailer(country = "US"), Brand(shipsFromCountry = null))

        assertThat(result).isEqualTo(INTERNATIONAL_TEXT)
    }
}
