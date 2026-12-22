package com.faire.catalogs.products.taxonomy_predictor

import com.faire.api.common.toValidatedToken
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.products.taxonomy.api.ProductTaxonomyEditor
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.MqJob
import com.faire.core.jobqueue.annotations.DataSciencePublishedJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.products.taxonomy_predictor.ProductTaxonomyTypePredictor
import com.faire.proto.data.ProductTaxonomyTypeSource.Status.INFERRED_BY_DS
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Job to correct taxonomy types with offline predicted values.
 */
@DataSciencePublishedJob
data class OfflineTaxonomyCorrectionJob(
    val productToken: String,
    val taxonomyTypeToken: String,
    val requiresReview: Boolean,
) : MqJob

/**
 * Backfill taxonomy types as a result of offline prediction runs.
 */
@Singleton
@TagProductArea(ProductArea.TAXONOMY)
internal class OfflineTaxonomyCorrectionJobHandler @Inject internal constructor(
    private val productTaxonomyEditor: ProductTaxonomyEditor,
    private val productFetcher: CatalogProductFetcher,
    private val transactor: Transactor,
    private val predictionService: ProductTaxonomyTypePredictor,
) : JobHandler<OfflineTaxonomyCorrectionJob> {
    override fun handle(job: OfflineTaxonomyCorrectionJob): JobRun {
        val (productToken, taxonomyTypeToken) = try {
            val productToken = job.productToken.toValidatedToken<PRODUCT>()
            val taxonomyTypeToken = job.taxonomyTypeToken.toValidatedToken<TAXONOMY_TYPE>()
            productToken to taxonomyTypeToken
        } catch (e: Exception) {
            return JobRun.abort("Invalid token in OfflineTaxonomyCorrectionJob", e)
        }

        val brandToken = transactor.callPrimary { session ->
            val dbProduct = productFetcher.findMutableByToken(session, productToken)
            if (dbProduct.taxonomyTypeToken == taxonomyTypeToken) {
                throw JobHandler.SkipJobException(
                    "Taxonomy type ${job.taxonomyTypeToken} already assigned" +
                        " to product ${job.productToken}",
                )
            }

            productTaxonomyEditor.updateProductTaxonomy(
                session = session,
                productToken = productToken,
                taxonomyTypeToken = taxonomyTypeToken,
                taxonomyTypeSourceStatus = INFERRED_BY_DS,
            )

            dbProduct.brandToken
        }

        if (job.requiresReview) {
            predictionService.createReviewForOfflinePrediction(
                productToken = productToken,
                brandToken = brandToken,
                predictedTaxonomyType = taxonomyTypeToken,
            )
        }

        return JobRun.done()
    }
}
