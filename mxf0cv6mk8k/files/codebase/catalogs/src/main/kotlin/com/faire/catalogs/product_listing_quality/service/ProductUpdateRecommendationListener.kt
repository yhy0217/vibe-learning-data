@file:Suppress("MustHaveTypedSessionWithDbEntity")

package com.faire.catalogs.product_listing_quality.service

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.product_listing_quality.MarkDescriptionFormattingRecommendationStaleJob
import com.faire.catalogs.product_listing_quality.UpdateRealTimeDescriptionRecommendationStateJob
import com.faire.catalogs.product_listing_quality.jobs.MarkAutoCropRecommendationStaleJob
import com.faire.catalogs.product_listing_quality.jobs.MarkHeroImageSuggestionStaleJob
import com.faire.catalogs.product_listing_quality.real_time_recommendation.DescriptionRecommendationJob
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.getNewPropertyValue
import com.faire.persistence.getOldPropertyValue
import com.faire.persistence.haveColumnsChanged
import com.faire.proto.data.Product
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.event.spi.PostUpdateEvent
import org.hibernate.event.spi.PostUpdateEventListener
import org.hibernate.persister.entity.EntityPersister

private val RELEVANT_IMAGE_COLUMN_NAMES = setOf(
    DbCatalogProduct::images.name,
)

private val RELEVANT_DESCRIPTION_COLUMN_NAMES = setOf(
    DbCatalogProduct::description.name,
)

private val RELEVANT_TAXONOMY_TYPE_COLUMN_NAMES = setOf(
    DbCatalogProduct::taxonomyTypeToken.name,
)

/**
 * Hibernate listener that publishes jobs to check if hero image suggestions, auto-crop
 * recommendations, and description formatting recommendations should be marked as stale
 * when a product's images or description change.
 *
 * This is the catalogs equivalent of the backend-product-listing-quality's ProductEventConsumer,
 * which consumes ProductEvents from Kafka. This listener reacts to Hibernate update events directly.
 *
 * A suggestion/recommendation should be marked as STALE when:
 * 1. The suggested image has been deleted from the product
 * 2. The current hero image has changed from what the suggestion was based on
 * 3. The product's description has changed from what the recommendation was based on
 */
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
@Singleton
internal class ProductUpdateRecommendationListener @Inject constructor(
    private val jobPublisherProvider: Provider<JobPublisher>,
) : PostUpdateEventListener {

    @Deprecated("Deprecated in Java")
    override fun requiresPostCommitHanding(persister: EntityPersister): Boolean = requiresPostCommitHandling(persister)

    override fun requiresPostCommitHandling(persister: EntityPersister?): Boolean = false

    override fun onPostUpdate(event: PostUpdateEvent) {
        val dbProduct = event.entity as? DbCatalogProduct
            ?: return

        val jobPublisher = jobPublisherProvider.get()

        if (event.haveColumnsChanged(RELEVANT_IMAGE_COLUMN_NAMES)) {
            handleImageChange(dbProduct, jobPublisher)
        }

        if (event.haveColumnsChanged(RELEVANT_DESCRIPTION_COLUMN_NAMES)) {
            handleDescriptionChange(dbProduct, jobPublisher)
        }

        if (event.haveColumnsChanged(RELEVANT_TAXONOMY_TYPE_COLUMN_NAMES)) {
            handleTaxonomyTypeChange(event, dbProduct, jobPublisher)
        }
    }

    private fun handleImageChange(dbProduct: DbCatalogProduct, jobPublisher: JobPublisher) {
        val bestImage = dbProduct.getBestImage()
        val imagesAreUninitialized = bestImage?.type == null && dbProduct.images.all { it.sequence == 0L }
        if (imagesAreUninitialized) return

        jobPublisher.publish(
            MarkHeroImageSuggestionStaleJob(productToken = dbProduct.token.id),
        )
        jobPublisher.publish(
            MarkAutoCropRecommendationStaleJob(productToken = dbProduct.token),
        )
    }

    private fun handleDescriptionChange(dbProduct: DbCatalogProduct, jobPublisher: JobPublisher) {
        jobPublisher.publish(
            MarkDescriptionFormattingRecommendationStaleJob(productToken = dbProduct.token),
        )
        jobPublisher.publish(
            UpdateRealTimeDescriptionRecommendationStateJob(
                productToken = dbProduct.token,
            ),
        )
    }

    private fun handleTaxonomyTypeChange(
        event: PostUpdateEvent,
        dbProduct: DbCatalogProduct,
        jobPublisher: JobPublisher,
    ) {
        val oldTaxonomyTypeToken = event.getOldPropertyValue(DbCatalogProduct::taxonomyTypeToken)
        val newTaxonomyTypeToken = event.getNewPropertyValue(DbCatalogProduct::taxonomyTypeToken)
        if (oldTaxonomyTypeToken != null || newTaxonomyTypeToken == null) return
        if (!dbProduct.states.isPublished) return

        // Skip if the lifecycle also transitioned to PUBLISHED in this same event: that path is
        // handled by ListingQualityLifecycleStateChangeListener.onProductPublished, which already
        // guards on taxonomyTypeToken != null, so publishing here would create a duplicate job.
        val oldStates = event.getOldPropertyValue(DbCatalogProduct::states)
        val lifecycleChangedToPublished = oldStates != null &&
            oldStates.lifecycleState != Product.LifecycleState.PUBLISHED &&
            event.getNewPropertyValue(DbCatalogProduct::states)?.lifecycleState == Product.LifecycleState.PUBLISHED
        if (lifecycleChangedToPublished) return

        jobPublisher.publish(DescriptionRecommendationJob(dbProduct.token))
    }
}
