package com.faire.catalogs.events

import com.faire.catalogs.product_listing_quality.DbListingQualityMigratingReplicatedEntity
import com.faire.catalogs.product_listing_quality.ListingQualityRecommendationSourceOfTruthChecker
import com.faire.multi_services.MigratingEntity
import com.faire.multi_services.MigratingEntityOwnershipChecker
import com.faire.multi_services.MigratingEntityOwnershipChecker.Result
import com.faire.multi_services.ownershipCheckWhenSubjectIs
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ListingQualityMigratingEntityOwnershipChecker @Inject constructor(
    private val listingQualityRecommendationSourceOfTruthChecker: ListingQualityRecommendationSourceOfTruthChecker,
) : MigratingEntityOwnershipChecker {

    override fun isSourceForEntity(entity: MigratingEntity): Result =
        entity.ownershipCheckWhenSubjectIs<DbListingQualityMigratingReplicatedEntity<*>> {
            listingQualityRecommendationSourceOfTruthChecker.isSourceOfTruth(
                brandToken = it.brandToken,
                recommendationType = it.recommendationType,
                recommendationCreationSource = it.creationSource,
            )
        }
}
