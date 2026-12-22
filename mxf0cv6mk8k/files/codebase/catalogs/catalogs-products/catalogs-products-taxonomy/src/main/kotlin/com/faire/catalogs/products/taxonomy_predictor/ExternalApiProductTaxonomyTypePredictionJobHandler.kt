package com.faire.catalogs.products.taxonomy_predictor

import com.faire.catalogs.products.settings.CatalogsProductsSetting.ENABLE_EXTERNAL_API_TAXONOMY_TYPE_PREDICTION_261126
import com.faire.catalogs.products.taxonomy_predictor.jobs.ExternalApiProductTaxonomyTypePredictionJob
import com.faire.catalogs.products.taxonomy_predictor.service.StoredProductTaxonomyTypePredictor
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.TAXONOMY)
class ExternalApiProductTaxonomyTypePredictionJobHandler @Inject internal constructor(
    private val storedProductTaxonomyTypePredictor: StoredProductTaxonomyTypePredictor,
    private val settings: Settings,
) : JobHandler<ExternalApiProductTaxonomyTypePredictionJob> {
    override fun handle(job: ExternalApiProductTaxonomyTypePredictionJob): JobRun {
        if (!settings.get(job.brandToken, ENABLE_EXTERNAL_API_TAXONOMY_TYPE_PREDICTION_261126)) {
            return JobRun.done("External API taxonomy prediction is disabled")
        }

        storedProductTaxonomyTypePredictor.predictAndApply(
            productToken = job.productToken,
            source = job.source,
            overrideExistingTaxonomyType = false,
        )
        return JobRun.done()
    }
}
