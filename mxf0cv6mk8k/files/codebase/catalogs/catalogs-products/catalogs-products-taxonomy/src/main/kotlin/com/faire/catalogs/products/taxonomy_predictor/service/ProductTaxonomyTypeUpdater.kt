package com.faire.catalogs.products.taxonomy_predictor.service

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.taxonomy.api.ProductTaxonomyEditor
import com.faire.catalogs.products.taxonomy_predictor.service.TaxonomyPredictionPlan.Companion.SKIP
import com.faire.catalogs.products.taxonomy_predictor.service.TaxonomyPredictionPlan.ReviewRequest
import com.faire.catalogs.products.taxonomy_predictor.service.TaxonomyPredictionPlan.TaxonomyWrite
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.events.EventRecorder
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.products.taxonomy_predictor.ProductTaxonomyTypePredictor
import com.faire.products.taxonomy_predictor.TaxonomyTypePredictionProduct
import com.faire.proto.data.ProductTaxonomyTypeSource.Status.INFERRED_BY_DS
import com.faire.proto.data.TaxonomyType
import jakarta.inject.Inject
import jakarta.inject.Singleton

data class ApplyPredictionResult(
    val wasApplied: Boolean,
    val retry: Boolean,
    val taxonomyType: TaxonomyType? = null,
) {
    companion object {
        val RETRY = ApplyPredictionResult(wasApplied = false, retry = true)
        val NOT_APPLIED = ApplyPredictionResult(wasApplied = false, retry = false)

        fun applied(taxonomyType: TaxonomyType?) = ApplyPredictionResult(
            wasApplied = true,
            retry = false,
            taxonomyType = taxonomyType,
        )
    }
}

private val logger = Logger.getLogger(ProductArea.TAXONOMY)

/**
 * Predicts a product's taxonomy type and carries out the resulting [TaxonomyPredictionPlan]. Decisions live in
 * [TaxonomyPredictionPlanner]; this class only does the I/O.
 */
