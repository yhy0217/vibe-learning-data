package com.faire.carts.producers

import com.faire.carts.persistence.BrandQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FulfilledByFaireStatusType
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class BrandFulfilledByFaireStatuses(
    val statusByBrandToken: Map<Token<BRAND>, FulfilledByFaireStatusType>,
)

@Singleton
internal class BrandFulfilledByFaireStatusProducer @Inject internal constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(brandTokens: CartUpdateBrandTokens): BrandFulfilledByFaireStatuses {
        return BrandFulfilledByFaireStatuses(
            statusByBrandToken = transactor.callPrimaryReadOnly { session ->
                BrandQueries.getFulfilledByFaireStatusMapByTokens(session, brandTokens.brandTokens)
            },
        )
    }
}
