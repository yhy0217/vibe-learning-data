package com.faire.catalogs.products.taxonomy_predictor

import com.faire.catalogs.products.taxonomy_predictor.service.TaxonomyPredictionPlan
import com.faire.catalogs.products.taxonomy_predictor.service.TaxonomyPredictionPlan.Companion.SKIP
import com.faire.catalogs.products.taxonomy_predictor.service.TaxonomyPredictionPlan.ReviewRequest.AuditSample
import com.faire.catalogs.products.taxonomy_predictor.service.TaxonomyPredictionPlan.ReviewRequest.GuaranteedAudit
import com.faire.catalogs.products.taxonomy_predictor.service.TaxonomyPredictionPlan.ReviewRequest.Suggestion
import com.faire.catalogs.products.taxonomy_predictor.service.TaxonomyPredictionPlan.TaxonomyWrite
import com.faire.catalogs.products.taxonomy_predictor.service.TaxonomyPredictionPlanner.plan
import com.faire.catalogs.products.taxonomy_predictor.service.TaxonomyPredictionPlanner.planBooksFallbackBackfill
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductCreationSource
import com.faire.products.taxonomy_predictor.ProductTaxonomyTypePredictor.ProductTaxonomyPrediction
import com.faire.products.taxonomy_predictor.TaxonomyTypePredictionProduct
import com.faire.proto.data.Product.CreatedBy
import com.faire.proto.data.Product.CreatedWith
import com.faire.proto.data.ProductFeedbackData.Source.LLAVA_PREDICTION
import com.faire.proto.data.ProductFeedbackData.Source.LLM_PREDICTION
import com.faire.proto.data.ProductFeedbackData.Source.NO_TAXONOMY
import com.faire.proto.data.ProductFeedbackData.Source.OFFLINE_PREDICTION
import com.faire.proto.data.TaxonomyType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TAXONOMY)
internal class TaxonomyPredictionPlannerTest {
    private val predictedType = taxonomyType()
    private val llmSuggestedType = taxonomyType()
    private val currentType = taxonomyType()

    @Test
    fun `skips an ineligible prediction`() {
        val prediction = ProductTaxonomyPrediction.INELIGIBLE

        val result = plan(prediction, product(currentType, hasUserDefinedType = true), faireAssistSource())

        assertThat(result).isEqualTo(SKIP)
    }

    @Test
    fun `writes a LLaVA-predicted type and samples a LLAVA_PREDICTION audit`() {
        val prediction = prediction(predictedType = predictedType, suggestedType = null)

        val result = plan(prediction, product(taxonomyType = null), brandSource())

        assertThat(result).isEqualTo(
            TaxonomyPredictionPlan(
                write = TaxonomyWrite(predictedType),
                review = AuditSample(predictedTaxonomyTypeToken = predictedType.typeToken(), source = LLAVA_PREDICTION),
            ),
        )
    }

    @Test
    fun `writes an LLM-served type and samples an LLM_PREDICTION audit`() {
        val prediction = prediction(predictedType = predictedType, suggestedType = null, servedByLlm = true)

        val result = plan(prediction, product(taxonomyType = null), brandSource())

        assertThat(result).isEqualTo(
            TaxonomyPredictionPlan(
                write = TaxonomyWrite(predictedType),
                review = AuditSample(predictedTaxonomyTypeToken = predictedType.typeToken(), source = LLM_PREDICTION),
            ),
        )
    }

    @Test
    fun `writes a LLaVA book type the LLM did not resolve and requests a guaranteed review`() {
        val prediction = prediction(predictedType = predictedType, suggestedType = null, bookTypeUnresolvedByLlm = true)

        val result = plan(prediction, product(taxonomyType = null), brandSource())

        assertThat(result).isEqualTo(
            TaxonomyPredictionPlan(
                write = TaxonomyWrite(predictedType),
                review = GuaranteedAudit(
                    predictedTaxonomyTypeToken = predictedType.typeToken(),
                    source = LLM_PREDICTION,
                ),
            ),
        )
    }

    @Test
    fun `writes the generic book type and queues an LLM_PREDICTION suggestion that waits for it`() {
        val prediction = prediction(predictedType = predictedType, suggestedType = llmSuggestedType)

        val result = plan(prediction, product(taxonomyType = null), brandSource())

        assertThat(result).isEqualTo(
            TaxonomyPredictionPlan(
                write = TaxonomyWrite(predictedType),
                review = Suggestion(
                    expectedTaxonomyTypeToken = predictedType.typeToken(),
                    suggestedTaxonomyTypeToken = llmSuggestedType.typeToken(),
                    source = LLM_PREDICTION,
                ),
            ),
        )
    }

