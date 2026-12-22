package com.faire.carts.producers

import com.faire.carts.CoreCartSetting.ENABLE_ON_SALE_CART_PRIORITIZATION_261202
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.PaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.persistence.BrandCartDetailsQueries
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class IsOnSaleCartPrioritizationEnabledProducer @Inject constructor(
    private val settings: Settings,
    private val transactor: Transactor,
    private val clock: Clock,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): Boolean {
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return false
        val params = validatedGetCartRequest.retrievalParams as? PaginatedFilteredBrandCartRetrievalParams
            ?: return false

        val isPaginatedFollowUpPage = params.cursor != null
        if (isPaginatedFollowUpPage && !settings.get(retailerSessionData, ENABLE_ON_SALE_CART_PRIORITIZATION_261202)) {
            return false
        }

        val hasActiveOnSalePromo = transactor.callReplicaReadOnly { session ->
            BrandCartDetailsQueries.hasActiveTieredPromoForCart(
                session = session,
                cartToken = validatedGetCartRequest.cartToken,
                now = clock.currentDateTime(),
            )
        }
        if (!hasActiveOnSalePromo) return false

        return if (isPaginatedFollowUpPage) {
            true
        } else {
            settings.getAndRecordAssignment(retailerSessionData, ENABLE_ON_SALE_CART_PRIORITIZATION_261202)
        }
    }
}
