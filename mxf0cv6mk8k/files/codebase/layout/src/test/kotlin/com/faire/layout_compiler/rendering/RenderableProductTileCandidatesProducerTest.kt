package com.faire.layout_compiler.rendering

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.RecommenderFailureMetric
import com.faire.layout_compiler.RecommenderStep
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.layout_compiler.rendering.metrics.ProductTileMissingImpressionIdMetric
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val FIRST_KEY = ContainerKey("FirstRecommender")
private val SECOND_KEY = ContainerKey("SecondRecommender")

@TagProductArea(ProductArea.PRODUCT_TILE)
@ExtendWith(TestMetricsExtension::class)
internal class RenderableProductTileCandidatesProducerTest {
    private val producer = RenderableProductTileCandidatesProducer()

    @Test
    fun `produces - keeps the input order of tiles`() {
        val result = produce(container(FIRST_KEY, tiles("a", "b", "c")))

        assertThat(tokens(result, FIRST_KEY)).containsExactly("a", "b", "c")
    }

    @Test
    fun `produces - truncates each container to its maxTilesToShow`() {
        val result = produce(
            container(FIRST_KEY, tiles("a", "b", "c"), maxTilesToShow = 2),
            container(SECOND_KEY, tiles("d", "e", "f"), maxTilesToShow = null),
        )

        assertThat(tokens(result, FIRST_KEY)).containsExactly("a", "b")
        assertThat(tokens(result, SECOND_KEY)).containsExactly("d", "e", "f")
    }

    @Test
    fun `produces - returns no candidates when maxTilesToShow is zero`() {
        val result = produce(container(FIRST_KEY, tiles("a", "b"), maxTilesToShow = 0))

        assertThat(result).containsEntry(FIRST_KEY, listOf())
    }

    @Test
    fun `produces - returns every tile when maxTilesToShow exceeds the tile count`() {
        val result = produce(container(FIRST_KEY, tiles("a", "b"), maxTilesToShow = 10))

        assertThat(tokens(result, FIRST_KEY)).containsExactly("a", "b")
    }

    @Test
    fun `produces - skips tiles without a product or product token without using up a slot`() {
        val tiles = listOf(
            ProductTileData(product = null),
            ProductTileData(product = ProductTileData.Product(token = null)),
        ) + tiles("a", "b", "c")

        val result = produce(container(FIRST_KEY, tiles, maxTilesToShow = 2))

        assertThat(tokens(result, FIRST_KEY)).containsExactly("a", "b")
    }

    @Test
    fun `produces - skips and counts tiles without an impression id without using up a slot`() {
        val tiles = listOf(ProductTileData(product = ProductTileData.Product(token = "x"))) + tiles("a", "b", "c")

        val result = produce(container(FIRST_KEY, tiles, maxTilesToShow = 2, productArea = ProductArea.SEO))

        assertThat(tokens(result, FIRST_KEY)).containsExactly("a", "b")
        assertThatMetric(ProductTileMissingImpressionIdMetric)
            .withLabelsFrom(ProductArea.SEO)
            .withLabels(ProductTileMissingImpressionIdMetric.Labels.CONTAINER_KEY withValue FIRST_KEY.value)
            .hasCountOf(1)
    }

    @Test
    fun `produces - keeps a container with no tiles as an empty list`() {
        val result = produce(container(FIRST_KEY, listOf()))

        assertThat(result).containsEntry(FIRST_KEY, listOf())
    }

    @Test
    fun `produces - returns no containers when there are none`() {
        assertThat(produce()).isEmpty()
    }

    @Test
    fun `produces - omits a container whose candidate selection throws and keeps the others`() {
        val throwingTiles = object : AbstractList<ProductTileData>() {
            override val size: Int
                get() = error("boom")

            override fun get(index: Int): ProductTileData = error("boom")
        }
        val failingContainer = ProductTileContainerData(
            containerKey = FIRST_KEY,
            configuration = ContainerConfiguration(productTilePolicy = ProductTilePolicy()),
            productArea = ProductArea.SEO,
            tiles = throwingTiles,
        )

        val result = produce(failingContainer, container(SECOND_KEY, tiles("a", "b")))

        assertThat(result).containsOnlyKeys(SECOND_KEY)
        assertThat(tokens(result, SECOND_KEY)).containsExactly("a", "b")
        assertThatMetric(RecommenderFailureMetric)
            .withLabelsFrom(ProductArea.SEO)
            .withLabels(
                RecommenderFailureMetric.Labels.STEP withValue RecommenderStep.RENDER_PRODUCT_TILES,
                RecommenderFailureMetric.Labels.RECOMMENDER_CLASS_NAME withValue FIRST_KEY.value,
            )
            .hasCountOf(1)
    }

    private fun produce(
        vararg containers: ProductTileContainerData,
    ): Map<ContainerKey, List<ProductTileData>> {
        return producer.produces(containers.associateBy { it.containerKey })
    }

    private fun tokens(
        result: Map<ContainerKey, List<ProductTileData>>,
        key: ContainerKey,
    ): List<String?> {
        return result.getValue(key).map { it.product?.token }
    }

    private fun tiles(vararg tokens: String): List<ProductTileData> {
        return tokens.map { ProductTileData(product = ProductTileData.Product(token = it, impressionId = "imp_$it")) }
    }

    private fun container(
        key: ContainerKey,
        tiles: List<ProductTileData>,
        maxTilesToShow: Int? = null,
        productArea: ProductArea = ProductArea.PRODUCT_TILE,
    ): ProductTileContainerData {
        return ProductTileContainerData(
            containerKey = key,
            configuration = ContainerConfiguration(
                productTilePolicy = ProductTilePolicy(),
                maxTilesToShow = maxTilesToShow,
            ),
            productArea = productArea,
            tiles = tiles,
        )
    }
}
