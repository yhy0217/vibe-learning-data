package com.faire.search_suggestions.producers.typeahead

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.proto.layout.LayoutBrand
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
internal class BrandNewProductsCountProducerTest {

    private val fetcher = mockk<BrandNewProductsCountFetcher>()
    private val sessionData = mockk<RetailerSessionData>()
    private val producer = BrandNewProductsCountProducer(fetcher)

    @Test
    fun `returns empty counts when needsBrandMetadata is false`() {
        val brand1 = "b_brand1".toToken<BRAND>()
        val brands = mapOf(brand1 to LayoutBrand(token = "b_brand1", name = "Brand One"))

        val result = producer.produce(
            sessionData,
            brands,
            needsBrandMetadata = false,
        )

        assertThat(result.counts).isEmpty()
    }

    @Test
    fun `returns empty counts when session data is null`() {
        val result = producer.produce(
            sessionData = null,
            brands = mapOf(),
            needsBrandMetadata = true,
        )

        assertThat(result.counts).isEmpty()
    }

    @Test
    fun `returns empty counts when there are no brands`() {
        val result = producer.produce(
            sessionData,
            mapOf(),
            needsBrandMetadata = true,
        )

        assertThat(result.counts).isEmpty()
    }

    @Test
    fun `fetches fixed 30-day counts for suggested brands`() {
        val brand1 = "b_brand1".toToken<BRAND>()
        val brand2 = "b_brand2".toToken<BRAND>()
        val brands = mapOf(
            brand1 to LayoutBrand(token = "b_brand1", name = "Brand One"),
            brand2 to LayoutBrand(token = "b_brand2", name = "Brand Two"),
        )
        every {
            fetcher.getNewProductsCountsFixed30Days(setOf(brand1, brand2))
        } returns mapOf(brand1 to 5L, brand2 to 12L)

        val result = producer.produce(
            sessionData,
            brands,
            needsBrandMetadata = true,
        )

        assertThat(result.counts).containsEntry(brand1, 5L).containsEntry(brand2, 12L)
    }
}
