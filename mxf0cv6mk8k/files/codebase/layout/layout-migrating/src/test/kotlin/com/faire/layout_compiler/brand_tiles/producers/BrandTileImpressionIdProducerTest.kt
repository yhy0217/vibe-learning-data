package com.faire.layout_compiler.brand_tiles.producers

import com.faire.common.TokenCharGenerators
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionsRecorder
import com.faire.proto.data.BrandTile
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_TILE)
internal class BrandTileImpressionIdProducerTest {
    private val impressionsRecorder = mockk<ImpressionsRecorder>()
    private val producer = BrandTileImpressionIdProducer(impressionsRecorder)

    @Test
    fun `populates impression IDs on brand tiles if they aren't already present`() {
        // This is a dummy implementation, and does not match the token format of the actual implementation
        every { impressionsRecorder.generateImpressionId(any()) } returns TokenCharGenerators.SECURE.generate(20)

        val brandToken1 = "b_brand1".toToken<BRAND>()
        val brandToken2 = "b_brand2".toToken<BRAND>()

        val brandTileWithoutImpressionId = BrandTile(token = brandToken1.id)
        val impressionId2 = "impression_1"
        val brandTileWithImpressionId = BrandTile(
            token = brandToken2.id,
            impressionId = impressionId2,
        )

        val brandTilesInput = mapOf(
            brandToken1 to brandTileWithoutImpressionId,
            brandToken2 to brandTileWithImpressionId,
        )

        val result = producer.produces(brandTilesInput)

        assertThat(result).hasSize(2)

        // Brand tile that didn't have an impression ID now has one populated
        val brand1ImpressionId = result[brandToken1]?.impressionId
        assertThat(brand1ImpressionId).isNotNull()
        assertThat(brand1ImpressionId).isNotEqualTo(impressionId2)

        // Brand tile that already had an impression ID is not changed
        assertThat(result[brandToken2]?.impressionId).isEqualTo(impressionId2)
    }

    @Test
    fun `returns empty map when input is empty`() {
        val result = producer.produces(mapOf())

        assertThat(result).isEmpty()
    }
}
