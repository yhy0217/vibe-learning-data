package com.faire.layout_compiler.rendering

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.ContentLayout
import com.faire.layout.product_tiles.policy.ProductLayoutPolicy
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.policy.applyCheckoutInterstitialOverlay
import com.faire.layout.product_tiles.policy.applyEvaluateOverlay
import com.faire.layout.product_tiles.policy.applyHeaderOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout_compiler.RecommenderFailureMetric
import com.faire.layout_compiler.RecommenderStep
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.proto.tiles.presentation.RenderableProductTileLayout
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.PRODUCT_TILE)
@ExtendWith(TestMetricsExtension::class)
internal class RenderableProductTileLayoutProducerTest {
    private val producer = RenderableProductTileLayoutProducer()

    @Test
    fun `produces - takes each container's layout from its content layout policy`() {
        val containers = ContentLayout.entries.map { container(ContainerKey(it.name), it) }

        val result = producer.produces(containers.associateBy { it.containerKey })

        assertThat(result.mapValues { it.value.contentLayout }).isEqualTo(
            mapOf(
                ContainerKey(ContentLayout.VERTICAL.name) to RenderableProductTileLayout.ContentLayout.VERTICAL,
                ContainerKey(ContentLayout.HEADER.name) to RenderableProductTileLayout.ContentLayout.HEADER,
                ContainerKey(ContentLayout.IMMERSIVE_VERTICAL.name) to
                    RenderableProductTileLayout.ContentLayout.IMMERSIVE_VERTICAL,
            ),
        )
    }

    @Test
    fun `produces - maps content layout for header, evaluate, and checkout interstitial policy overlays`() {
        val headerKey = ContainerKey("HeaderRecommender")
        val evaluateKey = ContainerKey("EvaluateRecommender")
        val imageOnlyKey = ContainerKey("ImageOnlyRecommender")
        val immersiveLayout = ProductLayoutPolicy(contentLayout = ContentLayout.IMMERSIVE_VERTICAL)
        val containers = mapOf(
            headerKey to container(
                headerKey,
                productTilePolicy {
                    layout(immersiveLayout)
                    applyHeaderOverlay()
                },
            ),
            evaluateKey to container(
                evaluateKey,
                productTilePolicy {
                    layout(immersiveLayout)
                    applyEvaluateOverlay()
                },
            ),
            imageOnlyKey to container(
                imageOnlyKey,
                productTilePolicy {
                    layout(immersiveLayout)
                    applyCheckoutInterstitialOverlay()
                },
            ),
        )

        val result = producer.produces(containers)

        assertThat(result.mapValues { it.value.contentLayout }).isEqualTo(
            mapOf(
                headerKey to RenderableProductTileLayout.ContentLayout.HEADER,
                evaluateKey to RenderableProductTileLayout.ContentLayout.VERTICAL,
                imageOnlyKey to RenderableProductTileLayout.ContentLayout.VERTICAL,
            ),
        )
    }

    @Test
    fun `produces - omits a container whose layout fails to render and keeps the others`() {
        val failingKey = ContainerKey("FailingRecommender")
        val healthyKey = ContainerKey("HealthyRecommender")
        val failingConfig = mockk<ContainerConfiguration> {
            every { productTilePolicy } throws IllegalStateException("boom")
        }
        val failingContainer = ProductTileContainerData(
            containerKey = failingKey,
            configuration = failingConfig,
            productArea = ProductArea.SEO,
            tiles = listOf(),
        )
        val healthyContainer = container(healthyKey, ContentLayout.HEADER)

        val result = producer.produces(mapOf(failingKey to failingContainer, healthyKey to healthyContainer))

        assertThat(result).containsOnlyKeys(healthyKey)
        assertThat(result.getValue(healthyKey).contentLayout)
            .isEqualTo(RenderableProductTileLayout.ContentLayout.HEADER)
        assertThatMetric(RecommenderFailureMetric)
            .withLabelsFrom(ProductArea.SEO)
            .withLabels(
                RecommenderFailureMetric.Labels.STEP withValue RecommenderStep.RENDER_PRODUCT_TILES,
                RecommenderFailureMetric.Labels.RECOMMENDER_CLASS_NAME withValue failingKey.value,
            )
            .hasCountOf(1)
    }

    @Test
    fun `produces - returns no layouts when there are no containers`() {
        assertThat(producer.produces(mapOf())).isEmpty()
    }

    private fun container(key: ContainerKey, contentLayout: ContentLayout): ProductTileContainerData {
        return container(key, ProductTilePolicy(layout = ProductLayoutPolicy(contentLayout = contentLayout)))
    }

    private fun container(key: ContainerKey, policy: ProductTilePolicy): ProductTileContainerData {
        return ProductTileContainerData(
            containerKey = key,
            configuration = ContainerConfiguration(productTilePolicy = policy),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = listOf(),
        )
    }
}
