package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.producers.ProductImageCandidateSet
import com.faire.product_listing_quality.decision.DecisionSource
import com.faire.product_listing_quality.decision.ProductContentDecisionResponse
import com.faire.product_listing_quality.decision.ProductContentDecisionXpArm
import com.faire.product_listing_quality.decision.ProductImageDecision
import com.faire.product_listing_quality.decision.ProductImageDecisionResponse
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class PdpBanditMergedProductContentSuggestionsProducerTest {
    private val producer = PdpBanditMergedProductContentSuggestionsProducer()

    private val productToken = Token.generate<PRODUCT>()
    private val product = Product(token = productToken.id)
    private val rawSuggestion = ProductContentSuggestion(productToken = productToken)

    /**
     * With no bandit decisions the merger returns the suggestions unchanged, so the raw suggestion must pass
     * through rather than being dropped.
     */
    @Test
    fun `passes the raw suggestion through when there are no image decisions`() {
        val result = producer.produces(
            product = product,
            rawSuggestion = rawSuggestion,
            productImageCandidateSet = emptyCandidateSet(),
            productContentDecisionResponse = decisionResponse(),
        )

        assertThat(result).isEqualTo(rawSuggestion)
    }

    @Test
    fun `produces null when there is no raw suggestion and nothing to merge`() {
        val result = producer.produces(
            product = product,
            rawSuggestion = null,
            productImageCandidateSet = emptyCandidateSet(),
            productContentDecisionResponse = decisionResponse(),
        )

        assertThat(result).isNull()
    }

    /**
     * `Product.token` is optional on the wire. Without it there is no key to look the merged result up by, so the
     * raw suggestion is returned untouched rather than silently becoming null.
     */
    @Test
    fun `returns the raw suggestion unchanged for a product with no token`() {
        val result = producer.produces(
            product = Product(token = null),
            rawSuggestion = rawSuggestion,
            productImageCandidateSet = emptyCandidateSet(),
            productContentDecisionResponse = decisionResponse(),
        )

        assertThat(result).isEqualTo(rawSuggestion)
    }

    @Test
    fun `produces null for a token-less product with no raw suggestion`() {
        val result = producer.produces(
            product = Product(token = null),
            rawSuggestion = null,
            productImageCandidateSet = emptyCandidateSet(),
            productContentDecisionResponse = decisionResponse(),
        )

        assertThat(result).isNull()
    }

    @Test
    fun `does not merge a MODEL bandit decision for a control retailer`() {
        val original = Image(token = "i_original", type = Image.Type.HERO, url = "https://example.com/o.jpg")
        val chosen = Image(token = "i_chosen", type = Image.Type.PRODUCT, url = "https://example.com/c.jpg")
        val candidateSet = ProductImageCandidateSet(
            candidates = listOf(),
            imagesByProductToken = mapOf(
                productToken to mapOf(
                    original.token!!.toToken<IMAGE>() to original,
                    chosen.token!!.toToken<IMAGE>() to chosen,
                ),
            ),
        )
        val decisionResponse = ProductContentDecisionResponse(
            imageResponse = ProductImageDecisionResponse(
                decisions = listOf(
                    ProductImageDecision.Chosen(
                        productToken = productToken,
                        source = DecisionSource.MODEL,
                        imageToken = chosen.token!!.toToken(),
                        explorationType = null,
                        propensity = null,
                    ),
                ),
                modelVersion = "HIS_BANDIT_V3",
            ),
            xpArm = ProductContentDecisionXpArm.CONTROL,
        )

        val result = producer.produces(
            product = product,
            rawSuggestion = rawSuggestion,
            productImageCandidateSet = candidateSet,
            productContentDecisionResponse = decisionResponse,
        )

        assertThat(result).isEqualTo(rawSuggestion)
    }

    private fun emptyCandidateSet(): ProductImageCandidateSet {
        return ProductImageCandidateSet(candidates = listOf(), imagesByProductToken = mapOf())
    }

    private fun decisionResponse(): ProductContentDecisionResponse {
        return ProductContentDecisionResponse(
            imageResponse = ProductImageDecisionResponse(decisions = listOf(), modelVersion = null),
            xpArm = ProductContentDecisionXpArm.TREATMENT,
        )
    }
}
