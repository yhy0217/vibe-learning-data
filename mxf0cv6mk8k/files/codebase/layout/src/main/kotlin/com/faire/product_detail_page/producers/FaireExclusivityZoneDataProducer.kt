package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.layout.exclusivity.ExclusivityLocation
import com.faire.layout.exclusivity.LayoutExclusivityZoneResolver
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import com.faire.retailers.RadiusCalculator.Companion.FaireExclusivityZoneData
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FaireExclusivityZoneDataProducer @Inject constructor(
    private val transactor: Transactor,
    private val zoneResolver: LayoutExclusivityZoneResolver,
) : Producer {
    @Produces
    fun produces(
        retailerToken: Token<RETAILER>?,
        exclusivityLocation: ExclusivityLocation?,
        @SkipExclusivityComputation shouldSkipExclusivityComputation: Boolean,
    ): FaireExclusivityZoneData? {
        if (shouldSkipExclusivityComputation || retailerToken == null) return null

        return transactor.callReplicaReadOnly { session ->
            zoneResolver.getExclusivityZoneDataWithRetailer(
                session = session,
                retailerToken = retailerToken,
                location = exclusivityLocation,
            )
        }
    }
}
