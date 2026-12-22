package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenCharGenerators
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionMatchClassifier.Candidate
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionMatchClassifier.Outcome
import com.faire.shop_integration.faire.brand.entity_resolution.EntityResolutionMatchClassifier.VariantState
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private const val POTENTIAL_MATCH_MIN_SCORE = 0.5
private const val HIGHLY_LIKELY_MATCH_MIN_SCORE = 0.8
private const val SHOPIFY_PRODUCT_ID = 8_000_000_001L
private const val OTHER_SHOPIFY_PRODUCT_ID = 8_000_000_002L
private const val FIRST_SHOPIFY_VARIANT_ID = 44_000_000_001L
private const val SECOND_SHOPIFY_VARIANT_ID = 44_000_000_002L
private const val OTHER_PRODUCT_SHOPIFY_VARIANT_ID = 44_000_000_003L

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class EntityResolutionMatchClassifierTest {
    private val runId = TokenCharGenerators.SECURE.generate()
    private val firstVariantKey = runItemKey(SHOPIFY_PRODUCT_ID, FIRST_SHOPIFY_VARIANT_ID)
    private val secondVariantKey = runItemKey(SHOPIFY_PRODUCT_ID, SECOND_SHOPIFY_VARIANT_ID)
    private val otherProductVariantKey = runItemKey(OTHER_SHOPIFY_PRODUCT_ID, OTHER_PRODUCT_SHOPIFY_VARIANT_ID)

    @Test
    fun `a score at the highly likely threshold is a link`() {
        assertThat(classifySingle(candidate(score = HIGHLY_LIKELY_MATCH_MIN_SCORE))).isEqualTo(Outcome.LINK)
    }

    @Test
    fun `a score just below the highly likely threshold is pending`() {
        assertThat(classifySingle(candidate(score = 0.7999))).isEqualTo(Outcome.PENDING)
    }

    @Test
    fun `a score at the potential threshold is pending`() {
        assertThat(classifySingle(candidate(score = POTENTIAL_MATCH_MIN_SCORE))).isEqualTo(Outcome.PENDING)
    }

    @Test
    fun `a score just below the potential threshold is no match`() {
        assertThat(classifySingle(candidate(score = 0.4999))).isEqualTo(Outcome.NO_MATCH)
    }

    @Test
    fun `an unusable or already claimed Faire option is no match whatever the score`() {
        val outcome = classifySingle(candidate(score = 0.99, isFaireOptionAvailable = false))

        assertThat(outcome).isEqualTo(Outcome.NO_MATCH)
    }

    @Test
    fun `a variant that is not found is reported as not found`() {
        val outcome = classifySingle(candidate(score = 0.99, variantState = VariantState.NOT_ON_POS_LINK))

        assertThat(outcome).isEqualTo(Outcome.VARIANT_NOT_FOUND)
    }

    @Test
    fun `a variant missing from the request is reported as not found`() {
        val outcome = classifySingle(candidate(score = 0.99, variantState = VariantState.NOT_IN_REQUEST))

        assertThat(outcome).isEqualTo(Outcome.VARIANT_NOT_FOUND)
    }

    @Test
    fun `a variant that is already linked is reported as already linked`() {
        val outcome = classifySingle(candidate(score = 0.99, variantState = VariantState.ALREADY_LINKED))

        assertThat(outcome).isEqualTo(Outcome.VARIANT_ALREADY_LINKED)
    }

    @Test
    fun `when two items want the same Faire option, the higher score keeps its outcome`() {
        val faireOptionToken = "po_shared".toToken<PRODUCT_OPTION>()
        val lower = candidate(runItemKey = firstVariantKey, score = 0.85, faireOptionToken = faireOptionToken)
        val higher = candidate(runItemKey = otherProductVariantKey, score = 0.95, faireOptionToken = faireOptionToken)

        val outcomes = classify(listOf(lower, higher))

        assertThat(outcomes).isEqualTo(mapOf(firstVariantKey to Outcome.NO_MATCH, otherProductVariantKey to Outcome.LINK))
    }

    @Test
    fun `a link item beats a pending item for the same Faire option`() {
        val faireOptionToken = "po_shared".toToken<PRODUCT_OPTION>()
        val pending = candidate(runItemKey = firstVariantKey, score = 0.6, faireOptionToken = faireOptionToken)
        val link = candidate(runItemKey = otherProductVariantKey, score = 0.85, faireOptionToken = faireOptionToken)

        val outcomes = classify(listOf(pending, link))

        assertThat(outcomes).isEqualTo(mapOf(firstVariantKey to Outcome.NO_MATCH, otherProductVariantKey to Outcome.LINK))
    }

    @Test
    fun `an already linked variant does not take its Faire option away from another item`() {
        val faireOptionToken = "po_shared".toToken<PRODUCT_OPTION>()
        val pending = candidate(runItemKey = firstVariantKey, score = 0.6, faireOptionToken = faireOptionToken)
        val alreadyLinked = candidate(
            runItemKey = secondVariantKey,
            score = 0.99,
            faireOptionToken = faireOptionToken,
            variantState = VariantState.ALREADY_LINKED,
        )

        val outcomes = classify(listOf(pending, alreadyLinked))

        assertThat(outcomes)
            .isEqualTo(mapOf(firstVariantKey to Outcome.PENDING, secondVariantKey to Outcome.VARIANT_ALREADY_LINKED))
    }

    @Test
    fun `a variant that is not found does not take its Faire option away from another item`() {
        val faireOptionToken = "po_shared".toToken<PRODUCT_OPTION>()
        val notFound = candidate(
            runItemKey = firstVariantKey,
            score = 0.99,
            faireOptionToken = faireOptionToken,
            variantState = VariantState.NOT_ON_POS_LINK,
        )
        val link = candidate(runItemKey = secondVariantKey, score = 0.85, faireOptionToken = faireOptionToken)

        val outcomes = classify(listOf(notFound, link))

        assertThat(outcomes).isEqualTo(mapOf(firstVariantKey to Outcome.VARIANT_NOT_FOUND, secondVariantKey to Outcome.LINK))
    }

    @Test
    fun `equal scores for the same Faire option are broken by run item key`() {
        val faireOptionToken = "po_shared".toToken<PRODUCT_OPTION>()
        val first = candidate(runItemKey = firstVariantKey, score = 0.9, faireOptionToken = faireOptionToken)
        val second = candidate(runItemKey = secondVariantKey, score = 0.9, faireOptionToken = faireOptionToken)

        val outcomes = classify(listOf(second, first))

        assertThat(outcomes).isEqualTo(mapOf(firstVariantKey to Outcome.LINK, secondVariantKey to Outcome.NO_MATCH))
    }

    private fun runItemKey(shopifyProductId: Long, shopifyVariantId: Long): String {
        return listOf(runId, shopifyProductId, shopifyVariantId)
            .joinToString(BrandEntityResolutionMatchesTableDef.RUN_ITEM_KEY_SEPARATOR)
    }

    private fun classifySingle(candidate: Candidate): Outcome {
        return classify(listOf(candidate)).getValue(candidate.runItemKey)
    }

    private fun classify(candidates: List<Candidate>): Map<String, Outcome> {
        return EntityResolutionMatchClassifier.classify(
            candidates = candidates,
            potentialMatchMinScore = POTENTIAL_MATCH_MIN_SCORE,
            highlyLikelyMatchMinScore = HIGHLY_LIKELY_MATCH_MIN_SCORE,
        )
    }

    private fun candidate(
        score: Double,
        runItemKey: String = firstVariantKey,
        faireOptionToken: Token<PRODUCT_OPTION> = Token.generate(),
        variantState: VariantState = VariantState.AVAILABLE,
        isFaireOptionAvailable: Boolean = true,
    ): Candidate {
        return Candidate(
            runItemKey = runItemKey,
            faireOptionToken = faireOptionToken,
            confidenceScore = score,
            variantState = variantState,
            isFaireOptionAvailable = isFaireOptionAvailable,
        )
    }
}
