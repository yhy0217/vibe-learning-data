package com.faire.catalogs.taxonomy.service

import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.products.taxonomy_predictor.ProductTaxonomyTypePredictionJob
import com.faire.common.Randoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionDataProvider
import com.faire.core.time.Clock
import com.faire.events.EventRecorder
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.product.ProductCreationSource
import com.faire.proto.admin.PredictTaxonomyRequest
import com.faire.proto.admin.PredictTaxonomyResponse
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith.BRAND_PORTAL_MULTIPLE_PRODUCTS
import com.faire.proto.data.RecordClientEventRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import java.time.Duration
import org.joda.time.Duration as JodaDuration

private val logger = Logger.getLogger(ProductArea.TAXONOMY)

private const val CLICKED_PREDICT_TAXONOMY_EVENT_KEY = "admin-brand_predict_taxonomy-click"
private const val CHUNK_SIZE = 100
private const val MAX_DELAY_MINUTES = 5L

/**
 * Runs taxonomy prediction for all products of a brand that have been updated recently.
 *
 * This utility is exposed in the admin UI for BPOs to run prediction after manually modifying the brand's catalog.
 */
@Singleton
internal class AdminBulkTaxonomyPrediction @Inject constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val randoms: Randoms,
    private val jobPublisher: JobPublisher,
    private val eventRecorder: EventRecorder,
    private val sessionDataProvider: SessionDataProvider,
) {
    fun submitBulkPredictTaxonomy(
        brandToken: Token<BRAND>,
        request: PredictTaxonomyRequest,
    ): PredictTaxonomyResponse {
        val minUpdatedAt =
            request.updateWindowHours?.let { clock.currentDateTime().minus(JodaDuration.standardHours(it)) }
        val numProductsUpdated = regeneratePredictions(
            brandToken = brandToken,
            minUpdatedAt = minUpdatedAt,
            keepExistingTaxonomyType = request.keepExisting ?: false,
        )

        eventRecorder.recordPeteEvent(
            sessionData = sessionDataProvider.getOrThrow(),
            request = RecordClientEventRequest(
                eventKey = CLICKED_PREDICT_TAXONOMY_EVENT_KEY,
                path = "/api/admin/brand/{BRAND}/predict-taxonomy",
                parameterTokens = listOf(brandToken.id),
            ),
            clientInitiated = false,
        )

        return PredictTaxonomyResponse(
            numProductsUpdated = numProductsUpdated.toLong(),
        )
    }

    private fun regeneratePredictions(
        brandToken: Token<BRAND>,
        minUpdatedAt: DateTime?,
        keepExistingTaxonomyType: Boolean,
    ): Int {
        return transactor.callPrimaryReadOnly { session ->
            val productTokens = session.createYawnProjectedCriteria(
                DbCatalogProductTable,
            ) { products ->
                addEq(products.brandToken, brandToken)
                if (minUpdatedAt != null) {
                    addGt(products.updatedAt, minUpdatedAt)
                }
                if (keepExistingTaxonomyType) {
                    addIsNull(products.taxonomyTypeToken)
                }
                addNotEq(products.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)
                project(products.token)
            }.list()

            for (productTokensChunk in productTokens.chunked(CHUNK_SIZE)) {
                jobPublisher.publishBatch(
                    productTokensChunk.map { productToken ->
                        JobWithDelay(
                            job = ProductTaxonomyTypePredictionJob(
                                productToken = productToken,
                                // Fake the creation source to ensure eligibility for LMM prediction.
                                source = ProductCreationSource(
                                    createdBy = Product.CreatedBy.FAIRE,
                                    createdByUserToken = null,
                                    createdWith = BRAND_PORTAL_MULTIPLE_PRODUCTS,
                                ),
                                overrideExistingTaxonomyType = true,
                            ),
                            delay = Duration.ofMinutes(randoms.nextLong(MAX_DELAY_MINUTES)) + Duration.ofSeconds(1),
                        )
                    },
                )
            }

            logger.info("Scheduled taxonomy prediction for ${productTokens.size} products of brand $brandToken")
            productTokens.size
        }
    }
}
