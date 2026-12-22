package com.faire.product_detail_page.producers

import com.faire.address.FaireEncodedH3Prefix
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.layout.exclusivity.ExclusivityLocation
import com.faire.layout.exclusivity.LayoutExclusivityZoneResolver
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import com.faire.retailers.RadiusCalculator.Companion.FaireExclusivityZoneData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class NeighboursEncodedIndexesProducer @Inject constructor(
    private val zoneResolver: LayoutExclusivityZoneResolver,
) : Producer {
    @Produces
    fun produces(
        retailerToken: Token<RETAILER>?,
        exclusivityLocation: ExclusivityLocation?,
        faireExclusivityZoneData: FaireExclusivityZoneData?,
        @SkipExclusivityComputation shouldSkipExclusivityComputation: Boolean,
    ): Set<FaireEncodedH3Prefix> {
        if (shouldSkipExclusivityComputation || retailerToken == null) return setOf()

        return zoneResolver.findNeighboursEncodedIndexes(faireExclusivityZoneData, exclusivityLocation)
    }
}