    @Test
    fun `skips the null write and queues a NO_TAXONOMY suggestion that waits for the current type`() {
        val prediction = prediction(predictedType = null, suggestedType = llmSuggestedType)

        val result = plan(prediction, product(currentType, hasUserDefinedType = true), faireAssistSource())

        assertThat(result).isEqualTo(
            TaxonomyPredictionPlan(
                write = null,
                review = Suggestion(
                    expectedTaxonomyTypeToken = currentType.typeToken(),
                    suggestedTaxonomyTypeToken = llmSuggestedType.typeToken(),
                    source = NO_TAXONOMY,
                ),
            ),
        )
    }

    @Test
    fun `null-writes a Faire-assist product's own type without a suggestion`() {
        val prediction = prediction(predictedType = null, suggestedType = null)

        val result = plan(prediction, product(currentType, hasUserDefinedType = true), faireAssistSource())

        assertThat(result).isEqualTo(TaxonomyPredictionPlan(write = TaxonomyWrite(null), review = null))
    }

    @Test
    fun `null-writes a brand product without its own type`() {
        val prediction = prediction(predictedType = null, suggestedType = null)

        val result = plan(prediction, product(taxonomyType = null), brandSource())

        assertThat(result).isEqualTo(TaxonomyPredictionPlan(write = TaxonomyWrite(null), review = null))
    }

    @Test
    fun `does not null-write a brand product's own type`() {
        val prediction = prediction(predictedType = null, suggestedType = null)

        val result = plan(prediction, product(currentType, hasUserDefinedType = true), brandSource())

        assertThat(result).isEqualTo(SKIP)
    }

    @Test
    fun `books backfill writes a high-confidence type without opening a review`() {
        val prediction = prediction(predictedType = predictedType, suggestedType = null)

        val result = planBooksFallbackBackfill(prediction, currentType.typeToken())

        assertThat(result).isEqualTo(
            TaxonomyPredictionPlan(write = TaxonomyWrite(predictedType), review = null),
        )
    }

    @Test
    fun `books backfill keeps the stored type and queues an OFFLINE_PREDICTION suggestion`() {
        val prediction = prediction(predictedType = null, suggestedType = llmSuggestedType)

        val result = planBooksFallbackBackfill(prediction, currentType.typeToken())

        assertThat(result).isEqualTo(
            TaxonomyPredictionPlan(
                write = null,
                review = Suggestion(
                    expectedTaxonomyTypeToken = currentType.typeToken(),
                    suggestedTaxonomyTypeToken = llmSuggestedType.typeToken(),
                    source = OFFLINE_PREDICTION,
                ),
            ),
        )
    }

    @Test
    fun `books backfill skips without opening a review when the LLM returns nothing`() {
        val prediction = prediction(predictedType = null, suggestedType = null)

        val result = planBooksFallbackBackfill(prediction, currentType.typeToken())

        assertThat(result).isEqualTo(SKIP)
    }

    private fun prediction(
        predictedType: TaxonomyType?,
        suggestedType: TaxonomyType?,
        servedByLlm: Boolean = false,
        bookTypeUnresolvedByLlm: Boolean = false,
    ) = ProductTaxonomyPrediction(
        eligibleForPrediction = true,
        predictedTaxonomyType = predictedType,
        suggestedReviewTaxonomyType = suggestedType,
        servedByLlm = servedByLlm,
        bookTypeUnresolvedByLlm = bookTypeUnresolvedByLlm,
    )

    private fun product(taxonomyType: TaxonomyType?, hasUserDefinedType: Boolean = false) =
        TaxonomyTypePredictionProduct(
            token = Token.generate<PRODUCT>(),
            name = "Picture book",
            description = null,
            taxonomyType = taxonomyType,
            hasUserDefinedTaxonomyType = hasUserDefinedType,
            brandToken = Token.generate<BRAND>(),
            imageUrl = null,
        )

    private fun brandSource() = ProductCreationSource(
        createdBy = CreatedBy.BRAND,
        createdByUserToken = null,
        createdWith = CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
    )

    private fun faireAssistSource() = ProductCreationSource(
        createdBy = CreatedBy.FAIRE,
        createdByUserToken = null,
        createdWith = CreatedWith.ADMIN_BULK_IMPORT_CSV,
    )

    private fun taxonomyType() = TaxonomyType(token = Token.generate<TAXONOMY_TYPE>().id)

    private fun TaxonomyType.typeToken(): Token<TAXONOMY_TYPE> = token!!.toToken()
}
