package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.layout.exclusivity.ExclusivityLocation
import com.faire.layout.exclusivity.LayoutExclusivityZoneResolver
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.producers.qualifiers.SkipExclusivityComputation
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ExclusivityLocationProducer @Inject constructor(
    private val transactor: Transactor,
    private val zoneResolver: LayoutExclusivityZoneResolver,
) : Producer {
    @Produces
    fun produces(
        retailerToken: Token<RETAILER>?,
        @SkipExclusivityComputation shouldSkipExclusivityComputation: Boolean,
    ): ExclusivityLocation? {
        if (shouldSkipExclusivityComputation || retailerToken == null) return null

        return transactor.callReplicaReadOnly { session ->
            zoneResolver.getExclusivityLocation(session, retailerToken)
        }
    }
}
