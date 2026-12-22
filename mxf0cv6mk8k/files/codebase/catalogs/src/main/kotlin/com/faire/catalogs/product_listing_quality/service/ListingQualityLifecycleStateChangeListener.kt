package com.faire.catalogs.product_listing_quality.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.product_listing_quality.real_time_recommendation.DescriptionRecommendationJob
import com.faire.catalogs.product_listing_quality.real_time_recommendation.images.AutoCropRecommendationJob
import com.faire.catalogs.products.service.CatalogsProductLifecycleStateChangeListener
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_PRODUCT_BULK_UPLOAD_IMAGE_AUTO_CROP
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
internal class ListingQualityLifecycleStateChangeListener @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) : CatalogsProductLifecycleStateChangeListener {
    override fun onProductFirstPublished(session: WriteSession, dbProduct: DbCatalogProduct) {
        val isAutoCropGenerationEnabled = settings.get(ENABLE_PRODUCT_BULK_UPLOAD_IMAGE_AUTO_CROP)
        if (isAutoCropGenerationEnabled) {
            jobPublisher.publish(AutoCropRecommendationJob(dbProduct.token))
        }
    }

    override fun onProductPublished(session: WriteSession, dbProduct: DbCatalogProduct) {
        if (dbProduct.taxonomyTypeToken != null) {
            jobPublisher.publish(DescriptionRecommendationJob(dbProduct.token))
        }
    }
}
