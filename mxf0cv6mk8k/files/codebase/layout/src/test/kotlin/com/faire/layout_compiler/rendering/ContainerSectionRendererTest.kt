package com.faire.layout_compiler.rendering

import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.RecommenderFailureMetric
import com.faire.layout_compiler.RecommenderStep
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.RepeatedTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val FIRST_KEY = ContainerKey("FirstRecommender")
private val SECOND_KEY = ContainerKey("SecondRecommender")

@TagProductArea(ProductArea.PRODUCT_TILE)
@ExtendWith(TestMetricsExtension::class)
internal class ContainerSectionRendererTest {
    private val tiles = mapOf(
        FIRST_KEY to listOf(tile("a")),
        SECOND_KEY to listOf(tile("b"), tile("c")),
    )

    @Test
    fun `renderEach - renders every container with its own tiles`() {
        val result = ContainerSectionRenderer.renderEach(TestContainers.forTiles(tiles), tiles) { _, containerTiles ->
            containerTiles.map { it.product?.token }
        }

        assertThat(result).isEqualTo(mapOf(FIRST_KEY to listOf("a"), SECOND_KEY to listOf("b", "c")))
    }

    @Test
    fun `renderEach - omits a container whose rendering fails and keeps the others`() {
        val result = ContainerSectionRenderer.renderEach(TestContainers.forTiles(tiles), tiles) { containerKey, containerTiles ->
            check(containerKey != FIRST_KEY) { "boom" }
            containerTiles.size
        }

        assertThat(result).isEqualTo(mapOf(SECOND_KEY to 2))
    }

    @Test
    fun `renderEach - omits a container whose rendering returns null`() {
        val result = ContainerSectionRenderer.renderEach(TestContainers.forTiles(tiles), tiles) { containerKey, containerTiles ->
            containerTiles.size.takeIf { containerKey == SECOND_KEY }
        }

        assertThat(result).isEqualTo(mapOf(SECOND_KEY to 2))
    }

    @Test
    fun `renderEach - records an isolated failure under the container's product area`() {
        val containers = TestContainers.forTiles(tiles, productArea = ProductArea.SEO)

        ContainerSectionRenderer.renderEach(containers, tiles) { containerKey, containerTiles ->
            check(containerKey != FIRST_KEY) { "boom" }
            containerTiles.size
        }

        assertThatMetric(RecommenderFailureMetric)
            .withLabelsFrom(ProductArea.SEO)
            .withLabels(
                RecommenderFailureMetric.Labels.STEP withValue RecommenderStep.RENDER_PRODUCT_TILES,
                RecommenderFailureMetric.Labels.RECOMMENDER_CLASS_NAME withValue FIRST_KEY.value,
            )
            .hasCountOf(1)
    }

    @Test
    fun `associateByImpressionId - keys each tile's section by its impression id and skips tiles without one`() {
        val result = ContainerSectionRenderer.associateByImpressionId(
            listOf(tile("a"), ProductTileData(product = ProductTileData.Product(token = "b")), tile("c")),
        ) { impressionId, tile -> "$impressionId:${tile.product?.token}" }

        assertThat(result).containsExactly(entry("imp_a", "imp_a:a"), entry("imp_c", "imp_c:c"))
    }

    @RepeatedTest(2)
    fun `associateByImpressionId - warns and keeps the first tile when tiles share an impression id`() {
        Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        val duplicate = ProductTileData(product = ProductTileData.Product(token = "b", impressionId = "imp_a"))
        val warningLogger = SlowLogger(Logger.getLogger(ProductArea.PRODUCT_TILE))

        TestWarningAppender.reset()
        val result = ContainerSectionRenderer.associateByImpressionId(
            tiles = listOf(tile("a"), duplicate),
            warningLogger = warningLogger,
        ) { _, tile -> tile.product?.token }

        assertThat(result).containsExactly(entry("imp_a", "a"))
        val warnings = TestWarningAppender.takeLastEntriesContaining {
            it.message == "Product tiles share an impression ID; keeping the first tile"
        }
        assertThat(warnings).singleElement().satisfies({ warning ->
            assertThat(warning.metadata).containsEntry(CustomLogDetails.key("impressionId"), "imp_a")
        })
    }

    @Test
    fun `renderEach containers - omits a container whose rendering fails and keeps the others`() {
        val containers = TestContainers.forTiles(tiles, productArea = ProductArea.SEO)

        val result = ContainerSectionRenderer.renderEach(containers) { containerKey, container ->
            check(containerKey != FIRST_KEY) { "boom" }
            container.tiles.size
        }

        assertThat(result).isEqualTo(mapOf(SECOND_KEY to 2))
        assertThatMetric(RecommenderFailureMetric)
            .withLabelsFrom(ProductArea.SEO)
            .withLabels(
                RecommenderFailureMetric.Labels.STEP withValue RecommenderStep.RENDER_PRODUCT_TILES,
                RecommenderFailureMetric.Labels.RECOMMENDER_CLASS_NAME withValue FIRST_KEY.value,
            )
            .hasCountOf(1)
    }

    private fun tile(token: String): ProductTileData {
        return ProductTileData(product = ProductTileData.Product(token = token, impressionId = "imp_$token"))
    }
}
