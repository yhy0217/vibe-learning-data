package com.faire.brand_page

import com.faire.api.ApiException.Companion.notFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionData
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Brand
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * The brand for the brand page, or `notFound` when [LayoutBrandPageActiveBrandFinder] finds none.
 */
@Singleton
internal class LayoutBrandPageBrandProducer @Inject constructor(
    private val transactor: Transactor,
    private val activeBrandFinder: LayoutBrandPageActiveBrandFinder,
) : Producer {
    @Produces
    fun produces(brandToken: Token<BRAND>, sessionData: SessionData): Brand {
        return transactor.callReplicaReadOnly { session ->
            activeBrandFinder.findActiveBrand(session, brandToken, sessionData)
        } ?: throw notFound(brandToken)
    }
}
