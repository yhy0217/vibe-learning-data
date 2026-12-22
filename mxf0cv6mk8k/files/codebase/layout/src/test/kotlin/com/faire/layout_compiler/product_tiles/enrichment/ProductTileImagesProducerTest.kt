package com.faire.layout_compiler.product_tiles.enrichment

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.EnrichmentProductOption
import com.faire.enrichment.products.producers.ProductTileOptionsDetailsProducer.ProductTileOptionsDetails
import com.faire.layout.product_tiles.presentation.ProductTileData
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.test.Requirement
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val BEST_URL = "https://cdn.faire.com/products/images/i_best"
private const val OPTION_URL = "https://cdn.faire.com/products/images/i_option"
private const val MAX_IMAGES = 5

@TagProductArea(ProductArea.PRODUCT_TILE)
internal class ProductTileImagesProducerTest {
    private val producer = ProductTileImagesProducer()

    private val productToken = Token.generate<PRODUCT>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()

    @Test
    @Requirement("TILEENRICH-18")
    fun `tile images are limited to five`() {
        val images = (1..MAX_IMAGES + 2).map { Image(url = "https://cdn.faire.com/products/images/i_$it") }

        val result = produce(layoutProduct(images = images))

        assertThat(result.images).hasSize(MAX_IMAGES)
    }

    @Test
    @Requirement("TILEENRICH-11")
    fun `best image is the uncropped primary product image`() {
        val result = produce(layoutProduct(images = listOf(Image(url = BEST_URL))))

        assertThat(result.bestImage?.url).isEqualTo(BEST_URL)
        assertThat(result.bestImage?.optimizedUrl).isNull()
        assertThat(result.selectedProductOptionToken).isNull()
    }

    @Test
    @Requirement("TILEENRICH-11")
    fun `default option image replaces the best and is selected`() {
        val result = produce(
            layoutProduct(images = listOf(Image(url = BEST_URL))),
            options = listOf(EnrichmentProductOption(optionToken, listOf(), Image(url = OPTION_URL))),
            defaultOptionToken = optionToken,
        )

        assertThat(result.bestImage?.url).isEqualTo(OPTION_URL)
        assertThat(result.selectedProductOptionToken).isEqualTo(optionToken.id)
    }

    @Test
    @Requirement("TILEENRICH-11")
    fun `an option that only matches the best is not selected`() {
        val result = produce(
            layoutProduct(images = listOf(Image(url = BEST_URL))),
            options = listOf(EnrichmentProductOption(optionToken, listOf(), Image(url = BEST_URL))),
        )

        assertThat(result.selectedProductOptionToken).isNull()
    }

    @Test
    @Requirement("TILEENRICH-5")
    fun `products without a token are skipped`() {
        val result = producer.produces(
            layoutProducts = listOf(
                LayoutProduct(images = listOf(Image(url = OPTION_URL))),
                layoutProduct(images = listOf(Image(url = BEST_URL))),
            ),
            optionsDetailsByProductToken = mapOf(),
            swatchesAndOptionsByProduct = mapOf(),
            optionsByProduct = mapOf(),
        )

        assertThat(result.keys).containsExactly(productToken)
        assertThat(result.getValue(productToken).bestImage?.url).isEqualTo(BEST_URL)
    }

    private fun layoutProduct(images: List<Image>): LayoutProduct {
        return LayoutProduct(token = productToken.id, brandToken = Token.generate<BRAND>().id, images = images)
    }

    private fun produce(
        layoutProduct: LayoutProduct,
        options: List<EnrichmentProductOption> = listOf(),
        defaultOptionToken: Token<PRODUCT_OPTION>? = null,
    ): ProductTileImages {
        return producer.produces(
            layoutProducts = listOf(layoutProduct),
            optionsDetailsByProductToken = defaultOptionToken?.let { optionToken ->
                mapOf(
                    productToken to ProductTileOptionsDetails(
                        defaultOptionToken = optionToken,
                        optionsDetails = ProductTileData.OptionsDetails.Text("2 colors"),
                    ),
                )
            } ?: mapOf(),
            swatchesAndOptionsByProduct = mapOf(),
            optionsByProduct = mapOf(productToken to options),
        ).getValue(productToken)
    }
}
