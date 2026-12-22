package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product_listing_quality.decision.ProductContentDecisionSurfaces
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class PdpProductImageCandidatesProducerTest {
    private val producer = PdpProductImageCandidatesProducer()

    private val productToken = Token.generate<PRODUCT>()
    private val productImageToken = Token.generate<IMAGE>()
    private val optionImageToken = Token.generate<IMAGE>()

    @Test
    fun `builds a candidate set keyed by the product token`() {
        val result = producer.produces(
            Product(token = productToken.id, images = listOf(image(productImageToken.id))),
        )

        assertThat(result.imagesByProductToken).containsKey(productToken)
        assertThat(result.surface).isEqualTo(ProductContentDecisionSurfaces.PRODUCT_DETAILS)
    }

    @Test
    fun `includes the product's own images as candidates`() {
        val result = producer.produces(
            Product(token = productToken.id, images = listOf(image(productImageToken.id))),
        )

        assertThat(result.imagesByProductToken[productToken]).containsKey(productImageToken)
    }

    /**
     * `selectProductPrimaryImage` falls back to option images when the product carries none, and Layout's
     * converter does populate option images — so an option-only product must still yield candidates.
     */
    @Test
    fun `includes option images when the product has none of its own`() {
        val result = producer.produces(
            Product(
                token = productToken.id,
                images = listOf(),
                options = listOf(
                    ProductOption(
                        token = Token.generate<PRODUCT_OPTION>().id,
                        images = listOf(image(optionImageToken.id)),
                    ),
                ),
            ),
        )

        assertThat(result.imagesByProductToken[productToken]).containsKey(optionImageToken)
    }

    /**
     * `Product.token` is optional on the wire. Without it there is nothing to key the set by, so an empty set is
     * returned rather than throwing — the downstream merger treats an empty set as "no bandit decision applies".
     */
    @Test
    fun `produces an empty candidate set for a product with no token`() {
        val result = producer.produces(Product(token = null, images = listOf(image(productImageToken.id))))

        assertThat(result.candidates).isEmpty()
        assertThat(result.imagesByProductToken).isEmpty()
        assertThat(result.surface).isEqualTo(ProductContentDecisionSurfaces.PRODUCT_DETAILS)
    }

    @Test
    fun `produces an empty image map for a product with no images at all`() {
        val result = producer.produces(Product(token = productToken.id, images = listOf(), options = listOf()))

        assertThat(result.imagesByProductToken[productToken].orEmpty()).isEmpty()
    }

    private fun image(token: String): Image = Image(token = token)
}
