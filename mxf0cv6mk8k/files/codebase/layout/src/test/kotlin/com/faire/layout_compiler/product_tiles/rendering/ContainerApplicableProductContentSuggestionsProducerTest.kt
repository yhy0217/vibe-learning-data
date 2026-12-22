package com.faire.layout_compiler.product_tiles.rendering

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.localization.LocaleKey
import com.faire.product_listing_quality.suggestion.ApplicableProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.HeroImageSuggestion
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val FIRST_CONTAINER = "FirstRecommender"
private const val SECOND_CONTAINER = "SecondRecommender"
private const val ORIGINAL_URL = "https://cdn.faire.com/original.jpg"
private const val SUGGESTED_URL = "https://cdn.faire.com/fastly/suggested.jpg"
private const val PIXELS = 200L

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class ContainerApplicableProductContentSuggestionsProducerTest {
    private val producer = ContainerApplicableProductContentSuggestionsProducer()

    private val productToken = Token.generate<PRODUCT>()
    private val otherProductToken = Token.generate<PRODUCT>()

    @Test
    fun `keeps the applicable suggestion of each product in every container it is shown in`() {
        val suggestion = heroSuggestion(productToken)

        val result = produces(
            containers = listOf(
                container(FIRST_CONTAINER, listOf(tile(productToken), tile(otherProductToken))),
                container(SECOND_CONTAINER, listOf(tile(productToken))),
            ),
            suggestions = mapOf(productToken to suggestion),
        )

        assertThat(result.keys).containsExactly(ContainerKey(FIRST_CONTAINER), ContainerKey(SECOND_CONTAINER))
        assertThat(result.getValue(ContainerKey(FIRST_CONTAINER)).keys).containsExactly(productToken)
        assertThat(result.getValue(ContainerKey(FIRST_CONTAINER)).getValue(productToken).suggestion.heroImage)
            .isEqualTo(suggestion.heroImage)
        assertThat(result.getValue(ContainerKey(SECOND_CONTAINER)).keys).containsExactly(productToken)
    }

    @Test
    fun `skips products without a suggestion and suggestions that carry nothing`() {
        val result = produces(
            containers = listOf(container(FIRST_CONTAINER, listOf(tile(productToken), tile(otherProductToken)))),
            suggestions = mapOf(otherProductToken to ProductContentSuggestion(productToken = otherProductToken)),
        )

        assertThat(result.getValue(ContainerKey(FIRST_CONTAINER))).isEmpty()
    }

    @Test
    fun `skips tiles showing a selected product option image`() {
        val optionTile = tile(productToken).copy(selectedProductOptionToken = "po_default")

        val result = produces(
            containers = listOf(container(FIRST_CONTAINER, listOf(optionTile))),
            suggestions = mapOf(productToken to heroSuggestion(productToken)),
        )

        assertThat(result.getValue(ContainerKey(FIRST_CONTAINER))).isEmpty()
    }

    private fun produces(
        containers: List<ProductTileContainerData>,
        suggestions: Map<Token<PRODUCT>, ProductContentSuggestion>,
    ): Map<ContainerKey, Map<Token<PRODUCT>, ApplicableProductContentSuggestion>> {
        val containersByKey = containers.associateBy { it.containerKey }
        return producer.produces(
            containers = containersByKey,
            productContentSuggestions = suggestions,
            croppedBestImagesByContainer = ContainerCroppedBestImagesProducer().produces(containersByKey, mapOf()),
            localeKey = LocaleKey.ENGLISH,
            portraitByContainer = mapOf(),
        )
    }

    private fun heroSuggestion(productToken: Token<PRODUCT>): ProductContentSuggestion {
        return ProductContentSuggestion(
            productToken = productToken,
            heroImage = HeroImageSuggestion(
                image = Image(url = SUGGESTED_URL, width = PIXELS, height = PIXELS),
                focusImage = null,
                hisModelVersion = ModelVersion.HIS_BANDIT_V3,
                focusModelVersion = null,
            ),
        )
    }

    private fun container(name: String, tiles: List<ProductTileData>): ProductTileContainerData {
        return ProductTileContainerData(
            containerKey = ContainerKey(name),
            configuration = ContainerConfiguration(productTilePolicy = ProductTilePolicy()),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = tiles,
        )
    }

    private fun tile(productToken: Token<PRODUCT>): ProductTileData {
        return ProductTileData(
            product = ProductTileData.Product(token = productToken.id, impressionId = "imp_1"),
            bestImage = ProductTileData.Image(url = ORIGINAL_URL, width = PIXELS, height = PIXELS),
        )
    }
}
