package com.faire.product_detail_page.producers

import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationMap
import com.faire.proto.data.TaxonomyType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val PRODUCT_TOKEN = "p_1"
private const val TAXONOMY_TYPE_TOKEN = "tt_1"

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ProductToAutoSwatchProductProducerTest {

    private val producer = ProductToAutoSwatchProductProducer()

    @Test
    fun `maps the product identity and taxonomy type`() {
        val variationMap = ProductVariationMap()
        val product = Product(
            token = PRODUCT_TOKEN,
            lifecycleState = PUBLISHED,
            taxonomyType = TaxonomyType(token = TAXONOMY_TYPE_TOKEN),
            variationMap = variationMap,
        )

        val autoSwatchProduct = producer.produces(product).single()

        assertThat(autoSwatchProduct.token).isEqualTo(PRODUCT_TOKEN.toToken<PRODUCT>())
        assertThat(autoSwatchProduct.taxonomyTypeToken).isEqualTo(TAXONOMY_TYPE_TOKEN.toToken<TAXONOMY_TYPE>())
        assertThat(autoSwatchProduct.lifecycleState).isEqualTo(PUBLISHED)
        assertThat(autoSwatchProduct.variationMap).isEqualTo(variationMap)
    }

    @Test
    fun `leaves the taxonomy type token null when the product has no taxonomy type`() {
        val product = Product(token = PRODUCT_TOKEN, lifecycleState = PUBLISHED)

        assertThat(producer.produces(product).single().taxonomyTypeToken).isNull()
    }

    @Test
    fun `includes only published options`() {
        val product = Product(
            token = PRODUCT_TOKEN,
            lifecycleState = PUBLISHED,
            options = listOf(
                ProductOption(token = "po_published", lifecycleState = PUBLISHED),
                ProductOption(token = "po_draft", lifecycleState = DRAFT),
                ProductOption(token = "po_null_state"),
            ),
        )

        val options = producer.produces(product).single().options

        assertThat(options.map { it.token }).containsExactly("po_published".toToken<PRODUCT_OPTION>())
    }

    @Test
    fun `maps each option's variations and takes its first image`() {
        val firstImage = Image(url = "https://example.test/first.jpg")
        val variation = ProductVariation(name = "Blue")
        val product = Product(
            token = PRODUCT_TOKEN,
            lifecycleState = PUBLISHED,
            options = listOf(
                ProductOption(
                    token = "po_1",
                    lifecycleState = PUBLISHED,
                    variations = listOf(variation),
                    images = listOf(firstImage, Image(url = "https://example.test/second.jpg")),
                ),
            ),
        )

        val option = producer.produces(product).single().options.single()

        assertThat(option.variations).containsExactly(variation)
        assertThat(option.image).isEqualTo(firstImage)
    }

    @Test
    fun `leaves the option image null when the option has no images`() {
        val product = Product(
            token = PRODUCT_TOKEN,
            lifecycleState = PUBLISHED,
            options = listOf(ProductOption(token = "po_1", lifecycleState = PUBLISHED)),
        )

        assertThat(producer.produces(product).single().options.single().image).isNull()
    }
}
