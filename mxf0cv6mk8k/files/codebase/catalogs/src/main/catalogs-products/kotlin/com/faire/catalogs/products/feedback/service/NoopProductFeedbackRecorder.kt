package com.faire.catalogs.products.feedback.service

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.TokenType.USER
import com.faire.persistence.WriteSession
import com.faire.product.ProductFeedbackRecorder
import com.faire.proto.data.ProductFeedbackData
import com.faire.proto.data.ProductTaxonomyTypeSource
import com.faire.proto.data.SubmitProductFeedbackRequest
import com.faire.proto.data.SubmitProductFeedbackResponse
import com.faire.taxonomy.DbTaxonomyAttribute
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class NoopProductFeedbackRecorder @Inject constructor() : ProductFeedbackRecorder {
    override fun submitProductFeedback(
        userToken: Token<USER>?,
        productToken: Token<PRODUCT>,
        request: SubmitProductFeedbackRequest,
    ): SubmitProductFeedbackResponse {
        return SubmitProductFeedbackResponse()
    }

    override fun handleTaxonomyTypeChange(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        oldTaxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        newTaxonomyTypeToken: Token<TAXONOMY_TYPE>?,
        taxonomyTypeSourceStatus: ProductTaxonomyTypeSource.Status?,
    ) {
        // No-op
    }

    override fun createDelayedFeedbackForUntypedProduct(productToken: Token<PRODUCT>) {
        // No-op
    }

    override fun invalidatePendingUntypedProductFeedback(session: WriteSession, productToken: Token<PRODUCT>) {
        // No-op
    }

    override fun updateAllPendingWrongCategorizationFeedbacks(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        newStatus: ProductFeedbackData.Status,
    ) {
        // No-op
    }

    override fun updateAllPendingWrongAttributeValuesFeedbacks(
        session: WriteSession,
        productToken: Token<PRODUCT>,
        dbTaxonomyAttribute: DbTaxonomyAttribute,
        newStatus: ProductFeedbackData.Status,
    ) {
        // No-op
    }

    override fun createReviewForPredictedTaxonomyType(
        productToken: Token<PRODUCT>,
        source: ProductFeedbackData.Source,
        guaranteed: Boolean,
    ) {
        // No-op
    }

    override fun createReviewForOfflineTaxonomyTypePrediction(productToken: Token<PRODUCT>) {
        // No-op
    }

    override fun createFeedbackForFailedPrediction(productToken: Token<PRODUCT>) {
        // No-op
    }

    override fun createReviewForSuggestedTaxonomyType(
        productToken: Token<PRODUCT>,
        suggestedTaxonomyTypeToken: Token<TAXONOMY_TYPE>,
        source: ProductFeedbackData.Source,
    ) {
        // No-op
    }
}
