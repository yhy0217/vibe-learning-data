package com.faire.carts.producers

import com.faire.carts.persistence.BrandShippingZoneQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SupportsGuaranteedShippingProducer @Inject internal constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, Boolean> {
        return transactor.callPrimaryReadOnly { session ->
            BrandShippingZoneQueries.hasActiveShippingZoneByBrandToken(
                session = session,
                brandTokens = brandTokens,
            )
        }
    }
}
