package com.faire.layout.homepage.logged_out

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
internal class TopSellingHomepageProductImageDynamoProviderTest : LoggedOutHomepageCarouselComponentTestBase() {
    @MiskTestModule
    private val module = LoggedOutHomepageCarouselTestModule

    @BeforeEach
    fun setUp() {
        seedDynamo(mapOf())
    }

    @Test
    fun `returns empty list for non-existent geo paths`() {
        val result = topSellingHomepageProductImageDynamoProvider.query(setOf("NON_EXISTENT"))

        assertThat(result).hasSize(1)
        assertThat(result["NON_EXISTENT"]).isEmpty()
    }

    @Test
    fun `handles empty geo path set`() {
        val result = topSellingHomepageProductImageDynamoProvider.query(setOf())

        assertThat(result).isEmpty()
    }

    @Test
    fun `results are sorted by rank even when inserted out of order`() {
        val image1 = TopSellingProductImage("product_rank_1", "https://example.com/image1.jpg")
        val image2 = TopSellingProductImage("product_rank_2", "https://example.com/image2.jpg")
        val image3 = TopSellingProductImage("product_rank_3", "https://example.com/image3.jpg")

        topSellingHomepageProductImageDynamoProvider.putItem("US" to 3, image3)
        topSellingHomepageProductImageDynamoProvider.putItem("US" to 1, image1)
        topSellingHomepageProductImageDynamoProvider.putItem("US" to 2, image2)

        val result = topSellingHomepageProductImageDynamoProvider.query(setOf("US"))["US"]

        assertThat(result).containsExactly(image1, image2, image3)
    }

    @Test
    fun `can query multiple geo paths at once including missing ones`() {
        val usImage1 = TopSellingProductImage("product_123", "https://example.com/image1.jpg")
        val usImage2 = TopSellingProductImage("product_456", "https://example.com/image2.jpg")
        val caImage = TopSellingProductImage("product_789", "https://example.com/image3.jpg")

        topSellingHomepageProductImageDynamoProvider.putItem("US" to 1, usImage1)
        topSellingHomepageProductImageDynamoProvider.putItem("US" to 2, usImage2)
        topSellingHomepageProductImageDynamoProvider.putItem("CA" to 1, caImage)

        val result = topSellingHomepageProductImageDynamoProvider.query(setOf("US", "CA", "NON_EXISTENT"))

        assertThat(result).hasSize(3)
        assertThat(result["US"]).containsExactly(usImage1, usImage2)
        assertThat(result["CA"]).containsExactly(caImage)
        assertThat(result["NON_EXISTENT"]).isEmpty()
    }
}
