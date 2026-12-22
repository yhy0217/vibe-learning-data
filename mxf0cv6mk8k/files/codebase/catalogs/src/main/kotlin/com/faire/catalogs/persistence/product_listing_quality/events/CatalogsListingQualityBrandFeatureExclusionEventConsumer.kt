package com.faire.catalogs.persistence.product_listing_quality.events

import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogListingQualityBrandFeatureExclusions
import com.faire.catalogs.persistence.product_listing_quality.queries.ListingQualityBrandFeatureExclusionQueries
import com.faire.catalogs.product_listing_quality.real_time_recommendation.images.RemoveAutoCropsForBrandJob
import com.faire.catalogs.product_listing_quality.real_time_recommendation.images.RevertFocusCropsForBrandJob
import com.faire.catalogs.product_listing_quality.real_time_recommendation.images.RevertHeroImageSwapsForBrandJob
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.RawBatchReplicatedEntityEventConsumer
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.product_listing_quality.ListingQualityBrandFeatureExclusionEvent
import com.faire.proto.product_listing_quality.BrandFeatureExclusionState.ACTIVE
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType.FOCUS_AUTO_CROP
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType.HERO_IMAGE_SWAP
import com.faire.proto.product_listing_quality.BrandFeatureExclusionType.REAL_TIME_AUTO_CROP_RECOMMENDATIONS
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
internal class CatalogsListingQualityBrandFeatureExclusionEventConsumer @Inject constructor(
    private val jobPublisher: JobPublisher,
) :
    RawBatchReplicatedEntityEventConsumer<
        DbCatalogListingQualityBrandFeatureExclusions,
        ListingQualityBrandFeatureExclusionEvent,
        ListingQualityBrandFeatureExclusionQueries.BrandFeatureExclusionKey,
        >() {

    override fun consumeBatch(events: List<ListingQualityBrandFeatureExclusionEvent>) {
        super.consumeBatch(events)

        val activeEvents = events.filter { it.state == ACTIVE }

        publishJobsForActivatedExclusion(activeEvents, REAL_TIME_AUTO_CROP_RECOMMENDATIONS, ::RemoveAutoCropsForBrandJob)
        publishJobsForActivatedExclusion(activeEvents, FOCUS_AUTO_CROP, ::RevertFocusCropsForBrandJob)
        publishJobsForActivatedExclusion(activeEvents, HERO_IMAGE_SWAP, ::RevertHeroImageSwapsForBrandJob)
    }

    private fun <J : MqJob> publishJobsForActivatedExclusion(
        activeEvents: List<ListingQualityBrandFeatureExclusionEvent>,
        featureType: BrandFeatureExclusionType,
        jobForBrand: (Token<BRAND>) -> J,
    ) {
        val jobs = activeEvents
            .asSequence()
            .filter { it.featureType == featureType }
            .map { it.brandToken }
            .distinct()
            .map(jobForBrand)
            .toList()

        if (jobs.isNotEmpty()) {
            jobPublisher.publishInBatch(jobs)
        }
    }

    override fun toEntityKey(
        event: ListingQualityBrandFeatureExclusionEvent,
    ): ListingQualityBrandFeatureExclusionQueries.BrandFeatureExclusionKey {
        return ListingQualityBrandFeatureExclusionQueries.BrandFeatureExclusionKey(
            brandToken = event.brandToken,
            featureType = event.featureType,
        )
    }

    override fun getEntities(
        session: ReadSession,
        entityKeys: Collection<ListingQualityBrandFeatureExclusionQueries.BrandFeatureExclusionKey>,
    ): Map<ListingQualityBrandFeatureExclusionQueries.BrandFeatureExclusionKey, DbCatalogListingQualityBrandFeatureExclusions> {
        return entityKeys.chunked(100)
            .flatMap { chunk ->
                ListingQualityBrandFeatureExclusionQueries.getAllByEntityKeys(
                    session,
                    chunk,
                )
            }
            .associateBy { exclusion ->
                ListingQualityBrandFeatureExclusionQueries.BrandFeatureExclusionKey(
                    exclusion.brandToken,
                    exclusion.featureType,
                )
            }
    }
}
