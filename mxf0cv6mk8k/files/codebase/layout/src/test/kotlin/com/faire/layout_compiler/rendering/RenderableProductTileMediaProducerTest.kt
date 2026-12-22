package com.faire.layout_compiler.rendering

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.product_tiles.container.ContainerConfiguration
import com.faire.layout.product_tiles.container.ContainerKey
import com.faire.layout.product_tiles.policy.MediaAspectRatio
import com.faire.layout.product_tiles.policy.MediaPolicy
import com.faire.layout.product_tiles.policy.ProductTilePolicy
import com.faire.layout.product_tiles.policy.SectionPolicy
import com.faire.layout.product_tiles.policy.applyCheckoutInterstitialOverlay
import com.faire.layout.product_tiles.policy.applyEvaluateOverlay
import com.faire.layout.product_tiles.policy.applyHeaderOverlay
import com.faire.layout.product_tiles.policy.productTilePolicy
import com.faire.layout.product_tiles.presentation.ProductImageAltText
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.layout_compiler.product_tiles.producers.ProductTileContainerData
import com.faire.localization.StringTranslator
import com.faire.proto.data.LeanProductTile
import com.faire.proto.tiles.presentation.RenderableProductTileMediaSection
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.junit.jupiter.api.Test

private val SWATCHES_KEY = ContainerKey("SwatchesRecommender")
private val NO_SWATCHES_KEY = ContainerKey("NoSwatchesRecommender")
private val PORTRAIT_KEY = ContainerKey("PortraitRecommender")

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class RenderableProductTileMediaProducerTest {
    private val stringTranslator = mockk<StringTranslator>()
    private val producer = RenderableProductTileMediaProducer(stringTranslator)

    @Test
    fun `produces - maps one media section per candidate keyed by impression id`() {
        val first = candidate("a", imageOrientation = LeanProductTile.ImageOrientation.PORTRAIT)
        val second = candidate("b", imageOrientation = LeanProductTile.ImageOrientation.SQUARE)

        val result = produce(SWATCHES_KEY to listOf(first, second))

        assertThat(result.getValue(SWATCHES_KEY).mapValues { (_, media) -> media?.aspectRatio }).containsExactly(
            entry("imp_a", RenderableProductTileMediaSection.MediaAspectRatio.PORTRAIT),
            entry("imp_b", RenderableProductTileMediaSection.MediaAspectRatio.SQUARE),
        )
    }

    @Test
    fun `produces - shows or hides swatches per container's media swatches policy`() {
        val result = produce(
            SWATCHES_KEY to listOf(candidate("a")),
            NO_SWATCHES_KEY to listOf(candidate("b")),
        )

        val withSwatches = result.getValue(SWATCHES_KEY).getValue("imp_a")
        val withoutSwatches = result.getValue(NO_SWATCHES_KEY).getValue("imp_b")
        assertThat(withSwatches?.optionsDetails?.swatchDetails).isNotNull()
        assertThat(withSwatches?.optionsDetails?.responsiveVisibility).isNull()
        assertThat(withoutSwatches).isNotNull()
        assertThat(withoutSwatches?.optionsDetails).isNull()
    }

    @Test
    fun `produces - takes the aspect ratio from the container's media policy over each tile's orientation`() {
        val result = produce(PORTRAIT_KEY to listOf(candidate("a", LeanProductTile.ImageOrientation.SQUARE)))

        assertThat(result.getValue(PORTRAIT_KEY).getValue("imp_a")?.aspectRatio)
            .isEqualTo(RenderableProductTileMediaSection.MediaAspectRatio.PORTRAIT)
    }

    @Test
    fun `produces - keeps a null media section for a candidate without media`() {
        val candidate = ProductTileData(product = ProductTileData.Product(token = "a", impressionId = "imp_a"))

        val result = produce(SWATCHES_KEY to listOf(candidate))

        assertThat(result.getValue(SWATCHES_KEY)).containsExactly(entry("imp_a", null))
    }

    @Test
    fun `produces - labels media with the alt text template from the container's media policy`() {
        every {
            stringTranslator.get(
                "layout.product_tile.media.single_brand_image_alt",
                mapOf("productName" to "Linen Tote", "brandName" to "Sideline"),
            )
        } returns "Linen Tote for wholesale by Sideline"
        val tile = candidate("a").copy(product = ProductTileData.Product(token = "a", impressionId = "imp_a", name = "Linen Tote"))
        val container = ProductTileContainerData(
            containerKey = SWATCHES_KEY,
            configuration = ContainerConfiguration(
                productTilePolicy = ProductTilePolicy(
                    media = MediaPolicy(imageAltText = ProductImageAltText.SingleBrand("Sideline")),
                ),
            ),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = listOf(),
        )

        val result = producer.produces(
            containers = mapOf(SWATCHES_KEY to container),
            tiles = mapOf(SWATCHES_KEY to listOf(tile)),
        )

        assertThat(result.getValue(SWATCHES_KEY).getValue("imp_a")?.content?.items?.map { it.accessibilityLabel })
            .containsExactly("Linen Tote for wholesale by Sideline")
    }

    @Test
    fun `produces - applies variant swatch suppression rules from header, evaluate, and checkout interstitial overlays`() {
        val headerKey = ContainerKey("HeaderRecommender")
        val evaluateKey = ContainerKey("EvaluateRecommender")
        val imageOnlyKey = ContainerKey("ImageOnlyRecommender")
        val tile = candidate("a")

        val result = producer.produces(
            containers = mapOf(
                headerKey to container(headerKey, productTilePolicy { applyHeaderOverlay() }),
                evaluateKey to container(evaluateKey, productTilePolicy { applyEvaluateOverlay() }),
                imageOnlyKey to container(imageOnlyKey, productTilePolicy { applyCheckoutInterstitialOverlay() }),
            ),
            tiles = mapOf(
                headerKey to listOf(tile),
                evaluateKey to listOf(tile),
                imageOnlyKey to listOf(tile),
            ),
        )

        assertThat(result.getValue(headerKey).getValue("imp_a")?.optionsDetails).isNull()
        assertThat(result.getValue(evaluateKey).getValue("imp_a")?.optionsDetails?.swatchDetails).isNotNull()
        assertThat(result.getValue(imageOnlyKey).getValue("imp_a")?.optionsDetails).isNull()
    }

    private fun produce(
        vararg candidatesByKey: Pair<ContainerKey, List<ProductTileData>>,
    ): Map<ContainerKey, Map<String, RenderableProductTileMediaSection?>> {
        return producer.produces(
            containers = mapOf(
                SWATCHES_KEY to container(SWATCHES_KEY, showMediaSwatches = true),
                NO_SWATCHES_KEY to container(NO_SWATCHES_KEY, showMediaSwatches = false),
                PORTRAIT_KEY to container(PORTRAIT_KEY, mediaAspectRatio = MediaAspectRatio.PORTRAIT),
            ),
            tiles = candidatesByKey.toMap(),
        )
    }

    private fun container(
        key: ContainerKey,
        showMediaSwatches: Boolean = true,
        mediaAspectRatio: MediaAspectRatio = MediaAspectRatio.DEFAULT,
    ): ProductTileContainerData {
        return container(
            key = key,
            policy = ProductTilePolicy(
                media = MediaPolicy(aspectRatio = mediaAspectRatio),
                sections = SectionPolicy(showMediaSwatches = showMediaSwatches),
            ),
        )
    }

    private fun container(
        key: ContainerKey,
        policy: ProductTilePolicy,
    ): ProductTileContainerData {
        return ProductTileContainerData(
            containerKey = key,
            configuration = ContainerConfiguration(productTilePolicy = policy),
            productArea = ProductArea.PRODUCT_TILE,
            tiles = listOf(),
        )
    }

    private fun candidate(
        token: String,
        imageOrientation: LeanProductTile.ImageOrientation? = null,
    ): ProductTileData {
        return ProductTileData(
            product = ProductTileData.Product(token = token, impressionId = "imp_$token"),
            bestImage = ProductTileData.Image(url = "https://example.com/$token.png"),
            imageOrientation = imageOrientation,
            optionsDetails = ProductTileData.OptionsDetails.Swatches(
                swatchPreviewImages = listOf(ProductTileData.Image(url = "https://example.com/swatch.png")),
            ),
        )
    }
}
