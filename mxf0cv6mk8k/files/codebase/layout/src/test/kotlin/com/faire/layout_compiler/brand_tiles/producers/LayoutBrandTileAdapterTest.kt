package com.faire.layout_compiler.brand_tiles.producers

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.cache.WireCache
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.RpcBrand
import com.faire.layout.persistence.DbBrand
import com.faire.layout_compiler.ComponentDisplayPage
import com.faire.proto.data.BrandTile
import com.faire.proto.layout.LayoutBrand
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_TILE)
internal class LayoutBrandTileAdapterTest {
    private val layoutBrandTileProducerGraph = mockk<LayoutBrandTileProducerGraph>()
    private val wireCache = mockk<WireCache>()

    private lateinit var adapter: LayoutBrandTileAdapter

    private val brandToken1 = "b_test_brand_1".toToken<BRAND>()
    private val brandToken2 = "b_test_brand_2".toToken<BRAND>()

    @BeforeEach
    fun setup() {
        adapter = LayoutBrandTileAdapter(layoutBrandTileProducerGraph, wireCache)
    }

    @Test
    fun `toBrandTiles uses impressionId from RpcBrand when non-null`() {
        val rpcImpressionId1 = "rpc-impression-id-1"
        val rpcImpressionId2 = "rpc-impression-id-2"
        val generatedImpressionId1 = "generated-impression-id-1"
        val generatedImpressionId2 = "generated-impression-id-2"

        val rpcBrands = listOf(
            RpcBrand(token = brandToken1, impressionId = rpcImpressionId1),
            RpcBrand(token = brandToken2, impressionId = rpcImpressionId2),
        )

        val layoutBrands = mapOf(
            brandToken1 to LayoutBrand(token = brandToken1.id, name = "Brand 1"),
            brandToken2 to LayoutBrand(token = brandToken2.id, name = "Brand 2"),
        )

        val producerBrandTiles = mapOf(
            brandToken1 to BrandTile(token = brandToken1.id, impressionId = generatedImpressionId1),
            brandToken2 to BrandTile(token = brandToken2.id, impressionId = generatedImpressionId2),
        )

        every {
            wireCache.getEntitiesBatchedString(
                DbBrand.WIRE_CACHE_NAME,
                DbBrand::class.java,
                LayoutBrand.ADAPTER,
                any<List<String>>(),
            )
        } returns layoutBrands.mapKeys { it.key.id }

        every {
            layoutBrandTileProducerGraph.produce(
                brands = any(),
                brandTokens = setOf(brandToken1, brandToken2),
                shouldComputeBrandRatings = true,
                containerStyle = BrandTile.ContainerStyle.DEFAULT,
                displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
            )
        } returns producerBrandTiles

        val result = adapter.toBrandTiles(rpcBrands, displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN)

        assertThat(result).hasSize(2)
        assertThat(result[brandToken1]?.impressionId).isEqualTo(rpcImpressionId1)
        assertThat(result[brandToken2]?.impressionId).isEqualTo(rpcImpressionId2)
    }

    @Test
    fun `toBrandTiles uses generated impressionId when RpcBrand impressionId is null`() {
        val generatedImpressionId1 = "generated-impression-id-1"
        val generatedImpressionId2 = "generated-impression-id-2"

        val rpcBrands = listOf(
            RpcBrand(token = brandToken1, impressionId = null),
            RpcBrand(token = brandToken2, impressionId = null),
        )

        val layoutBrands = mapOf(
            brandToken1 to LayoutBrand(token = brandToken1.id, name = "Brand 1"),
            brandToken2 to LayoutBrand(token = brandToken2.id, name = "Brand 2"),
        )

        val producerBrandTiles = mapOf(
            brandToken1 to BrandTile(token = brandToken1.id, impressionId = generatedImpressionId1),
            brandToken2 to BrandTile(token = brandToken2.id, impressionId = generatedImpressionId2),
        )

        every {
            wireCache.getEntitiesBatchedString(
                DbBrand.WIRE_CACHE_NAME,
                DbBrand::class.java,
                LayoutBrand.ADAPTER,
                any<List<String>>(),
            )
        } returns layoutBrands.mapKeys { it.key.id }

        every {
            layoutBrandTileProducerGraph.produce(
                brands = any(),
                brandTokens = setOf(brandToken1, brandToken2),
                shouldComputeBrandRatings = true,
                containerStyle = BrandTile.ContainerStyle.DEFAULT,
                displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
            )
        } returns producerBrandTiles

        val result = adapter.toBrandTiles(rpcBrands, displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN)

        assertThat(result).hasSize(2)
        assertThat(result[brandToken1]?.impressionId).isEqualTo(generatedImpressionId1)
        assertThat(result[brandToken2]?.impressionId).isEqualTo(generatedImpressionId2)
    }

    @Test
    fun `toBrandTiles handles mixed impressionIds correctly`() {
        val rpcImpressionId1 = "rpc-impression-id-1"
        val generatedImpressionId1 = "generated-impression-id-1"
        val generatedImpressionId2 = "generated-impression-id-2"

        val rpcBrands = listOf(
            RpcBrand(token = brandToken1, impressionId = rpcImpressionId1),
            RpcBrand(token = brandToken2, impressionId = null),
        )

        val layoutBrands = mapOf(
            brandToken1 to LayoutBrand(token = brandToken1.id, name = "Brand 1"),
            brandToken2 to LayoutBrand(token = brandToken2.id, name = "Brand 2"),
        )

        val producerBrandTiles = mapOf(
            brandToken1 to BrandTile(token = brandToken1.id, impressionId = generatedImpressionId1),
            brandToken2 to BrandTile(token = brandToken2.id, impressionId = generatedImpressionId2),
        )

        every {
            wireCache.getEntitiesBatchedString(
                DbBrand.WIRE_CACHE_NAME,
                DbBrand::class.java,
                LayoutBrand.ADAPTER,
                any<List<String>>(),
            )
        } returns layoutBrands.mapKeys { it.key.id }

        every {
            layoutBrandTileProducerGraph.produce(
                brands = any(),
                brandTokens = setOf(brandToken1, brandToken2),
                shouldComputeBrandRatings = true,
                containerStyle = BrandTile.ContainerStyle.DEFAULT,
                displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN,
            )
        } returns producerBrandTiles

        val result = adapter.toBrandTiles(rpcBrands, displayPage = ComponentDisplayPage.DISPLAY_PAGE_UNKNOWN)

        assertThat(result).hasSize(2)
        assertThat(result[brandToken1]?.impressionId).isEqualTo(rpcImpressionId1)
        assertThat(result[brandToken2]?.impressionId).isEqualTo(generatedImpressionId2)
    }
}
