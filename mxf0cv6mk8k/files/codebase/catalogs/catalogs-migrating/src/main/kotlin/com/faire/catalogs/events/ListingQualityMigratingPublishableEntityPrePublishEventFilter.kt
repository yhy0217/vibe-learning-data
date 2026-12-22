@file:TagProductArea(ProductArea.CATALOGS_MIGRATION)

package com.faire.catalogs.events

import com.faire.catalogs.product_listing_quality.DbListingQualityMigratingReplicatedEntity
import com.faire.catalogs.product_listing_quality.ListingQualityRecommendationSourceOfTruthChecker
import com.faire.core.event.PrePublishEventFilter
import com.faire.core.event.PrePublishEventFilterPriority
import com.faire.core.event.PrePublishEventFilterPriority.Priority
import com.faire.core.event.PrePublishEventFilterSubject
import com.faire.core.event.allowPublishWhenSubjectIs
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Provides a filter for listing quality migrating entities to avoid publishing events if the entity is known to not be
 * the source of truth.
 */
@Singleton
@PrePublishEventFilterPriority(Priority.HIGH)
class ListingQualityMigratingPublishableEntityPrePublishEventFilter @Inject internal constructor(
    private val listingQualityRecommendationSourceOfTruthChecker: ListingQualityRecommendationSourceOfTruthChecker,
) : PrePublishEventFilter {
    override fun allowPublish(entity: PrePublishEventFilterSubject): Boolean =
        entity.allowPublishWhenSubjectIs<DbListingQualityMigratingReplicatedEntity<*>> { replicatedEntity ->
            listingQualityRecommendationSourceOfTruthChecker.isSourceOfTruth(
                brandToken = replicatedEntity.brandToken,
                recommendationType = replicatedEntity.recommendationType,
                recommendationCreationSource = replicatedEntity.creationSource,
            )
        }
}
