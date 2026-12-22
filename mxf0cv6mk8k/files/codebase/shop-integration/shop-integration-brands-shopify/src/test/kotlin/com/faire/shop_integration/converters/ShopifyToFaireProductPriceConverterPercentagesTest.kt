package com.faire.shop_integration.converters

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.math.BigDecimal

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
internal class ShopifyToFaireProductPriceConverterPercentagesTest {
    private val tolerance = BigDecimal("0.0001")

    @Test
    fun `isEquivalentTo should return true when percentages are exactly the same`() {
        val percentages1 = percentages("10.0", "20.0")
        val percentages2 = percentages("10.0", "20.0")
        assertThat(percentages1.isEquivalentTo(percentages2, tolerance)).isTrue()
    }

    @Test
    fun `isEquivalentTo should return true when percentages are within tolerance`() {
        val percentages1 = percentages("10.00005", "20.00005")
        val percentages2 = percentages("10.0", "20.0")
        assertThat(percentages1.isEquivalentTo(percentages2, tolerance)).isTrue()
    }

    @Test
    fun `isEquivalentTo should return true when retail percentage is at tolerance limit`() {
        val percentages1 = percentages("10.00009", "20.0") // Diff is 0.00009, tolerance 0.0001
        val percentages2 = percentages("10.0", "20.0")
        assertThat(percentages1.isEquivalentTo(percentages2, tolerance)).isTrue()
    }

    @Test
    fun `isEquivalentTo should return true when wholesale percentage is at tolerance limit`() {
        val percentages1 = percentages("10.0", "20.00009") // Diff is 0.00009, tolerance 0.0001
        val percentages2 = percentages("10.0", "20.0")
        assertThat(percentages1.isEquivalentTo(percentages2, tolerance)).isTrue()
    }

    @Test
    fun `isEquivalentTo should return false when retail percentage is outside tolerance`() {
        val percentages1 = percentages("10.0002", "20.0") // Diff is 0.0002, tolerance 0.0001
        val percentages2 = percentages("10.0", "20.0")
        assertThat(percentages1.isEquivalentTo(percentages2, tolerance)).isFalse()
    }

    @Test
    fun `isEquivalentTo should return false when wholesale percentage is outside tolerance`() {
        val percentages1 = percentages("10.0", "20.0002") // Diff is 0.0002, tolerance 0.0001
        val percentages2 = percentages("10.0", "20.0")
        assertThat(percentages1.isEquivalentTo(percentages2, tolerance)).isFalse()
    }

    @Test
    fun `isEquivalentTo should return false when both percentages are outside tolerance`() {
        val percentages1 = percentages("10.0002", "20.0002")
        val percentages2 = percentages("10.0", "20.0")
        assertThat(percentages1.isEquivalentTo(percentages2, tolerance)).isFalse()
    }

    @Test
    fun `isEquivalentTo should return true with zero tolerance when percentages are exactly the same`() {
        val percentages1 = percentages("10.0", "20.0")
        val percentages2 = percentages("10.0", "20.0")
        assertThat(percentages1.isEquivalentTo(percentages2, BigDecimal.ZERO)).isTrue()
    }

    @Test
    fun `isEquivalentTo should return false with zero tolerance when percentages are different`() {
        val percentages1 = percentages("10.00001", "20.0")
        val percentages2 = percentages("10.0", "20.0")
        assertThat(percentages1.isEquivalentTo(percentages2, BigDecimal.ZERO)).isFalse()
    }

    @Test
    fun `isEquivalentTo should handle negative differences correctly within tolerance`() {
        val percentages1 = percentages("9.99995", "19.99995") // retail diff -0.00005, wholesale diff -0.00005
        val percentages2 = percentages("10.0", "20.0")
        assertThat(percentages1.isEquivalentTo(percentages2, tolerance)).isTrue()
    }

    @Test
    fun `isEquivalentTo should return false when retail is within tolerance but wholesale is not`() {
        val percentages1 = percentages("10.00005", "20.0002")
        val percentages2 = percentages("10.0", "20.0")
        assertThat(percentages1.isEquivalentTo(percentages2, tolerance)).isFalse()
    }

    @Test
    fun `isEquivalentTo should return false when wholesale is within tolerance but retail is not`() {
        val percentages1 = percentages("10.0002", "20.00005")
        val percentages2 = percentages("10.0", "20.0")
        assertThat(percentages1.isEquivalentTo(percentages2, tolerance)).isFalse()
    }

    private fun percentages(retail: String, wholesale: String): ShopifyToFaireProductPriceConverter.Percentages {
        return ShopifyToFaireProductPriceConverter.Percentages(
            retailPricePercentage = BigDecimal(retail),
            wholesalePricePercentage = BigDecimal(wholesale),
        )
    }
}
