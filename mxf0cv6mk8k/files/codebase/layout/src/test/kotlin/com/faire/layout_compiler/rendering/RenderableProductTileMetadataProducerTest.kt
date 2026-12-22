package com.faire.layout_compiler.rendering

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.proto.data.RetrievalAndRankingDebugInfoPerProduct
import com.faire.proto.data.RetrievalSourceInfo
import com.faire.proto.data.RetrievalSourcesInfoPerProduct
import com.faire.proto.tiles.presentation.RenderableProductTileBrandInfoSection
import com.faire.proto.tiles.presentation.RenderableProductTileMetadata
import com.faire.settings.FulfilledByFaireSetting.ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

private val CONTAINER_KEY = ContainerKey("Recommender")
private val OTHER_CONTAINER_KEY = ContainerKey("OtherRecommender")
private const val PRODUCT_TOKEN = "p_1"
private const val BRAND_TOKEN = "b_1"
private const val IMPRESSION_ID = "imp_1"
private const val OTHER_IMPRESSION_ID = "imp_other"

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class RenderableProductTileMetadataProducerTest {
    private val producer = RenderableProductTileMetadataProducer()

    @Test
    fun `produces - sets metadata from each candidate's product, keyed by impression id`() {
        val candidates = listOf(candidate("p_1", "b_1", "imp_1"), candidate("p_2", "b_2", "imp_2"))

        val tiles = mapOf(CONTAINER_KEY to candidates)

        val result = produces(tiles)

        val metadata = result.getValue(CONTAINER_KEY)
        assertThat(metadata.mapValues { (_, section) -> section.productToken })
            .containsExactly(entry("imp_1", "p_1"), entry("imp_2", "p_2"))
        assertThat(metadata.mapValues { (_, section) -> section.brandToken })
            .containsExactly(entry("imp_1", "b_1"), entry("imp_2", "b_2"))
        assertThat(metadata.mapValues { (_, section) -> section.loggingMetadata?.impressionId })
            .containsExactly(entry("imp_1", "imp_1"), entry("imp_2", "imp_2"))
    }

    @Test
    fun `produces - returns no metadata when there are no containers`() {
        assertThat(produces(mapOf())).isEmpty()
    }

    @Test
    fun `produces - keeps the shared minimum assignment only on tiles that show standard brand info`() {
        val sharedMinimumSetting = ENABLE_SHARED_MINIMUM_COPY_CHANGES_261112.name
        val candidates = listOf("1", "2").map { suffix ->
            candidate("p_$suffix", "b_1", "imp_$suffix").copy(settingsToAssignOnView = listOf(sharedMinimumSetting))
        }
        val tiles = mapOf(CONTAINER_KEY to candidates)

        val result = produces(
            tiles = tiles,
            brandInfo = mapOf(CONTAINER_KEY to mapOf("imp_1" to standardBrandInfo(), "imp_2" to null)),
        )

        assertThat(result.getValue(CONTAINER_KEY).mapValues { (_, section) -> section.settingsToAssignOnView })
            .containsExactly(entry("imp_1", listOf(sharedMinimumSetting)), entry("imp_2", listOf()))
    }

    @Test
    fun `produces - omits a container missing its brand info sections`() {
        val tiles = mapOf(CONTAINER_KEY to listOf(candidate("p_1", "b_1", "imp_1")))

        val result = produces(
            tiles = tiles,
            brandInfo = mapOf(),
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `produces - sets debug info from the tile's container by impression id`() {
        val tiles = mapOf(CONTAINER_KEY to listOf(candidate(PRODUCT_TOKEN, BRAND_TOKEN, IMPRESSION_ID)))
        val debugInfo = debugInfo(namedQuery = "FIRST_QUERY")

        val result = produces(
            tiles = tiles,
            debugInfo = mapOf(CONTAINER_KEY to mapOf(IMPRESSION_ID to debugInfo)),
        )

        assertThat(result.getValue(CONTAINER_KEY).getValue(IMPRESSION_ID).debug).isEqualTo(expectedDebug(debugInfo))
    }

    @Test
    fun `produces - sets each container's own debug info for a product shown in two containers`() {
        val tiles = mapOf(
            CONTAINER_KEY to listOf(candidate(PRODUCT_TOKEN, BRAND_TOKEN, IMPRESSION_ID)),
            OTHER_CONTAINER_KEY to listOf(candidate(PRODUCT_TOKEN, BRAND_TOKEN, OTHER_IMPRESSION_ID)),
        )
        val firstDebugInfo = debugInfo(namedQuery = "FIRST_QUERY")
        val otherDebugInfo = debugInfo(namedQuery = "OTHER_QUERY")

        val result = produces(
            tiles = tiles,
            debugInfo = mapOf(
                CONTAINER_KEY to mapOf(IMPRESSION_ID to firstDebugInfo),
                OTHER_CONTAINER_KEY to mapOf(OTHER_IMPRESSION_ID to otherDebugInfo),
            ),
        )

        assertThat(result.getValue(CONTAINER_KEY).getValue(IMPRESSION_ID).debug).isEqualTo(expectedDebug(firstDebugInfo))
        assertThat(result.getValue(OTHER_CONTAINER_KEY).getValue(OTHER_IMPRESSION_ID).debug).isEqualTo(expectedDebug(otherDebugInfo))
    }

    @Test
    fun `produces - sets no debug info for a tile the container has none for`() {
        val tiles = mapOf(CONTAINER_KEY to listOf(candidate(PRODUCT_TOKEN, BRAND_TOKEN, IMPRESSION_ID)))

        val result = produces(
            tiles = tiles,
            debugInfo = mapOf(CONTAINER_KEY to mapOf(OTHER_IMPRESSION_ID to debugInfo(namedQuery = "OTHER_QUERY"))),
        )

        assertThat(result.getValue(CONTAINER_KEY).getValue(IMPRESSION_ID).debug).isNull()
    }

    @Test
    fun `produces - does not use another container's debug info for the same impression id`() {
        val tiles = mapOf(CONTAINER_KEY to listOf(candidate(PRODUCT_TOKEN, BRAND_TOKEN, IMPRESSION_ID)))

        val result = produces(
            tiles = tiles,
            debugInfo = mapOf(OTHER_CONTAINER_KEY to mapOf(IMPRESSION_ID to debugInfo(namedQuery = "OTHER_QUERY"))),
        )

        assertThat(result.getValue(CONTAINER_KEY).getValue(IMPRESSION_ID).debug).isNull()
    }

    private fun produces(
        tiles: Map<ContainerKey, List<ProductTileData>>,
        brandInfo: Map<ContainerKey, Map<String, RenderableProductTileBrandInfoSection?>> =
            TestContainers.sectionsForTiles(tiles) { null },
        debugInfo: Map<ContainerKey, Map<String, RetrievalAndRankingDebugInfoPerProduct>> = mapOf(),
    ): Map<ContainerKey, Map<String, RenderableProductTileMetadata>> {
        return producer.produces(
            containers = TestContainers.forTiles(tiles),
            tiles = tiles,
            brandInfoSections = brandInfo,
            retrievalAndRankingDebugInfo = debugInfo,
        )
    }

    private fun debugInfo(namedQuery: String): RetrievalAndRankingDebugInfoPerProduct {
        return RetrievalAndRankingDebugInfoPerProduct(
            retrievalDebugInfo = RetrievalSourcesInfoPerProduct(
                selectedSource = RetrievalSourceInfo(namedQuery = namedQuery, rank = 1),
            ),
        )
    }

    private fun expectedDebug(debugInfo: RetrievalAndRankingDebugInfoPerProduct): RenderableProductTileMetadata.DebugInfo {
        return RenderableProductTileMetadata.DebugInfo(retrievalAndRanking = debugInfo)
    }

    private fun standardBrandInfo(): RenderableProductTileBrandInfoSection {
        val name = RenderableProductTileBrandInfoSection.BrandName(brandName = "Brand")
        return RenderableProductTileBrandInfoSection(
            brandToken = "b_1",
            variant = RenderableProductTileBrandInfoSection.ResponsiveVariant(
                mobileAndAbove = RenderableProductTileBrandInfoSection.Variant(
                    standard = RenderableProductTileBrandInfoSection.Variant.Standard(name = name),
                ),
            ),
        )
    }

    private fun candidate(token: String, brandToken: String, impressionId: String): ProductTileData {
        val product = ProductTileData.Product(token = token, brandToken = brandToken, impressionId = impressionId)
        return ProductTileData(product = product)
    }
}
