package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.core.session.FakeLoggedOutSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.SessionData
import com.faire.enrichment.products.PreserveHeroOptionOnPdpResolver
import com.faire.enrichment.products.producers.metrics.PreserveHeroOptionMetric
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.proto.logging.ProductSurfaceContainer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val CONTAINER = ContainerKey("Container")
private val SURFACE_CONTAINER = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS
private val HERO = ProductTileData.Image(url = "https://cdn.faire.com/products/images/i_hero")
private val OTHER = ProductTileData.Image(url = "https://cdn.faire.com/products/images/i_other")

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ContainerProductHeroOptionsProducerTest {
    private val producer = ContainerProductHeroOptionsProducer(PreserveHeroOptionOnPdpResolver())

    private val productToken = Token.generate<PRODUCT>()
    private val matchingOption = Token.generate<PRODUCT_OPTION>()
    private val otherOption = Token.generate<PRODUCT_OPTION>()
    private val otherOptionImage = ProductTileData.OptionImage(otherOption.id, OTHER)
    private val matchingOptionImage = ProductTileData.OptionImage(matchingOption.id, HERO)

    @Test
    fun `a matched hero option is passed on as the selected option`() {
        val result = produce(hero = HERO)

        assertThat(result.getValue(productToken)).isEqualTo(ProductHeroOption(matchingOption.id))
        assertRecordedOnce(applied = true)
    }

    @Test
    fun `a hero that matches no option gets no entry but the outcome is recorded`() {
        val result = produce(hero = ProductTileData.Image(url = "https://cdn.faire.com/products/images/i_none"))

        assertThat(result).isEmpty()
        assertRecordedOnce(applied = false)
    }

    @Test
    fun `a product with a single option is not inferred but the outcome is recorded`() {
        assertThat(produce(hero = HERO, optionImages = listOf(matchingOptionImage))).isEmpty()
        assertRecordedOnce(applied = false)
    }

    @Test
    fun `nothing is inferred or counted without a retailer session`() {
        assertThat(produce(hero = HERO, sessionData = FakeLoggedOutSessionData)).isEmpty()
        assertNothingRecorded()
    }

    @Test
    fun `a tile that already has a default option is neither inferred nor counted in the outcome metric`() {
        assertThat(produce(hero = HERO, selectedProductOptionToken = otherOption.id)).isEmpty()
        assertNothingRecorded()
    }

    @Test
    fun `a swatch option wins over another option that shares the hero image`() {
        val swatchOption = ProductTileData.OptionImage("po_swatch", HERO)

        val result = produce(hero = HERO, swatchOptionImages = listOf(swatchOption))

        assertThat(result.getValue(productToken).selectedProductOptionToken).isEqualTo(swatchOption.optionToken)
    }

    @Test
    fun `a container whose policy does not use the search hero option is neither inferred nor counted`() {
        assertThat(produce(hero = HERO, usePreserveHeroOption = false)).isEmpty()
        assertNothingRecorded()
    }

    private fun produce(
        hero: ProductTileData.Image,
        selectedProductOptionToken: String? = null,
        optionImages: List<ProductTileData.OptionImage> = listOf(otherOptionImage, matchingOptionImage),
        swatchOptionImages: List<ProductTileData.OptionImage> = listOf(),
        usePreserveHeroOption: Boolean = true,
        sessionData: SessionData = FakeRetailerSessionData(retailerToken = "r_test".toToken()),
    ): Map<Token<PRODUCT>, ProductHeroOption> {
        val tile = ProductTileData(
            product = ProductTileData.Product(token = productToken.id),
            selectedProductOptionToken = selectedProductOptionToken,
            optionImages = optionImages,
            swatchOptionImages = swatchOptionImages,
        )
        return producer.produces(
            containers = mapOf(
                CONTAINER to ProductTileContainerData(
                    containerKey = CONTAINER,
                    configuration = ContainerConfiguration(
                        ProductTilePolicy(
                            usePreserveHeroOption = usePreserveHeroOption,
                            productSurfaceContainer = SURFACE_CONTAINER,
                        ),
                    ),
                    tiles = listOf(tile),
                    productArea = ProductArea.PRODUCT_TILE,
                ),
            ),
            bestImages = mapOf(CONTAINER to mapOf(productToken to hero)),
            sessionData = sessionData,
        ).getValue(CONTAINER)
    }

    private fun assertRecordedOnce(applied: Boolean) {
        assertThatMetric(PreserveHeroOptionMetric)
            .withLabels(
                PreserveHeroOptionMetric.Labels.CONTAINER withValue SURFACE_CONTAINER,
                PreserveHeroOptionMetric.Labels.APPLIED withValue applied,
            )
            .hasCountOf(1)
    }

    private fun assertNothingRecorded() {
        assertThatMetric(PreserveHeroOptionMetric)
            .withLabels(
                PreserveHeroOptionMetric.Labels.CONTAINER.withAnyValue,
                PreserveHeroOptionMetric.Labels.APPLIED.withAnyValue,
            )
            .recordedNoMetrics()
    }
}