@Singleton
@TagProductArea(ProductArea.TAXONOMY)
class ProductTaxonomyTypeUpdater @Inject internal constructor(
    private val eventRecorder: EventRecorder,
    private val sessionDataProvider: SessionDataProvider,
    private val productTaxonomyTypePredictor: ProductTaxonomyTypePredictor,
    private val productTaxonomyEditor: ProductTaxonomyEditor,
    private val transactor: Transactor,
    private val productFetcher: CatalogProductFetcher,
) {
    /**
     * Predicts [product]'s taxonomy type, then applies the plan's write and queues its review, but only if the stored
     * type hasn't changed since [product] was read. Must be called outside a transaction, since prediction makes
     * remote calls.
     *
     * @return [ApplyPredictionResult.applied] when a type (or null) was written, and
     *   [ApplyPredictionResult.NOT_APPLIED] otherwise.
     */
    fun applyPredictedTaxonomyType(
        product: TaxonomyTypePredictionProduct,
        productCreationSource: ProductCreationSource,
    ): ApplyPredictionResult {
        val productToken = checkNotNull(product.token)

        val prediction = productTaxonomyTypePredictor.calculatePrediction(
            product = product,
            productCreationSource = productCreationSource,
        )
        recordPredictionSelected(productToken, prediction.predictedTaxonomyType)

        val plan = TaxonomyPredictionPlanner.plan(prediction, product, productCreationSource)
        if (plan == SKIP) {
            logger.warn("Prediction not applied for $productToken. Prediction: ${prediction.predictedTaxonomyType?.token}")
            return ApplyPredictionResult.NOT_APPLIED
        }

        return executePlan(product, plan)
    }

    fun applyBooksLlmFallback(
        product: TaxonomyTypePredictionProduct,
        currentTaxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ): ApplyPredictionResult {
        val prediction = productTaxonomyTypePredictor.calculateBooksLlmFallbackPrediction(product)
        if (prediction.retry) {
            return ApplyPredictionResult.RETRY
        }
        recordPredictionSelected(product.token!!, prediction.predictedTaxonomyType)

        val plan = TaxonomyPredictionPlanner.planBooksFallbackBackfill(prediction, currentTaxonomyTypeToken)
        if (plan == SKIP) {
            return ApplyPredictionResult.NOT_APPLIED
        }
        return executePlan(product, plan)
    }

    private fun executePlan(
        product: TaxonomyTypePredictionProduct,
        plan: TaxonomyPredictionPlan,
    ): ApplyPredictionResult {
        val productToken = checkNotNull(product.token)
        if (!writeIfStoredTypeUnchanged(productToken, product.taxonomyType, plan.write)) {
            return ApplyPredictionResult.NOT_APPLIED
        }

        when (val review = plan.review) {
            is ReviewRequest.AuditSample -> productTaxonomyTypePredictor.onPostPrediction(
                productToken = productToken,
                brandToken = product.brandToken,
                predictedTaxonomyType = review.predictedTaxonomyTypeToken,
                source = review.source,
            )
            is ReviewRequest.GuaranteedAudit -> productTaxonomyTypePredictor.createGuaranteedReviewForPrediction(
                productToken = productToken,
                brandToken = product.brandToken,
                predictedTaxonomyType = review.predictedTaxonomyTypeToken,
                source = review.source,
            )
            is ReviewRequest.Suggestion -> productTaxonomyTypePredictor.createReviewForSuggestedPrediction(
                productToken = productToken,
                brandToken = product.brandToken,
                expectedTaxonomyTypeToken = review.expectedTaxonomyTypeToken,
                suggestedTaxonomyTypeToken = review.suggestedTaxonomyTypeToken,
                source = review.source,
            )
            null -> Unit
        }

        if (plan.write == null) {
            return ApplyPredictionResult.NOT_APPLIED
        }
        return ApplyPredictionResult.applied(plan.write.taxonomyType)
    }

    /**
     * In one transaction, confirms the stored type still equals [expectedTaxonomyType] (the type the prediction was
     * made from) and, if so, applies [write] with `INFERRED_BY_DS`. A null [write] only performs the check.
     *
     * @return false when the type changed during prediction; nothing is written and the plan must be dropped.
     */
    private fun writeIfStoredTypeUnchanged(
        productToken: Token<PRODUCT>,
        expectedTaxonomyType: TaxonomyType?,
        write: TaxonomyWrite?,
    ): Boolean = transactor.callPrimary { session ->
        val dbProduct = productFetcher.findMutableByToken(session, productToken)
        val expectedTaxonomyTypeToken = expectedTaxonomyType?.token?.toValidatedToken<TAXONOMY_TYPE>()

        if (dbProduct.taxonomyTypeToken != expectedTaxonomyTypeToken) {
            logger.warn(
                "Taxonomy type changed for $productToken from ${dbProduct.taxonomyType?.name} to" +
                    " $expectedTaxonomyType during prediction. Skipping.",
            )
            return@callPrimary false
        }

        if (write != null) {
            productTaxonomyEditor.updateProductTaxonomy(
                session = session,
                productToken = productToken,
                taxonomyTypeToken = write.taxonomyType?.token?.toValidatedToken<TAXONOMY_TYPE>(),
                taxonomyTypeSourceStatus = INFERRED_BY_DS,
                allowNullTaxonomyTypeWrites = true, // Allow overwriting an existing product type with null
            )
        }
        true
    }

    /** Records which type the predictor selected, whether or not it ends up applied. */
    private fun recordPredictionSelected(productToken: Token<PRODUCT>, predictedTaxonomyType: TaxonomyType?) {
        eventRecorder.recordEndpoint(
            sessionData = sessionDataProvider.get(),
            path = "/api/product/taxonomy-type-predictor/prediction-selected" +
                "?productToken=$productToken&" +
                "taxonomyToken=${predictedTaxonomyType?.token}",
        )
    }
}
