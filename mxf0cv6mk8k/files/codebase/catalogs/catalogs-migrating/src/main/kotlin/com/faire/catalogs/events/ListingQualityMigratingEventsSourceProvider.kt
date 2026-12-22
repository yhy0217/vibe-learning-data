package com.faire.catalogs.events

import com.faire.catalogs.ListingQualityMigratingEvent
import com.faire.catalogs.product_listing_quality.ListingQualityRecommendationSourceOfTruthChecker
import com.faire.core.event.MigratingEvent
import com.faire.core.event.MigratingEventModule
import com.faire.core.event.MultiSourceEventSourceProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.jetbrains.annotations.VisibleForTesting
import kotlin.reflect.KClass

/**
 * Provides a way to check if the current service is the primary source of a ListingQualityMigratingEvent.
 */
@VisibleForTesting
@Singleton
class ListingQualityMigratingEventsSourceProvider @Inject internal constructor(
    private val listingQualityRecommendationSourceOfTruthChecker:
    ListingQualityRecommendationSourceOfTruthChecker,
) : MultiSourceEventSourceProvider {
    override fun isPublisherPrimary(event: MigratingEvent): Boolean {
        require(event is ListingQualityMigratingEvent) {
            "Event must be a ListingQualityMigratingEvent"
        }
        return listingQualityRecommendationSourceOfTruthChecker.isSourceOfTruth(
            brandToken = event.brandToken,
            recommendationType = event.recommendationType,
            recommendationCreationSource = event.recommendationCreationSource,
        )
    }
}

/**
 * Binds [events] to a source provider of [ListingQualityMigratingEventsSourceProvider].
 */
fun MigratingEventModule.bindListingQualityRecommendationEvents(
    vararg events: KClass<out ListingQualityMigratingEvent>,
) {
    bind(ListingQualityMigratingEventsSourceProvider::class, events.toSet())
}
