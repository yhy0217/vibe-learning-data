package com.faire.carts.producers

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.enrichment.products.producers.BanditProductContentSuggestionService
import com.faire.enrichment.products.producers.ProductImageCandidateSet
import com.faire.persistence.Transactor
import com.faire.product_listing_quality.decision.DecisionSource
import com.faire.product_listing_quality.decision.ImageCandidate
import com.faire.product_listing_quality.decision.ProductCandidates
import com.faire.product_listing_quality.decision.ProductContentDecisionResponse
import com.faire.product_listing_quality.decision.ProductContentDecisionXpArm
import com.faire.product_listing_quality.decision.ProductImageDecision
import com.faire.product_listing_quality.decision.ProductImageDecisionResponse
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.Supplement
import com.faire.proto.data.Image
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val MODEL_VERSION = "HIS_BANDIT_V3"
private const val ORIGINAL_IMAGE_URL = "https://example.com/original.jpg"
private const val CHOSEN_IMAGE_URL = "https://example.com/chosen.jpg"

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class CartsBanditMergedProductContentSuggestionsProducerTest {
    private val productToken = Token.generate<PRODUCT>()
    private val originalImageToken = Token.generate<IMAGE>()
    private val chosenImageToken = Token.generate<IMAGE>()

    private val candidateSet = ProductImageCandidateSet(
        candidates = listOf(
            ProductCandidates(
                productToken = productToken,
                originalImageToken = originalImageToken,
                productFeatures = mapOf(),
                images = listOf(
                    ImageCandidate(imageToken = originalImageToken, imageFeatures = mapOf()),
                    ImageCandidate(imageToken = chosenImageToken, imageFeatures = mapOf()),
                ),
            ),
        ),
        imagesByProductToken = mapOf(
            productToken to mapOf(
                originalImageToken to Image(token = originalImageToken.id, url = ORIGINAL_IMAGE_URL),
                chosenImageToken to Image(token = chosenImageToken.id, url = CHOSEN_IMAGE_URL),
            ),
        ),
    )

    @Test
    fun `skips option-count query and merge for a control retailer`() {
        var replicaReadCalls = 0
        val transactor = mockk<Transactor> {
            every { callReplicaReadOnly<Map<Token<PRODUCT>, Long>>(any()) } answers {
                replicaReadCalls++
                mapOf(productToken to 2L)
            }
        }
        var mergeCalls = 0
        val banditService = mockk<BanditProductContentSuggestionService> {
            every { merge(any(), any(), any()) } answers {
                mergeCalls++
                firstArg()
            }
        }
        val producer = CartsBanditMergedProductContentSuggestionsProducer(banditService, transactor)
        val rawSuggestions = mapOf(productToken to ProductContentSuggestion(productToken = productToken))

        val result = producer.produces(
            suggestions = rawSuggestions,
            productImageCandidateSet = candidateSet,
            productContentDecisionResponse = decisionResponse(ProductContentDecisionXpArm.CONTROL),
        )

        assertThat(result).isEqualTo(rawSuggestions)
        assertThat(replicaReadCalls).isEqualTo(0)
        assertThat(mergeCalls).isEqualTo(0)
    }

    @Test
    fun `loads option counts and merges for a treatment retailer when suggestion lacks optionCount`() {
        var replicaReadCalls = 0
        val transactor = mockk<Transactor> {
            every { callReplicaReadOnly<Map<Token<PRODUCT>, Long>>(any()) } answers {
                replicaReadCalls++
                mapOf(productToken to 3L)
            }
        }
        val mergedSuggestions = mapOf(
            productToken to ProductContentSuggestion(
                productToken = productToken,
                supplement = Supplement(optionCount = 3),
            ),
        )
        var capturedCandidateSet: ProductImageCandidateSet? = null
        val banditService = mockk<BanditProductContentSuggestionService> {
            every { merge(any(), any(), any()) } answers {
                capturedCandidateSet = secondArg()
                mergedSuggestions
            }
        }
        val producer = CartsBanditMergedProductContentSuggestionsProducer(banditService, transactor)
        val rawSuggestions = mapOf(productToken to ProductContentSuggestion(productToken = productToken))

        val result = producer.produces(
            suggestions = rawSuggestions,
            productImageCandidateSet = candidateSet,
            productContentDecisionResponse = decisionResponse(ProductContentDecisionXpArm.TREATMENT),
        )

        assertThat(result).isEqualTo(mergedSuggestions)
        assertThat(replicaReadCalls).isEqualTo(1)
        assertThat(capturedCandidateSet!!.optionCountsByProductToken).containsExactlyEntriesOf(mapOf(productToken to 3))
    }

    @Test
    fun `skips option-count query for a treatment retailer when raw suggestion already has optionCount`() {
        var replicaReadCalls = 0
        val transactor = mockk<Transactor> {
            every { callReplicaReadOnly<Map<Token<PRODUCT>, Long>>(any()) } answers {
                replicaReadCalls++
                mapOf(productToken to 3L)
            }
        }
        var capturedCandidateSet: ProductImageCandidateSet? = null
        val banditService = mockk<BanditProductContentSuggestionService> {
            every { merge(any(), any(), any()) } answers {
                capturedCandidateSet = secondArg()
                firstArg()
            }
        }
        val producer = CartsBanditMergedProductContentSuggestionsProducer(banditService, transactor)
        val rawSuggestions = mapOf(
            productToken to ProductContentSuggestion(
                productToken = productToken,
                supplement = Supplement(optionCount = 1),
            ),
        )

        producer.produces(
            suggestions = rawSuggestions,
            productImageCandidateSet = candidateSet,
            productContentDecisionResponse = decisionResponse(ProductContentDecisionXpArm.TREATMENT),
        )

        assertThat(replicaReadCalls).isEqualTo(0)
        assertThat(capturedCandidateSet!!.optionCountsByProductToken).isEmpty()
    }

    private fun decisionResponse(xpArm: ProductContentDecisionXpArm): ProductContentDecisionResponse =
        ProductContentDecisionResponse(
            imageResponse = ProductImageDecisionResponse(
                decisions = listOf(
                    ProductImageDecision.Chosen(
                        productToken = productToken,
                        source = DecisionSource.MODEL,
                        imageToken = chosenImageToken,
                        explorationType = null,
                        propensity = 0.5,
                    ),
                ),
                modelVersion = MODEL_VERSION,
            ),
            xpArm = xpArm,
        )
}
